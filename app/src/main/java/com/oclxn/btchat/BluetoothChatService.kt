package com.oclxn.btchat

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Manages a Bluetooth connection with another device using classic SPP
 * (Serial Port Profile). One phone acts as the "server" (listens for an
 * incoming connection), the other acts as the "client" (connects to it).
 * Once connected, both sides can send/receive plain text messages with
 * no internet involved at all — purely device-to-device over Bluetooth.
 */
class BluetoothChatService(
    private val adapter: BluetoothAdapter,
    private val listener: ChatListener
) {

    interface ChatListener {
        fun onStateChanged(state: Int)
        fun onMessageReceived(message: String)
        fun onMessageSent(message: String)
        fun onConnectionFailed(reason: String)
        fun onConnectionLost()
    }

    companion object {
        const val STATE_NONE = 0
        const val STATE_LISTENING = 1
        const val STATE_CONNECTING = 2
        const val STATE_CONNECTED = 3

        // A fixed app-specific UUID both sides agree on for the SPP channel.
        private val APP_UUID: UUID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66")
        private const val TAG = "BTChatService"
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var state: Int = STATE_NONE
        private set(value) {
            field = value
            mainHandler.post { listener.onStateChanged(value) }
        }

    private var acceptThread: AcceptThread? = null
    private var connectThread: ConnectThread? = null
    private var connectedThread: ConnectedThread? = null

    /** Start listening for an incoming connection (call this on the "host" phone). */
    @Synchronized
    fun startListening() {
        connectThread?.cancel(); connectThread = null
        connectedThread?.cancel(); connectedThread = null

        if (acceptThread == null) {
            acceptThread = AcceptThread().also { it.start() }
        }
        state = STATE_LISTENING
    }

    /** Connect out to a device that is already listening. */
    @Synchronized
    fun connectTo(device: BluetoothDevice) {
        acceptThread?.cancel(); acceptThread = null
        connectedThread?.cancel(); connectedThread = null

        connectThread = ConnectThread(device).also { it.start() }
        state = STATE_CONNECTING
    }

    @Synchronized
    private fun connected(socket: BluetoothSocket) {
        acceptThread?.cancel(); acceptThread = null
        connectThread?.cancel(); connectThread = null

        connectedThread = ConnectedThread(socket).also { it.start() }
        state = STATE_CONNECTED
    }

    /** Send a text message to the connected device. */
    fun sendMessage(text: String) {
        connectedThread?.write(text)
    }

    fun stop() {
        acceptThread?.cancel(); acceptThread = null
        connectThread?.cancel(); connectThread = null
        connectedThread?.cancel(); connectedThread = null
        state = STATE_NONE
    }

    // --- Server side: waits for someone to connect to us ---
    private inner class AcceptThread : Thread() {
        private var serverSocket: BluetoothServerSocket? = null

        init {
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord("oclxn", APP_UUID)
            } catch (e: IOException) {
                Log.e(TAG, "listen() failed", e)
            }
        }

        override fun run() {
            var socket: BluetoothSocket? = null
            while (state != STATE_CONNECTED) {
                socket = try {
                    serverSocket?.accept()
                } catch (e: IOException) {
                    mainHandler.post { listener.onConnectionFailed("Listening stopped: ${e.message}") }
                    null
                }
                if (socket != null) {
                    connected(socket)
                    try { serverSocket?.close() } catch (_: IOException) {}
                    break
                }
            }
        }

        fun cancel() {
            try { serverSocket?.close() } catch (_: IOException) {}
        }
    }

    // --- Client side: actively connects to the other device ---
    private inner class ConnectThread(private val device: BluetoothDevice) : Thread() {
        private var socket: BluetoothSocket? = null

        override fun run() {
            try {
                socket = device.createRfcommSocketToServiceRecord(APP_UUID)
            } catch (e: IOException) {
                mainHandler.post { listener.onConnectionFailed("Could not create connection: ${e.message}") }
                return
            }

            adapter.cancelDiscovery()

            try {
                socket?.connect()
            } catch (e: IOException) {
                try { socket?.close() } catch (_: IOException) {}
                mainHandler.post { listener.onConnectionFailed("Could not connect: ${e.message}") }
                return
            }

            socket?.let { connected(it) }
        }

        fun cancel() {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    // --- Handles the actual message stream once connected ---
    private inner class ConnectedThread(private val socket: BluetoothSocket) : Thread() {
        private val input: InputStream? = try { socket.inputStream } catch (e: IOException) { null }
        private val output: OutputStream? = try { socket.outputStream } catch (e: IOException) { null }

        override fun run() {
            val buffer = ByteArray(1024)
            while (true) {
                try {
                    val bytes = input?.read(buffer) ?: -1
                    if (bytes <= 0) break
                    val text = String(buffer, 0, bytes)
                    mainHandler.post { listener.onMessageReceived(text) }
                } catch (e: IOException) {
                    mainHandler.post { listener.onConnectionLost() }
                    break
                }
            }
        }

        fun write(text: String) {
            try {
                output?.write(text.toByteArray())
                mainHandler.post { listener.onMessageSent(text) }
            } catch (e: IOException) {
                mainHandler.post { listener.onConnectionFailed("Send failed: ${e.message}") }
            }
        }

        fun cancel() {
            try { socket.close() } catch (_: IOException) {}
        }
    }
}
