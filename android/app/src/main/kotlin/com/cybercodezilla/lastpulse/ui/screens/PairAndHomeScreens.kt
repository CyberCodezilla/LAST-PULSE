package com.cybercodezilla.lastpulse.ui.screens

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cybercodezilla.lastpulse.data.MissionSnapshot
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ProtectionLevel
import com.cybercodezilla.lastpulse.domain.RoleRecommendation
import com.cybercodezilla.lastpulse.transport.PendingHostApproval
import com.cybercodezilla.lastpulse.transport.PendingPeerVerification
import com.cybercodezilla.lastpulse.transport.TransportAvailability
import com.cybercodezilla.lastpulse.ui.AppScreen
import com.cybercodezilla.lastpulse.ui.components.AnimatedEntry
import com.cybercodezilla.lastpulse.ui.components.GlassCard
import com.cybercodezilla.lastpulse.ui.components.GradientPrimaryButton
import com.cybercodezilla.lastpulse.ui.components.LiveActivityStrip
import com.cybercodezilla.lastpulse.ui.components.RadarBeacon
import com.cybercodezilla.lastpulse.ui.components.RadioStatusChip
import com.cybercodezilla.lastpulse.ui.components.SecondaryGlassButton
import com.cybercodezilla.lastpulse.ui.components.StatusPill
import com.cybercodezilla.lastpulse.ui.components.SwitchOptionCard
import com.cybercodezilla.lastpulse.ui.components.TopNavBar
import com.cybercodezilla.lastpulse.ui.theme.AmberPending
import com.cybercodezilla.lastpulse.ui.theme.GlacialTeal
import com.cybercodezilla.lastpulse.ui.theme.GreenVerified
import com.cybercodezilla.lastpulse.ui.theme.HairlineIce
import com.cybercodezilla.lastpulse.ui.theme.IceBlue
import com.cybercodezilla.lastpulse.ui.theme.IceFrost
import com.cybercodezilla.lastpulse.ui.theme.MutedSlate
import com.cybercodezilla.lastpulse.ui.theme.NavyCard
import com.cybercodezilla.lastpulse.ui.theme.NavyCardElevated
import com.cybercodezilla.lastpulse.ui.theme.RedAlert
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class RadioSnapshot(val btOn: Boolean, val wifiOn: Boolean, val locOn: Boolean)

