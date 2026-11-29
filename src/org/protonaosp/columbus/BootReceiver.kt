/*
 * SPDX-FileCopyrightText: The Proton AOSP Project
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context ?: return
        if (intent?.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        if (!ctx.getDePrefs().getEnabled(ctx)) {
            dlog(TAG, "Quick Tap disabled at boot; not starting ColumbusService")
            return
        }
        ctx.syncColumbusService(true)
    }
}
