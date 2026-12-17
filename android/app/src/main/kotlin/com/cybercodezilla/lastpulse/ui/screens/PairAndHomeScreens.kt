package com.cybercodezilla.lastpulse.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cybercodezilla.lastpulse.data.MissionSnapshot
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ProtectionLevel
import com.cybercodezilla.lastpulse.domain.RoleRecommendation
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.transport.PendingHostApproval
import com.cybercodezilla.lastpulse.transport.PendingPeerVerification
import com.cybercodezilla.lastpulse.transport.TransportAvailability
import com.cybercodezilla.lastpulse.ui.AppScreen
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
fun PairScreen(
    isHostingModeDefault: Boolean,
    availability: TransportAvailability,
    pendingVerifications: List<PendingPeerVerification>,
    pendingHostApprovals: List<PendingHostApproval>,
    connectedCount: Int,
    onRequestPermissions: () -> Unit,
    onStartHost: (Boolean) -> Unit,
    onStartJoin: () -> Unit,
    onConfirmDigits: (String) -> Unit,
    onRejectDigits: (String) -> Unit,
    onApprovePeer: (String) -> Unit,
    onDeclinePeer: (String) -> Unit,
    onContinueLocalOnly: () -> Unit
) {
    var shareHistory by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Verify Nearby Member",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = NavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Consent summary: Approved group members can read shared route cards and check-ins. " +
                    "You cannot remotely erase copies they have already received.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(12.dp)
            )
        }

        when (availability) {
            TransportAvailability.PERMISSION_REQUIRED -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmberPending.copy(alpha = 0.16f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Nearby permissions needed for Bluetooth/Wi-Fi peer sync.",
                            color = AmberPending,
                            fontWeight = FontWeight.SemiBold
                        )
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Grant Nearby Permissions")
                        }
                    }
                }
            }
            TransportAvailability.UNAVAILABLE_NO_GMS -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = RedAlert.copy(alpha = 0.16f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Google Play services Nearby unavailable on this phone. Local-only route mode remains usable.",
                        color = RedAlert,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            else -> Unit
        }

        if (isHostingModeDefault) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = shareHistory, onCheckedChange = { shareHistory = it })
                Text("Share prior mission history with joining member (default off)")
            }
            Button(
                onClick = { onStartHost(shareHistory) },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
            ) {
                Text("Start Hosting Nearby (P2P_POINT_TO_POINT)")
            }
        } else {
            Button(
                onClick = onStartJoin,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
            ) {
                Text("Search for Nearby Host")
            }
        }

        pendingVerifications.forEach { pv ->
            Card(
                colors = CardDefaults.cardColors(containerColor = AmberPending.copy(alpha = 0.18f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Compare Connection Code In Person",
                        fontWeight = FontWeight.Bold,
                        color = AmberPending
                    )
                    Text(
                        text = pv.authenticationDigits,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text("Peer: ${pv.opaqueAdvertAlias}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onConfirmDigits(pv.endpointId) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Codes Match") }
                        OutlinedButton(
                            onClick = { onRejectDigits(pv.endpointId) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Decline") }
                    }
                }
            }
        }

        pendingHostApprovals.forEach { req ->
            Card(
                colors = CardDefaults.cardColors(containerColor = NavyCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Approve Peer Identity & Lock Roster?", fontWeight = FontWeight.Bold, color = IceBlue)
                    Text("Alias: ${req.peerAlias}")
                    Text("Key ID: ${req.peerKeyId.take(16)}…")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onApprovePeer(req.endpointId) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Enroll & Send Route") }
                        OutlinedButton(
                            onClick = { onDeclinePeer(req.endpointId) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Decline") }
                    }
                }
            }
        }

        Text("Connected authenticated endpoints: $connectedCount", color = MutedSlate)

        OutlinedButton(
            onClick = onContinueLocalOnly,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Go to Mission Home")
        }
    }
}

