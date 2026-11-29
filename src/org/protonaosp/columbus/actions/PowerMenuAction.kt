/*
 * SPDX-FileCopyrightText: The Proton AOSP Project
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.actions

import android.content.Context
import android.os.PowerManager
import android.os.RemoteException
import android.os.SystemClock
import android.view.WindowManagerGlobal
import org.protonaosp.columbus.TAG
import org.protonaosp.columbus.dlog

class PowerMenuAction(context: Context) : Action(context) {
    val wm = WindowManagerGlobal.getWindowManagerService()
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    override fun run() {
        if (pm == null || wm == null) return

        if (!pm.isInteractive) {
            pm.wakeUp(
                SystemClock.uptimeMillis(),
                PowerManager.WAKE_REASON_GESTURE,
                "org.protonaosp.columbus:GESTURE",
            )
        }

        try {
            wm.showGlobalActions()
        } catch (e: RemoteException) {
            dlog(TAG, "Failed to show global actions menu: ${e.message}")
        }
    }
}
