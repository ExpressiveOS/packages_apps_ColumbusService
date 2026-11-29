/*
 * SPDX-FileCopyrightText: The Proton AOSP Project
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: DerpFest AOSP
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import org.protonaosp.columbus.actions.*
import org.protonaosp.columbus.gates.*
import org.protonaosp.columbus.sensors.APSensor
import org.protonaosp.columbus.sensors.CHRESensor
import org.protonaosp.columbus.sensors.ColumbusController
import org.protonaosp.columbus.sensors.ColumbusSensor
import org.protonaosp.columbus.sensors.probeChreNanoAppAvailable
import org.protonaosp.columbus.sensors.useApSensor

class ColumbusService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {
    // Services
    private var vibrator: Vibrator? = null
    private var powerManager: PowerManager? = null
    private var prefs: SharedPreferences? = null
    private var action: Action? = null
    private var vibDoubleTap: VibrationEffect? = null
    private var sensor: ColumbusSensor? = null
    private var controller: ColumbusController? = null
    private var handler: Handler? = null
    private var wakelock: PowerManager.WakeLock? = null
    private var settingsGate: Settings? = null
    private var gates = setOf<Gate>()
    private val binder = Binder()

    // State
    private var screenCallbackRegistered = false
    private var packageStateInitialized = false
    private var destroyed = false

    // Settings
    private var enabled = false
    private var sensitivity = 0.03f
        set(value) {
            field = value
            if (enabled) {
                sendNewSensitivity()
            }
        }

    inner class Binder : android.os.Binder() {
        fun getService(): ColumbusService = this@ColumbusService
    }

    override fun onBind(intent: Intent): IBinder {
        return binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val currentlyEnabled = prefs?.getEnabled(this) == true
        if (!currentlyEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        destroyed = false
        prefs = getDePrefs()
        enabled = prefs?.getEnabled(this) == true

        if (!enabled) {
            dlog(TAG, "Quick Tap is disabled; stopping service without initializing sensors")
            stopSelf()
            return
        }

        val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vibrator = vibratorManager?.defaultVibrator
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakelock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG)
        handler = Handler.createAsync(Looper.getMainLooper())

        dlog(TAG, "Initializing Quick Tap gesture")

        val mainHandler = handler ?: return
        settingsGate = Settings(this, mainHandler)
        gates =
            setOf(
                TelephonyActivity(this, mainHandler),
                VrMode(this, mainHandler),
                PocketDetection(this, mainHandler),
                TableDetection(this, mainHandler),
                PowerSaveState(this, mainHandler),
            )

        PackageStateManager.onCreate(this)
        packageStateInitialized = true

        updateHapticIntensity()
        updateAction()
        updateSensitivity()
        updateScreenCallback()

        if (useApSensor(this)) {
            dlog(TAG, "Initializing AP Sensor (configured or no ContextHub feature)")
            attachSensor(APSensor(this, sensitivity, mainHandler), mainHandler)
        } else {
            dlog(TAG, "Probing ContextHub for Columbus CHRE nanoapp")
            probeChreNanoAppAvailable(this, mainHandler) { hasChreNanoApp ->
                if (destroyed || !enabled) return@probeChreNanoAppAvailable
                val selectedSensor = if (hasChreNanoApp) {
                    dlog(TAG, "Initializing CHRE Sensor")
                    CHRESensor(this, sensitivity, mainHandler)
                } else {
                    dlog(TAG, "Columbus CHRE nanoapp absent; falling back to AP Sensor")
                    APSensor(this, sensitivity, mainHandler)
                }
                attachSensor(selectedSensor, mainHandler)
            }
        }

        // Only register for changes after initial pref updates
        prefs?.registerOnSharedPreferenceChangeListener(this)
    }

    private fun attachSensor(selectedSensor: ColumbusSensor, mainHandler: Handler) {
        if (destroyed || !enabled) {
            selectedSensor.close()
            return
        }
        sensor = selectedSensor
        controller = ColumbusController(this, selectedSensor, mainHandler)
        controller?.setGestureListener(columbusControllerListener)
        updateEnabled()
    }

    override fun onDestroy() {
        destroyed = true
        // Cleanup preferences listener
        prefs?.unregisterOnSharedPreferenceChangeListener(this)

        if (packageStateInitialized) {
            PackageStateManager.onDestroy()
            packageStateInitialized = false
        }

        // Only unregister if we previously registered
        if (screenCallbackRegistered) {
            try {
                unregisterReceiver(screenCallback)
            } catch (_: IllegalArgumentException) {}
            screenCallbackRegistered = false
        }

        // Cleanup gates
        deactivateGates()
        gates = emptySet()
        settingsGate = null

        // Stop and release sensor and controller
        controller?.stopListening()
        controller = null
        sensor?.stopListening()
        sensor?.close()
        sensor = null

        // Release wakelock if held
        if (wakelock?.isHeld == true) {
            wakelock?.release()
        }

        // Cleanup action
        action?.destroy()
        action = null

        super.onDestroy()
    }

    private fun createAction(key: String): Action {
        return when (key) {
            "screenshot" -> ScreenshotAction(this)
            "assistant" -> AssistantAction(this)
            "silence_call" -> SilenceCallAction(this)
            "media" -> PlayPauseAction(this)
            "notifications" -> NotificationAction(this)
            "overview" -> RecentsAction(this)
            "camera" -> CameraAction(this)
            "power_menu" -> PowerMenuAction(this)
            "mute" -> MuteAction(this)
            "flashlight" -> FlashlightAction(this)
            "screen" -> ScreenAction(this)
            "launch" -> LaunchAction(this)
            "contextual_search" -> ContextualSearchAction(this)

            else -> DummyAction(this)
        }
    }

    private fun isScreenStateAllowed(): Boolean {
        val allowScreenOff = prefs?.getAllowScreenOff(this) == true
        val canRunOff = allowScreenOff && action?.canRunWhenScreenOff() != false
        return canRunOff || (powerManager?.isInteractive == true)
    }

    private fun updateSensitivity() {
        val prefs = prefs ?: return
        val value = prefs.getSensitivity(this)
        sensitivity =
            if (value <= 5) {
                value.toFloat() / 100f
            } else {
                (value - 5).toFloat() * 0.15f
            }
        dlog(TAG, "Setting sensitivity to $sensitivity")
    }

    private fun updateAction() {
        val prefs = prefs ?: return
        val key = prefs.getAction(this)
        dlog(TAG, "Setting action to $key")
        action?.destroy()
        action = createAction(key)

        val action = action ?: return
        // For settings
        prefs
            .edit()
            .putBoolean(
                getString(R.string.pref_key_allow_screen_off_action_forced),
                !action.canRunWhenScreenOff(),
            )
            .apply()
    }

    private fun updateEnabled() {
        enabled = prefs?.getEnabled(this) ?: return
        if (enabled) {
            if (!isScreenStateAllowed()) {
                dlog(TAG, "Screen is off and screen-off Quick Tap is disallowed; pausing gesture")
                deactivateGates()
                disableGesture()
                return
            }
            dlog(TAG, "Enabling gesture")
            activateGates()
            if (blockingGate()) {
                disableGesture()
            } else {
                enableGesture()
            }
        } else {
            dlog(TAG, "Disabling gesture and stopping service")
            deactivateGates()
            disableGesture()
            updateScreenCallback()
            stopSelf()
        }
    }

    private fun updateScreenCallback() {
        val allowScreenOff = prefs?.getAllowScreenOff(this) ?: false
        val needScreenCallback = enabled && (!allowScreenOff || action?.canRunWhenScreenOff() == false)

        if (needScreenCallback && !screenCallbackRegistered) {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
            dlog(TAG, "Listening to screen on/off events")
            registerReceiver(screenCallback, filter)
            screenCallbackRegistered = true
        } else if (!needScreenCallback && screenCallbackRegistered) {
            dlog(TAG, "Stopped listening to screen on/off events")
            try {
                unregisterReceiver(screenCallback)
            } catch (_: IllegalArgumentException) {}
            screenCallbackRegistered = false
        }
    }

    private fun updateHapticIntensity() {
        val prefs = prefs ?: return
        val value = prefs.getHapticIntensity(this)
        vibDoubleTap =
            when (value) {
                0 -> EFFECT_TICK
                1 -> EFFECT_DOUBLE_CLICK
                2 -> EFFECT_HEAVY_CLICK
                else -> EFFECT_HEAVY_CLICK
            }
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == null || destroyed) return
        when (key) {
            getString(R.string.pref_key_enabled) -> {
                updateEnabled()
                updateScreenCallback()
            }
            getString(R.string.pref_key_sensitivity) -> updateSensitivity()
            // Action might change screen callback behavior
            getString(R.string.pref_key_action) -> {
                updateAction()
                updateScreenCallback()
                updateEnabled()
            }
            getString(R.string.pref_key_haptic_intensity) -> updateHapticIntensity()
            getString(R.string.pref_key_allow_screen_off) -> {
                updateScreenCallback()
                updateEnabled()
            }
        }
    }

    private fun enableGesture() {
        controller?.startListening()
    }

    private fun disableGesture() {
        controller?.stopListening()
    }

    private fun sendNewSensitivity() {
        controller?.updateSensitivity(sensitivity)
    }

    private fun onGestureDetected(msg: Int) {
        if (msg != 1) return
        val action = action ?: return
        wakelock?.acquire(2000L)
        try {
            val settingsGate = settingsGate
            if (settingsGate != null && settingsGate.isBlocking() && settingsGate.handleGesture()) {
                vibDoubleTap?.let { vibrator?.vibrate(it, sonicAudioAttr) }
                return
            }

            if (!action.canRun()) return

            vibDoubleTap?.let { vibrator?.vibrate(it, sonicAudioAttr) }

            action.run()
        } finally {
            if (wakelock?.isHeld == true) {
                wakelock?.release()
            }
        }
    }

    private val columbusControllerListener =
        object : ColumbusController.GestureListener {
            override fun onGestureDetected(sensor: ColumbusSensor, msg: Int) {
                onGestureDetected(msg)
            }
        }

    private fun activateGates() {
        settingsGate?.registerListener(gateListener)
        gates.forEach { it.registerListener(gateListener) }
    }

    private fun deactivateGates() {
        settingsGate?.unregisterListener(gateListener)
        gates.forEach { it.unregisterListener(gateListener) }
    }

    private fun blockingGate(): Boolean {
        for (it in gates) {
            if (it.isBlocking()) {
                dlog(TAG, "Blocked by ${it::class.simpleName.orEmpty()} gate")
                return true
            }
        }
        return false
    }

    private val gateListener =
        object : Gate.Listener {
            override fun onGateChanged(gate: Gate) {
                if (enabled && !destroyed) {
                    updateEnabled()
                }
            }
        }

    private val screenCallback =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null || destroyed) return
                if (enabled) {
                    when (intent.action) {
                        Intent.ACTION_SCREEN_ON -> {
                            dlog(TAG, "Enabling gesture due to screen on")
                            updateEnabled()
                        }
                        // Disable gesture entirely to save power
                        Intent.ACTION_SCREEN_OFF -> {
                            dlog(TAG, "Disabling gesture due to screen off")
                            deactivateGates()
                            disableGesture()
                        }
                    }
                }
            }
        }

    companion object {
        // Vibration effects from HapticFeedbackConstants
        // Duplicated because we can't use performHapticFeedback in a background service
        private val sonicAudioAttr: AudioAttributes =
            AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_ALARM)
                .build()

        private val EFFECT_TICK =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            } else {
                VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE)
            }
        private val EFFECT_DOUBLE_CLICK =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            } else {
                VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE)
            }
        private val EFFECT_HEAVY_CLICK =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            } else {
                VibrationEffect.createOneShot(75, VibrationEffect.DEFAULT_AMPLITUDE)
            }
    }
}
