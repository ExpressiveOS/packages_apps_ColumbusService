/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.gates

import android.content.Context
import android.os.Handler

abstract class TransientGate(context: Context, handler: Handler) : Gate(context, handler, 2) {
    private val resetGate = Runnable { setBlocking(false) }
    private val resetGateHandler: Handler = handler

    fun blockForMillis(millis: Long) {
        resetGateHandler.removeCallbacks(resetGate)
        setBlocking(true)
        resetGateHandler.postDelayed(resetGate, millis)
    }

    protected fun cancelPendingReset() {
        resetGateHandler.removeCallbacks(resetGate)
    }
}
