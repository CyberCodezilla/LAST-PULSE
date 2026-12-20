package com.cybercodezilla.lastpulse.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.cybercodezilla.lastpulse.ui.components.AnimatedEntry
import com.cybercodezilla.lastpulse.ui.components.ColdStressGaugeArc
import com.cybercodezilla.lastpulse.ui.components.GlassCard
import com.cybercodezilla.lastpulse.ui.components.GradientPrimaryButton
import com.cybercodezilla.lastpulse.ui.components.LiveActivityStrip
import com.cybercodezilla.lastpulse.ui.components.SecondaryGlassButton
import com.cybercodezilla.lastpulse.ui.components.StatusPill
import com.cybercodezilla.lastpulse.ui.components.StepBadge
import com.cybercodezilla.lastpulse.ui.components.SwitchOptionCard
import com.cybercodezilla.lastpulse.ui.components.TopNavBar
import com.cybercodezilla.lastpulse.ui.theme.AmberPending
import com.cybercodezilla.lastpulse.ui.theme.GlacialTeal
import com.cybercodezilla.lastpulse.ui.theme.GreenVerified
import com.cybercodezilla.lastpulse.ui.theme.HairlineIce
import com.cybercodezilla.lastpulse.ui.theme.IceBlue
import com.cybercodezilla.lastpulse.ui.theme.IceFrost
import com.cybercodezilla.lastpulse.ui.theme.MutedSlate
import com.cybercodezilla.lastpulse.ui.theme.RedAlert
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
private fun alpineFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = GlacialTeal,
    unfocusedBorderColor = HairlineIce,
    focusedLabelColor = GlacialTeal,
    unfocusedLabelColor = MutedSlate,
    focusedTextColor = IceFrost,
    unfocusedTextColor = IceFrost,
    cursorColor = GlacialTeal
)

@Composable
fun ProtectionPanelScreen(
    snapshot: MissionSnapshot,
    onManualSync: () -> Unit,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    val truth = snapshot.reduced.protectionTruth
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Copy Protection", onBack = onBack)

        AnimatedEntry(0, reduceMotion) {
            GlassCard(accentColor = IceBlue, tintFill = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = IceBlue, modifier = Modifier.size(20.dp))
                    Text(truth.headline, color = IceFrost, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(truth.caveat, color = MutedSlate, style = MaterialTheme.typography.bodySmall)
            }
        }

        GradientPrimaryButton(
            text = "Reconcile & Flush Peer Outbox Now",
            icon = Icons.Rounded.Refresh,
            onClick = onManualSync
        )

        val peers = snapshot.roster.filter { it.deviceKeyId != snapshot.localIdentity.deviceKeyId }
        if (peers.isEmpty()) {
            GlassCard(accentColor = AmberPending, tintFill = true) {
                Text("No peers enrolled. Local-only protection.", color = AmberPending, fontWeight = FontWeight.SemiBold)
            }
        } else {
            peers.forEachIndexed { idx, p ->
                val curRevId = truth.currentRevisionId
                val hasCurrent = curRevId != null && snapshot.peerReceipts.any {
                    it.receiverKeyId == p.deviceKeyId && it.eventId == curRevId
                }
                val lastReceipt = snapshot.peerReceipts
                    .filter { it.receiverKeyId == p.deviceKeyId }
                    .maxByOrNull { it.verifiedAtEpochS }
                val col = if (hasCurrent) GreenVerified else AmberPending
                AnimatedEntry(idx + 1, reduceMotion) {
                    GlassCard(accentColor = col, tintFill = hasCurrent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(p.alias, style = MaterialTheme.typography.titleMedium, color = IceFrost, fontWeight = FontWeight.Bold)
                            StatusPill(
                                label = if (hasCurrent) "VERIFIED" else "AWAITING",
                                color = col,
                                pulsing = !hasCurrent,
                                reduceMotion = reduceMotion
                            )
                        }
                        Text("Key: ${p.deviceKeyId.take(16)}…", style = MaterialTheme.typography.labelMedium, color = MutedSlate)
                        Text(
                            text = if (hasCurrent) "Verified current revision copy" else "Awaiting current revision receipt",
                            color = col,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Reachable: ${if (p.isReachable) "Connected" else "Unreachable"} · Last receipt: ${lastReceipt?.verifiedAtEpochS ?: "None"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedSlate
                        )
                    }
                }
            }
        }

        StatusPill(label = "OUTBOX QUEUE: ${snapshot.outbox.size}", color = IceBlue, reduceMotion = reduceMotion)
    }
}

