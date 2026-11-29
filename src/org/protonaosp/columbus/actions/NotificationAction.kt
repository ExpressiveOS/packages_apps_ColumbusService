/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.actions

import android.content.Context
import android.os.RemoteException
import android.os.ServiceManager
import com.android.internal.statusbar.IStatusBarService
import org.protonaosp.columbus.TAG
import org.protonaosp.columbus.dlog

class NotificationAction(context: Context) : Action(context) {
    private fun getStatusBarService(): IStatusBarService? =
        IStatusBarService.Stub.asInterface(ServiceManager.getService(Context.STATUS_BAR_SERVICE))

    override fun canRun() = isDeviceInteractiveAndUnlocked(context)

    override fun canRunWhenScreenOff() = false

    override fun run() {
        try {
            getStatusBarService()?.togglePanel()
        } catch (e: RemoteException) {
            dlog(TAG, "Failed to toggle notification panel: ${e.message}")
        }
    }
}
