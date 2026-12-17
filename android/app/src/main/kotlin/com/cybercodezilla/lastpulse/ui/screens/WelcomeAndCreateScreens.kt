package com.cybercodezilla.lastpulse.ui.screens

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cybercodezilla.lastpulse.data.MissionEntity
import com.cybercodezilla.lastpulse.data.RestoredMissionEntity
import com.cybercodezilla.lastpulse.data.SyntheticRouteExamples
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.ui.AppScreen
import com.cybercodezilla.lastpulse.ui.theme.AmberPending
import com.cybercodezilla.lastpulse.ui.theme.IceBlue
import com.cybercodezilla.lastpulse.ui.theme.MutedSlate
import com.cybercodezilla.lastpulse.ui.theme.NavyCard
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
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "LASTPULSE",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = IceBlue,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = "Cold-aware cooperative route continuity. Works completely offline between paired Android phones.",
            style = MaterialTheme.typography.bodyLarge
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = NavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Important Boundaries",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = AmberPending
                )
                Text(
                    text = "• Not certified rescue equipment or an SOS transmitter.\n" +
                        "• Does not predict exact battery minutes remaining.\n" +
                        "• Keep independent maps and communication backups.\n" +
                        "• Cloud backup is optional; offline peer continuity needs no account.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (isLocalTestCloud || hasSyntheticReplay) {
            Card(
                colors = CardDefaults.cardColors(containerColor = AmberPending.copy(alpha = 0.16f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "DEMO BUILD · LOCAL TEST ADAPTER ACTIVE (isolated from real AWS)",
                    color = AmberPending,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Button(
            onClick = onCreateMission,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
        ) {
            Text("Create Mission (Offline)")
        }

        OutlinedButton(
            onClick = onJoinNearby,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
        ) {
            Text("Join Nearby Mission")
        }

        OutlinedButton(
            onClick = onRestoreCloud,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Restore from Cloud (Creator Recovery)")
        }

        if (missions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Saved Local Missions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            missions.forEach { m ->
                Card(
                    onClick = { onSelectMission(m.missionId) },
                    colors = CardDefaults.cardColors(containerColor = NavyCard),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Mission ${m.missionId.take(8)}…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "State: ${m.state.name}" +
                                    if (m.isReadOnlyRestored) " · READ-ONLY RESTORED" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedSlate
                            )
                        }
                        Text("Open →", color = IceBlue, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(containerColor = NavyCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No saved local missions yet. Create one offline or join a paired organizer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSlate,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        if (restoredMissions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Restored Read-Only Backups (Isolated)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            restoredMissions.forEach { rm ->
                Card(
                    onClick = { onSelectRestoredMission(rm.missionId) },
                    colors = CardDefaults.cardColors(containerColor = NavyCard),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Restored ${rm.missionId.take(8)}…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "READ-ONLY · ${rm.cloudEventCount} verified rev(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = IceBlue
                            )
                        }
                        Text("View →", color = IceBlue, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Local Alias & Accessibility Settings")
        }
    }
}

@Composable
fun CreateMissionScreen(
    existingRoute: RouteCard? = null,
    isEditRevision: Boolean = false,
    onBack: () -> Unit,
    onSaveLocalOnly: (RouteCard, Int, Boolean) -> Unit,
    onSaveAndPair: (RouteCard, Int, Boolean) -> Unit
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isEditRevision) "Edit Route Revision" else "Create Offline Mission",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text("Cancel")
            }
        }

        if (!isEditRevision) {
            Text(
                text = "Load Synthetic Example (S1 test cards):",
                style = MaterialTheme.typography.labelMedium,
                color = MutedSlate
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
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Sample ${idx + 1}")
                    }
                }
            }
        }

        OutlinedTextField(
            value = alias,
            onValueChange = { if (it.length <= Limits.MISSION_ALIAS_MAX_CHARS) alias = it },
            label = { Text("Mission Alias (max ${Limits.MISSION_ALIAS_MAX_CHARS})") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = meetingPoint,
            onValueChange = { if (it.length <= Limits.CHECKPOINT_MAX_CHARS) meetingPoint = it },
            label = { Text("Meeting / Return Point (max ${Limits.CHECKPOINT_MAX_CHARS})") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        val previewTime = remember(returnHoursFromNow) {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(nowS + returnHoursFromNow * 3600L))
        }
        Text("Target Return Time: $previewTime (+${returnHoursFromNow}h)")
        Slider(
            value = returnHoursFromNow.toFloat(),
            onValueChange = { returnHoursFromNow = it.toInt().coerceIn(1, 24) },
            valueRange = 1f..24f
        )

        Text("Checkpoints (${checkpoints.size}/${Limits.MAX_CHECKPOINTS})", fontWeight = FontWeight.SemiBold)
        checkpoints.forEachIndexed { idx, cp ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = cp,
                    onValueChange = { value ->
                        if (value.length <= Limits.CHECKPOINT_MAX_CHARS) checkpoints[idx] = value
                    },
                    label = { Text("Checkpoint ${idx + 1}") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (checkpoints.size > 1) {
                    TextButton(
                        onClick = { checkpoints.removeAt(idx) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text("Remove") }
                }
            }
        }
        if (checkpoints.size < Limits.MAX_CHECKPOINTS) {
            TextButton(
                onClick = { checkpoints.add("") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("+ Add Checkpoint")
            }
        }

        OutlinedTextField(
            value = contactLabel,
            onValueChange = { if (it.length <= Limits.CONTACT_LABEL_MAX_CHARS) contactLabel = it },
            label = { Text("Emergency Contact Label (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = contactValue,
            onValueChange = { if (it.length <= Limits.CONTACT_VALUE_MAX_CHARS) contactValue = it },
            label = { Text("Emergency Contact Number/Handle (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = notes,
            onValueChange = { if (it.length <= Limits.NOTE_MAX_CHARS) notes = it },
            label = { Text("Route Notes (no passcodes, IDs, or medical info)") },
            modifier = Modifier.fillMaxWidth()
        )

        if (!isEditRevision) {
            Text("Retention Window: $retentionDays day(s) (1–7 days, cannot extend indefinitely)")
            Slider(
                value = retentionDays.toFloat(),
                onValueChange = {
                    retentionDays = it.toInt().coerceIn(Limits.RETENTION_MIN_DAYS, Limits.RETENTION_MAX_DAYS)
                },
                valueRange = 1f..7f,
                steps = 5
            )
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = NavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = cloudConsentForRoute,
                    onCheckedChange = { cloudConsentForRoute = it }
                )
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text(
                        "Permit future encrypted cloud backup of this route (default off)",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Does not turn on cloud sync now. Excludes peer-only check-ins and telemetry.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedSlate
                    )
                }
            }
        }

        validationError?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        }

        if (isEditRevision) {
            Button(
                onClick = {
                    buildAndValidate()?.let { card -> onSaveLocalOnly(card, retentionDays, cloudConsentForRoute) }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
            ) {
                Text("Save New Route Revision")
            }
        } else {
            Button(
                onClick = {
                    buildAndValidate()?.let { card -> onSaveAndPair(card, retentionDays, cloudConsentForRoute) }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
            ) {
                Text("Save & Pair Nearby Peer")
            }
            OutlinedButton(
                onClick = {
                    buildAndValidate()?.let { card -> onSaveLocalOnly(card, retentionDays, cloudConsentForRoute) }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Save Local-Only Mode (Lock Roster)")
            }
        }
    }
}
