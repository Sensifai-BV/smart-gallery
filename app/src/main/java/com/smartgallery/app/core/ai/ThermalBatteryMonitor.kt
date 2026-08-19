package com.smartgallery.app.core.ai

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.PowerManager.OnThermalStatusChangedListener
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class DeviceResourceState(
    val thermalStatus: Int,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val isPowerSave: Boolean,
    val isStorageLow: Boolean
) {
    val isThermalHigh: Boolean
        get() = thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE

    val isBatteryLow: Boolean
        get() = !isCharging && batteryPercent <= 15

    val shouldPause: Boolean
        get() = isThermalHigh || isBatteryLow || isStorageLow

    val recommendedBatchSize: Int
        get() = when {
            shouldPause -> 0
            thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE -> 4
            isPowerSave -> 8
            else -> 16
        }
}

@Singleton
class ThermalBatteryMonitor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

    fun current(): DeviceResourceState {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            batteryManager.isCharging
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else
            batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.currentThermalStatus
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        val storageLow = try {
            val usable = context.filesDir.usableSpace
            usable < 200L * 1024L * 1024L
        } catch (_: Exception) {
            false
        }
        return DeviceResourceState(
            thermalStatus = thermal,
            batteryPercent = percent.coerceIn(0, 100),
            isCharging = charging,
            isPowerSave = powerManager.isPowerSaveMode,
            isStorageLow = storageLow
        )
    }

    fun observe(): Flow<DeviceResourceState> = callbackFlow {
        trySend(current())
        val listener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            OnThermalStatusChangedListener { trySend(current()) }
        } else {
            null
        }
        if (listener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.addThermalStatusListener(listener)
        }
        val job = launch {
            while (true) {
                delay(15_000)
                trySend(current())
            }
        }
        awaitClose {
            job.cancel()
            if (listener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                powerManager.removeThermalStatusListener(listener)
            }
        }
    }.distinctUntilChanged()

    suspend fun awaitReady() {
        while (current().shouldPause) {
            delay(20_000)
        }
    }
}