@Composable
fun DevicePanelScreen(
    observation: ColdObservation,
    hasSyntheticReplay: Boolean,
    syntheticBannerLabel: String?,
    onRunSyntheticReplay: () -> Unit,
    onClearSyntheticReplay: () -> Unit,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Cold Stress & Sensors", onBack = onBack)

        Text(
            "CSI is an engineering prioritization heuristic, not a runtime prediction or safety guarantee.",
            style = MaterialTheme.typography.bodySmall,
            color = MutedSlate
        )

        if (observation.isSynthetic && syntheticBannerLabel != null) {
            GlassCard(accentColor = AmberPending, tintFill = true, padding = PaddingValues(12.dp)) {
                Text(syntheticBannerLabel, color = AmberPending, style = MaterialTheme.typography.labelMedium)
            }
        }

        AnimatedEntry(0, reduceMotion) {
            GlassCard(accentColor = GlacialTeal, padding = PaddingValues(16.dp)) {
                ColdStressGaugeArc(
                    score = observation.csiScore,
                    stateLabel = observation.state.name,
                    tempLabel = observation.latestTempC?.let { "${"%.1f".format(it)} °C" } ?: "— °C",
                    chargeLabel = observation.latestChargePercent?.let { "$it%" } ?: "—%",
                    reduceMotion = reduceMotion
                )
            }
        }

        AnimatedEntry(1, reduceMotion) {
            GlassCard {
                Text("SENSOR DETAILS", color = IceBlue, style = MaterialTheme.typography.labelSmall)
                DetailRow("Policy Version", observation.policyVersion)
                DetailRow("Data Quality", observation.quality.name)
                DetailRow("OS Health Flag", observation.healthWarning.name)
                DetailRow("Sample Age", if (observation.sampleAgeS == Long.MAX_VALUE) "Never" else "${observation.sampleAgeS}s")
                DetailRow("Reasons", observation.reasons.joinToString(", "))
                DetailRow("Availability", observation.availability.joinToString(", "))
            }
        }

        if (hasSyntheticReplay) {
            GlassCard(accentColor = AmberPending) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = AmberPending, modifier = Modifier.size(18.dp))
                    Text("Demo Flavor Synthetic Replay Harness", fontWeight = FontWeight.Bold, color = AmberPending)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GradientPrimaryButton(
                        text = "Run Synthetic Cold Trace",
                        accentStart = AmberPending,
                        accentEnd = Color(0xFFFDE68A),
                        modifier = Modifier.weight(1.3f),
                        minHeight = 46.dp,
                        onClick = onRunSyntheticReplay
                    )
                    SecondaryGlassButton(
                        text = "Reset Live",
                        modifier = Modifier.weight(0.9f),
                        minHeight = 46.dp,
                        onClick = onClearSyntheticReplay
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MutedSlate, modifier = Modifier.weight(0.45f))
        Text(value, style = MaterialTheme.typography.bodySmall, color = IceFrost, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.55f))
    }
}

