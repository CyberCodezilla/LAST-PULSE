package com.cybercodezilla.lastpulse.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cybercodezilla.lastpulse.LastPulseApp
import com.cybercodezilla.lastpulse.cloud.CloudAuthSession
import com.cybercodezilla.lastpulse.cloud.CloudCallResult
import com.cybercodezilla.lastpulse.cloud.CloudSyncWorker
import com.cybercodezilla.lastpulse.cloud.MissionSummaryItem
import com.cybercodezilla.lastpulse.cloud.RestoreProgressResult
import com.cybercodezilla.lastpulse.data.MissionEntity
import com.cybercodezilla.lastpulse.data.MissionSnapshot
import com.cybercodezilla.lastpulse.data.SettingsEntity
import com.cybercodezilla.lastpulse.domain.BatteryHealthFlag
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ColdStressState
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.LinkProbeSample
import com.cybercodezilla.lastpulse.domain.MissionState
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.RoleCandidateInput
import com.cybercodezilla.lastpulse.domain.RoleRecommendation
import com.cybercodezilla.lastpulse.domain.RoleScheduler
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.domain.TelemetryQuality
import com.cybercodezilla.lastpulse.telemetry.BatteryMonitor
import com.cybercodezilla.lastpulse.telemetry.ConnectivitySnapshot
import com.cybercodezilla.lastpulse.transport.MissionForegroundService
import com.cybercodezilla.lastpulse.transport.PendingHostApproval
import com.cybercodezilla.lastpulse.transport.PendingPeerVerification
import com.cybercodezilla.lastpulse.transport.TransportAvailability
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppScreen {
    WELCOME,
    CREATE_MISSION,
    PAIR,
    MISSION_HOME,
    ROUTE_DETAIL,
    PROTECTION_PANEL,
    DEVICE_PANEL,
    ROLE_PANEL,
    CHECK_IN,
    CLOUD_SETTINGS,
    CLOUD_RESTORE,
    PRIVACY_AND_END
}

data class RecoveryCodeSetupUi(
    val missionId: String,
    val generatedCode: RecoveryCode.GeneratedCode,
    val challengeGroupIndices: List<Int>,
    val verifiedBlob: String? = null,
    val error: String? = null
)

class MissionViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as LastPulseApp).container
    private val repo = container.repository
    private val coordinator = container.replicationCoordinator
    private val cloud = container.cloudCoordinator
    private val batteryMonitor = container.batteryMonitor
    private val flavorEnv = container.flavorEnv

    private val _currentScreen = MutableStateFlow(AppScreen.WELCOME)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _selectedMissionId = MutableStateFlow<String?>(null)
    val selectedMissionId: StateFlow<String?> = _selectedMissionId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isOperationPending = MutableStateFlow(false)
    val isOperationPending: StateFlow<Boolean> = _isOperationPending.asStateFlow()

    private val _manualRoleKeyId = MutableStateFlow<String?>(null)
    val manualRoleKeyId: StateFlow<String?> = _manualRoleKeyId.asStateFlow()

    private val _recoverySetup = MutableStateFlow<RecoveryCodeSetupUi?>(null)
    val recoverySetup: StateFlow<RecoveryCodeSetupUi?> = _recoverySetup.asStateFlow()

    private val _discoveredCloudMissions = MutableStateFlow<List<MissionSummaryItem>>(emptyList())
    val discoveredCloudMissions: StateFlow<List<MissionSummaryItem>> = _discoveredCloudMissions.asStateFlow()

    private val _lastRestoreResult = MutableStateFlow<RestoreProgressResult?>(null)
    val lastRestoreResult: StateFlow<RestoreProgressResult?> = _lastRestoreResult.asStateFlow()

    private val _syntheticRoleDemo = MutableStateFlow<RoleRecommendation?>(null)
    val syntheticRoleDemo: StateFlow<RoleRecommendation?> = _syntheticRoleDemo.asStateFlow()

    private val _cloudStatusMessage = MutableStateFlow<String?>(null)
    val cloudStatusMessage: StateFlow<String?> = _cloudStatusMessage.asStateFlow()

    private val _erasureCaseInfo = MutableStateFlow<String?>(null)
    val erasureCaseInfo: StateFlow<String?> = _erasureCaseInfo.asStateFlow()

    val missions: StateFlow<List<MissionEntity>> = repo.observeAllMissions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<SettingsEntity> = combine(repo.observeSettings(), flowOf(Unit)) { s, _ ->
        s ?: SettingsEntity()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsEntity())

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeSnapshot: StateFlow<MissionSnapshot?> = _selectedMissionId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repo.observeMissionSnapshot(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val localObservation: StateFlow<ColdObservation> = combine(
        batteryMonitor.observation,
        batteryMonitor.syntheticOverride
    ) { real, synthetic ->
        val effective = synthetic ?: real
        coordinator.updateLocalObservation(effective)
        effective
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), batteryMonitor.observation.value)

    val transportAvailability: StateFlow<TransportAvailability> =
        coordinator.transport.availability

    val connectedEndpoints: StateFlow<Set<String>> =
        coordinator.transport.connectedEndpoints

    val pendingVerifications: StateFlow<List<PendingPeerVerification>> =
        coordinator.pendingVerifications

    val pendingHostApprovals: StateFlow<List<PendingHostApproval>> =
        coordinator.pendingHostApprovals

    val authSession: StateFlow<CloudAuthSession?> =
        flavorEnv.authProvider.session

    val isCloudConfigured: Boolean get() = cloud.cloudPort.isConfigured
    val isLocalTestCloudAdapter: Boolean get() = cloud.cloudPort.isLocalTestAdapter
    val hasSyntheticReplay: Boolean get() = flavorEnv.syntheticColdHarness != null
    val syntheticBannerLabel: String? get() = flavorEnv.syntheticColdHarness?.activeBannerLabel
    val mockFaultControl get() = flavorEnv.mockFaultControl

    init {
        viewModelScope.launch {
            repo.ensureLocalIdentity()
            coordinator.startListening()
        }
    }

    fun navigate(screen: AppScreen) {
        _statusBanner.value = null
        _currentScreen.value = screen
    }

    fun selectMission(missionId: String) {
        _selectedMissionId.value = missionId
        _manualRoleKeyId.value = null
        _currentScreen.value = AppScreen.MISSION_HOME
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun refreshConnectivity(): ConnectivitySnapshot =
        BatteryMonitor.readConnectivity(getApplication())

    fun refreshTransportPermissions() {
        coordinator.transport.refreshAvailability()
    }

    fun updateSettings(alias: String, highContrast: Boolean, reduceMotion: Boolean) {
        viewModelScope.launch {
            repo.updateSettings(alias, highContrast, reduceMotion)
            _statusBanner.value = "Settings saved locally"
        }
    }

    fun createMission(
        card: RouteCard,
        retentionDays: Int,
        cloudConsent: Boolean,
        goToPair: Boolean
    ) {
        viewModelScope.launch {
            _isOperationPending.value = true
            runCatching {
                repo.createMission(
                    routeCard = card,
                    retentionDays = retentionDays,
                    cloudConsentForRoot = cloudConsent,
                    activateLocalOnlyImmediately = !goToPair
                )
            }.onSuccess { id ->
                _selectedMissionId.value = id
                _isOperationPending.value = false
                if (goToPair) {
                    _currentScreen.value = AppScreen.PAIR
                } else {
                    _statusBanner.value = "Mission saved locally — no network required"
                    _currentScreen.value = AppScreen.MISSION_HOME
                }
            }.onFailure { err ->
                _isOperationPending.value = false
                _statusBanner.value = err.message ?: "Failed to create mission"
            }
        }
    }

    fun saveRouteRevision(card: RouteCard, cloudAllowed: Boolean) {
        val snap = activeSnapshot.value ?: return
        viewModelScope.launch {
            _isOperationPending.value = true
            val currentRev = snap.reduced.activeRouteEvent
            val parentIds = if (snap.reduced.conflictingRouteHeads.isNotEmpty()) {
                snap.reduced.conflictingRouteHeads.map { it.eventId }
            } else {
                listOfNotNull(currentRev?.eventId)
            }
            val nextRevNum = (currentRev?.content?.revisionNumber ?: 0) + 1
            runCatching {
                repo.saveUpdatedRouteRevision(
                    missionId = snap.mission.missionId,
                    routeCard = card,
                    parentEventIds = parentIds,
                    newRevisionNumber = nextRevNum,
                    cloudAllowed = cloudAllowed && snap.mission.cloudConsentForRoot && !snap.reduced.hasPrivateAncestorOnHead
                )
            }.onSuccess {
                _isOperationPending.value = false
                coordinator.triggerImmediateFlush(snap.mission.missionId)
                _statusBanner.value = "Saved revision #$nextRevNum locally (awaiting peer receipt)"
                _currentScreen.value = AppScreen.MISSION_HOME
            }.onFailure { err ->
                _isOperationPending.value = false
                _statusBanner.value = err.message ?: "Edit rejected"
            }
        }
    }

    fun postCheckIn(text: String) {
        val snap = activeSnapshot.value ?: return
        viewModelScope.launch {
            runCatching {
                repo.postCheckIn(snap.mission.missionId, text)
            }.onSuccess {
                coordinator.triggerImmediateFlush(snap.mission.missionId)
                _statusBanner.value = "Check-in saved and queued for peers"
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Check-in failed"
            }
        }
    }

    fun startHostingNearby(shareHistory: Boolean) {
        val missionId = _selectedMissionId.value ?: return
        coordinator.transport.refreshAvailability()
        MissionForegroundService.start(getApplication())
        coordinator.startHostingMission(missionId, shareHistory)
        _statusBanner.value = "Hosting nearby verification — compare digits in person"
    }

    fun startJoiningNearby() {
        coordinator.transport.refreshAvailability()
        MissionForegroundService.start(getApplication())
        coordinator.startJoiningMission(settings.value.localAlias)
        _statusBanner.value = "Searching for nearby host..."
    }

    fun confirmAuthDigits(endpointId: String) {
        coordinator.confirmDigits(endpointId)
    }

    fun rejectAuthDigits(endpointId: String) {
        coordinator.rejectDigits(endpointId)
    }

    fun approvePeerOnHost(endpointId: String) {
        coordinator.approveJoiningPeerOnHost(endpointId)
    }

    fun declinePeerOnHost(endpointId: String) {
        coordinator.declineJoiningPeerOnHost(endpointId)
    }

    fun verifyAndFlushPeers() {
        val id = _selectedMissionId.value ?: return
        coordinator.triggerImmediateFlush(id)
        _statusBanner.value = "Requested peer receipt check"
    }

    fun togglePauseMission() {
        val snap = activeSnapshot.value ?: return
        val shouldPause = snap.mission.state == MissionState.ACTIVE
        viewModelScope.launch {
            repo.setPaused(snap.mission.missionId, shouldPause)
            if (shouldPause) {
                coordinator.stop()
                MissionForegroundService.stop(getApplication())
                _statusBanner.value = "Sharing paused"
            } else {
                _statusBanner.value = "Mission resumed (restart nearby session if needed)"
            }
        }
    }

    fun closeMission() {
        val snap = activeSnapshot.value ?: return
        viewModelScope.launch {
            repo.closeMission(snap.mission.missionId)
            coordinator.stop()
            MissionForegroundService.stop(getApplication())
            _statusBanner.value = "Mission closed; new edits disabled"
        }
    }

    fun deleteLocalMission() {
        val snap = activeSnapshot.value ?: return
        viewModelScope.launch {
            coordinator.stop()
            MissionForegroundService.stop(getApplication())
            repo.deleteLocalMission(snap.mission.missionId)
            _selectedMissionId.value = null
            _currentScreen.value = AppScreen.WELCOME
            _statusBanner.value = "Local mission records and keys deleted"
        }
    }

    // ---- Role recommendation (§10.3) ----

    fun computeRoleRecommendation(snapshot: MissionSnapshot, obs: ColdObservation): RoleRecommendation {
        val syntheticOverride = _syntheticRoleDemo.value
        if (obs.isSynthetic && syntheticOverride != null) {
            return syntheticOverride
        }
        val nowMs = SystemClock.elapsedRealtime()
        val latestRevId = snapshot.reduced.activeRouteEvent?.eventId
        val candidates = snapshot.roster.map { member ->
            val isSelf = member.deviceKeyId == snapshot.localIdentity.deviceKeyId
            val memberObs = if (isSelf) {
                obs
            } else {
                val q = runCatching {
                    TelemetryQuality.valueOf(member.lastTelemetryQuality ?: "UNKNOWN")
                }.getOrDefault(TelemetryQuality.UNKNOWN)
                val st = runCatching {
                    ColdStressState.valueOf(member.lastStressState ?: "UNKNOWN")
                }.getOrDefault(ColdStressState.UNKNOWN)
                ColdObservation(
                    csiScore = member.lastCsiScore,
                    state = st,
                    quality = q,
                    reasons = listOf("PEER_REPORTED"),
                    availability = emptyList(),
                    sampleAgeS = member.lastSampleAgeS ?: Long.MAX_VALUE,
                    latestChargePercent = member.lastChargePercent,
                    latestTempC = member.lastTempC,
                    healthWarning = BatteryHealthFlag.UNKNOWN,
                    isSynthetic = false
                )
            }
            val hasLatest = if (isSelf) {
                latestRevId != null
            } else {
                latestRevId != null && snapshot.peerReceipts.any {
                    it.receiverKeyId == member.deviceKeyId && it.eventId == latestRevId
                }
            }
            val probes = if (isSelf || member.isReachable) {
                listOf(
                    LinkProbeSample(10.0, nowMs - 3000L),
                    LinkProbeSample(12.0, nowMs - 2000L),
                    LinkProbeSample(11.0, nowMs - 1000L)
                )
            } else {
                emptyList()
            }
            RoleCandidateInput(
                deviceKeyId = member.deviceKeyId,
                alias = member.alias,
                inActiveRoster = true,
                authenticatedReachable = isSelf || member.isReachable,
                hasLatestRevision = hasLatest,
                userPausedOrDeclined = snapshot.mission.state == MissionState.PAUSED,
                criticalStoragePressure = false,
                observation = memberObs,
                linkProbes = probes
            )
        }
        return RoleScheduler.recommend(
            candidates = candidates,
            currentHolderKeyId = _manualRoleKeyId.value ?: snapshot.mission.creatorKeyId,
            currentHolderSinceElapsedMs = nowMs - 90_000L,
            nowElapsedMs = nowMs,
            isPartitionedSubgroup = snapshot.roster.count { !it.isReachable } > 0 && snapshot.roster.size > 1
        )
    }

    fun selectManualNavigator(deviceKeyId: String?) {
        _manualRoleKeyId.value = deviceKeyId
        _statusBanner.value = "Manual navigator selection updated (human authority)"
    }

    fun runSyntheticColdReplay() {
        val harness = flavorEnv.syntheticColdHarness ?: return
        val (obs, rec) = harness.runWorkedPolicy2Scenario(SystemClock.elapsedRealtime())
        batteryMonitor.setSyntheticReplayObservation(obs)
        _syntheticRoleDemo.value = rec
        _statusBanner.value = harness.activeBannerLabel
    }

    fun clearSyntheticColdReplay() {
        batteryMonitor.setSyntheticReplayObservation(null)
        _syntheticRoleDemo.value = null
        _statusBanner.value = "Cleared synthetic trace; restored live sensor readings"
    }

    // ---- Cloud S4 flows ----

    fun startRecoveryCodeSetup(missionId: String) {
        val generated = RecoveryCode.generate()
        val indices = listOf(0, 3, 7)
        _recoverySetup.value = RecoveryCodeSetupUi(
            missionId = missionId,
            generatedCode = generated,
            challengeGroupIndices = indices
        )
    }

    fun verifyRecoveryCodeGroups(group0: String, group3: String, group7: String) {
        val setup = _recoverySetup.value ?: return
        val expected = setup.generatedCode.groups()
        if (group0.trim().uppercase() != expected[0] ||
            group3.trim().uppercase() != expected[3] ||
            group7.trim().uppercase() != expected[7]
        ) {
            _recoverySetup.value = setup.copy(error = "Entered groups do not match generated code")
            return
        }
        viewModelScope.launch {
            runCatching {
                val blob = repo.prepareRecoveryBlobAndConfirm(setup.missionId, setup.generatedCode.rawBytes)
                // Perform immediate local test unwrap (§13.2)
                RecoveryCode.unwrapBackupKey(setup.generatedCode.rawBytes, setup.missionId, blob, 1)
                blob
            }.onSuccess { blob ->
                _recoverySetup.value = setup.copy(verifiedBlob = blob, error = null)
                _cloudStatusMessage.value = "Recovery code confirmed & unwrapped locally"
            }.onFailure { err ->
                _recoverySetup.value = setup.copy(error = err.message ?: "Unwrap failed")
            }
        }
    }

    fun signInCloud() {
        flavorEnv.authProvider.launchSignIn(getApplication())
    }

    fun handleAuthRedirect(uri: Uri) {
        viewModelScope.launch {
            flavorEnv.authProvider.handleAuthRedirect(uri)
                .onSuccess { _cloudStatusMessage.value = "Signed in as ${it.subjectId}" }
                .onFailure { _cloudStatusMessage.value = "Sign-in failed: ${it.message}" }
        }
    }

    fun signOutCloud() {
        flavorEnv.authProvider.signOut()
        _discoveredCloudMissions.value = emptyList()
        _cloudStatusMessage.value = "Signed out"
    }

    fun enableAndSyncCloud(missionId: String) {
        val blob = _recoverySetup.value?.takeIf { it.missionId == missionId }?.verifiedBlob
        viewModelScope.launch {
            _isOperationPending.value = true
            runCatching {
                repo.setCloudSyncEnabled(missionId, true)
                cloud.registerAndSyncMission(missionId, blob.orEmpty())
            }.onSuccess { res ->
                _isOperationPending.value = false
                _cloudStatusMessage.value = when (res) {
                    is CloudCallResult.Success ->
                        "Cloud synced: ${res.data.eventCount} rev(s), gen ${res.data.generation}"
                    is CloudCallResult.HttpError -> {
                        if (res.retryable) {
                            CloudSyncWorker.enqueue(getApplication(), missionId, blob.orEmpty())
                        }
                        "Cloud error ${res.httpStatus} (${res.errorCode}) — local & peer unaffected"
                    }
                    is CloudCallResult.NetworkError -> {
                        CloudSyncWorker.enqueue(getApplication(), missionId, blob.orEmpty())
                        "Offline — queued for WorkManager retry (${res.message})"
                    }
                    is CloudCallResult.Unconfigured -> "Cloud endpoints not configured in this build"
                }
            }.onFailure { err ->
                _isOperationPending.value = false
                _cloudStatusMessage.value = err.message ?: "Sync prerequisite missing"
            }
        }
    }

    fun discoverCloudMissions() {
        viewModelScope.launch {
            _isOperationPending.value = true
            when (val res = cloud.cloudPort.listMissions(Limits.CLOUD_PAGE_MAX_ITEMS, null)) {
                is CloudCallResult.Success -> {
                    _discoveredCloudMissions.value = res.data.items
                    _cloudStatusMessage.value = "Found ${res.data.items.size} owned cloud backup(s)"
                }
                is CloudCallResult.HttpError ->
                    _cloudStatusMessage.value = "Discovery failed: ${res.httpStatus} ${res.errorCode}"
                is CloudCallResult.NetworkError ->
                    _cloudStatusMessage.value = "Needs internet: ${res.message}"
                is CloudCallResult.Unconfigured ->
                    _cloudStatusMessage.value = "Cloud disabled (unconfigured)"
            }
            _isOperationPending.value = false
        }
    }

    fun restoreFromCloud(missionId: String, recoveryCodeInput: String) {
        viewModelScope.launch {
            _isOperationPending.value = true
            cloud.restoreMissionReadOnly(missionId, recoveryCodeInput)
                .onSuccess { res ->
                    _lastRestoreResult.value = res
                    _cloudStatusMessage.value = res.message
                    if (res.hasRootRoute) {
                        _selectedMissionId.value = missionId
                    }
                }
                .onFailure { err ->
                    _cloudStatusMessage.value = err.message ?: "Restore failed"
                }
            _isOperationPending.value = false
        }
    }

    fun deleteCloudBackup(missionId: String) {
        viewModelScope.launch {
            _isOperationPending.value = true
            when (val res = cloud.deleteCloudMission(missionId)) {
                is CloudCallResult.Success ->
                    _cloudStatusMessage.value = "Cloud deletion accepted (${res.data.status}); reads/writes blocked"
                is CloudCallResult.HttpError ->
                    _cloudStatusMessage.value = "Cloud delete error ${res.httpStatus} (${res.errorCode})"
                is CloudCallResult.NetworkError ->
                    _cloudStatusMessage.value = "Offline — retry cloud delete when connected"
                is CloudCallResult.Unconfigured ->
                    _cloudStatusMessage.value = "Cloud unconfigured"
            }
            _isOperationPending.value = false
        }
    }

    fun checkCloudDeletionStatus(missionId: String) {
        viewModelScope.launch {
            when (val res = cloud.cloudPort.getDeletionStatus(missionId)) {
                is CloudCallResult.Success ->
                    _cloudStatusMessage.value = "Cloud cleanup status: ${res.data.status}"
                is CloudCallResult.HttpError ->
                    _cloudStatusMessage.value = "Deletion status error ${res.httpStatus} (${res.errorCode})"
                is CloudCallResult.NetworkError ->
                    _cloudStatusMessage.value = "Network error: ${res.message}"
                is CloudCallResult.Unconfigured ->
                    _cloudStatusMessage.value = "Cloud unconfigured"
            }
        }
    }

    fun requestLostKeyErasure(missionId: String) {
        viewModelScope.launch {
            when (val res = cloud.requestLostKeyErasureReview(missionId)) {
                is CloudCallResult.Success ->
                    _erasureCaseInfo.value = "Case ${res.data.caseId.take(8)}… queued (${res.data.status}) — awaits operator review"
                is CloudCallResult.HttpError ->
                    _erasureCaseInfo.value = "Erasure request failed: ${res.httpStatus} ${res.errorCode}"
                is CloudCallResult.NetworkError ->
                    _erasureCaseInfo.value = "Needs internet: ${res.message}"
                is CloudCallResult.Unconfigured ->
                    _erasureCaseInfo.value = "Cloud unconfigured"
            }
        }
    }
}
