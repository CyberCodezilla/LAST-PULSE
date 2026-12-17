package com.cybercodezilla.lastpulse.domain

import kotlinx.serialization.Serializable

enum class MissionState {
    DRAFT,
    PAIRING,
    ACTIVE,
    PAUSED,
    CLOSED,
    EXPIRED,
    PURGED
}

enum class DeliveryState {
    SAVED_LOCAL,
    QUEUED,
    SENDING,
    AWAITING_RECEIPT,
    VERIFIED,
    RETRY_WAIT,
    DEFERRED,
    CANCELLED
}

enum class CloudBackupState {
    DISABLED,
    CONSENTED,
    SETUP_VERIFIED,
    REGISTERED,
    SYNCED,
    DELETING,
    VERIFIED_DELETED,
    READ_ONLY_RESTORED
}

enum class EventPriority {
    CRITICAL,
    STANDARD
}

@Serializable
enum class EventKind {
    ROUTE_REVISION,
    CHECK_IN,
    CHECK_IN_CORRECTION,
    MISSION_CLOSE,
    CONSENT_NOTE
}

@Serializable
data class RouteCard(
    val alias: String,
    val meetingPoint: String,
    val returnTimeEpochS: Long,
    val returnTimeZoneId: String,
    val checkpoints: List<String>,
    val emergencyContactLabel: String = "",
    val emergencyContactValue: String = "",
    val notes: String = "",
    val manualLat: Double? = null,
    val manualLon: Double? = null
) {
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (alias.isBlank() || alias.length > Limits.MISSION_ALIAS_MAX_CHARS) {
            errors.add("Mission alias must be 1..${Limits.MISSION_ALIAS_MAX_CHARS} chars")
        }
        if (meetingPoint.isBlank() || meetingPoint.length > Limits.CHECKPOINT_MAX_CHARS) {
            errors.add("Meeting point must be 1..${Limits.CHECKPOINT_MAX_CHARS} chars")
        }
        if (checkpoints.size > Limits.MAX_CHECKPOINTS) {
            errors.add("At most ${Limits.MAX_CHECKPOINTS} checkpoints allowed")
        }
        checkpoints.forEachIndexed { idx, cp ->
            if (cp.isBlank() || cp.length > Limits.CHECKPOINT_MAX_CHARS) {
                errors.add("Checkpoint ${idx + 1} must be 1..${Limits.CHECKPOINT_MAX_CHARS} chars")
            }
        }
        if (emergencyContactLabel.length > Limits.CONTACT_LABEL_MAX_CHARS) {
            errors.add("Contact label exceeds ${Limits.CONTACT_LABEL_MAX_CHARS} chars")
        }
        if (emergencyContactValue.length > Limits.CONTACT_VALUE_MAX_CHARS) {
            errors.add("Contact value exceeds ${Limits.CONTACT_VALUE_MAX_CHARS} chars")
        }
        if (notes.length > Limits.NOTE_MAX_CHARS) {
            errors.add("Notes exceed ${Limits.NOTE_MAX_CHARS} chars")
        }
        if ((manualLat != null) xor (manualLon != null)) {
            errors.add("Both manual latitude and longitude must be provided together")
        }
        if (manualLat != null && (manualLat < -90.0 || manualLat > 90.0 || manualLat.isNaN())) {
            errors.add("Latitude out of bounds [-90, 90]")
        }
        if (manualLon != null && (manualLon < -180.0 || manualLon > 180.0 || manualLon.isNaN())) {
            errors.add("Longitude out of bounds [-180, 180]")
        }
        return errors
    }

    /**
     * Strict cloud backup projection (R06): excludes emergency contacts, private notes,
     * and raw coordinates so a cloud recovery holder cannot inspect peer-only fields.
     */
    fun toCloudRouteV1(): CloudRouteV1 = CloudRouteV1(
        alias = alias,
        meetingPoint = meetingPoint,
        returnTimeEpochS = returnTimeEpochS,
        returnTimeZoneId = returnTimeZoneId,
        checkpoints = checkpoints
    )
}