@Composable
fun RolePanelScreen(
    snapshot: MissionSnapshot,
    recommendation: RoleRecommendation,
    onSelectManual: (String?) -> Unit,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Advisory Roles", onBack = onBack)

        Text(
            "Roles are in-app suggestions only. Humans retain navigation and safety authority.",
            style = MaterialTheme.typography.bodySmall,
            color = MutedSlate
        )

        AnimatedEntry(0, reduceMotion) {
            GlassCard(accentColor = GlacialTeal, tintFill = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = GlacialTeal, modifier = Modifier.size(20.dp))
                    Text(recommendation.headline, fontWeight = FontWeight.Bold, color = IceFrost)
                }
                Text("Policy: ${recommendation.policyVersion} · ${recommendation.reasonCodes.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
            }
        }

        recommendation.candidates.forEachIndexed { idx, c ->
            val col = if (c.eligible) GreenVerified else MutedSlate
            AnimatedEntry(idx + 1, reduceMotion) {
                GlassCard(accentColor = if (c.eligible) col else null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(c.alias, fontWeight = FontWeight.Bold, color = IceFrost)
                        StatusPill(label = if (c.eligible) "ELIGIBLE" else "INELIGIBLE", color = col, reduceMotion = reduceMotion)
                    }
                    Text("Utility U: ${c.utility?.let { "%.3f".format(it) } ?: "Not ranked"}", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                    if (c.rejectionReasons.isNotEmpty()) {
                        Text("Reasons: ${c.rejectionReasons.joinToString(", ")}", color = AmberPending, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Text("Manual Override (Human Authority)", style = MaterialTheme.typography.titleSmall, color = IceFrost)
        snapshot.roster.forEach { m ->
            SecondaryGlassButton(
                text = "Select ${m.alias} manually",
                icon = Icons.Rounded.VerifiedUser,
                onClick = { onSelectManual(m.deviceKeyId) }
            )
        }
    }
}

@Composable
fun CheckInScreen(
    snapshot: MissionSnapshot,
    onPostCheckIn: (String) -> Unit,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    var text by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Group Check-In", onBack = onBack)

        Text(
            "Check-ins are never inferred automatically and are not uploaded in P0 cloud backups.",
            style = MaterialTheme.typography.bodySmall,
            color = MutedSlate
        )

        if (!snapshot.mission.isReadOnlyRestored) {
            GlassCard {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= Limits.NOTE_MAX_CHARS) text = it },
                    label = { Text("Status note (e.g., Reached saddle bench)") },
                    colors = alpineFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                GradientPrimaryButton(
                    text = "Post Explicit Check-In",
                    icon = Icons.Rounded.Send,
                    enabled = text.isNotBlank(),
                    onClick = {
                        if (text.isNotBlank()) {
                            onPostCheckIn(text)
                            text = ""
                        }
                    }
                )
            }
        }

        snapshot.reduced.checkIns.reversed().forEachIndexed { idx, ci ->
            val timeStr = DateTimeFormatter.ofPattern("HH:mm:ss z")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(ci.createdAtEpochS))
            AnimatedEntry(idx, reduceMotion) {
                GlassCard(padding = PaddingValues(13.dp)) {
                    Text(ci.text, fontWeight = FontWeight.SemiBold, color = IceFrost)
                    Text("$timeStr · author ${ci.authorKeyId.take(10)}…", style = MaterialTheme.typography.labelSmall, color = MutedSlate)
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
    onBack: () -> Unit,
    isOperationPending: Boolean = false,
    reduceMotion: Boolean = false
) {
    var g0 by remember { mutableStateOf("") }
    var g3 by remember { mutableStateOf("") }
    var g7 by remember { mutableStateOf("") }
    var selectedFault by remember { mutableStateOf(mockFaultControl?.currentFaultLabel ?: "NONE") }
    val step1Done = snapshot.mission.cloudRecoveryVerified
    val step2Done = authSession != null
    val step3Done = snapshot.mission.cloudEventCount > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(
            title = "Cloud Backup",
            onBack = onBack,
            trailing = {
                val sc = when (snapshot.mission.cloudState.name) {
                    "ACTIVE" -> if (step3Done) GreenVerified else GlacialTeal
                    "DELETING" -> RedAlert
                    else -> AmberPending
                }
                StatusPill(
                    label = snapshot.mission.cloudState.name,
                    color = sc,
                    pulsing = isOperationPending || snapshot.mission.cloudState.name == "DELETING",
                    reduceMotion = reduceMotion
                )
            }
        )

        if (isLocalTestAdapter) {
            GlassCard(accentColor = AmberPending, tintFill = true, padding = PaddingValues(12.dp)) {
                Text(
                    "LOCAL TEST ADAPTER · Offline mock of AWS API Gateway + DynamoDB + Cognito",
                    color = AmberPending,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        } else if (!isConfigured) {
            GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(12.dp)) {
                Text(
                    "Production cloud endpoints are unconfigured. Cloud upload and login remain disabled.",
                    color = RedAlert,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (isOperationPending) {
            LiveActivityStrip(
                label = "Syncing encrypted chain with AWS…",
                accentColor = GlacialTeal,
                reduceMotion = reduceMotion
            )
        }

        val cloudPreview = snapshot.reduced.activeRouteEvent?.content?.routeCard?.toCloudRouteV1()
        AnimatedEntry(0, reduceMotion) {
            GlassCard(padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                    Text("Zero-Knowledge Cloud Projection (CloudRouteV1)", style = MaterialTheme.typography.titleSmall, color = IceFrost)
                }
                Text(
                    "• Root consent: ${if (snapshot.mission.cloudConsentForRoot) "Approved" else "Not approved"}\n" +
                        "• Client-encrypted 256-bit AES-GCM (signing key never uploaded)\n" +
                        "• Excluded: emergency contacts, notes, raw coords, check-ins\n" +
                        "• Eligible: \"${cloudPreview?.alias ?: "—"}\", meeting=\"${cloudPreview?.meetingPoint ?: "—"}\", checkpoints=${cloudPreview?.checkpoints?.size ?: 0}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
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

        // Step 1: Recovery Code Generation
        if (!snapshot.mission.isReadOnlyRestored) {
            AnimatedEntry(1, reduceMotion) {
                GlassCard(accentColor = if (step1Done) GreenVerified else GlacialTeal, tintFill = step1Done) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StepBadge(number = 1, done = step1Done, active = !step1Done)
                        Text(
                            text = if (step1Done) "Recovery code verified locally" else "Generate Recovery Code",
                            style = MaterialTheme.typography.titleSmall,
                            color = IceFrost,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (!step1Done) {
                        if (recoverySetup == null) {
                            GradientPrimaryButton(
                                text = "Step 1: Generate Recovery Code (Shown Once)",
                                icon = Icons.Rounded.Key,
                                enabled = snapshot.mission.cloudConsentForRoot,
                                onClick = onStartRecoverySetup
                            )
                        } else {
                            val idx = recoverySetup.challengeGroupIndices
                            StatusPill(label = "FLAG_SECURE · CAPTURE BLOCKED", color = AmberPending, icon = Icons.Rounded.Lock)
                            Text("WRITE THIS RECOVERY CODE DOWN", color = AmberPending, style = MaterialTheme.typography.labelMedium)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF07111B))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = recoverySetup.generatedFormattedCode,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = IceBlue
                                )
                            }
                            Text(
                                "Re-enter groups #${idx[0] + 1}, #${idx[1] + 1}, and #${idx[2] + 1}:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedSlate
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(g0, { g0 = it }, label = { Text("G${idx[0] + 1}") }, singleLine = true, colors = alpineFieldColors(), shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f))
                                OutlinedTextField(g3, { g3 = it }, label = { Text("G${idx[1] + 1}") }, singleLine = true, colors = alpineFieldColors(), shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f))
                                OutlinedTextField(g7, { g7 = it }, label = { Text("G${idx[2] + 1}") }, singleLine = true, colors = alpineFieldColors(), shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f))
                            }
                            recoverySetup.error?.let { Text(it, color = RedAlert, style = MaterialTheme.typography.bodySmall) }
                            GradientPrimaryButton(
                                text = "Confirm & Test Unwrap",
                                icon = Icons.Rounded.VerifiedUser,
                                onClick = { onVerifyGroups(g0, g3, g7) }
                            )
                        }
                    } else {
                        Text("Step 1 complete: Recovery code verified locally ✓", color = GreenVerified, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Step 2: Cognito Sign-In
        AnimatedEntry(2, reduceMotion) {
            GlassCard(accentColor = if (step2Done) GreenVerified else if (step1Done) GlacialTeal else null, tintFill = step2Done) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        StepBadge(number = 2, done = step2Done, active = step1Done && !step2Done)
                        Text(
                            text = if (step2Done) "Cognito Authenticated" else "Account Sign-In (PKCE)",
                            style = MaterialTheme.typography.titleSmall,
                            color = IceFrost,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (step2Done) {
                        TextButton(onClick = onSignOut) {
                            Icon(Icons.Rounded.Logout, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                            Text(" Sign out", color = IceBlue)
                        }
                    }
                }
                if (authSession == null) {
                    SecondaryGlassButton(
                        text = if (isLocalTestAdapter) "Step 2: Sign In (LOCAL TEST Subject)" else "Step 2: Sign In via Cognito PKCE",
                        icon = Icons.Rounded.Login,
                        enabled = isConfigured,
                        accentColor = GlacialTeal,
                        onClick = onSignIn
                    )
                } else {
                    Text("Signed in: ${authSession.subjectId}", color = GreenVerified, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Step 3: Enable & Upload
        if (!snapshot.mission.isReadOnlyRestored) {
            AnimatedEntry(3, reduceMotion) {
                GlassCard(accentColor = if (step3Done) GreenVerified else if (step2Done) GlacialTeal else null, tintFill = step3Done) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StepBadge(number = 3, done = step3Done, active = step1Done && step2Done && !step3Done)
                        Text(
                            text = if (step3Done) "Encrypted Chain Uploaded" else "Upload Encrypted Backup",
                            style = MaterialTheme.typography.titleSmall,
                            color = IceFrost,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    GradientPrimaryButton(
                        text = "Step 3: Enable Sync & Upload Encrypted Chain",
                        icon = Icons.Rounded.CloudUpload,
                        enabled = isConfigured && authSession != null && snapshot.mission.cloudRecoveryVerified && snapshot.mission.cloudConsentForRoot,
                        onClick = onEnableAndSync
                    )
                }
            }
        }

        // Cloud State & Deletion Card
        AnimatedEntry(4, reduceMotion) {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(
                        imageVector = if (step3Done) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = if (step3Done) GreenVerified else MutedSlate,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Cloud State & Purge Control", style = MaterialTheme.typography.titleSmall, color = IceFrost)
                }
                DetailRow("Cloud State", "${snapshot.mission.cloudState.name} · Gen ${snapshot.mission.cloudGeneration}")
                DetailRow("Uploaded Count", "${snapshot.mission.cloudEventCount}")
                DetailRow("Head Hash", snapshot.mission.cloudHeadHash?.take(14) ?: "None")
                snapshot.mission.lastCloudError?.let {
                    Text("Last error: $it", color = RedAlert, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryGlassButton(
                        text = "Delete Cloud",
                        icon = Icons.Rounded.DeleteForever,
                        enabled = isConfigured && authSession != null && snapshot.mission.cloudRegistered,
                        accentColor = RedAlert,
                        minHeight = 46.dp,
                        modifier = Modifier.weight(1f),
                        onClick = onDeleteCloud
                    )
                    SecondaryGlassButton(
                        text = "Poll Cleanup",
                        icon = Icons.Rounded.Refresh,
                        enabled = isConfigured && authSession != null,
                        accentColor = IceBlue,
                        minHeight = 46.dp,
                        modifier = Modifier.weight(1f),
                        onClick = onCheckDeletionStatus
                    )
                }
                SecondaryGlassButton(
                    text = "Lost Signing Key? Request Verified Erasure Review",
                    accentColor = AmberPending,
                    enabled = isConfigured && authSession != null,
                    minHeight = 44.dp,
                    onClick = onRequestLostKeyErasure
                )
                erasureInfo?.let { Text(it, color = AmberPending, style = MaterialTheme.typography.bodySmall) }
            }
        }

        cloudMessage?.let {
            LiveActivityStrip(label = it, accentColor = IceBlue, reduceMotion = reduceMotion)
        }

        if (mockFaultControl != null) {
            GlassCard(accentColor = AmberPending) {
                Text("LOCAL TEST Fault Injection", fontWeight = FontWeight.Bold, color = AmberPending)
                Text("Active fault: $selectedFault", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
                SecondaryGlassButton(
                    text = "Cycle Simulated AWS Fault Mode",
                    accentColor = AmberPending,
                    onClick = { selectedFault = mockFaultControl.cycleFaultMode() }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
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
    onBack: () -> Unit,
    isOperationPending: Boolean = false,
    reduceMotion: Boolean = false
) {
    var selectedMissionId by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var showCode by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(
            title = "Cloud Recovery",
            onBack = onBack,
            trailing = {
                StatusPill(label = "FLAG_SECURE", color = AmberPending, icon = Icons.Rounded.Lock)
            }
        )

        Text(
            "Restores eligible route revisions in permanent READ-ONLY mode. Requires creator account, internet, recovery code, and unexpired cloud backup.",
            style = MaterialTheme.typography.bodySmall,
            color = MutedSlate
        )
        if (isLocalTestAdapter) {
            StatusPill(label = "LOCAL TEST ADAPTER", color = AmberPending, reduceMotion = reduceMotion)
        }
        if (isOperationPending) {
            LiveActivityStrip(label = "Contacting AWS recovery endpoint…", accentColor = GlacialTeal, reduceMotion = reduceMotion)
        }

        if (authSession == null) {
            GradientPrimaryButton(
                text = if (isConfigured) "Sign In to Discover Backups" else "Cloud Disabled (Unconfigured)",
                icon = Icons.Rounded.Login,
                enabled = isConfigured,
                onClick = onSignIn
            )
        } else {
            GradientPrimaryButton(
                text = "Discover My Missions (${authSession.subjectId})",
                icon = Icons.Rounded.Search,
                onClick = onDiscover
            )
        }

        discoveredMissions.forEach { item ->
            val selected = selectedMissionId == item.missionId
            GlassCard(
                onClick = { selectedMissionId = item.missionId },
                accentColor = if (selected) GlacialTeal else IceBlue,
                tintFill = selected,
                padding = PaddingValues(13.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mission ${item.missionId.take(12)}…", fontWeight = FontWeight.Bold, color = IceFrost)
                    StatusPill(label = item.state, color = if (item.backupAvailable) GreenVerified else AmberPending)
                }
                Text("Backup available: ${item.backupAvailable} · Recovery v${item.recoveryVersion}", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
            }
        }

        GlassCard {
            OutlinedTextField(
                value = selectedMissionId,
                onValueChange = { selectedMissionId = it.trim() },
                label = { Text("Mission UUID") },
                singleLine = true,
                colors = alpineFieldColors(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = codeInput,
                onValueChange = { codeInput = it },
                label = { Text("Recovery Code (8x4 + 2 checksum)") },
                singleLine = true,
                visualTransformation = if (showCode) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { showCode = !showCode }) {
                        Text(if (showCode) "Hide" else "Show", color = IceBlue)
                    }
                },
                colors = alpineFieldColors(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            GradientPrimaryButton(
                text = "Verify & Restore Read-Only Route",
                icon = Icons.Rounded.CloudDownload,
                enabled = isConfigured && authSession != null && selectedMissionId.isNotBlank() && codeInput.isNotBlank(),
                onClick = { onRestore(selectedMissionId, codeInput) }
            )
        }

        cloudMessage?.let {
            LiveActivityStrip(label = it, accentColor = IceBlue, reduceMotion = reduceMotion)
        }
        lastRestore?.takeIf { it.hasRootRoute }?.let { res ->
            SecondaryGlassButton(
                text = "Open Restored Read-Only Route →",
                icon = Icons.Rounded.Lock,
                accentColor = GreenVerified,
                onClick = { onOpenRestoredMission(res.missionId) }
            )
        }
    }
}

@Composable
fun RestoredMissionViewScreen(
    snapshot: RestoredMissionSnapshot,
    onDeleteRestored: () -> Unit,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    val latest = snapshot.latestRevision
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(
            title = "Restored Backup",
            onBack = onBack,
            trailing = {
                StatusPill(label = "READ ONLY", color = IceBlue, icon = Icons.Rounded.Lock)
            }
        )

        GlassCard(accentColor = IceBlue, tintFill = true, padding = PaddingValues(12.dp)) {
            Text(
                text = "ISOLATED READ-ONLY RESTORED BACKUP · No signing, editing, or peer replication rights",
                color = IceBlue,
                style = MaterialTheme.typography.labelMedium
            )
        }
        if (snapshot.isExpired) {
            GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(12.dp)) {
                Text("Warning: This restored backup has reached its expiry timestamp.", color = RedAlert, fontWeight = FontWeight.Bold)
            }
        }
        if (latest == null) {
            Text("No verified route revision present in restored backup.", color = RedAlert)
        } else {
            val route = latest.route
            val tz = runCatching { ZoneId.of(route.returnTimeZoneId) }.getOrElse { ZoneId.systemDefault() }
            val localStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z")
                .withZone(tz)
                .format(Instant.ofEpochSecond(route.returnTimeEpochS))
            AnimatedEntry(0, reduceMotion) {
                GlassCard(accentColor = GlacialTeal) {
                    Text(route.alias, style = MaterialTheme.typography.headlineSmall, color = IceFrost)
                    StatusPill(label = "REV #${latest.revision} · CLOUD SEQ ${latest.cloudSeq}", color = GlacialTeal)
                    Spacer(Modifier.height(2.dp))
                    Text("Meeting Point", style = MaterialTheme.typography.labelSmall, color = MutedSlate)
                    Text(route.meetingPoint, style = MaterialTheme.typography.titleLarge, color = IceFrost)
                    Text("Target Return: $localStr", style = MaterialTheme.typography.bodySmall, color = IceBlue)
                    Spacer(Modifier.height(4.dp))
                    Text("CHECKPOINTS", style = MaterialTheme.typography.labelSmall, color = GlacialTeal)
                    route.checkpoints.forEachIndexed { idx, cp ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(IceBlue.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${idx + 1}", style = MaterialTheme.typography.labelSmall, color = IceBlue)
                            }
                            Text(cp, style = MaterialTheme.typography.bodyLarge, color = IceFrost)
                        }
                    }
                    Text(
                        "Origin Key: ${snapshot.mission.creatorKeyId.take(16)}… · Chain Complete: ${snapshot.mission.isCompleteChain}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSlate
                    )
                }
            }
        }
        SecondaryGlassButton(
            text = "Remove Local Restored Copy",
            icon = Icons.Rounded.DeleteForever,
            accentColor = RedAlert,
            onClick = onDeleteRestored
        )
    }
}

@Composable
fun PrivacyAndEndScreen(
    snapshot: MissionSnapshot,
    onTogglePause: () -> Unit,
    onCloseMission: () -> Unit,
    onDeleteLocal: () -> Unit,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Privacy & End Mission", onBack = onBack)

        AnimatedEntry(0, reduceMotion) {
            GlassCard {
                Text("Enrolled Members (${snapshot.roster.size})", style = MaterialTheme.typography.titleSmall, color = IceFrost)
                snapshot.roster.forEach { m ->
                    Text("• ${m.alias} (${m.deviceKeyId.take(12)}…)", style = MaterialTheme.typography.bodyMedium, color = IceFrost)
                }
                Text(
                    "Leaving or deleting removes keys and data on this phone, but cannot remotely erase copies already stored by trusted peers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberPending
                )
            }
        }

        SecondaryGlassButton(
            text = if (snapshot.mission.state.name == "PAUSED") "Resume Sharing" else "Pause Sharing",
            icon = if (snapshot.mission.state.name == "PAUSED") Icons.Rounded.PlayCircle else Icons.Rounded.PauseCircle,
            accentColor = AmberPending,
            onClick = onTogglePause
        )

        SecondaryGlassButton(
            text = "Close Mission (Freeze New Edits)",
            icon = Icons.Rounded.Lock,
            accentColor = IceBlue,
            onClick = onCloseMission
        )

        GlassCard(accentColor = RedAlert, tintFill = true) {
            SwitchOptionCard(
                checked = confirmDelete,
                onCheckedChange = { confirmDelete = it },
                title = "Confirm permanent deletion",
                subtitle = "Removes local keys and encrypted mission DB on this device.",
                icon = Icons.Rounded.WarningAmber,
                accentColor = RedAlert
            )
            GradientPrimaryButton(
                text = "Delete Local Mission Data",
                icon = Icons.Rounded.DeleteForever,
                enabled = confirmDelete,
                accentStart = RedAlert,
                accentEnd = Color(0xFFFCA5A5),
                textColor = Color(0xFF280505),
                onClick = onDeleteLocal
            )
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
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Alias & Accessibility", onBack = onBack)

        GlassCard {
            OutlinedTextField(
                value = alias,
                onValueChange = { if (it.length <= Limits.MISSION_ALIAS_MAX_CHARS) alias = it },
                label = { Text("Display Alias (pseudonym allowed)") },
                singleLine = true,
                colors = alpineFieldColors(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        SwitchOptionCard(
            checked = highContrast,
            onCheckedChange = { highContrast = it },
            title = "High-contrast winter color mode",
            subtitle = "Pure black background with boosted text contrast for snow glare.",
            icon = Icons.Rounded.Contrast,
            accentColor = IceBlue
        )

        SwitchOptionCard(
            checked = reduceMotion,
            onCheckedChange = { reduceMotion = it },
            title = "Static fallback (reduce motion)",
            subtitle = "Replaces sonar rings and transitions with calm static indicators.",
            icon = Icons.Rounded.MotionPhotosOff,
            accentColor = GlacialTeal
        )

        GradientPrimaryButton(
            text = "Save Settings",
            icon = Icons.Rounded.VerifiedUser,
            onClick = { onSave(alias, highContrast, reduceMotion) }
        )
    }
}
