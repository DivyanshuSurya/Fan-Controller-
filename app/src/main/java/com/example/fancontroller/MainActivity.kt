package com.example.fancontroller

import android.Manifest
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.animation.LinearInterpolator
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.fancontroller.databinding.ActivityMainBinding
import java.io.IOException
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var animator: ObjectAnimator? = null

    // Bluetooth
    private var btAdapter: BluetoothAdapter? = null
    private var btSocket: BluetoothSocket? = null
    private var isConnected = false
    private val BT_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB") // HC-05 default

    // Pref keys
    private val PREFS = "fan_prefs"
    private val KEY_POWER = "power"
    private val KEY_SPEED = "speed"

    private val BT_PERMISSIONS = arrayOf(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN
    )
    private val PERMISSION_REQUEST_CODE = 1001

    // Convert 0..100 speed -> rotation duration
    private fun speedToDuration(speed: Int): Long {
        val slow = 5000L
        val fast = 200L
        val fraction = speed.coerceIn(0, 100) / 100.0
        return (slow - (slow - fast) * fraction).toLong()
    }

    @SuppressLint("MissingPermission")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        btAdapter = BluetoothAdapter.getDefaultAdapter()

        // ✅ Request Bluetooth permissions at startup
        checkBluetoothPermissions()

        // Restore prefs
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val savedPower = prefs.getBoolean(KEY_POWER, false)
        val savedSpeed = prefs.getInt(KEY_SPEED, 0)

        binding.speedSeekBar.progress = savedSpeed
        binding.speedValue.text = savedSpeed.toString()
        binding.powerSwitch.isChecked = savedPower

        animator = ObjectAnimator.ofFloat(binding.fanImage, "rotation", 0f, 360f).apply {
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            duration = speedToDuration(savedSpeed)
        }

        if (savedPower && savedSpeed > 0) animator?.start()

        // Power switch
        binding.powerSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && binding.speedSeekBar.progress > 0) {
                if (animator?.isStarted == true) animator?.resume() else animator?.start()
                sendData("ON")
            } else {
                animator?.pause()
                sendData("OFF")
            }
            prefs.edit().putBoolean(KEY_POWER, isChecked).apply()
        }

        // SeekBar speed change
        binding.speedSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.speedValue.text = progress.toString()
                animator?.duration = speedToDuration(progress)

                if (binding.powerSwitch.isChecked && progress > 0) {
                    if (animator?.isStarted == true) animator?.resume() else animator?.start()
                } else {
                    animator?.pause()
                }

                prefs.edit().putInt(KEY_SPEED, progress).apply()
                sendData("SPEED:$progress")
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Bluetooth connect button
        binding.btnConnect.setOnClickListener { showPairedDevices() }

        binding.btnOn.setOnClickListener { sendData("ON") }
        binding.btnOff.setOnClickListener { sendData("OFF") }
    }

    // ✅ Runtime Bluetooth Permission Check
    private fun checkBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val missingPermissions = BT_PERMISSIONS.filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missingPermissions.isNotEmpty()) {
                ActivityCompat.requestPermissions(this, missingPermissions.toTypedArray(), PERMISSION_REQUEST_CODE)
            }
        }
    }

    // ✅ Permission result callback
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
                showStatus("Bluetooth Permission Denied")
            } else {
                showStatus("Bluetooth Permission Granted")
            }
        }
    }

    // Show dialog with paired devices
    @SuppressLint("MissingPermission")
    private fun showPairedDevices() {
        if (btAdapter == null) {
            showStatus("Bluetooth Not Supported")
            return
        }
        if (!btAdapter!!.isEnabled) {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }

        val devices = btAdapter!!.bondedDevices.toList()
        if (devices.isEmpty()) {
            showStatus("No Paired Devices Found")
            return
        }

        val names = devices.map { it.name }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Select Device")
            .setItems(names) { _, which ->
                connectToDevice(devices[which])
            }.show()
    }

    // Connect to HC-05 device
    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice) {
        Thread {
            try {
                btSocket = device.createRfcommSocketToServiceRecord(BT_UUID)
                btAdapter?.cancelDiscovery()
                btSocket?.connect()
                isConnected = true
                runOnUiThread { showStatus("Connected to ${device.name}") }
            } catch (e: IOException) {
                isConnected = false
                runOnUiThread { showStatus("Connection Failed") }
            }
        }.start()
    }

    // Send command via Bluetooth
    private fun sendData(msg: String) {
        if (!isConnected || btSocket == null) return

        try {
            btSocket!!.outputStream.write((msg + "\n").toByteArray())
        } catch (e: IOException) {
            showStatus("Send Failed")
        }
    }

    private fun showStatus(text: String) {
        runOnUiThread { binding.tvStatus.text = "Status: $text" }
    }

    override fun onPause() {
        super.onPause()
        animator?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        animator?.cancel()
        btSocket?.close()
    }
}
