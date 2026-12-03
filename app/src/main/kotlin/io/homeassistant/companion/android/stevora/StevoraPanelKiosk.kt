package io.homeassistant.companion.android.stevora

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class StevoraPanelDeviceAdmin : DeviceAdminReceiver()

internal class StevoraPanelKiosk(private val activity: Activity) {
    private val policy = activity.getSystemService(DevicePolicyManager::class.java)
    private val task = activity.getSystemService(ActivityManager::class.java)
    private val admin = ComponentName(activity, StevoraPanelDeviceAdmin::class.java)
    private val store = activity.getSharedPreferences("stevora.panel.dpc", Context.MODE_PRIVATE)
    val managed: Boolean
        get() = policy?.isDeviceOwnerApp(activity.packageName) == true
    val locked: Boolean
        get() = managed && task?.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED

    fun enter(requested: Boolean): Boolean {
        val insets = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
        if (!requested || !managed) return false
        return runCatching {
            val existing = policy?.getLockTaskPackages(admin).orEmpty()
            if (activity.packageName !in existing) policy?.setLockTaskPackages(admin, (existing.toList() + activity.packageName).toTypedArray())
            if (policy?.isLockTaskPermitted(activity.packageName) == true && !locked) activity.startLockTask()
            locked
        }.getOrDefault(false)
    }

    fun openMaintenanceSettings(): Boolean {
        if (!locked || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val dpc = policy ?: return false
        val settings = Intent(Settings.ACTION_SETTINGS)
        val component = settings.resolveActivity(activity.packageManager) ?: return false
        return runCatching {
            val existing = dpc.getLockTaskPackages(admin).toList()
            if (component.packageName !in existing) {
                check(store.edit().putString("temporary_settings", component.packageName).commit())
                dpc.setLockTaskPackages(admin, (existing + component.packageName).toTypedArray())
            }
            val options = ActivityOptions.makeBasic().apply { setLockTaskEnabled(true) }
            activity.startActivity(
                settings.setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                options.toBundle(),
            )
            true
        }.getOrElse {
            closeMaintenanceSettings()
            false
        }
    }

    fun closeMaintenanceSettings() {
        val temp = store.getString("temporary_settings", null) ?: return
        if (!managed || temp == activity.packageName) return
        val dpc = policy ?: return
        runCatching {
            dpc.setLockTaskPackages(admin, dpc.getLockTaskPackages(admin).filter { it != temp }.toTypedArray())
            store.edit().remove("temporary_settings").apply()
        }
    }

    fun leave() {
        closeMaintenanceSettings()
        if (locked) runCatching { activity.stopLockTask() }
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }
}
