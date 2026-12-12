package org.galplayer.performance

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.io.File
import kotlin.math.abs

data class SystemPerformanceSnapshot(
    val gpu: GpuUsage = GpuUsage(),
    val cpuPercent: Float? = null,
    val ramPercent: Float? = null,
    val powerWatts: Float? = null,
    val externalPower: Boolean = false,
    val availableMiB: Long? = null,
    val processRssMiB: Long? = null,
    val batteryPercent: Int? = null,
    val batteryCelsius: Float? = null,
    val thermalStatus: Int? = null,
)

/** Construct and sample on the same background thread. */
class SystemPerformanceSampler(private val context: Context) {
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val memory = ActivityManager.MemoryInfo()
    private val processors = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    private val gpu = GpuUsageReader()
    private var previousTime = SystemClock.elapsedRealtimeNanos()
    private var previousCpu = Process.getElapsedCpuTime()

    fun sample(): SystemPerformanceSnapshot {
        val now = SystemClock.elapsedRealtimeNanos()
        val cpu = Process.getElapsedCpuTime()
        val elapsed = now - previousTime
        val cpuPercent = if (elapsed >= 100_000_000L && cpu >= previousCpu) {
            ((cpu - previousCpu) * 100_000_000.0 / elapsed / processors).toFloat().coerceIn(0f, 100f)
        } else null
        previousTime = now
        previousCpu = cpu

        val ramPercent = runCatching {
            activityManager?.getMemoryInfo(memory)
            if (memory.totalMem > 0) {
                ((memory.totalMem - memory.availMem) * 100.0 / memory.totalMem)
                    .toFloat().coerceIn(0f, 100f)
            } else null
        }.getOrNull()
        val power = readBatteryPower()
        val rss = runCatching {
            File("/proc/self/status").useLines { lines ->
                lines.firstOrNull { it.startsWith("VmRSS:") }
                    ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()?.div(1024)
            }
        }.getOrNull()
        return SystemPerformanceSnapshot(
            gpu = gpu.read(now),
            cpuPercent = cpuPercent,
            ramPercent = ramPercent,
            powerWatts = power.watts,
            externalPower = power.externalPower,
            availableMiB = ramPercent?.let { memory.availMem / (1024 * 1024) },
            processRssMiB = rss,
            batteryPercent = power.level,
            batteryCelsius = power.temperature,
            thermalStatus = if (Build.VERSION.SDK_INT >= 29) runCatching { powerManager?.currentThermalStatus }.getOrNull() else null,
        )
    }

    private data class BatteryPower(
        val watts: Float? = null, val externalPower: Boolean = false,
        val level: Int? = null, val temperature: Float? = null,
    )

    private fun readBatteryPower(): BatteryPower = runCatching {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching BatteryPower()
        val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val result = BatteryPower(
            externalPower = plugged,
            level = if (scale > 0 && level in 0..scale) (level * 100L / scale).toInt() else null,
            temperature = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                .takeIf { it in -500..1000 }?.div(10f),
        )
        if (plugged || status != BatteryManager.BATTERY_STATUS_DISCHARGING) return@runCatching result
        val voltageMv = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val currentUa = runCatching { batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }
            .getOrNull() ?: return@runCatching result
        if (currentUa == Int.MIN_VALUE || currentUa == 0 || voltageMv <= 0) return@runCatching result
        val watts = abs(currentUa.toLong()) * voltageMv / 1_000_000_000.0
        result.copy(watts = watts.toFloat())
    }.getOrDefault(BatteryPower())
}
