package com.cybercodezilla.lastpulse

import android.app.Application
import com.cybercodezilla.lastpulse.cloud.CloudSyncCoordinator
import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.di.FlavorCloudEnvironment
import com.cybercodezilla.lastpulse.di.FlavorEnvironmentProvider
import com.cybercodezilla.lastpulse.telemetry.BatteryMonitor
import com.cybercodezilla.lastpulse.transport.NearbyPeerTransport
import com.cybercodezilla.lastpulse.transport.ReplicationCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db: AppDatabase = AppDatabase.getInstance(app)
    val repository: MissionRepository = MissionRepository.createDefault(app)
    val batteryMonitor: BatteryMonitor = BatteryMonitor(app)
    val peerTransport: NearbyPeerTransport = NearbyPeerTransport(app)
    val replicationCoordinator: ReplicationCoordinator = ReplicationCoordinator(
        db = db,
        repository = repository,
        transport = peerTransport,
        scope = appScope
    )
    val flavorEnv: FlavorCloudEnvironment = FlavorEnvironmentProvider.create()
    val cloudCoordinator: CloudSyncCoordinator = CloudSyncCoordinator(
        db = db,
        repository = repository,
        cloudPort = flavorEnv.cloudBackupPort,
        authProvider = flavorEnv.authProvider
    )
}

class LastPulseApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.batteryMonitor.start(container.appScope)
        // Forward telemetry to ReplicationCoordinator independently of UI collection (R08)
        container.appScope.launch {
            combine(
                container.batteryMonitor.observation,
                container.batteryMonitor.syntheticOverride
            ) { real, synthetic -> synthetic ?: real }
                .collect { obs ->
                    container.replicationCoordinator.updateLocalObservation(obs)
                }
        }
    }

    override fun onTerminate() {
        container.batteryMonitor.stop()
        container.replicationCoordinator.stop()
        super.onTerminate()
    }
}
