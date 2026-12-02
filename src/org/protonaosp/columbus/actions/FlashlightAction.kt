/*
 * SPDX-FileCopyrightText: The Proton AOSP Project
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.actions

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import org.protonaosp.columbus.TAG
import org.protonaosp.columbus.dlog

class FlashlightAction(context: Context) : Action(context) {
    private val handler = Handler.createAsync(Looper.getMainLooper())
    private val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val torchCamId = findCamera()
    private var available = true
    private var enabled = false
    private var callbackRegistered = false

    private val torchCallback =
        object : CameraManager.TorchCallback() {
            override fun onTorchModeUnavailable(cameraId: String) {
                if (cameraId == torchCamId) {
                    available = false
                }
            }

            override fun onTorchModeChanged(cameraId: String, newEnabled: Boolean) {
                if (cameraId == torchCamId) {
                    available = true
                    enabled = newEnabled
                }
            }
        }

    init {
        if (cm != null && torchCamId != null) {
            try {
                cm.registerTorchCallback(torchCallback, handler)
                callbackRegistered = true
            } catch (e: Exception) {
                dlog(TAG, "Failed registering torch callback: ${e.message}")
            }
        }
    }

    override fun canRun() = torchCamId != null && available

    override fun run() {
        val manager = cm ?: return
        val camId = torchCamId ?: return
        try {
            manager.setTorchMode(camId, !enabled)
        } catch (e: CameraAccessException) {
            dlog(TAG, "Failed to set torch mode to ${!enabled}: ${e.message}")
            return
        } catch (e: IllegalArgumentException) {
            dlog(TAG, "Invalid camera id for torch mode: ${e.message}")
            return
        }

        enabled = !enabled
    }

    override fun destroy() {
        if (callbackRegistered) {
            try {
                cm?.unregisterTorchCallback(torchCallback)
            } catch (e: Exception) {
                dlog(TAG, "Failed unregistering torch callback: ${e.message}")
            }
            callbackRegistered = false
        }
    }

    private fun findCamera(): String? {
        val manager = cm ?: return null
        return try {
            for (id in manager.cameraIdList) {
                val characteristics = manager.getCameraCharacteristics(id)
                val flashAvailable = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
                val lensFacing = characteristics.get(CameraCharacteristics.LENS_FACING)

                if (
                    flashAvailable == true &&
                        lensFacing == CameraCharacteristics.LENS_FACING_BACK
                ) {
                    return id
                }
            }
            null
        } catch (e: CameraAccessException) {
            dlog(TAG, "Failed enumerating cameras for flashlight: ${e.message}")
            null
        } catch (e: Exception) {
            dlog(TAG, "Unexpected camera error finding flashlight: ${e.message}")
            null
        }
    }
}
