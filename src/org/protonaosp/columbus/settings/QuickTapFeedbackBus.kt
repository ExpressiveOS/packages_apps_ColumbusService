/*
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.settings

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

object QuickTapFeedbackBus {
    fun interface Listener {
        fun onQuickTapDetected()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    fun register(listener: Listener) {
        listeners.add(listener)
    }

    fun unregister(listener: Listener) {
        listeners.remove(listener)
    }

    /**
     * Dispatches a detected Quick Tap gesture to any active Settings UI listener.
     *
     * @return true if at least one live UI feedback card consumed the event.
     */
    fun notifyGestureDetected(): Boolean {
        if (listeners.isEmpty()) {
            return false
        }
        mainHandler.post {
            listeners.forEach { it.onQuickTapDetected() }
        }
        return true
    }
}
