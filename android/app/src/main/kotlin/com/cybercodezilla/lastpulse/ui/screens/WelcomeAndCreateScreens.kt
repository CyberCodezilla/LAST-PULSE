package com.cybercodezilla.lastpulse.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cybercodezilla.lastpulse.data.MissionEntity
import com.cybercodezilla.lastpulse.data.RestoredMissionEntity
import com.cybercodezilla.lastpulse.data.SyntheticRouteExamples
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.ui.components.AnimatedEntry
import com.cybercodezilla.lastpulse.ui.components.GlassCard
import com.cybercodezilla.lastpulse.ui.components.GradientPrimaryButton
import com.cybercodezilla.lastpulse.ui.components.PulseBeaconLogo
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
import com.cybercodezilla.lastpulse.ui.theme.NavyCardElevated
import com.cybercodezilla.lastpulse.ui.theme.NavyMid
import com.cybercodezilla.lastpulse.ui.theme.RedAlert
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun WelcomeScreen(
    missions: List<MissionEntity>,
    restoredMissions: List<RestoredMissionEntity>,
    isLocalTestCloud: Boolean,
    hasSyntheticReplay: Boolean,
    onCreateMission: () -> Unit,
    onJoinNearby: () -> Unit,
    onRestoreCloud: () -> Unit,
    onSelectMission: (String) -> Unit,
    onSelectRestoredMission: (String) -> Unit,
    onOpenSettings: () -> Unit,
    reduceMotion: Boolean = false
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Hero Header
        AnimatedEntry(0, reduceMotion) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PulseBeaconLogo(size = 58.dp, reduceMotion = reduceMotion, accent = GlacialTeal)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "LASTPULSE",
                        style = MaterialTheme.typography.displaySmall,
                        color = IceFrost,
                        modifier = Modifier.semantics { heading() }
                    )
                    StatusPill(
                        label = "OFFLINE-FIRST · v1.2",
                        color = GlacialTeal,
                        pulsing = true,
                        reduceMotion = reduceMotion
                    )
                }
                Surface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(14.dp),
                    color = NavyCardElevated,
                    border = BorderStroke(1.dp, HairlineIce)
                ) {
                    Box(modifier = Modifier.padding(11.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = IceBlue, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        AnimatedEntry(1, reduceMotion) {
            Text(
                text = "Cold-aware route continuity between nearby Android phones — zero cell signal required.",
                style = MaterialTheme.typography.bodyLarge,
                color = MutedSlate
            )
        }

        if (isLocalTestCloud || hasSyntheticReplay) {
            AnimatedEntry(1, reduceMotion) {
                GlassCard(
                    accentColor = AmberPending,
                    tintFill = true,
                    padding = PaddingValues(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberPending, modifier = Modifier.size(18.dp))
                        Text(
                            text = "DEMO BUILD · LOCAL TEST ADAPTER ACTIVE (isolated from real AWS)",
                            color = AmberPending,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // Primary Actions Stack
        AnimatedEntry(2, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientPrimaryButton(
                    text = "Create Mission (Offline)",
                    icon = Icons.Rounded.AddLocationAlt,
                    onClick = onCreateMission
                )
                SecondaryGlassButton(
                    text = "Join Nearby Mission",
                    icon = Icons.Rounded.Radar,
                    accentColor = IceBlue,
                    onClick = onJoinNearby
                )
                SecondaryGlassButton(
                    text = "Restore from Cloud (Creator Recovery)",
                    icon = Icons.Rounded.CloudDownload,
                    accentColor = AmberPending,
                    onClick = onRestoreCloud
                )
            }
        }

        // Saved Local Missions
        AnimatedEntry(3, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saved Local Missions",
                        style = MaterialTheme.typography.titleMedium,
                        color = IceFrost,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "${missions.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedSlate
                    )
                }

                if (missions.isNotEmpty()) {
                    missions.forEach { m ->
                        val accent = if (m.isReadOnlyRestored) IceBlue else GreenVerified
                        GlassCard(
                            onClick = { onSelectMission(m.missionId) },
                            accentColor = accent,
                            padding = PaddingValues(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Route, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "Mission ${m.missionId.take(8)}…",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = IceFrost,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "State: ${m.state.name}" +
                                            if (m.isReadOnlyRestored) " · READ-ONLY RESTORED" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedSlate
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = IceBlue)
                            }
                        }
                    }
                } else {
                    GlassCard(padding = PaddingValues(14.dp)) {
                        Text(
                            text = "No saved local missions yet. Create one offline or join a nearby host.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedSlate
                        )
                    }
                }
            }
        }

        // Restored Read-Only Backups
        if (restoredMissions.isNotEmpty()) {
            AnimatedEntry(4, reduceMotion) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Restored Read-Only Backups (Isolated)",
                        style = MaterialTheme.typography.titleMedium,
                        color = IceFrost,
                        modifier = Modifier.semantics { heading() }
                    )
                    restoredMissions.forEach { rm ->
                        GlassCard(
                            onClick = { onSelectRestoredMission(rm.missionId) },
                            accentColor = IceBlue,
                            tintFill = true,
                            padding = PaddingValues(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(IceBlue.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = IceBlue, modifier = Modifier.size(19.dp))
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Restored ${rm.missionId.take(8)}…",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = IceFrost
                                    )
                                    Text(
                                        text = "READ-ONLY · ${rm.cloudEventCount} verified rev(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IceBlue
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = IceBlue)
                            }
                        }
                    }
                }
            }
        }

        // Compact Safety Boundaries Card
        AnimatedEntry(5, reduceMotion) {
            GlassCard(padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = AmberPending, modifier = Modifier.size(17.dp))
                    Text(
                        text = "Safety Boundaries",
                        style = MaterialTheme.typography.titleSmall,
                        color = AmberPending,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "Not certified rescue gear or an SOS transmitter. Carry independent maps and backups. Cloud backup is optional; offline peer sync needs no account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
            }
        }

        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.align(Alignment.CenterHorizontally).defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Local Alias & Accessibility Settings", color = IceBlue)
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun CreateMissionScreen(
    existingRoute: RouteCard? = null,
    isEditRevision: Boolean = false,
    onBack: () -> Unit,
    onSaveLocalOnly: (RouteCard, Int, Boolean) -> Unit,
    onSaveAndPair: (RouteCard, Int, Boolean) -> Unit,
    reduceMotion: Boolean = false
) {
    val nowS = remember { System.currentTimeMillis() / 1000L }
    var alias by remember { mutableStateOf(existingRoute?.alias ?: "") }
    var meetingPoint by remember { mutableStateOf(existingRoute?.meetingPoint ?: "") }
    var returnHoursFromNow by remember { mutableIntStateOf(6) }
    val checkpoints = remember {
        mutableStateListOf<String>().apply {
            if (existingRoute != null && existingRoute.checkpoints.isNotEmpty()) {
                addAll(existingRoute.checkpoints)
            } else {
                add("")
            }
        }
    }
    var contactLabel by remember { mutableStateOf(existingRoute?.emergencyContactLabel ?: "") }
    var contactValue by remember { mutableStateOf(existingRoute?.emergencyContactValue ?: "") }
    var notes by remember { mutableStateOf(existingRoute?.notes ?: "") }
    var retentionDays by remember { mutableIntStateOf(Limits.RETENTION_DEFAULT_DAYS) }
    var cloudConsentForRoute by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val syntheticExamples = remember(nowS) { SyntheticRouteExamples.examples(nowS) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = GlacialTeal,
        unfocusedBorderColor = HairlineIce,
        focusedLabelColor = GlacialTeal,
        unfocusedLabelColor = MutedSlate,
        focusedTextColor = IceFrost,
        unfocusedTextColor = IceFrost,
        cursorColor = GlacialTeal
    )

    fun buildAndValidate(): RouteCard? {
        val card = RouteCard(
            alias = alias.trim(),
            meetingPoint = meetingPoint.trim(),
            returnTimeEpochS = nowS + returnHoursFromNow * 3600L,
            returnTimeZoneId = ZoneId.systemDefault().id,
            checkpoints = checkpoints.map { it.trim() }.filter { it.isNotEmpty() },
            emergencyContactLabel = contactLabel.trim(),
            emergencyContactValue = contactValue.trim(),
            notes = notes.trim()
        )
        val errs = card.validate()
        return if (errs.isNotEmpty()) {
            validationError = errs.first()
            null
        } else {
            validationError = null
            card
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TopNavBar(
            title = if (isEditRevision) "Edit Route Revision" else "Create Offline Mission",
            onBack = onBack,
            backLabel = "Cancel"
        )

        if (!isEditRevision) {
            AnimatedEntry(0, reduceMotion) {
                GlassCard(padding = PaddingValues(12.dp)) {
                    Text(
                        text = "Quick-load synthetic route",
                        style = MaterialTheme.typography.labelMedium,
                        color = IceBlue
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        syntheticExamples.forEachIndexed { idx, ex ->
                            OutlinedButton(
                                onClick = {
                                    alias = ex.alias
                                    meetingPoint = ex.meetingPoint
                                    checkpoints.clear()
                                    checkpoints.addAll(ex.checkpoints)
                                    contactLabel = ex.emergencyContactLabel
                                    contactValue = ex.emergencyContactValue
                                    notes = ex.notes
                                    validationError = null
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, GlacialTeal.copy(alpha = 0.45f)),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Text("Sample ${idx + 1}", color = IceFrost, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // Route basics card
        AnimatedEntry(1, reduceMotion) {
            GlassCard(padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.Place, contentDescription = null, tint = GlacialTeal, modifier = Modifier.size(17.dp))
                    Text("Route Details", style = MaterialTheme.typography.titleSmall, color = IceFrost)
                }
                OutlinedTextField(
                    value = alias,
                    onValueChange = { if (it.length <= Limits.MISSION_ALIAS_MAX_CHARS) alias = it },
                    label = { Text("Mission Alias (max ${Limits.MISSION_ALIAS_MAX_CHARS})") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = meetingPoint,
                    onValueChange = { if (it.length <= Limits.CHECKPOINT_MAX_CHARS) meetingPoint = it },
                    label = { Text("Meeting / Return Point (max ${Limits.CHECKPOINT_MAX_CHARS})") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                val previewTime = remember(returnHoursFromNow) {
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochSecond(nowS + returnHoursFromNow * 3600L))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = IceBlue, modifier = Modifier.size(15.dp))
                        Text("Return Target", style = MaterialTheme.typography.labelMedium, color = MutedSlate)
                    }
                    Text("+${returnHoursFromNow}h · $previewTime", style = MaterialTheme.typography.bodySmall, color = IceBlue)
                }
                Slider(
                    value = returnHoursFromNow.toFloat(),
                    onValueChange = { returnHoursFromNow = it.toInt().coerceIn(1, 24) },
                    valueRange = 1f..24f,
                    colors = SliderDefaults.colors(thumbColor = GlacialTeal, activeTrackColor = GlacialTeal, inactiveTrackColor = NavyMid)
                )
            }
        }

        // Checkpoints card
        AnimatedEntry(2, reduceMotion) {
            GlassCard(padding = PaddingValues(14.dp)) {
                Text(
                    "Checkpoints (${checkpoints.size}/${Limits.MAX_CHECKPOINTS})",
                    style = MaterialTheme.typography.titleSmall,
                    color = IceFrost
                )
                checkpoints.forEachIndexed { idx, cp ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = cp,
                            onValueChange = { value ->
                                if (value.length <= Limits.CHECKPOINT_MAX_CHARS) checkpoints[idx] = value
                            },
                            label = { Text("Checkpoint ${idx + 1}") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        if (checkpoints.size > 1) {
                            IconButton(onClick = { checkpoints.removeAt(idx) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = RedAlert)
                            }
                        }
                    }
                }
                if (checkpoints.size < Limits.MAX_CHECKPOINTS) {
                    TextButton(onClick = { checkpoints.add("") }, modifier = Modifier.defaultMinSize(minHeight = 44.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = GlacialTeal, modifier = Modifier.size(16.dp))
                        Text(" Add Checkpoint", color = GlacialTeal, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Local-only contacts & notes card
        AnimatedEntry(3, reduceMotion) {
            GlassCard(padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                    Text("Local-Only Contacts & Notes", style = MaterialTheme.typography.titleSmall, color = IceFrost)
                }
                Text(
                    "Kept strictly on paired phones — never uploaded to AWS backups.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
                OutlinedTextField(
                    value = contactLabel,
                    onValueChange = { if (it.length <= Limits.CONTACT_LABEL_MAX_CHARS) contactLabel = it },
                    label = { Text("Emergency Contact Label (optional)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = contactValue,
                    onValueChange = { if (it.length <= Limits.CONTACT_VALUE_MAX_CHARS) contactValue = it },
                    label = { Text("Emergency Contact Number/Handle (optional)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { if (it.length <= Limits.NOTE_MAX_CHARS) notes = it },
                    label = { Text("Route Notes (no passcodes, IDs, or medical info)") },
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isEditRevision) {
                    Spacer(Modifier.height(2.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Retention Window", style = MaterialTheme.typography.labelMedium, color = MutedSlate)
                        Text("$retentionDays day(s) (1–7)", style = MaterialTheme.typography.bodySmall, color = IceBlue)
                    }
                    Slider(
                        value = retentionDays.toFloat(),
                        onValueChange = {
                            retentionDays = it.toInt().coerceIn(Limits.RETENTION_MIN_DAYS, Limits.RETENTION_MAX_DAYS)
                        },
                        valueRange = 1f..7f,
                        steps = 5,
                        colors = SliderDefaults.colors(thumbColor = IceBlue, activeTrackColor = IceBlue, inactiveTrackColor = NavyMid)
                    )
                }
            }
        }

        // Tactile Switch card replacing raw Checkbox
        AnimatedEntry(4, reduceMotion) {
            SwitchOptionCard(
                checked = cloudConsentForRoute,
                onCheckedChange = { cloudConsentForRoute = it },
                title = "Permit future encrypted cloud backup of this route (default off)",
                subtitle = "Does not turn on cloud sync now. Excludes contacts, notes & check-ins.",
                icon = Icons.Rounded.CloudUpload,
                accentColor = GlacialTeal
            )
        }

        validationError?.let { err ->
            GlassCard(accentColor = RedAlert, tintFill = true, padding = PaddingValues(12.dp)) {
                Text(err, color = RedAlert, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }

        if (isEditRevision) {
            GradientPrimaryButton(
                text = "Save New Route Revision",
                icon = Icons.Rounded.Route,
                onClick = {
                    buildAndValidate()?.let { card -> onSaveLocalOnly(card, retentionDays, cloudConsentForRoute) }
                }
            )
        } else {
            GradientPrimaryButton(
                text = "Save & Pair Nearby Peer",
                icon = Icons.Rounded.Radar,
                onClick = {
                    buildAndValidate()?.let { card -> onSaveAndPair(card, retentionDays, cloudConsentForRoute) }
                }
            )
            SecondaryGlassButton(
                text = "Save Local-Only Mode (Lock Roster)",
                icon = Icons.Rounded.Lock,
                accentColor = IceBlue,
                onClick = {
                    buildAndValidate()?.let { card -> onSaveLocalOnly(card, retentionDays, cloudConsentForRoute) }
                }
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}
