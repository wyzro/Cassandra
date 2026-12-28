package com.wyzro.cassandra.core.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.wyzro.cassandra.core.model.DeviceState

/**
 * Reads battery level, charging, and thermal status from the
 * platform. Anything the platform does not report stays unknown in
 * [DeviceState] and never blocks a download.
 */
internal fun readDeviceState(context: Context): DeviceState {
    val battery = context.getSystemService(BatteryManager::class.java)
    val sticky = runCatching {
        context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
    }.getOrNull()
    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) {
        (level * 100 / scale).coerceIn(0, 100)
    } else {
        battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
    }
    val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            context.getSystemService(PowerManager::class.java)
                ?.currentThermalStatus
        }.getOrNull() ?: 0
    } else {
        0
    }
    return DeviceState(
        batteryPercent = percent,
        charging = battery?.isCharging == true,
        thermalStatus = thermal,
    )
}
