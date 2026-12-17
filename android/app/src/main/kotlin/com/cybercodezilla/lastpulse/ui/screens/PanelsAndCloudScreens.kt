package com.cybercodezilla.lastpulse.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.cybercodezilla.lastpulse.cloud.CloudAuthSession
import com.cybercodezilla.lastpulse.cloud.MissionSummaryItem
import com.cybercodezilla.lastpulse.cloud.RestoreProgressResult
import com.cybercodezilla.lastpulse.data.MissionSnapshot
import com.cybercodezilla.lastpulse.data.RestoredMissionSnapshot
import com.cybercodezilla.lastpulse.data.SettingsEntity
import com.cybercodezilla.lastpulse.di.MockFaultControl
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.RoleRecommendation
import com.cybercodezilla.lastpulse.ui.RecoveryCodeSetupUi
import com.cybercodezilla.lastpulse.ui.theme.AmberPending
import com.cybercodezilla.lastpulse.ui.theme.GreenVerified
import com.cybercodezilla.lastpulse.ui.theme.IceBlue
import com.cybercodezilla.lastpulse.ui.theme.MutedSlate
import com.cybercodezilla.lastpulse.ui.theme.NavyCard
import com.cybercodezilla.lastpulse.ui.theme.RedAlert
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ProtectionPanelScreen(
    snapshot: MissionSnapshot,
    onManualSync: () -> Unit,
    onBack: () -> Unit
) {
    val truth = snapshot.reduced.protectionTruth
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Copy Protection & Freshness", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(truth.headline, color = IceBlue, fontWeight = FontWeight.SemiBold)
        Text(truth.caveat, color = MutedSlate)

        Button(
            onClick = onManualSync,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Reconcile & Flush Peer Outbox Now")
        }

        val peers = snapshot.roster.filter { it.deviceKeyId != snapshot.localIdentity.deviceKeyId }
        if (peers.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "No peers enrolled. Local-only protection.",
                    modifier = Modifier.padding(14.dp),
                    color = AmberPending
                )
            }
        } else {
            peers.forEach { p ->
                val curRevId = truth.currentRevisionId
                val hasCurrent = curRevId != null && snapshot.peerReceipts.any {
                    it.receiverKeyId == p.deviceKeyId && it.eventId == curRevId
                }
                val lastReceipt = snapshot.peerReceipts
                    .filter { it.receiverKeyId == p.deviceKeyId }
                    .maxByOrNull { it.verifiedAtEpochS }
                Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.alias, fontWeight = FontWeight.Bold)
                        Text("Key: ${p.deviceKeyId.take(16)}…", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
                        Text(
                            text = if (hasCurrent) "Verified current revision copy" else "Awaiting current revision receipt",
                            color = if (hasCurrent) GreenVerified else AmberPending,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Reachable: ${if (p.isReachable) "Connected" else "Unreachable"} · Last receipt: ${lastReceipt?.verifiedAtEpochS ?: "None"}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        Text("Outbox queue items: ${snapshot.outbox.size}", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
    }
}

@Composable
fun DevicePanelScreen(
    observation: ColdObservation,
    hasSyntheticReplay: Boolean,
    syntheticBannerLabel: String?,
    onRunSyntheticReplay: () -> Unit,
    onClearSyntheticReplay: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Cold Stress & Sensor Status", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "CSI is an engineering prioritization heuristic, not a runtime prediction or safety guarantee.",
            color = MutedSlate
        )

        if (observation.isSynthetic && syntheticBannerLabel != null) {
            Card(colors = CardDefaults.cardColors(containerColor = AmberPending.copy(alpha = 0.2f)), modifier = Modifier.fillMaxWidth()) {
                Text(syntheticBannerLabel, color = AmberPending, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("State: ${observation.state.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = IceBlue)
                Text("CSI Score: ${observation.csiScore ?: "Unavailable"} / 100 (Policy ${observation.policyVersion})")
                Text("Data Quality: ${observation.quality.name}")
                Text("Battery Charge: ${observation.latestChargePercent?.let { "$it%" } ?: "Unavailable"}")
                Text("Battery Temp: ${observation.latestTempC?.let { "${"%.1f".format(it)} °C" } ?: "Unavailable"}")
                Text("OS Health Flag: ${observation.healthWarning.name}")
                Text("Sample Age: ${if (observation.sampleAgeS == Long.MAX_VALUE) "Never" else "${observation.sampleAgeS}s"}")
                Text("Reasons: ${observation.reasons.joinToString(", ")}", color = MutedSlate)
                Text("Availability: ${observation.availability.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
            }
        }

        if (hasSyntheticReplay) {
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Demo Flavor Synthetic Replay Harness (§9.5 / §10.3)", fontWeight = FontWeight.Bold, color = AmberPending)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRunSyntheticReplay,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Run Synthetic Cold Trace") }
                        OutlinedButton(
                            onClick = onClearSyntheticReplay,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Reset Live") }
                    }
                }
            }
        }
    }
}

