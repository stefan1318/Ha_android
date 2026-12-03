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
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.storage.StorageManager

internal data class StevoraAudioRoutes(val inputTypes: List<Int>, val outputTypes: List<Int>) {
    val usbInput: Boolean get() = inputTypes.any(::isUsb)
    val usbOutput: Boolean get() = outputTypes.any(::isUsb)

    private fun isUsb(type: Int): Boolean = type in setOf(
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET,
    )
}

internal enum class StevoraPeripheralAccess { UNAVAILABLE, PERMISSION_REQUIRED, ACCESSIBLE }

internal fun detectedPeripheralAccess(connected: Int, authorized: Int): StevoraPeripheralAccess = when {
    connected <= 0 -> StevoraPeripheralAccess.UNAVAILABLE
    authorized <= 0 -> StevoraPeripheralAccess.PERMISSION_REQUIRED
    else -> StevoraPeripheralAccess.ACCESSIBLE
}

internal enum class StevoraOemFeature { LED, RS485, POE, DSP }

internal enum class StevoraOemAccess { SDK_REQUIRED, UNAVAILABLE, PERMISSION_REQUIRED, ACCESSIBLE }

/** A bundled vendor integration must prove access through its SDK before advertising support. */
internal fun interface StevoraOemAdapter {
    fun probe(feature: StevoraOemFeature): StevoraOemAccess
}

internal fun detectOemFeatures(adapters: List<StevoraOemAdapter>): Map<StevoraOemFeature, StevoraOemAccess> =
    StevoraOemFeature.entries.associateWith { feature ->
        val reported = adapters.map { adapter ->
            runCatching { adapter.probe(feature) }.getOrDefault(StevoraOemAccess.SDK_REQUIRED)
        }
        // Prefer evidence of actual access over attachment or an unavailable SDK.
        reported.maxByOrNull { it.ordinal } ?: StevoraOemAccess.SDK_REQUIRED
    }

internal data class StevoraPanelHardware(
    val microphonePermission: Boolean,
    val audioRoutes: StevoraAudioRoutes,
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
    val usbAccess: StevoraPeripheralAccess,
    val removableVolumes: Int,
    val thermal: Int?,
    val batteryPercent: Int?,
    val charging: Boolean?,
    val oemFeatures: Map<StevoraOemFeature, StevoraOemAccess>,
) {
    companion object {
        fun inspect(context: Context, oemAdapters: List<StevoraOemAdapter> = emptyList()): StevoraPanelHardware {
            val audio = context.getSystemService(AudioManager::class.java)
            val routes = StevoraAudioRoutes(
                runCatching { audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.map { it.type }.orEmpty() }.getOrDefault(emptyList()),
                runCatching { audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { it.type }.orEmpty() }.getOrDefault(emptyList()),
            )
            val usb = context.getSystemService(UsbManager::class.java)
            val attached = runCatching { usb?.deviceList?.values.orEmpty() }.getOrDefault(emptyList())
            val usbAccess = detectedPeripheralAccess(attached.size, attached.count { device ->
                runCatching { usb?.hasPermission(device) == true }.getOrDefault(false)
            })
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
                routes,
                AcousticEchoCanceler.isAvailable(),
                NoiseSuppressor.isAvailable(),
                runCatching { camera?.cameraIdList?.size ?: 0 }.getOrDefault(0),
                context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
                sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null,
                sensors?.getDefaultSensor(Sensor.TYPE_LIGHT) != null,
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true,
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true,
                attached.size,
                usbAccess,
                runCatching {
                    context.getSystemService(StorageManager::class.java)?.storageVolumes?.count { it.isRemovable } ?: 0
                }.getOrDefault(0),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power?.currentThermalStatus else null,
                if (scale > 0 && level in 0..scale) level * 100 / scale else null,
                context.getSystemService(BatteryManager::class.java)?.isCharging,
                detectOemFeatures(oemAdapters),
            )
        }
    }
}
