package com.cybercodezilla.lastpulse.telemetry

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import com.cybercodezilla.lastpulse.domain.BatteryHealthFlag
import com.cybercodezilla.lastpulse.domain.BatterySample
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ColdStressEngine
import com.cybercodezilla.lastpulse.domain.Limits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ConnectivitySnapshot(
    val hasInternetValidated: Boolean,
    val wifiEnabledOrConnected: Boolean,
    val bluetoothCapable: Boolean
)

/**
 * Observes OS battery broadcasts and connectivity without manufacturing freshness on timer ticks.
 */
class BatteryMonitor(private val context: Context) {
    private val engine = ColdStressEngine()
    private val _observation = MutableStateFlow(engine.recordPollOnly(SystemClock.elapsedRealtime()))
    val observation: StateFlow<ColdObservation> = _observation.asStateFlow()

    private val _syntheticOverride = MutableStateFlow<ColdObservation?>(null)
    val syntheticOverride: StateFlow<ColdObservation?> = _syntheticOverride.asStateFlow()

    private var receiver: BroadcastReceiver? = null
    private var evalJob: Job? = null

    fun start(scope: CoroutineScope) {
        if (receiver != null) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val br = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent != null) {
                    handleBatteryIntent(intent, isStickyInitial = false)
                }
            }
        }
        receiver = br
        val sticky = context.registerReceiver(br, filter)
        if (sticky != null) {
            handleBatteryIntent(sticky, isStickyInitial = true)
        }

        // Periodic staleness check (poll only; never refreshes broadcast freshness!)
        evalJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(Limits.TELEMETRY_EVAL_INTERVAL_S * 1000L)
                _observation.value = engine.recordPollOnly(SystemClock.elapsedRealtime())
            }
        }
    }

    fun stop() {
        receiver?.let {
            runCatching { context.unregisterReceiver(it) }
        }
        receiver = null
        evalJob?.cancel()
        evalJob = null
    }

    /**
     * Used exclusively by the demo-flavor synthetic replay harness; never enters live pilot peers/cloud.
     */
    fun setSyntheticReplayObservation(obs: ColdObservation?) {
        _syntheticOverride.value = obs
    }

    private fun handleBatteryIntent(intent: Intent, isStickyInitial: Boolean) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val charge = if (level >= 0 && scale > 0) (level * 100) / scale else null

        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (tempTenths != Int.MIN_VALUE) tempTenths / 10.0 else null

        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 }
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val healthExtra = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        val health = when (healthExtra) {
            BatteryManager.BATTERY_HEALTH_GOOD -> BatteryHealthFlag.GOOD
            BatteryManager.BATTERY_HEALTH_COLD -> BatteryHealthFlag.COLD
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> BatteryHealthFlag.OVERHEAT
            BatteryManager.BATTERY_HEALTH_DEAD,
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE,
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> BatteryHealthFlag.DEAD_OR_FAILURE
            else -> BatteryHealthFlag.UNKNOWN
        }

        val bootCount = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0).toString()
        }.getOrDefault("boot-0")

        val nowElapsed = SystemClock.elapsedRealtime()
        val sample = BatterySample(
            chargePercent = charge,
            temperatureC = tempC,
            voltageMv = voltageMv,
            isCharging = isCharging,
            health = health,
            bootSessionId = bootCount,
            observedElapsedMs = if (isStickyInitial) nowElapsed - 1L else nowElapsed,
            observedWallEpochS = System.currentTimeMillis() / 1000L,
            isSynthetic = false
        )
        _observation.value = engine.observeBroadcast(sample, nowElapsed)
    }

    companion object {
        fun readConnectivity(context: Context): ConnectivitySnapshot {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            val internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            return ConnectivitySnapshot(
                hasInternetValidated = internet,
                wifiEnabledOrConnected = wifi,
                bluetoothCapable = context.packageManager.hasSystemFeature("android.hardware.bluetooth_le")
            )
        }
    }
}
