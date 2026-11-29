/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

object PackageStateManager {

    interface PackageStateListener {
        fun onPackageAdded(packageName: String, uid: Int) {}

        fun onPackageRemoved(packageName: String, uid: Int) {}

        fun onPackageChanged(packageName: String, uid: Int) {}
    }

    private val listeners: HashSet<PackageStateListener> = HashSet()
    private val listenersLock = Any()
    private var isReceiverRegistered = false
    private var receiver: BroadcastReceiver? = null
    private var applicationContext: Context? = null

    fun onCreate(context: Context) {
        synchronized(listenersLock) {
            applicationContext = context.applicationContext
            if (receiver == null) {
                setupReceiver()
            }
            if (listeners.isNotEmpty()) {
                registerReceiverLocked()
            }
        }
    }

    fun onDestroy() {
        synchronized(listenersLock) {
            if (listeners.isEmpty()) {
                unregisterReceiverLocked()
            }
        }
    }

    private fun setupReceiver() {
        receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val packageName = intent?.data?.schemeSpecificPart ?: return
                    val uid = intent.getIntExtra(Intent.EXTRA_UID, 0)

                    val listenersCopy: HashSet<PackageStateListener>
                    synchronized(listenersLock) { listenersCopy = HashSet(listeners) }

                    listenersCopy.forEach { listener ->
                        when (intent.action) {
                            Intent.ACTION_PACKAGE_ADDED -> listener.onPackageAdded(packageName, uid)
                            Intent.ACTION_PACKAGE_REMOVED ->
                                listener.onPackageRemoved(packageName, uid)
                            Intent.ACTION_PACKAGE_CHANGED ->
                                listener.onPackageChanged(packageName, uid)
                        }
                    }
                }
            }
    }

    private fun registerReceiverLocked() {
        val ctx = applicationContext ?: return
        val rcv = receiver ?: return
        if (!isReceiverRegistered) {
            val intentFilter =
                IntentFilter().apply {
                    addDataScheme("package")
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addAction(Intent.ACTION_PACKAGE_CHANGED)
                }
            ctx.registerReceiver(rcv, intentFilter)
            isReceiverRegistered = true
        }
    }

    private fun unregisterReceiverLocked() {
        val ctx = applicationContext ?: return
        val rcv = receiver ?: return
        if (isReceiverRegistered) {
            try {
                ctx.unregisterReceiver(rcv)
            } catch (_: IllegalArgumentException) {}
            isReceiverRegistered = false
        }
    }

    fun registerListener(listener: PackageStateListener) {
        synchronized(listenersLock) {
            listeners.add(listener)
            if (receiver == null) {
                setupReceiver()
            }
            registerReceiverLocked()
        }
    }

    fun unregisterListener(listener: PackageStateListener) {
        synchronized(listenersLock) {
            listeners.remove(listener)
            if (listeners.isEmpty()) {
                unregisterReceiverLocked()
            }
        }
    }
}