@Composable
fun RolePanelScreen(
    snapshot: MissionSnapshot,
    recommendation: RoleRecommendation,
    onSelectManual: (String?) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Advisory Role Scheduling", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Roles are in-app suggestions only. Humans retain navigation and safety authority.",
            color = MutedSlate
        )

        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(recommendation.headline, fontWeight = FontWeight.Bold, color = IceBlue)
                Text("Policy: ${recommendation.policyVersion} · ${recommendation.reasonCodes.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
            }
        }

        recommendation.candidates.forEach { c ->
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${c.alias} (${if (c.eligible) "Eligible" else "Ineligible"})", fontWeight = FontWeight.Bold)
                    Text("Utility U: ${c.utility?.let { "%.3f".format(it) } ?: "Not ranked"}")
                    if (c.rejectionReasons.isNotEmpty()) {
                        Text("Reasons: ${c.rejectionReasons.joinToString(", ")}", color = AmberPending, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Text("Manual Override (Human Authority)", fontWeight = FontWeight.SemiBold)
        snapshot.roster.forEach { m ->
            OutlinedButton(
                onClick = { onSelectManual(m.deviceKeyId) },
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Select ${m.alias} manually")
            }
        }
    }
}

@Composable
fun CheckInScreen(
    snapshot: MissionSnapshot,
    onPostCheckIn: (String) -> Unit,
    onBack: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Explicit Group Check-In", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Check-ins are never inferred automatically and are not uploaded in P0 cloud backups.", color = MutedSlate)

        if (!snapshot.mission.isReadOnlyRestored) {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= Limits.NOTE_MAX_CHARS) text = it },
                label = { Text("Status note (e.g., Reached saddle bench)") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    if (text.isNotBlank()) {
                        onPostCheckIn(text)
                        text = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
            ) {
                Text("Post Explicit Check-In")
            }
        }

        snapshot.reduced.checkIns.reversed().forEach { ci ->
            val timeStr = DateTimeFormatter.ofPattern("HH:mm:ss z")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(ci.createdAtEpochS))
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(ci.text, fontWeight = FontWeight.SemiBold)
                    Text("$timeStr · author ${ci.authorKeyId.take(10)}…", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
                }
            }
        }
    }
}

