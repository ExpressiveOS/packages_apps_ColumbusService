/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.actions

import android.content.Context
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.telephony.TelephonyManager.CALL_STATE_RINGING
import org.protonaosp.columbus.TAG
import org.protonaosp.columbus.dlog

class SilenceCallAction(context: Context) : Action(context) {

    override fun canRun() = isPhoneRinging

    override fun canRunWhenScreenOff() = false

    @Volatile private var isPhoneRinging: Boolean = false
    private val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
    private var telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private var callbackRegistered = false

    private inner class CallStateCallback :
        TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            isPhoneRinging = state == CALL_STATE_RINGING
        }
    }

    private val callStateCallback = CallStateCallback()

    init {
        telephonyManager?.let { tm ->
            try {
                tm.registerTelephonyCallback(context.mainExecutor, callStateCallback)
                callbackRegistered = true
            } catch (e: Exception) {
                dlog(TAG, "Failed registering TelephonyCallback: ${e.message}")
            }
        }
    }

    override fun run() {
        try {
            telecomManager?.silenceRinger()
        } catch (e: Exception) {
            dlog(TAG, "Failed silencing ringer: ${e.message}")
        }
    }

    override fun destroy() {
        if (callbackRegistered) {
            try {
                telephonyManager?.unregisterTelephonyCallback(callStateCallback)
            } catch (e: Exception) {
                dlog(TAG, "Failed unregistering TelephonyCallback: ${e.message}")
            }
            callbackRegistered = false
        }
        telephonyManager = null
        isPhoneRinging = false
    }
}
