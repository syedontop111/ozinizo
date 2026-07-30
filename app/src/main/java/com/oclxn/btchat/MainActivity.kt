package com.oclxn.btchat

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.oclxn.btchat.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
    }

    private val pairedDevices = mutableListOf<BluetoothDevice>()
    private val foundDevices = mutableListOf<BluetoothDevice>()
    private lateinit var pairedAdapter: ArrayAdapter<String>

    private val enableBtLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        if (bluetoothAdapter?.isEnabled == true) refreshPairedDevices()
    }

    private val permissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            ensureBluetoothEnabled()
        } else {
            Toast.makeText(this, "Bluetooth & location permissions are required", Toast.LENGTH_LONG).show()
        }
    }

    private val discoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    device?.let {
                        if (foundDevices.none { d -> d.address == it.address } &&
                            pairedDevices.none { d -> d.address == it.address }) {
                            foundDevices.add(it)
                            updateFoundList()
                        }
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    binding.btnScan.isEnabled = true
                    binding.btnScan.text = "Scan for nearby devices"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        title = "oclxn"

        binding.btnHost.setOnClickListener { startAsHost() }
        binding.btnScan.setOnClickListener { startDiscovery() }

        binding.listPaired.setOnItemClickListener { _, _, position, _ ->
            connectToDevice(pairedDevices[position])
        }
        binding.listFound.setOnItemClickListener { _, _, position, _ ->
            connectToDevice(foundDevices[position])
        }

        pairedAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        binding.listPaired.adapter = pairedAdapter

        val foundAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        binding.listFound.adapter = foundAdapter

        registerReceiver(discoveryReceiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
        registerReceiver(discoveryReceiver, IntentFilter(BluetoothAdapter.ACTION_DISCOVERY_FINISHED))

        requestNeededPermissions()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(discoveryReceiver) } catch (_: Exception) {}
    }

    private fun requestNeededPermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val notGranted = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (notGranted.isEmpty()) {
            ensureBluetoothEnabled()
        } else {
            permissionLauncher.launch(notGranted.toTypedArray())
        }
    }

    private fun ensureBluetoothEnabled() {
        if (bluetoothAdapter == null) {
            Toast.makeText(this, "This device has no Bluetooth adapter", Toast.LENGTH_LONG).show()
            return
        }
        if (bluetoothAdapter?.isEnabled != true) {
            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else {
            refreshPairedDevices()
        }
    }

    private fun refreshPairedDevices() {
        if (!hasConnectPermission()) return
        pairedDevices.clear()
        bluetoothAdapter?.bondedDevices?.let { pairedDevices.addAll(it) }
        pairedAdapter.clear()
        pairedAdapter.addAll(pairedDevices.map { "${it.name ?: "Unknown"}\n${it.address}" })
        pairedAdapter.notifyDataSetChanged()
    }

    private fun updateFoundList() {
        val adapter = binding.listFound.adapter as ArrayAdapter<String>
        adapter.clear()
        adapter.addAll(foundDevices.map { d ->
            val name = if (hasConnectPermission()) (d.name ?: "Unknown") else "Unknown"
            "$name\n${d.address}"
        })
        adapter.notifyDataSetChanged()
    }

    private fun startDiscovery() {
        if (!hasScanPermission()) { requestNeededPermissions(); return }
        foundDevices.clear()
        updateFoundList()
        bluetoothAdapter?.cancelDiscovery()
        bluetoothAdapter?.startDiscovery()
        binding.btnScan.isEnabled = false
        binding.btnScan.text = "Scanning..."
    }

    /** This phone becomes the "host" — it waits for the other phone to connect to it. */
    private fun startAsHost() {
        val intent = Intent(this, ChatActivity::class.java)
        intent.putExtra(ChatActivity.EXTRA_MODE, ChatActivity.MODE_HOST)
        startActivity(intent)
    }

    private fun connectToDevice(device: BluetoothDevice) {
        if (!hasConnectPermission()) { requestNeededPermissions(); return }
        bluetoothAdapter?.cancelDiscovery()
        val intent = Intent(this, ChatActivity::class.java)
        intent.putExtra(ChatActivity.EXTRA_MODE, ChatActivity.MODE_CLIENT)
        intent.putExtra(ChatActivity.EXTRA_DEVICE_ADDRESS, device.address)
        startActivity(intent)
    }

    private fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun hasScanPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
}
