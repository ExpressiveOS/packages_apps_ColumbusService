/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.gates

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.widget.Toast
import java.lang.ref.WeakReference
import org.protonaosp.columbus.settings.QuickTapFeedbackBus
import org.protonaosp.columbus.settings.SettingsActivity

class Settings(context: Context, handler: Handler) : Gate(context, handler, 2) {

    private val startedActivityIds = mutableSetOf<Int>()
    private var lastToast: Toast? = null
    private var settingsActivityContext: WeakReference<Context>? = null

    private val activityLifecycleCallbacks =
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

            override fun onActivityStarted(activity: Activity) {
                if (activity is SettingsActivity) {
                    startedActivityIds.add(System.identityHashCode(activity))
                    settingsActivityContext = WeakReference(activity)
                    updateBlocking()
                }
            }

            override fun onActivityResumed(activity: Activity) {}

            override fun onActivityPaused(activity: Activity) {}

            override fun onActivityStopped(activity: Activity) {
                if (activity is SettingsActivity) {
                    startedActivityIds.remove(System.identityHashCode(activity))
                    if (startedActivityIds.isEmpty()) {
                        clearSettingsActivityContext()
                    }
                    updateBlocking()
                }
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            override fun onActivityDestroyed(activity: Activity) {
                if (activity is SettingsActivity) {
                    startedActivityIds.remove(System.identityHashCode(activity))
                    if (startedActivityIds.isEmpty()) {
                        clearSettingsActivityContext()
                    }
                    updateBlocking()
                }
            }
        }

    private fun updateBlocking() {
        setBlocking(startedActivityIds.isNotEmpty())
    }

    override fun onActivate() {
        startedActivityIds.clear()
        SettingsActivity.getStartedActivity()?.let { active ->
            startedActivityIds.add(System.identityHashCode(active))
            settingsActivityContext = WeakReference(active)
        }
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(
            activityLifecycleCallbacks
        )
        updateBlocking()
    }

    override fun onDeactivate() {
        (context.applicationContext as Application).unregisterActivityLifecycleCallbacks(
            activityLifecycleCallbacks
        )
        startedActivityIds.clear()
        clearSettingsActivityContext()
        setBlocking(false)
    }

    private fun showToast(context: Context) {
        lastToast?.cancel()
        val toast =
            Toast.makeText(
                context,
                org.protonaosp.columbus.R.string.gesture_detected,
                Toast.LENGTH_SHORT,
            )
        toast.show()
        lastToast = toast
    }

    private fun clearSettingsActivityContext() {
        settingsActivityContext = null
        lastToast?.cancel()
        lastToast = null
    }

    fun handleGesture(): Boolean {
        val context = settingsActivityContext?.get()
        if (context != null) {
            if (!QuickTapFeedbackBus.notifyGestureDetected()) {
                showToast(context)
            }
            return true
        }
        return QuickTapFeedbackBus.notifyGestureDetected()
    }
}