private fun readRadioSnapshot(context: Context): RadioSnapshot {
    val btOn = runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        mgr?.adapter?.isEnabled == true
    }.getOrDefault(false)
    val wifiOn = runCatching {
        val mgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        mgr?.isWifiEnabled == true
    }.getOrDefault(false)
    val locOn = runCatching {
        val mgr = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        mgr?.isLocationEnabled == true
    }.getOrDefault(false)
    return RadioSnapshot(btOn = btOn, wifiOn = wifiOn, locOn = locOn)
}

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
    onContinueLocalOnly: () -> Unit,
    statusMessage: String? = null,
    transportError: String? = null,
    pairMode: String = "IDLE",
    reduceMotion: Boolean = false
) {
    val context = LocalContext.current
    var shareHistory by remember { mutableStateOf(false) }
    var radios by remember { mutableStateOf(readRadioSnapshot(context)) }

    // Keep live hardware radio chips synchronized while user toggles Quick Settings
    LaunchedEffect(Unit) {
        while (true) {
            radios = readRadioSnapshot(context)
            delay(1800L)
        }
    }

    val isActiveRadar = pairMode == "HOSTING" || pairMode == "SEARCHING"
    val radarAccent = when {
        connectedCount > 0 -> GreenVerified
        !radios.btOn -> AmberPending
        pairMode == "HOSTING" -> GlacialTeal
        pairMode == "SEARCHING" -> IceBlue
        else -> IceBlue
    }
    val radarTitle = when {
        connectedCount > 0 -> "Peer Link Authenticated"
        pairMode == "HOSTING" -> "Broadcasting Nearby Host…"
        pairMode == "SEARCHING" -> "Scanning for Nearby Host…"
        isHostingModeDefault -> "Ready to Host Offline"
        else -> "Ready to Join Offline"
    }
    val radarSub = when {
        connectedCount > 0 -> "$connectedCount encrypted endpoint(s) active"
        !radios.btOn -> "Turn ON Bluetooth in Quick Settings to discover peers"
        pairMode == "HOSTING" -> "Bluetooth & Wi-Fi Direct active — waiting for companion"
        pairMode == "SEARCHING" -> "Hold both phones within ~30 cm and wait a few seconds"
        else -> "No internet or router required · P2P_POINT_TO_POINT"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(
            title = "Verify Nearby Member",
            onBack = onContinueLocalOnly,
            trailing = {
                StatusPill(
                    label = when {
                        connectedCount > 0 -> "LINKED ($connectedCount)"
                        pairMode == "HOSTING" -> "HOSTING"
                        pairMode == "SEARCHING" -> "SEARCHING"
                        else -> "OFFLINE"
                    },
                    color = radarAccent,
                    pulsing = isActiveRadar || connectedCount > 0,
                    reduceMotion = reduceMotion
                )
            }
        )

        // Live hardware radio readiness bar
        AnimatedEntry(0, reduceMotion) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RadioStatusChip("BT", radios.btOn, Icons.Rounded.Bluetooth, Modifier.weight(1f), reduceMotion)
                RadioStatusChip("Wi-Fi", radios.wifiOn, Icons.Rounded.Wifi, Modifier.weight(1f), reduceMotion)
                RadioStatusChip("GPS", radios.locOn, Icons.Rounded.LocationOn, Modifier.weight(1f), reduceMotion)
            }
        }

        // Immediate visible alert if Bluetooth or Location is turned off
        if (!radios.btOn) {
            GlassCard(accentColor = AmberPending, tintFill = true, padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberPending, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Bluetooth is OFF. Pull down Quick Settings and turn Bluetooth ON (keep Airplane Mode ON & Wi-Fi disconnected).",
                        style = MaterialTheme.typography.bodySmall,
                        color = IceFrost,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Animated Sonar Radar centerpiece
        AnimatedEntry(1, reduceMotion) {
            GlassCard(
                accentColor = if (isActiveRadar || connectedCount > 0) radarAccent else null,
                tintFill = isActiveRadar || connectedCount > 0,
                padding = PaddingValues(vertical = 18.dp, horizontal = 14.dp)
            ) {
                RadarBeacon(
                    isActive = isActiveRadar,
                    title = radarTitle,
                    subtitle = radarSub,
                    icon = if (isHostingModeDefault) Icons.Rounded.WifiTethering else Icons.Rounded.BluetoothSearching,
                    accentColor = radarAccent,
                    reduceMotion = reduceMotion
                )
                if (isActiveRadar && !statusMessage.isNullOrBlank()) {
                    LiveActivityStrip(
                        label = statusMessage,
                        accentColor = radarAccent,
                        reduceMotion = reduceMotion
                    )
                }
            }
        }

        // Surface real Nearby error immediately instead of failing silently!
        if (!transportError.isNullOrBlank()) {
            GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = RedAlert, modifier = Modifier.size(19.dp))
                    Text(
                        text = "Nearby error: $transportError",
                        color = RedAlert,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        when (availability) {
            TransportAvailability.PERMISSION_REQUIRED -> {
                GlassCard(accentColor = AmberPending, tintFill = true, padding = PaddingValues(14.dp)) {
                    Text(
                        "Nearby permissions are needed for Bluetooth / Wi-Fi Direct peer sync.",
                        color = AmberPending,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    GradientPrimaryButton(
                        text = "Grant Nearby Permissions",
                        icon = Icons.Rounded.VerifiedUser,
                        accentStart = AmberPending,
                        accentEnd = Color(0xFFFDE68A),
                        onClick = onRequestPermissions
                    )
                }
            }
            TransportAvailability.UNAVAILABLE_NO_GMS -> {
                GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(14.dp)) {
                    Text(
                        "Google Play services Nearby unavailable on this phone. Local-only route mode remains usable.",
                        color = RedAlert,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            else -> Unit
        }

        if (isHostingModeDefault) {
            SwitchOptionCard(
                checked = shareHistory,
                onCheckedChange = { shareHistory = it },
                title = "Share prior mission history with joining member (default off)",
                subtitle = "Keep off to share only the current route revision.",
                icon = Icons.Rounded.History,
                accentColor = GlacialTeal
            )
            GradientPrimaryButton(
                text = "Start Hosting Nearby (P2P_POINT_TO_POINT)",
                icon = Icons.Rounded.WifiTethering,
                onClick = { onStartHost(shareHistory) }
            )
        } else {
            GradientPrimaryButton(
                text = "Search for Nearby Host",
                icon = Icons.Rounded.Radar,
                onClick = onStartJoin
            )
        }

        // In-person verification code card
        pendingVerifications.forEach { pv ->
            GlassCard(accentColor = AmberPending, tintFill = true, padding = PaddingValues(16.dp)) {
                Text(
                    "Compare Connection Code In Person",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AmberPending
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0A1420))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = pv.authenticationDigits,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 30.sp,
                        letterSpacing = 5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = IceFrost
                    )
                }
                Text("Peer: ${pv.opaqueAdvertAlias}", style = MaterialTheme.typography.bodySmall, color = MutedSlate)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GradientPrimaryButton(
                        text = "Codes Match",
                        icon = Icons.Rounded.CheckCircle,
                        accentStart = GreenVerified,
                        accentEnd = GlacialTeal,
                        modifier = Modifier.weight(1.3f),
                        minHeight = 48.dp,
                        onClick = { onConfirmDigits(pv.endpointId) }
                    )
                    SecondaryGlassButton(
                        text = "Decline",
                        accentColor = RedAlert,
                        modifier = Modifier.weight(0.9f),
                        minHeight = 48.dp,
                        onClick = { onRejectDigits(pv.endpointId) }
                    )
                }
            }
        }

        // Host enrollment approval card
        pendingHostApprovals.forEach { req ->
            GlassCard(accentColor = GlacialTeal, tintFill = true, padding = PaddingValues(16.dp)) {
                Text(
                    "Approve Peer Identity & Lock Roster?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = GlacialTeal
                )
                Text("Alias: ${req.peerAlias}", style = MaterialTheme.typography.bodyMedium, color = IceFrost)
                Text("Key ID: ${req.peerKeyId.take(16)}…", style = MaterialTheme.typography.labelMedium, color = MutedSlate)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GradientPrimaryButton(
                        text = "Enroll & Send Route",
                        icon = Icons.Rounded.VerifiedUser,
                        modifier = Modifier.weight(1.4f),
                        minHeight = 48.dp,
                        onClick = { onApprovePeer(req.endpointId) }
                    )
                    SecondaryGlassButton(
                        text = "Decline",
                        accentColor = RedAlert,
                        modifier = Modifier.weight(0.8f),
                        minHeight = 48.dp,
                        onClick = { onDeclinePeer(req.endpointId) }
                    )
                }
            }
        }

        GlassCard(padding = PaddingValues(12.dp)) {
            Text(
                text = "Approved group members can read shared route cards and check-ins. Copies already received on a peer phone cannot be erased remotely.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedSlate
            )
            Text(
                text = "Connected authenticated endpoints: $connectedCount",
                style = MaterialTheme.typography.labelMedium,
                color = if (connectedCount > 0) GreenVerified else MutedSlate
            )
        }

        SecondaryGlassButton(
            text = "Go to Mission Home",
            accentColor = IceBlue,
            onClick = onContinueLocalOnly
        )
        Spacer(Modifier.height(8.dp))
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
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = "REV #${truth.currentRevisionNumber} · ${snapshot.mission.state.name}",
                color = if (isVerified) GlacialTeal else IceBlue,
                pulsing = isOperationPending,
                reduceMotion = reduceMotion
            )
            TextButton(onClick = onBackToMissions, modifier = Modifier.defaultMinSize(minHeight = 44.dp)) {
                Text("Missions", color = IceBlue, fontWeight = FontWeight.SemiBold)
            }
        }

        if (observation.isSynthetic) {
            GlassCard(accentColor = AmberPending, tintFill = true, padding = PaddingValues(11.dp)) {
                Text(
                    "SYNTHETIC COLD REPLAY ACTIVE — isolated from real peers & cloud",
                    color = AmberPending,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        if (snapshot.mission.isReadOnlyRestored) {
            GlassCard(accentColor = IceBlue, tintFill = true, padding = PaddingValues(11.dp)) {
                Text(
                    "READ-ONLY RESTORED MISSION — no signing or peer writes permitted",
                    color = IceBlue,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        if (snapshot.clockUncertain) {
            GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(11.dp)) {
                Text(
                    "Device clock moved backward — expiry uncertain; transfers halted",
                    color = RedAlert,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (snapshot.reduced.conflictingRouteHeads.isNotEmpty()) {
            GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(11.dp)) {
                Text(
                    "REVIEW REQUIRED: ${snapshot.reduced.conflictingRouteHeads.size} conflicting route heads. No automatic LWW merge.",
                    color = RedAlert,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Hero Route Card
        AnimatedEntry(0, reduceMotion) {
            GlassCard(accentColor = GlacialTeal, padding = PaddingValues(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Route, contentDescription = null, tint = GlacialTeal, modifier = Modifier.size(18.dp))
                    Text("ACTIVE ROUTE", style = MaterialTheme.typography.labelSmall, color = GlacialTeal)
                }
                Text(
                    text = routeCard?.alias ?: "No route card available",
                    style = MaterialTheme.typography.headlineSmall,
                    color = IceFrost
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Place, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Return point: ${routeCard?.meetingPoint ?: "—"}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = IceFrost
                    )
                }
                if (routeCard != null) {
                    val tz = runCatching { ZoneId.of(routeCard.returnTimeZoneId) }.getOrElse { ZoneId.systemDefault() }
                    val localStr = DateTimeFormatter.ofPattern("HH:mm z (MMM dd)")
                        .withZone(tz)
                        .format(Instant.ofEpochSecond(routeCard.returnTimeEpochS))
                    val utcStr = DateTimeFormatter.ofPattern("HH:mm 'UTC'")
                        .withZone(ZoneId.of("UTC"))
                        .format(Instant.ofEpochSecond(routeCard.returnTimeEpochS))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MutedSlate, modifier = Modifier.size(15.dp))
                        Text(
                            text = "$localStr · $utcStr",
                            style = MaterialTheme.typography.bodySmall,
                            color = IceBlue
                        )
                    }
                }
            }
        }

        // Copy Protection & Receipt Status Card
        AnimatedEntry(1, reduceMotion) {
            GlassCard(accentColor = statusColor, tintFill = true, padding = PaddingValues(15.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (isVerified) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(21.dp)
                        )
                        Text(
                            text = truth.headline,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    }
                    StatusPill(
                        label = if (isVerified) "VERIFIED" else "PENDING",
                        color = statusColor,
                        pulsing = !isVerified || isOperationPending,
                        reduceMotion = reduceMotion
                    )
                }
                Text(text = truth.caveat, style = MaterialTheme.typography.bodySmall, color = IceFrost.copy(alpha = 0.85f))
                if (isOperationPending) {
                    LiveActivityStrip(
                        label = "Background sync / receipt verification running…",
                        accentColor = GlacialTeal,
                        reduceMotion = reduceMotion
                    )
                }
            }
        }

        banner?.let {
            LiveActivityStrip(
                label = it,
                accentColor = IceBlue,
                reduceMotion = reduceMotion
            )
        }

        // Primary glove-friendly actions
        AnimatedEntry(2, reduceMotion) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientPrimaryButton(
                    text = "Open route",
                    icon = Icons.Rounded.Route,
                    modifier = Modifier.weight(1f),
                    minHeight = 56.dp,
                    onClick = onOpenRoute
                )
                SecondaryGlassButton(
                    text = "Verify copy",
                    icon = Icons.Rounded.Security,
                    accentColor = GlacialTeal,
                    modifier = Modifier.weight(1f),
                    minHeight = 56.dp,
                    onClick = onVerifyCopy
                )
            }
        }

        // Cold-Stress & Advisory Role Summary Card
        AnimatedEntry(3, reduceMotion) {
            val csiVal = observation.csiScore
            val csiColor = when {
                csiVal == null -> MutedSlate
                csiVal >= 60 -> AmberPending
                else -> GlacialTeal
            }
            GlassCard(padding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = roleRecommendation.headline,
                        style = MaterialTheme.typography.titleSmall,
                        color = IceFrost,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        label = "CSI ${csiVal ?: "—"}",
                        color = csiColor,
                        reduceMotion = reduceMotion
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color(0xFF1D334A))
                ) {
                    val frac = ((csiVal ?: 0).coerceIn(0, 100)) / 100f
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(frac.coerceAtLeast(0.03f))
                            .height(5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(csiColor)
                    )
                }
                Text(
                    text = "Local: ${observation.state.name} (${observation.quality.name}) · ${roleRecommendation.reasonCodes.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
            }
        }

        // 2x2 Tactile Navigation Tile Grid
        AnimatedEntry(4, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("Cold / Device", Icons.Rounded.AcUnit, IceBlue, Modifier.weight(1f)) { onNavigate(AppScreen.DEVICE_PANEL) }
                    QuickTile("Roles", Icons.Rounded.Groups, GlacialTeal, Modifier.weight(1f)) { onNavigate(AppScreen.ROLE_PANEL) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("Check-In", Icons.Rounded.Message, AmberPending, Modifier.weight(1f)) { onNavigate(AppScreen.CHECK_IN) }
                    QuickTile("Peers / Pair", Icons.Rounded.Radar, GreenVerified, Modifier.weight(1f)) { onNavigate(AppScreen.PAIR) }
                }
            }
        }

        if (!snapshot.mission.isReadOnlyRestored &&
            snapshot.mission.creatorKeyId == snapshot.localIdentity.deviceKeyId
        ) {
            SecondaryGlassButton(
                text = "Edit Route Card (New Revision)",
                icon = Icons.Rounded.Edit,
                accentColor = IceBlue,
                onClick = onEditRoute
            )
        }

        // Optional Cloud Backup Card
        AnimatedEntry(5, reduceMotion) {
            val cloudColor = when {
                snapshot.mission.cloudState.name == "ACTIVE" && snapshot.cloudReceipts.isNotEmpty() -> GreenVerified
                snapshot.mission.cloudState.name == "DELETING" -> RedAlert
                else -> AmberPending
            }
            GlassCard(accentColor = cloudColor, padding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = cloudColor, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (isLocalTestCloud) "Optional Cloud · LOCAL TEST"
                            else if (isCloudConfigured) "Optional Cloud Backup"
                            else "Optional Cloud (Unconfigured)",
                            style = MaterialTheme.typography.titleSmall,
                            color = IceFrost,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    StatusPill(label = snapshot.mission.cloudState.name, color = cloudColor, reduceMotion = reduceMotion)
                }
                Text(
                    text = "Stored revisions: ${snapshot.cloudReceipts.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
                SecondaryGlassButton(
                    text = "Cloud Backup Settings & Recovery Setup",
                    icon = Icons.Rounded.CloudUpload,
                    accentColor = cloudColor,
                    minHeight = 46.dp,
                    onClick = { onNavigate(AppScreen.CLOUD_SETTINGS) }
                )
            }
        }

        SecondaryGlassButton(
            text = "Privacy, Pause & End Mission",
            icon = Icons.Rounded.Shield,
            accentColor = RedAlert,
            minHeight = 46.dp,
            onClick = { onNavigate(AppScreen.PRIVACY_AND_END) }
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun QuickTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = modifier,
        onClick = onClick,
        padding = PaddingValues(horizontal = 12.dp, vertical = 13.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Text(label, style = MaterialTheme.typography.titleSmall, color = IceFrost, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun RouteDetailScreen(
    snapshot: MissionSnapshot,
    onBack: () -> Unit,
    reduceMotion: Boolean = false
) {
    val context = LocalContext.current
    val ev = snapshot.reduced.activeRouteEvent
    val card = ev?.content?.routeCard

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(title = "Route Card", onBack = onBack)

        if (card == null) {
            GlassCard(accentColor = RedAlert, tintFill = true) {
                Text("No verified route card present on this device.", color = RedAlert)
            }
            return
        }

        AnimatedEntry(0, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.alias, style = MaterialTheme.typography.headlineMedium, color = IceFrost)
                StatusPill(
                    label = "REV #${ev.content.revisionNumber ?: 1} · ${ev.envelopeHash.take(12)}…",
                    color = GlacialTeal,
                    reduceMotion = reduceMotion
                )
            }
        }

        AnimatedEntry(1, reduceMotion) {
            GlassCard(accentColor = GlacialTeal, tintFill = true) {
                Text("MEETING / RETURN POINT", color = GlacialTeal, style = MaterialTheme.typography.labelSmall)
                Text(card.meetingPoint, style = MaterialTheme.typography.headlineSmall, color = IceFrost)
            }
        }

        // Field-note style vertical trail timeline
        AnimatedEntry(2, reduceMotion) {
            GlassCard {
                Text("CHECKPOINTS", color = IceBlue, style = MaterialTheme.typography.labelSmall)
                if (card.checkpoints.isEmpty()) {
                    Text("None listed", color = MutedSlate)
                } else {
                    card.checkpoints.forEachIndexed { idx, cp ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(GlacialTeal.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GlacialTeal,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(cp, style = MaterialTheme.typography.bodyLarge, color = IceFrost)
                        }
                    }
                }
            }
        }

        if (card.notes.isNotBlank()) {
            AnimatedEntry(3, reduceMotion) {
                GlassCard {
                    Text("NOTES", color = MutedSlate, style = MaterialTheme.typography.labelSmall)
                    Text(card.notes, style = MaterialTheme.typography.bodyLarge, color = IceFrost)
                }
            }
        }

        if (card.emergencyContactValue.isNotBlank()) {
            AnimatedEntry(4, reduceMotion) {
                GlassCard(accentColor = AmberPending) {
                    Text("Shared Contact (Manual Action Only — No Auto SOS)", color = AmberPending, style = MaterialTheme.typography.labelSmall)
                    Text("${card.emergencyContactLabel}: ${card.emergencyContactValue}", fontWeight = FontWeight.Bold, color = IceFrost)
                    SecondaryGlassButton(
                        text = "Open System Dialer",
                        icon = Icons.Rounded.Call,
                        accentColor = AmberPending,
                        onClick = {
                            val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${card.emergencyContactValue}"))
                            context.startActivity(dial)
                        }
                    )
                }
            }
        }
    }
}
