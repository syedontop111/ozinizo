package com.oclxn.btchat

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.oclxn.btchat.databinding.ActivityChatBinding

class ChatActivity : AppCompatActivity(), BluetoothChatService.ChatListener {

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_DEVICE_ADDRESS = "extra_device_address"
        const val MODE_HOST = "host"
        const val MODE_CLIENT = "client"
    }

    private lateinit var binding: ActivityChatBinding
    private lateinit var chatService: BluetoothChatService
    private lateinit var messagesAdapter: ArrayAdapter<String>
    private val messages = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null) {
            Toast.makeText(this, "No Bluetooth adapter available", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        chatService = BluetoothChatService(adapter, this)

        messagesAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, messages)
        binding.listMessages.adapter = messagesAdapter

        binding.btnSend.setOnClickListener {
            val text = binding.inputMessage.text.toString().trim()
            if (text.isNotEmpty()) {
                chatService.sendMessage(text)
                binding.inputMessage.text.clear()
            }
        }

        val mode = intent.getStringExtra(EXTRA_MODE)
        if (mode == MODE_HOST) {
            title = "Waiting for peer..."
            chatService.startListening()
        } else {
            val address = intent.getStringExtra(EXTRA_DEVICE_ADDRESS)
            val device = adapter.bondedDevices.find { it.address == address }
                ?: adapter.getRemoteDevice(address)
            title = "Connecting..."
            chatService.connectTo(device)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        chatService.stop()
    }

    override fun onStateChanged(state: Int) {
        title = when (state) {
            BluetoothChatService.STATE_LISTENING -> "Waiting for peer..."
            BluetoothChatService.STATE_CONNECTING -> "Connecting..."
            BluetoothChatService.STATE_CONNECTED -> "Connected ✓"
            else -> "oclxn"
        }
    }

    override fun onMessageReceived(message: String) {
        messages.add("Them: $message")
        messagesAdapter.notifyDataSetChanged()
        binding.listMessages.setSelection(messages.size - 1)
    }

    override fun onMessageSent(message: String) {
        messages.add("Me: $message")
        messagesAdapter.notifyDataSetChanged()
        binding.listMessages.setSelection(messages.size - 1)
    }

    override fun onConnectionFailed(reason: String) {
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
    }

    override fun onConnectionLost() {
        Toast.makeText(this, "Connection lost", Toast.LENGTH_LONG).show()
        title = "Disconnected"
    }
}
