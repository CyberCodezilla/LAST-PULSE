package com.cybercodezilla.lastpulse

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.cybercodezilla.lastpulse.transport.NearbyPeerTransport
import com.cybercodezilla.lastpulse.ui.AppScreen
import com.cybercodezilla.lastpulse.ui.MissionViewModel
import com.cybercodezilla.lastpulse.ui.screens.CheckInScreen
import com.cybercodezilla.lastpulse.ui.screens.CloudRestoreScreen
import com.cybercodezilla.lastpulse.ui.screens.CloudSettingsScreen
import com.cybercodezilla.lastpulse.ui.screens.CreateMissionScreen
import com.cybercodezilla.lastpulse.ui.screens.DevicePanelScreen
import com.cybercodezilla.lastpulse.ui.screens.LocalSettingsScreen
import com.cybercodezilla.lastpulse.ui.screens.MissionHomeScreen
import com.cybercodezilla.lastpulse.ui.screens.PairScreen
import com.cybercodezilla.lastpulse.ui.screens.PrivacyAndEndScreen
import com.cybercodezilla.lastpulse.ui.screens.ProtectionPanelScreen
import com.cybercodezilla.lastpulse.ui.screens.RestoredMissionViewScreen
import com.cybercodezilla.lastpulse.ui.screens.RolePanelScreen
import com.cybercodezilla.lastpulse.ui.screens.RouteDetailScreen
import com.cybercodezilla.lastpulse.ui.screens.WelcomeScreen
import com.cybercodezilla.lastpulse.ui.theme.LastPulseTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MissionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOAuthIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val screen by viewModel.currentScreen.collectAsState()
            val missions by viewModel.missions.collectAsState()
            val restoredMissions by viewModel.restoredMissions.collectAsState()
            val snapshot by viewModel.activeSnapshot.collectAsState()
            val restoredSnapshot by viewModel.activeRestoredSnapshot.collectAsState()
            val observation by viewModel.localObservation.collectAsState()
            val availability by viewModel.transportAvailability.collectAsState()
            val connectedEndpoints by viewModel.connectedEndpoints.collectAsState()
            val pendingVerifications by viewModel.pendingVerifications.collectAsState()
            val pendingHostApprovals by viewModel.pendingHostApprovals.collectAsState()
            val peerLinkProbes by viewModel.peerLinkProbes.collectAsState()
            val authSession by viewModel.authSession.collectAsState()
            val recoverySetup by viewModel.recoverySetup.collectAsState()
            val discoveredCloud by viewModel.discoveredCloudMissions.collectAsState()
            val lastRestore by viewModel.lastRestoreResult.collectAsState()
            val cloudMsg by viewModel.cloudStatusMessage.collectAsState()
            val erasureInfo by viewModel.erasureCaseInfo.collectAsState()
            val banner by viewModel.statusBanner.collectAsState()
            val isPending by viewModel.isOperationPending.collectAsState()

            var isEditRevision by remember { mutableStateOf(false) }
            var showLocalSettings by remember { mutableStateOf(false) }

            // Protect BOTH recovery code generation AND CLOUD_RESTORE entry screens against capture (R10)
            val protectScreen = (screen == AppScreen.CLOUD_SETTINGS && recoverySetup != null && recoverySetup?.verified != true) ||
                screen == AppScreen.CLOUD_RESTORE
            LaunchedEffect(protectScreen) {
                if (protectScreen) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            val permLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) {
                viewModel.refreshTransportPermissions()
            }

            LastPulseTheme(highContrast = settings.highContrastMode) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        if (showLocalSettings) {
                            LocalSettingsScreen(
                                settings = settings,
                                onSave = { alias, hc, rm ->
                                    viewModel.updateSettings(alias, hc, rm)
                                    showLocalSettings = false
                                },
                                onBack = { showLocalSettings = false }
                            )
                        } else {
                            when (screen) {
                                AppScreen.WELCOME -> WelcomeScreen(
                                    missions = missions,
                                    restoredMissions = restoredMissions,
                                    isLocalTestCloud = viewModel.isLocalTestCloudAdapter,
                                    hasSyntheticReplay = viewModel.hasSyntheticReplay,
                                    onCreateMission = {
                                        isEditRevision = false
                                        viewModel.navigate(AppScreen.CREATE_MISSION)
                                    },
                                    onJoinNearby = { viewModel.navigate(AppScreen.PAIR) },
                                    onRestoreCloud = { viewModel.navigate(AppScreen.CLOUD_RESTORE) },
                                    onSelectMission = { id -> viewModel.selectMission(id) },
                                    onSelectRestoredMission = { id -> viewModel.selectRestoredMission(id) },
                                    onOpenSettings = { showLocalSettings = true }
                                )

                                AppScreen.CREATE_MISSION -> CreateMissionScreen(
                                    existingRoute = if (isEditRevision) snapshot?.reduced?.activeRouteEvent?.content?.routeCard else null,
                                    isEditRevision = isEditRevision,
                                    onBack = {
                                        if (isEditRevision) viewModel.navigate(AppScreen.MISSION_HOME)
                                        else viewModel.navigate(AppScreen.WELCOME)
                                    },
                                    onSaveLocalOnly = { card, days, consent ->
                                        if (isEditRevision) {
                                            viewModel.saveRouteRevision(card, consent)
                                        } else {
                                            viewModel.createMission(card, days, consent, goToPair = false)
                                        }
                                    },
                                    onSaveAndPair = { card, days, consent ->
                                        viewModel.createMission(card, days, consent, goToPair = true)
                                    }
                                )

                                AppScreen.PAIR -> PairScreen(
                                    isHostingModeDefault = snapshot != null &&
                                        snapshot?.mission?.creatorKeyId == snapshot?.localIdentity?.deviceKeyId,
                                    availability = availability,
                                    pendingVerifications = pendingVerifications,
                                    pendingHostApprovals = pendingHostApprovals,
                                    connectedCount = connectedEndpoints.size,
                                    onRequestPermissions = {
                                        permLauncher.launch(NearbyPeerTransport.requiredPermissions().toTypedArray())
                                    },
                                    onStartHost = { shareHist -> viewModel.startHostingNearby(shareHist) },
                                    onStartJoin = { viewModel.startJoiningNearby() },
                                    onConfirmDigits = { id -> viewModel.confirmAuthDigits(id) },
                                    onRejectDigits = { id -> viewModel.rejectAuthDigits(id) },
                                    onApprovePeer = { id -> viewModel.approvePeerOnHost(id) },
                                    onDeclinePeer = { id -> viewModel.declinePeerOnHost(id) },
                                    onContinueLocalOnly = {
                                        if (snapshot != null) viewModel.navigate(AppScreen.MISSION_HOME)
                                        else viewModel.navigate(AppScreen.WELCOME)
                                    }
                                )

                                AppScreen.MISSION_HOME -> {
                                    val snap = snapshot
                                    if (snap == null) {
                                        Text("Loading mission…")
                                    } else {
                                        val roleRec = viewModel.computeRoleRecommendation(snap, observation, peerLinkProbes)
                                        MissionHomeScreen(
                                            snapshot = snap,
                                            observation = observation,
                                            roleRecommendation = roleRec,
                                            isOperationPending = isPending,
                                            isLocalTestCloud = viewModel.isLocalTestCloudAdapter,
                                            isCloudConfigured = viewModel.isCloudConfigured,
                                            reduceMotion = settings.reduceMotionOverride,
                                            banner = banner,
                                            onOpenRoute = { viewModel.navigate(AppScreen.ROUTE_DETAIL) },
                                            onVerifyCopy = {
                                                viewModel.verifyAndFlushPeers()
                                                viewModel.navigate(AppScreen.PROTECTION_PANEL)
                                            },
                                            onEditRoute = {
                                                isEditRevision = true
                                                viewModel.navigate(AppScreen.CREATE_MISSION)
                                            },
                                            onNavigate = { target -> viewModel.navigate(target) },
                                            onBackToMissions = { viewModel.navigate(AppScreen.WELCOME) }
                                        )
                                    }
                                }

                                AppScreen.ROUTE_DETAIL -> {
                                    val snap = snapshot
                                    if (snap != null) {
                                        RouteDetailScreen(snap, onBack = { viewModel.navigate(AppScreen.MISSION_HOME) })
                                    }
                                }

                                AppScreen.PROTECTION_PANEL -> {
                                    val snap = snapshot
                                    if (snap != null) {
                                        ProtectionPanelScreen(
                                            snapshot = snap,
                                            onManualSync = { viewModel.verifyAndFlushPeers() },
                                            onBack = { viewModel.navigate(AppScreen.MISSION_HOME) }
                                        )
                                    }
                                }

                                AppScreen.DEVICE_PANEL -> DevicePanelScreen(
                                    observation = observation,
                                    hasSyntheticReplay = viewModel.hasSyntheticReplay,
                                    syntheticBannerLabel = viewModel.syntheticBannerLabel,
                                    onRunSyntheticReplay = { viewModel.runSyntheticColdReplay() },
                                    onClearSyntheticReplay = { viewModel.clearSyntheticColdReplay() },
                                    onBack = { viewModel.navigate(AppScreen.MISSION_HOME) }
                                )

                                AppScreen.ROLE_PANEL -> {
                                    val snap = snapshot
                                    if (snap != null) {
                                        val rec = viewModel.computeRoleRecommendation(snap, observation, peerLinkProbes)
                                        RolePanelScreen(
                                            snapshot = snap,
                                            recommendation = rec,
                                            onSelectManual = { keyId -> viewModel.selectManualNavigator(keyId) },
                                            onBack = { viewModel.navigate(AppScreen.MISSION_HOME) }
                                        )
                                    }
                                }

                                AppScreen.CHECK_IN -> {
                                    val snap = snapshot
                                    if (snap != null) {
                                        CheckInScreen(
                                            snapshot = snap,
                                            onPostCheckIn = { txt -> viewModel.postCheckIn(txt) },
                                            onBack = { viewModel.navigate(AppScreen.MISSION_HOME) }
                                        )
                                    }
                                }

                                AppScreen.CLOUD_SETTINGS -> {
                                    val snap = snapshot
                                    if (snap != null) {
                                        CloudSettingsScreen(
                                            snapshot = snap,
                                            authSession = authSession,
                                            isConfigured = viewModel.isCloudConfigured,
                                            isLocalTestAdapter = viewModel.isLocalTestCloudAdapter,
                                            recoverySetup = recoverySetup,
                                            cloudMessage = cloudMsg,
                                            erasureInfo = erasureInfo,
                                            mockFaultControl = viewModel.mockFaultControl,
                                            onStartRecoverySetup = { viewModel.startRecoveryCodeSetup(snap.mission.missionId) },
                                            onVerifyGroups = { a, b, c -> viewModel.verifyRecoveryCodeGroups(a, b, c) },
                                            onSignIn = { viewModel.signInCloud() },
                                            onSignOut = { viewModel.signOutCloud() },
                                            onEnableAndSync = { viewModel.enableAndSyncCloud(snap.mission.missionId) },
                                            onDeleteCloud = { viewModel.deleteCloudBackup(snap.mission.missionId) },
                                            onCheckDeletionStatus = { viewModel.checkCloudDeletionStatus(snap.mission.missionId) },
                                            onRequestLostKeyErasure = { viewModel.requestLostKeyErasure(snap.mission.missionId) },
                                            onBack = { viewModel.navigate(AppScreen.MISSION_HOME) }
                                        )
                                    }
                                }

                                AppScreen.CLOUD_RESTORE -> CloudRestoreScreen(
                                    authSession = authSession,
                                    isConfigured = viewModel.isCloudConfigured,
                                    isLocalTestAdapter = viewModel.isLocalTestCloudAdapter,
                                    discoveredMissions = discoveredCloud,
                                    lastRestore = lastRestore,
                                    cloudMessage = cloudMsg,
                                    onSignIn = { viewModel.signInCloud() },
                                    onDiscover = { viewModel.discoverCloudMissions() },
                                    onRestore = { id, code -> viewModel.restoreFromCloud(id, code) },
                                    onOpenRestoredMission = { id -> viewModel.selectRestoredMission(id) },
                                    onBack = { viewModel.navigate(AppScreen.WELCOME) }
                                )

                                AppScreen.RESTORED_VIEW -> {
                                    val rs = restoredSnapshot
                                    if (rs == null) {
                                        Text("Loading restored backup…")
                                    } else {
                                        RestoredMissionViewScreen(
                                            snapshot = rs,
                                            onDeleteRestored = { viewModel.deleteRestoredMission(rs.mission.missionId) },
                                            onBack = { viewModel.navigate(AppScreen.WELCOME) }
                                        )
                                    }
                                }

                                AppScreen.PRIVACY_AND_END -> {
                                    val snap = snapshot
                                    if (snap != null) {
                                        PrivacyAndEndScreen(
                                            snapshot = snap,
                                            onTogglePause = { viewModel.togglePauseMission() },
                                            onCloseMission = { viewModel.closeMission() },
                                            onDeleteLocal = { viewModel.deleteLocalMission() },
                                            onBack = { viewModel.navigate(AppScreen.MISSION_HOME) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "lastpulse" && data.host == "auth") {
            viewModel.handleAuthRedirect(data)
        }
    }
}