@Composable
fun CloudSettingsScreen(
    snapshot: MissionSnapshot,
    authSession: CloudAuthSession?,
    isConfigured: Boolean,
    isLocalTestAdapter: Boolean,
    recoverySetup: RecoveryCodeSetupUi?,
    cloudMessage: String?,
    erasureInfo: String?,
    mockFaultControl: MockFaultControl?,
    onStartRecoverySetup: () -> Unit,
    onVerifyGroups: (String, String, String) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onEnableAndSync: () -> Unit,
    onDeleteCloud: () -> Unit,
    onCheckDeletionStatus: () -> Unit,
    onRequestLostKeyErasure: () -> Unit,
    onBack: () -> Unit
) {
    var g0 by remember { mutableStateOf("") }
    var g3 by remember { mutableStateOf("") }
    var g7 by remember { mutableStateOf("") }
    var selectedFault by remember { mutableStateOf(mockFaultControl?.currentFaultLabel ?: "NONE") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Optional Cloud Backup & Recovery", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        if (isLocalTestAdapter) {
            Card(colors = CardDefaults.cardColors(containerColor = AmberPending.copy(alpha = 0.2f)), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "LOCAL TEST ADAPTER · Offline mock of AWS API Gateway + DynamoDB + Cognito",
                    color = AmberPending,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else if (!isConfigured) {
            Card(colors = CardDefaults.cardColors(containerColor = RedAlert.copy(alpha = 0.16f)), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Production cloud endpoints are unconfigured. Cloud upload and login remain disabled until Yash injects Cognito & API Gateway configuration.",
                    color = RedAlert,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        val cloudPreview = snapshot.reduced.activeRouteEvent?.content?.routeCard?.toCloudRouteV1()
        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Consent & Exact Cloud Projection (CloudRouteV1)", fontWeight = FontWeight.Bold)
                Text(
                    "• Root consent: ${if (snapshot.mission.cloudConsentForRoot) "Approved" else "Not approved"}\n" +
                        "• Independent 256-bit AES-GCM backup key (never uploads peer key or signing key)\n" +
                        "• Excluded from cloud: emergency contacts, private notes, raw coordinates, check-ins\n" +
                        "• Exact fields eligible: alias=\"${cloudPreview?.alias ?: "—"}\", meeting=\"${cloudPreview?.meetingPoint ?: "—"}\", checkpoints=${cloudPreview?.checkpoints?.size ?: 0}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (snapshot.reduced.hasPrivateAncestorOnHead) {
                    Text(
                        "WARNING: Head revision has a private ancestor (cloudAllowed=false) — cloud upload keeps only the last complete cloud-eligible chain.",
                        color = AmberPending,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // Step 1: Recovery Code Generation + 3 random group verification
        if (!snapshot.mission.isReadOnlyRestored) {
            if (!snapshot.mission.cloudRecoveryVerified) {
                if (recoverySetup == null) {
                    Button(
                        onClick = onStartRecoverySetup,
                        enabled = snapshot.mission.cloudConsentForRoot,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Step 1: Generate Recovery Code (Shown Once)")
                    }
                } else {
                    val idx = recoverySetup.challengeGroupIndices
                    Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("WRITE THIS RECOVERY CODE DOWN (Screen capture blocked)", color = AmberPending, fontWeight = FontWeight.Bold)
                            Text(
                                text = recoverySetup.generatedFormattedCode,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = IceBlue
                            )
                            Text("Re-enter groups #${idx[0] + 1}, #${idx[1] + 1}, and #${idx[2] + 1} to confirm local test unwrap:")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(g0, { g0 = it }, label = { Text("G${idx[0] + 1}") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(g3, { g3 = it }, label = { Text("G${idx[1] + 1}") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(g7, { g7 = it }, label = { Text("G${idx[2] + 1}") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            recoverySetup.error?.let { Text(it, color = RedAlert) }
                            Button(
                                onClick = { onVerifyGroups(g0, g3, g7) },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Confirm & Test Unwrap")
                            }
                        }
                    }
                }
            } else {
                Text("Step 1 complete: Recovery code verified locally ✓", color = GreenVerified, fontWeight = FontWeight.SemiBold)
            }
        }

        // Step 2: Account Sign-In
        if (authSession == null) {
            OutlinedButton(
                onClick = onSignIn,
                enabled = isConfigured,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Text(if (isLocalTestAdapter) "Step 2: Sign In (LOCAL TEST Subject)" else "Step 2: Sign In via Cognito PKCE")
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Signed in: ${authSession.subjectId}", color = GreenVerified)
                TextButton(onClick = onSignOut, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text("Sign out")
                }
            }
        }

        // Step 3: Enable & Sync
        if (!snapshot.mission.isReadOnlyRestored) {
            Button(
                onClick = onEnableAndSync,
                enabled = isConfigured && authSession != null && snapshot.mission.cloudRecoveryVerified && snapshot.mission.cloudConsentForRoot,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
            ) {
                Text("Step 3: Enable Sync & Upload Encrypted Chain")
            }
        }

        // Cloud state & deletion controls
        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Cloud State: ${snapshot.mission.cloudState.name} · Gen: ${snapshot.mission.cloudGeneration}")
                Text("Uploaded count: ${snapshot.mission.cloudEventCount} · Head: ${snapshot.mission.cloudHeadHash?.take(12) ?: "None"}")
                snapshot.mission.lastCloudError?.let { Text("Last error: $it", color = RedAlert) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onDeleteCloud,
                        enabled = isConfigured && authSession != null && snapshot.mission.cloudRegistered,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RedAlert),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) { Text("Delete Cloud") }
                    OutlinedButton(
                        onClick = onCheckDeletionStatus,
                        enabled = isConfigured && authSession != null,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) { Text("Poll Cleanup") }
                }
                OutlinedButton(
                    onClick = onRequestLostKeyErasure,
                    enabled = isConfigured && authSession != null,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Lost Signing Key? Request Verified Erasure Review")
                }
                erasureInfo?.let { Text(it, color = AmberPending, style = MaterialTheme.typography.bodySmall) }
            }
        }

        cloudMessage?.let { Text(it, color = IceBlue, fontWeight = FontWeight.Medium) }

        if (mockFaultControl != null) {
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("LOCAL TEST Fault Injection (S4 Offline Verification)", fontWeight = FontWeight.Bold, color = AmberPending)
                    Text("Active fault: $selectedFault")
                    OutlinedButton(
                        onClick = { selectedFault = mockFaultControl.cycleFaultMode() },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Cycle Simulated AWS Fault Mode")
                    }
                }
            }
        }
    }
}

@Composable
fun CloudRestoreScreen(
    authSession: CloudAuthSession?,
    isConfigured: Boolean,
    isLocalTestAdapter: Boolean,
    discoveredMissions: List<MissionSummaryItem>,
    lastRestore: RestoreProgressResult?,
    cloudMessage: String?,
    onSignIn: () -> Unit,
    onDiscover: () -> Unit,
    onRestore: (String, String) -> Unit,
    onOpenRestoredMission: (String) -> Unit,
    onBack: () -> Unit
) {
    var selectedMissionId by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var showCode by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Creator Cloud Recovery", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Restores eligible route revisions in permanent READ-ONLY mode. Requires account, internet, recovery code, and unexpired cloud backup.",
            color = MutedSlate
        )
        if (isLocalTestAdapter) {
            Text("LOCAL TEST ADAPTER ACTIVE", color = AmberPending, fontWeight = FontWeight.Bold)
        }

        if (authSession == null) {
            Button(
                onClick = onSignIn,
                enabled = isConfigured,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
            ) {
                Text(if (isConfigured) "Sign In to Discover Backups" else "Cloud Disabled (Unconfigured)")
            }
        } else {
            Button(
                onClick = onDiscover,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Discover My Missions (${authSession.subjectId})")
            }
        }

        discoveredMissions.forEach { item ->
            Card(
                onClick = { selectedMissionId = item.missionId },
                colors = CardDefaults.cardColors(containerColor = NavyCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Mission ${item.missionId.take(12)}… · ${item.state}", fontWeight = FontWeight.Bold)
                    Text("Backup available: ${item.backupAvailable} · Recovery v${item.recoveryVersion}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        OutlinedTextField(
            value = selectedMissionId,
            onValueChange = { selectedMissionId = it.trim() },
            label = { Text("Mission UUID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = codeInput,
            onValueChange = { codeInput = it },
            label = { Text("Recovery Code (8x4 + 2 checksum, capture blocked)") },
            singleLine = true,
            visualTransformation = if (showCode) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showCode = !showCode }) {
                    Text(if (showCode) "Hide" else "Show")
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onRestore(selectedMissionId, codeInput) },
            enabled = isConfigured && authSession != null && selectedMissionId.isNotBlank() && codeInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
        ) {
            Text("Verify & Restore Read-Only Route")
        }

        cloudMessage?.let { Text(it, color = IceBlue, fontWeight = FontWeight.Medium) }
        lastRestore?.takeIf { it.hasRootRoute }?.let { res ->
            OutlinedButton(
                onClick = { onOpenRestoredMission(res.missionId) },
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Open Restored Read-Only Route →")
            }
        }
    }
}

@Composable
fun RestoredMissionViewScreen(
    snapshot: RestoredMissionSnapshot,
    onDeleteRestored: () -> Unit,
    onBack: () -> Unit
) {
    val latest = snapshot.latestRevision
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back to Missions")
        }
        Card(colors = CardDefaults.cardColors(containerColor = IceBlue.copy(alpha = 0.16f)), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "ISOLATED READ-ONLY RESTORED BACKUP · No signing, editing, or peer replication rights",
                color = IceBlue,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(12.dp)
            )
        }
        if (snapshot.isExpired) {
            Text("Warning: This restored backup has reached its expiry timestamp.", color = RedAlert, fontWeight = FontWeight.Bold)
        }
        if (latest == null) {
            Text("No verified route revision present in restored backup.", color = RedAlert)
        } else {
            val route = latest.route
            val tz = runCatching { ZoneId.of(route.returnTimeZoneId) }.getOrElse { ZoneId.systemDefault() }
            val localStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z")
                .withZone(tz)
                .format(Instant.ofEpochSecond(route.returnTimeEpochS))
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(route.alias, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Revision #${latest.revision} (Cloud seq ${latest.cloudSeq})", color = IceBlue)
                    Text("Meeting Point: ${route.meetingPoint}", style = MaterialTheme.typography.titleMedium)
                    Text("Target Return: $localStr", color = MutedSlate)
                    Text("Checkpoints:", fontWeight = FontWeight.SemiBold)
                    route.checkpoints.forEachIndexed { idx, cp -> Text("${idx + 1}. $cp") }
                    Text(
                        "Verified Origin Key: ${snapshot.mission.creatorKeyId.take(16)}… · Chain Complete: ${snapshot.mission.isCompleteChain}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedSlate
                    )
                }
            }
        }
        OutlinedButton(
            onClick = onDeleteRestored,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = RedAlert),
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Remove Local Restored Copy")
        }
    }
}