@Composable
fun MissionHomeScreen(
    snapshot: MissionSnapshot,
    observation: ColdObservation,
    roleRecommendation: RoleRecommendation,
    isOperationPending: Boolean,
    isLocalTestCloud: Boolean,
    isCloudConfigured: Boolean,
    reduceMotion: Boolean,
    banner: String?,
    onOpenRoute: () -> Unit,
    onVerifyCopy: () -> Unit,
    onEditRoute: () -> Unit,
    onNavigate: (AppScreen) -> Unit,
    onBackToMissions: () -> Unit
) {
    val truth = snapshot.reduced.protectionTruth
    val routeCard = snapshot.reduced.activeRouteEvent?.content?.routeCard
    val isVerified = truth.level == ProtectionLevel.PEER_VERIFIED_ONE ||
        truth.level == ProtectionLevel.PEER_VERIFIED_MULTI
    val statusColor = if (isVerified) GreenVerified else AmberPending

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (observation.isSynthetic) {
            Surface(color = AmberPending.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "SYNTHETIC COLD REPLAY ACTIVE — isolated from real peers & cloud",
                    color = AmberPending,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        if (snapshot.mission.isReadOnlyRestored) {
            Surface(color = IceBlue.copy(alpha = 0.18f), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "READ-ONLY RESTORED MISSION — no signing or peer writes permitted",
                    color = IceBlue,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        if (snapshot.clockUncertain) {
            Surface(color = RedAlert.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Device clock moved backward — expiry uncertain; transfers halted",
                    color = RedAlert,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        if (snapshot.reduced.conflictingRouteHeads.isNotEmpty()) {
            Surface(color = RedAlert.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "REVIEW REQUIRED: ${snapshot.reduced.conflictingRouteHeads.size} conflicting route heads. No automatic LWW merge.",
                    color = RedAlert,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // Top Revision Chip + Mission Title
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(color = NavyCard, shape = MaterialTheme.shapes.small) {
                Text(
                    text = "Rev #${truth.currentRevisionNumber} · ${snapshot.mission.state.name}",
                    color = IceBlue,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            TextButton(onClick = onBackToMissions, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text("Missions")
            }
        }

        // 1. Which return point is current?
        Card(
            colors = CardDefaults.cardColors(containerColor = NavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = routeCard?.alias ?: "No route card available",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Return point: ${routeCard?.meetingPoint ?: "—"}",
                    style = MaterialTheme.typography.bodyLarge
                )
                if (routeCard != null) {
                    val tz = runCatching { ZoneId.of(routeCard.returnTimeZoneId) }.getOrElse { ZoneId.systemDefault() }
                    val localStr = DateTimeFormatter.ofPattern("HH:mm z (MMM dd)")
                        .withZone(tz)
                        .format(Instant.ofEpochSecond(routeCard.returnTimeEpochS))
                    val utcStr = DateTimeFormatter.ofPattern("HH:mm 'UTC'")
                        .withZone(ZoneId.of("UTC"))
                        .format(Instant.ofEpochSecond(routeCard.returnTimeEpochS))
                    Text(
                        text = "Return target: $localStr · $utcStr",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IceBlue
                    )
                }
            }
        }

        // 2. Who has the exact copy? (Green ONLY when durable receipt arrives for current revision)
        Card(
            colors = CardDefaults.cardColors(containerColor = statusColor.copy(alpha = 0.14f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = truth.headline,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
                Text(text = truth.caveat, style = MaterialTheme.typography.bodySmall)
                if (isOperationPending) {
                    if (reduceMotion) {
                        Text("Sync operation pending…", color = AmberPending)
                    } else {
                        val pulse by rememberInfiniteTransition(label = "pending").animateFloat(
                            initialValue = 0.4f,
                            targetValue = 1.0f,
                            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
                            label = "alpha"
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().alpha(pulse))
                    }
                }
            }
        }

        // 3. Why is a different phone suggested?
        Card(
            colors = CardDefaults.cardColors(containerColor = NavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = roleRecommendation.headline,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Local CSI: ${observation.csiScore ?: "Unknown"} (${observation.state.name}, quality ${observation.quality.name}) · ${roleRecommendation.reasonCodes.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
            }
        }

        banner?.let {
            Text(it, color = IceBlue, fontWeight = FontWeight.Medium)
        }

        // Large glove-friendly primary actions (no scrolling needed to reach them)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onOpenRoute,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 56.dp)
            ) {
                Text("Open route", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onVerifyCopy,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 56.dp)
            ) {
                Text("Verify copy", fontWeight = FontWeight.Bold)
            }
        }

        // Secondary navigation panels
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onNavigate(AppScreen.DEVICE_PANEL) },
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
            ) { Text("Cold / Device") }
            OutlinedButton(
                onClick = { onNavigate(AppScreen.ROLE_PANEL) },
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
            ) { Text("Roles") }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onNavigate(AppScreen.CHECK_IN) },
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
            ) { Text("Check-In") }
            OutlinedButton(
                onClick = { onNavigate(AppScreen.PAIR) },
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
            ) { Text("Peers / Pair") }
        }
        if (!snapshot.mission.isReadOnlyRestored &&
            snapshot.mission.creatorKeyId == snapshot.localIdentity.deviceKeyId
        ) {
            OutlinedButton(
                onClick = onEditRoute,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Edit Route Card (New Revision)")
            }
        }

        // Clearly separated optional Cloud Area
        Card(
            colors = CardDefaults.cardColors(containerColor = NavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isLocalTestCloud) "Optional Cloud Backup · LOCAL TEST"
                    else if (isCloudConfigured) "Optional Cloud Backup"
                    else "Optional Cloud Backup (Disabled — Unconfigured)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = AmberPending
                )
                Text(
                    text = "Cloud state: ${snapshot.mission.cloudState.name} · Stored revisions: ${snapshot.cloudReceipts.size}",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { onNavigate(AppScreen.CLOUD_SETTINGS) },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cloud Backup Settings & Recovery Setup")
                }
            }
        }

        OutlinedButton(
            onClick = { onNavigate(AppScreen.PRIVACY_AND_END) },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = RedAlert),
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Privacy, Pause & End Mission")
        }
    }
}

@Composable
fun RouteDetailScreen(
    snapshot: MissionSnapshot,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val ev = snapshot.reduced.activeRouteEvent
    val card = ev?.content?.routeCard

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = onBack,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
        ) {
            Text("← Back to Mission Home")
        }

        if (card == null) {
            Text("No verified route card present on this device.", color = RedAlert)
            return
        }

        Text(
            text = card.alias,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Revision #${ev.content.revisionNumber ?: 1} · Hash ${ev.envelopeHash.take(12)}…",
            color = IceBlue
        )

        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Meeting / Return Point", color = MutedSlate, style = MaterialTheme.typography.labelMedium)
                Text(card.meetingPoint, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Checkpoints", color = MutedSlate, style = MaterialTheme.typography.labelMedium)
                if (card.checkpoints.isEmpty()) {
                    Text("None listed")
                } else {
                    card.checkpoints.forEachIndexed { idx, cp ->
                        Text("${idx + 1}. $cp", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }

        if (card.notes.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Notes", color = MutedSlate, style = MaterialTheme.typography.labelMedium)
                    Text(card.notes, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        if (card.emergencyContactValue.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = NavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Shared Contact (Manual Action Only — No Auto SOS)", color = AmberPending)
                    Text("${card.emergencyContactLabel}: ${card.emergencyContactValue}", fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = {
                            val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${card.emergencyContactValue}"))
                            context.startActivity(dial)
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Open System Dialer")
                    }
                }
            }
        }
    }
}
