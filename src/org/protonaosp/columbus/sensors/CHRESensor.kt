/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.sensors

import android.content.Context
import android.hardware.location.ContextHubClient
import android.hardware.location.ContextHubClientCallback
import android.hardware.location.ContextHubManager
import android.hardware.location.NanoAppMessage
import android.os.Handler
import com.google.protobuf.nano.InvalidProtocolBufferNanoException
import com.google.protobuf.nano.MessageNano
import org.protonaosp.columbus.TAG
import org.protonaosp.columbus.dlog
import org.protonaosp.columbus.proto.nano.ContextHubMessages

private const val NANOAPP_ID = COLUMBUS_NANOAPP_ID

class CHRESensor(val context: Context, var sensitivity: Float, val handler: Handler) :
    ColumbusSensor() {
    private var contextHubManager: ContextHubManager? = null
    private var callback: CHRECallback? = null
    @Volatile private var isListening: Boolean = false

    init {
        contextHubManager =
            context.getSystemService(Context.CONTEXTHUB_SERVICE) as? ContextHubManager
        callback = CHRECallback()
    }

    inner class CHRECallback : ContextHubClientCallback() {
        private var client: ContextHubClient? = null

        override fun onMessageFromNanoApp(client: ContextHubClient, msg: NanoAppMessage) {
            // Ignore other nanoapps
            if (msg.nanoAppId != NANOAPP_ID) {
                return
            }

            when (msg.messageType) {
                ContextHubMessages.GESTURE_DETECTED -> {
                    val detectedMsg = try {
                        ContextHubMessages.GestureDetected.parseFrom(msg.messageBody).gestureType
                    } catch (e: InvalidProtocolBufferNanoException) {
                        dlog(TAG, "Invalid CHRE gesture protobuf payload: ${e.message}")
                        return
                    } catch (e: Exception) {
                        dlog(TAG, "Failed parsing CHRE gesture payload: ${e.message}")
                        return
                    }
                    val gestureMsg = protoGestureTypeToGesture(detectedMsg)
                    if (gestureMsg == 0) return
                    handler.post { reportGestureDetected(gestureMsg) }
                }

                // Fallback for other unexpected messages
                else -> dlog(TAG, "Received unknown message of type ${msg.messageType}: $msg")
            }
        }

        override fun onNanoAppAborted(client: ContextHubClient, nanoappId: Long, error: Int) {
            if (nanoappId == NANOAPP_ID) {
                dlog(TAG, "Columbus CHRE nanoapp aborted: $error")
            }
        }

        override fun onHubReset(client: ContextHubClient) {
            dlog(TAG, "ContextHub reset detected; restoring listening=$isListening")
            if (this@CHRESensor.isListening()) {
                sendRecognizerStart()
            }
        }

        override fun onNanoAppLoaded(client: ContextHubClient, nanoAppId: Long) {
            if (nanoAppId == NANOAPP_ID && this@CHRESensor.isListening()) {
                dlog(TAG, "Columbus CHRE nanoapp reloaded; restarting recognizer")
                sendRecognizerStart()
            }
        }

        private fun sendRecognizerStart(): Boolean {
            val msg = ContextHubMessages.RecognizerStart()
            // Only report events to AP if gesture is halfway done
            msg.sensitivity = sensitivity
            return sendNanoappMsg(ContextHubMessages.RECOGNIZER_START, MessageNano.toByteArray(msg))
        }

        fun setListening(listening: Boolean) {
            if (listening) {
                if (this@CHRESensor.isListening() && client != null) {
                    return
                }
                val manager = contextHubManager ?: return
                val cb = callback ?: return
                val hub = manager.contextHubs.firstOrNull()
                if (hub == null) {
                    dlog(TAG, "No ContextHub available for CHRESensor")
                    this@CHRESensor.setListening(false)
                    return
                }
                if (client == null) {
                    client = try {
                        manager.createClient(hub, cb)
                    } catch (e: Exception) {
                        dlog(TAG, "Failed to create ContextHubClient: ${e.message}")
                        this@CHRESensor.setListening(false)
                        return
                    }
                }
                if (sendRecognizerStart()) {
                    this@CHRESensor.setListening(true)
                } else {
                    closeClient()
                    this@CHRESensor.setListening(false)
                }
            } else {
                if (client != null) {
                    sendNanoappMsg(ContextHubMessages.RECOGNIZER_STOP, ByteArray(0))
                    closeClient()
                }
                this@CHRESensor.setListening(false)
            }
        }

        fun closeClient() {
            try {
                client?.close()
            } catch (e: Exception) {
                dlog(TAG, "Error closing ContextHubClient: ${e.message}")
            } finally {
                client = null
            }
        }

        fun updateSensitivity() {
            val msg = ContextHubMessages.SensitivityUpdate()
            msg.sensitivity = sensitivity
            sendNanoappMsg(ContextHubMessages.SENSITIVITY_UPDATE, MessageNano.toByteArray(msg))
        }

        private fun sendNanoappMsg(msgType: Int, bytes: ByteArray): Boolean {
            val activeClient = client ?: return false
            return try {
                val message = NanoAppMessage.createMessageToNanoApp(NANOAPP_ID, msgType, bytes)
                val ret = activeClient.sendMessageToNanoApp(message)
                if (ret != 0) {
                    dlog(TAG, "Failed to send message of type $msgType to nanoapp: $ret")
                    false
                } else {
                    true
                }
            } catch (e: Exception) {
                dlog(TAG, "Exception sending message $msgType to nanoapp: ${e.message}")
                false
            }
        }
    }

    private fun protoGestureTypeToGesture(protoGesture: Int): Int {
        return when (protoGesture) {
            1,
            2 -> protoGesture
            else -> 0
        }
    }

    override fun isListening(): Boolean {
        return isListening
    }

    fun setListening(listening: Boolean) {
        isListening = listening
    }

    override fun startListening() {
        callback?.setListening(true)
    }

    override fun stopListening() {
        callback?.setListening(false)
    }

    override fun updateSensitivity(sensitivity: Float) {
        this.sensitivity = sensitivity
        if (isListening) {
            callback?.updateSensitivity()
        }
    }

    override fun close() {
        stopListening()
        callback?.closeClient()
    }
}
