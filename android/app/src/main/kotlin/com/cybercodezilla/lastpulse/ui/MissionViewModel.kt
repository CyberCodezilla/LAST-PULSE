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
import com.cybercodezilla.lastpulse.data.RestoredMissionEntity
import com.cybercodezilla.lastpulse.data.RestoredMissionSnapshot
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.security.SecureRandom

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
    RESTORED_VIEW,
    PRIVACY_AND_END
}

data class RecoveryCodeSetupUi(
    val missionId: String,
    val generatedFormattedCode: String,
    val rawBytes: ByteArray,
    val challengeGroupIndices: List<Int>,
    val verified: Boolean = false,
    val error: String? = null
)

class MissionViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as LastPulseApp).container
    private val repo = container.repository
    private val coordinator = container.replicationCoordinator
    private val cloud = container.cloudCoordinator
    private val batteryMonitor = container.batteryMonitor
    private val flavorEnv = container.flavorEnv
    private val secureRandom = SecureRandom()

    private val _currentScreen = MutableStateFlow(AppScreen.WELCOME)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _selectedMissionId = MutableStateFlow<String?>(null)
    val selectedMissionId: StateFlow<String?> = _selectedMissionId.asStateFlow()

    private val _selectedRestoredMissionId = MutableStateFlow<String?>(null)
    val selectedRestoredMissionId: StateFlow<String?> = _selectedRestoredMissionId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isOperationPending = MutableStateFlow(false)
    val isOperationPending: StateFlow<Boolean> = _isOperationPending.asStateFlow()

    private val _manualRoleKeyId = MutableStateFlow<String?>(null)
    val manualRoleKeyId: StateFlow<String?> = _manualRoleKeyId.asStateFlow()

    // Real holder tracking for 60s dwell enforcement (R08)
    private var trackedHolderKeyId: String? = null
    private var trackedHolderSinceElapsedMs: Long = SystemClock.elapsedRealtime()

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

    val restoredMissions: StateFlow<List<RestoredMissionEntity>> = repo.observeAllRestoredMissions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<SettingsEntity> = combine(repo.observeSettings(), flowOf(Unit)) { s, _ ->
        s ?: SettingsEntity()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsEntity())

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeSnapshot: StateFlow<MissionSnapshot?> = _selectedMissionId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repo.observeMissionSnapshot(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeRestoredSnapshot: StateFlow<RestoredMissionSnapshot?> = _selectedRestoredMissionId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repo.observeRestoredSnapshot(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val localObservation: StateFlow<ColdObservation> = combine(
        batteryMonitor.observation,
        batteryMonitor.syntheticOverride
    ) { real, synthetic -> synthetic ?: real }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), batteryMonitor.observation.value)

    val transportAvailability: StateFlow<TransportAvailability> = coordinator.transport.availability
    val connectedEndpoints: StateFlow<Set<String>> = coordinator.transport.connectedEndpoints
    val pendingVerifications: StateFlow<List<PendingPeerVerification>> = coordinator.pendingVerifications
    val pendingHostApprovals: StateFlow<List<PendingHostApproval>> = coordinator.pendingHostApprovals
    val lastTransportError: StateFlow<String?> = coordinator.lastTransportError
    private val _pairActivityMode = MutableStateFlow("IDLE")
    val pairActivityMode: StateFlow<String> = _pairActivityMode.asStateFlow()
    val peerLinkProbes: StateFlow<Map<String, List<LinkProbeSample>>> = coordinator.peerLinkProbes
    val authSession: StateFlow<CloudAuthSession?> = flavorEnv.authProvider.session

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
        // Periodic expiry check even when screen remains open without DB writes (R09)
        viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                _selectedMissionId.value?.let { id ->
                    if (repo.enforceExpiryIfDue(id)) {
                        CloudSyncWorker.cancelForMission(getApplication(), id)
                    }
                }
            }
        }
    }

    fun navigate(screen: AppScreen) {
        if (screen != AppScreen.CLOUD_SETTINGS) {
            clearRecoverySetupSecrets()
        }
        _statusBanner.value = null
        _currentScreen.value = screen
    }

    fun selectMission(missionId: String) {
        clearRecoverySetupSecrets()
        _selectedMissionId.value = missionId
        _manualRoleKeyId.value = null
        trackedHolderKeyId = null
        trackedHolderSinceElapsedMs = SystemClock.elapsedRealtime()
        _currentScreen.value = AppScreen.MISSION_HOME
    }

    fun selectRestoredMission(missionId: String) {
        clearRecoverySetupSecrets()
        _selectedRestoredMissionId.value = missionId
        _currentScreen.value = AppScreen.RESTORED_VIEW
    }

    fun deleteRestoredMission(missionId: String) {
        viewModelScope.launch {
            repo.deleteRestoredMission(missionId)
            _selectedRestoredMissionId.value = null
            _currentScreen.value = AppScreen.WELCOME
            _statusBanner.value = "Removed local restored read-only view"
        }
    }

    private fun clearRecoverySetupSecrets() {
        _recoverySetup.value?.rawBytes?.fill(0)
        _recoverySetup.value = null
    }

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
                trackedHolderKeyId = null
                trackedHolderSinceElapsedMs = SystemClock.elapsedRealtime()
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
        _pairActivityMode.value = "HOSTING"
        coordinator.startHostingMission(missionId, shareHistory)
        _statusBanner.value = "Hosting nearby verification — compare digits in person"
    }

    fun startJoiningNearby() {
        coordinator.transport.refreshAvailability()
        MissionForegroundService.start(getApplication())
        _pairActivityMode.value = "SEARCHING"
        coordinator.startJoiningMission(settings.value.localAlias, _selectedMissionId.value)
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
                CloudSyncWorker.cancelForMission(getApplication(), snap.mission.missionId)
                coordinator.stop()
                MissionForegroundService.stop(getApplication())
                _statusBanner.value = "Sharing paused (pending items deferred)"
            } else {
                _statusBanner.value = "Mission resumed — pending items requeued"
            }
        }
    }

    fun closeMission() {
        val snap = activeSnapshot.value ?: return
        viewModelScope.launch {
            repo.closeMission(snap.mission.missionId)
            CloudSyncWorker.cancelForMission(getApplication(), snap.mission.missionId)
            coordinator.stop()
            MissionForegroundService.stop(getApplication())
            _statusBanner.value = "Mission closed; new edits disabled"
        }
    }

    fun deleteLocalMission() {
        val snap = activeSnapshot.value ?: return
        viewModelScope.launch {
            clearRecoverySetupSecrets()
            CloudSyncWorker.cancelForMission(getApplication(), snap.mission.missionId)
            coordinator.stop()
            MissionForegroundService.stop(getApplication())
            repo.deleteLocalMission(snap.mission.missionId)
            _selectedMissionId.value = null
            _currentScreen.value = AppScreen.WELCOME
            _statusBanner.value = "Local mission records and keys deleted"
        }
    }

    /**
     * Real measured role recommendation (R08): uses real PING/PONG RTT probes from coordinator,
     * dynamic monotonic sample aging with overflow protection, and actual holder transition dwell time.
     */
    fun computeRoleRecommendation(
        snapshot: MissionSnapshot,
        obs: ColdObservation,
        probesByPeer: Map<String, List<LinkProbeSample>> = peerLinkProbes.value
    ): RoleRecommendation {
        val syntheticOverride = _syntheticRoleDemo.value
        if (obs.isSynthetic && syntheticOverride != null) {
            return syntheticOverride
        }
        val nowMs = SystemClock.elapsedRealtime()
        val latestRevId = snapshot.reduced.activeRouteEvent?.eventId
        val remotePeers = snapshot.roster.filter { it.deviceKeyId != snapshot.localIdentity.deviceKeyId }
        val anyRemoteHasProbes = remotePeers.any { (probesByPeer[it.deviceKeyId]?.size ?: 0) >= Limits.RANK_MIN_LINK_PROBES }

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
                val baseAge = member.lastSampleAgeS
                val rxAt = member.lastSampleReceivedElapsedMs
                val dynamicAgeS = if (baseAge == null || rxAt == null) {
                    Long.MAX_VALUE
                } else {
                    val deltaS = ((nowMs - rxAt).coerceAtLeast(0L)) / 1000L
                    if (baseAge > Long.MAX_VALUE - deltaS) Long.MAX_VALUE else baseAge + deltaS
                }
                ColdObservation(
                    csiScore = member.lastCsiScore,
                    state = st,
                    quality = q,
                    reasons = listOf("PEER_REPORTED"),
                    availability = emptyList(),
                    sampleAgeS = dynamicAgeS,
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
            // Never fabricate RTTs: remote peers use measured PING/PONG probes; local self only has
            // local-bus access (0ms) when at least one peer has real measured probes, else manual choice.
            val probes = if (isSelf) {
                if (anyRemoteHasProbes || remotePeers.isEmpty()) {
                    listOf(
                        LinkProbeSample(0.0, nowMs - 2000L),
                        LinkProbeSample(0.0, nowMs - 1000L),
                        LinkProbeSample(0.0, nowMs)
                    )
                } else {
                    emptyList()
                }
            } else {
                probesByPeer[member.deviceKeyId].orEmpty()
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

        val currentHolder = _manualRoleKeyId.value ?: trackedHolderKeyId ?: snapshot.mission.creatorKeyId
        if (trackedHolderKeyId == null) {
            trackedHolderKeyId = currentHolder
            trackedHolderSinceElapsedMs = nowMs
        }
        val rec = RoleScheduler.recommend(
            candidates = candidates,
            currentHolderKeyId = currentHolder,
            currentHolderSinceElapsedMs = trackedHolderSinceElapsedMs,
            nowElapsedMs = nowMs,
            isPartitionedSubgroup = snapshot.roster.count { !it.isReachable } > 0 && snapshot.roster.size > 1
        )
        if (rec.suggestedDeviceKeyId != null && rec.suggestedDeviceKeyId != trackedHolderKeyId) {
            trackedHolderKeyId = rec.suggestedDeviceKeyId
            trackedHolderSinceElapsedMs = nowMs
        }
        return rec
    }

    fun selectManualNavigator(deviceKeyId: String?) {
        _manualRoleKeyId.value = deviceKeyId
        if (deviceKeyId != null) {
            trackedHolderKeyId = deviceKeyId
            trackedHolderSinceElapsedMs = SystemClock.elapsedRealtime()
        }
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

    fun startRecoveryCodeSetup(missionId: String) {
        clearRecoverySetupSecrets()
        val generated = RecoveryCode.generate()
        // Randomize 3 distinct challenge group indices on each setup (R10)
        val indices = (0 until Limits.RECOVERY_CODE_GROUPS)
            .shuffled(secureRandom)
            .take(3)
            .sorted()
        _recoverySetup.value = RecoveryCodeSetupUi(
            missionId = missionId,
            generatedFormattedCode = generated.formatted,
            rawBytes = generated.rawBytes,
            challengeGroupIndices = indices
        )
    }

    fun verifyRecoveryCodeGroups(firstInput: String, secondInput: String, thirdInput: String) {
        val setup = _recoverySetup.value ?: return
        val expectedGroups = setup.generatedFormattedCode.split("-")
        val idx = setup.challengeGroupIndices
        if (firstInput.trim().uppercase() != expectedGroups[idx[0]] ||
            secondInput.trim().uppercase() != expectedGroups[idx[1]] ||
            thirdInput.trim().uppercase() != expectedGroups[idx[2]]
        ) {
            _recoverySetup.value = setup.copy(error = "Entered groups do not match generated code")
            return
        }
        viewModelScope.launch {
            runCatching {
                repo.prepareRecoveryBlobAndConfirm(setup.missionId, setup.rawBytes)
            }.onSuccess {
                clearRecoverySetupSecrets()
                _cloudStatusMessage.value = "Recovery code confirmed, unwrapped locally & persisted"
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
        clearRecoverySetupSecrets()
        CloudSyncWorker.cancelAll(getApplication())
        flavorEnv.authProvider.signOut()
        _discoveredCloudMissions.value = emptyList()
        _cloudStatusMessage.value = "Signed out; background cloud sync cancelled"
    }

    fun enableAndSyncCloud(missionId: String) {
        viewModelScope.launch {
            _isOperationPending.value = true
            runCatching {
                repo.setCloudSyncEnabled(missionId, true)
                cloud.registerAndSyncMission(missionId)
            }.onSuccess { res ->
                _isOperationPending.value = false
                _cloudStatusMessage.value = when (res) {
                    is CloudCallResult.Success ->
                        "Cloud synced: ${res.data.eventCount} rev(s), gen ${res.data.generation}"
                    is CloudCallResult.HttpError -> {
                        if (res.retryable) {
                            CloudSyncWorker.enqueue(getApplication(), missionId)
                        }
                        "Cloud error ${res.httpStatus} (${res.errorCode}) — local & peer unaffected"
                    }
                    is CloudCallResult.NetworkError -> {
                        CloudSyncWorker.enqueue(getApplication(), missionId)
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
                        _selectedRestoredMissionId.value = missionId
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
                is CloudCallResult.Success -> {
                    CloudSyncWorker.cancelForMission(getApplication(), missionId)
                    _cloudStatusMessage.value = "Cloud deletion accepted (${res.data.status}); reads/writes blocked"
                }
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