@Serializable
data class CloudRouteV1(
    val alias: String,
    val meetingPoint: String,
    val returnTimeEpochS: Long,
    val returnTimeZoneId: String,
    val checkpoints: List<String>
) {
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (alias.isBlank() || alias.length > Limits.MISSION_ALIAS_MAX_CHARS) {
            errors.add("Cloud route alias must be 1..${Limits.MISSION_ALIAS_MAX_CHARS} chars")
        }
        if (meetingPoint.isBlank() || meetingPoint.length > Limits.CHECKPOINT_MAX_CHARS) {
            errors.add("Cloud meeting point must be 1..${Limits.CHECKPOINT_MAX_CHARS} chars")
        }
        if (checkpoints.size > Limits.MAX_CHECKPOINTS) {
            errors.add("Cloud route checkpoints exceed ${Limits.MAX_CHECKPOINTS}")
        }
        checkpoints.forEachIndexed { idx, cp ->
            if (cp.isBlank() || cp.length > Limits.CHECKPOINT_MAX_CHARS) {
                errors.add("Cloud checkpoint ${idx + 1} must be 1..${Limits.CHECKPOINT_MAX_CHARS} chars")
            }
        }
        if (returnTimeZoneId.isBlank() || returnTimeZoneId.length > 64) {
            errors.add("Invalid cloud route timezone")
        }
        return errors
    }
}

@Serializable
data class MissionEventContent(
    val kind: EventKind,
    val createdAtEpochS: Long,
    val revisionNumber: Int? = null,
    val parentEventIds: List<String> = emptyList(),
    val routeCard: RouteCard? = null,
    val checkInText: String? = null,
    val checkInLat: Double? = null,
    val checkInLon: Double? = null,
    val checkInAccuracyMeters: Float? = null,
    val targetEventId: String? = null,
    val closeReason: String? = null,
    val consentNote: String? = null
) {
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (parentEventIds.size > Limits.MAX_ROUTE_PARENTS) {
            errors.add("Parent count exceeds ${Limits.MAX_ROUTE_PARENTS}")
        }
        when (kind) {
            EventKind.ROUTE_REVISION -> {
                if (routeCard == null) {
                    errors.add("ROUTE_REVISION requires routeCard")
                } else {
                    errors.addAll(routeCard.validate())
                }
                if ((revisionNumber ?: 0) < 1) {
                    errors.add("ROUTE_REVISION requires revisionNumber >= 1")
                }
            }
            EventKind.CHECK_IN -> {
                if (checkInText.isNullOrBlank() || checkInText.length > Limits.NOTE_MAX_CHARS) {
                    errors.add("CHECK_IN text must be 1..${Limits.NOTE_MAX_CHARS} chars")
                }
            }
            EventKind.CHECK_IN_CORRECTION -> {
                if (targetEventId.isNullOrBlank()) errors.add("Correction requires targetEventId")
                if (checkInText.isNullOrBlank() || checkInText.length > Limits.NOTE_MAX_CHARS) {
                    errors.add("Correction text must be 1..${Limits.NOTE_MAX_CHARS} chars")
                }
            }
            EventKind.MISSION_CLOSE -> {
                if ((closeReason ?: "").length > Limits.NOTE_MAX_CHARS) {
                    errors.add("Close reason too long")
                }
            }
            EventKind.CONSENT_NOTE -> {
                if ((consentNote ?: "").length > Limits.NOTE_MAX_CHARS) {
                    errors.add("Consent note too long")
                }
            }
        }
        return errors
    }
}

data class PeerCopySummary(
    val peerKeyId: String,
    val peerAlias: String,
    val hasLatestRevision: Boolean,
    val verifiedAtEpochS: Long?,
    val reachable: Boolean,
    val lastContactEpochS: Long?
)

enum class ProtectionLevel {
    LOCAL_ONLY,
    PEER_VERIFIED_ONE,
    PEER_VERIFIED_MULTI,
    AWAITING_BACKUP_FOR_EDIT,
    PEER_UNREACHABLE_STALE
}

data class ProtectionTruth(
    val level: ProtectionLevel,
    val headline: String,
    val caveat: String,
    val currentRevisionId: String?,
    val currentRevisionNumber: Int,
    val verifiedPeerCountForCurrent: Int,
    val cloudStoredForCurrent: Boolean
)
