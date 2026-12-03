package io.homeassistant.companion.android.stevora

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.storage.StorageManager

internal data class StevoraPanelHardware(
    val microphonePermission: Boolean,
    val inputs: Int,
    val outputs: Int,
    val echoControl: Boolean,
    val noiseControl: Boolean,
    val cameras: Int,
    val cameraPermission: Boolean,
    val proximity: Boolean,
    val ambient: Boolean,
    val wifi: Boolean,
    val ethernet: Boolean,
    val bluetooth: Boolean,
    val usbDevices: Int,
    val removableVolumes: Int,
    val thermal: Int?,
    val batteryPercent: Int?,
    val charging: Boolean?,
) {
    companion object {
        fun inspect(context: Context): StevoraPanelHardware {
            val audio = context.getSystemService(AudioManager::class.java)
            val net = context.getSystemService(ConnectivityManager::class.java)
            val capabilities = net?.getNetworkCapabilities(net.activeNetwork)
            val sensors = context.getSystemService(SensorManager::class.java)
            val camera = context.getSystemService(CameraManager::class.java)
            val power = context.getSystemService(PowerManager::class.java)
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 0) ?: 0
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            return StevoraPanelHardware(
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.size ?: 0,
                audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.size ?: 0,
                AcousticEchoCanceler.isAvailable(),
                NoiseSuppressor.isAvailable(),
                runCatching { camera?.cameraIdList?.size ?: 0 }.getOrDefault(0),
                context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
                sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null,
                sensors?.getDefaultSensor(Sensor.TYPE_LIGHT) != null,
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true,
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true,
                context.getSystemService(UsbManager::class.java)?.deviceList?.size ?: 0,
                context.getSystemService(StorageManager::class.java)?.storageVolumes?.count { it.isRemovable } ?: 0,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power?.currentThermalStatus else null,
                if (scale > 0 && level in 0..scale) level * 100 / scale else null,
                context.getSystemService(BatteryManager::class.java)?.isCharging,
            )
        }
    }
}