@Composable
fun PrivacyAndEndScreen(
    snapshot: MissionSnapshot,
    onTogglePause: () -> Unit,
    onCloseMission: () -> Unit,
    onDeleteLocal: () -> Unit,
    onBack: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Privacy, Retention & End Mission", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Enrolled Members (${snapshot.roster.size})", fontWeight = FontWeight.Bold)
                snapshot.roster.forEach { m ->
                    Text("• ${m.alias} (${m.deviceKeyId.take(12)}…)")
                }
                Text(
                    "Note: Leaving or deleting removes keys and data on this phone, but cannot remotely erase copies already stored by trusted peers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberPending
                )
            }
        }

        OutlinedButton(
            onClick = onTogglePause,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Text(if (snapshot.mission.state.name == "PAUSED") "Resume Sharing" else "Pause Sharing")
        }

        OutlinedButton(
            onClick = onCloseMission,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Close Mission (Freeze New Edits)")
        }

        Card(colors = CardDefaults.cardColors(containerColor = RedAlert.copy(alpha = 0.14f)), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = confirmDelete, onCheckedChange = { confirmDelete = it })
                    Text("Confirm permanent deletion of local keys and encrypted mission DB")
                }
                Button(
                    onClick = onDeleteLocal,
                    enabled = confirmDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = RedAlert),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Delete Local Mission Data")
                }
            }
        }
    }
}

@Composable
fun LocalSettingsScreen(
    settings: SettingsEntity,
    onSave: (String, Boolean, Boolean) -> Unit,
    onBack: () -> Unit
) {
    var alias by remember(settings) { mutableStateOf(settings.localAlias) }
    var highContrast by remember(settings) { mutableStateOf(settings.highContrastMode) }
    var reduceMotion by remember(settings) { mutableStateOf(settings.reduceMotionOverride) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("← Back")
        }
        Text("Local Alias & Accessibility", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = alias,
            onValueChange = { if (it.length <= Limits.MISSION_ALIAS_MAX_CHARS) alias = it },
            label = { Text("Display Alias (pseudonym allowed)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = highContrast, onCheckedChange = { highContrast = it })
            Text("High-contrast winter color mode")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = reduceMotion, onCheckedChange = { reduceMotion = it })
            Text("Static fallback (reduce motion animations)")
        }
        Button(
            onClick = { onSave(alias, highContrast, reduceMotion) },
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
        ) {
            Text("Save Settings")
        }
    }
}
