package com.cybercodezilla.lastpulse.domain

/**
 * Shared protocol and policy bounds matching shared/limits.json 1:1.
 */
object Limits {
    const val PROTOCOL_VERSION = 1
    const val CSI_POLICY_VERSION = "csi-v1"
    const val RANKING_POLICY_VERSION = "RANK_POLICY_2"
    const val RECOVERY_DOMAIN = "route-v1"
    const val RECOVERY_CODE_DOMAIN = "LP-RC-v1"
    const val RECOVERY_HKDF_INFO = "lastpulse/recovery/v1"
    const val RECOVERY_WRAP_AAD_PREFIX = "lastpulse-recovery-v1"

    const val P0_MAX_DEVICES_PER_MISSION = 2
    const val P1_MAX_DEVICES_PER_MISSION = 4

    const val RETENTION_MIN_DAYS = 1
    const val RETENTION_DEFAULT_DAYS = 1
    const val RETENTION_MAX_DAYS = 7

    const val PLAINTEXT_MAX_BYTES = 8192
    const val ENVELOPE_MAX_BYTES = 16384
    const val PEER_FRAME_MAX_BYTES = 20480
    const val NEARBY_PAYLOAD_LIMIT_BYTES = 32768
    const val CLOUD_BATCH_MAX_BYTES = 196608
    const val RECOVERY_BLOB_ENCODED_MAX_BYTES = 2048
    const val CLOUD_MISSION_MAX_BYTES = 4194304L
    const val LOCAL_MISSION_STORAGE_BUDGET_BYTES = 67108864L

    const val CLOUD_BATCH_MAX_ITEMS = 10
    const val CLOUD_PAGE_MAX_ITEMS = 25
    const val CLOUD_MISSION_MAX_EVENTS = 500
    const val LOCAL_MISSION_MAX_EVENTS = 2000
    const val LOCAL_STANDARD_EVENT_CAP = 1800
    const val LOCAL_CRITICAL_RESERVED_SLOTS = 200
    const val WANT_BATCH_MAX_IDS = 32
    const val PENDING_PAIRING_MAX = 3
    const val MAX_ROUTE_PARENTS = 8
    const val MAX_CHECKPOINTS = 10

    const val MISSION_ALIAS_MAX_CHARS = 40
    const val CHECKPOINT_MAX_CHARS = 100
    const val CONTACT_LABEL_MAX_CHARS = 80
    const val CONTACT_VALUE_MAX_CHARS = 40
    const val NOTE_MAX_CHARS = 500
    const val FAIRNESS_CRITICAL_BEFORE_STANDARD = 10

    const val PAIRING_CHALLENGE_EXPIRY_S = 60L
    const val CLOUD_CHALLENGE_EXPIRY_S = 300L
    const val TELEMETRY_EVAL_INTERVAL_S = 15L
    const val TELEMETRY_BUFFER_WINDOW_S = 300L
    const val TELEMETRY_BUFFER_MAX_SAMPLES = 30
    const val TELEMETRY_STALE_S = 120L
    const val STATUS_BROADCAST_INTERVAL_S = 20L
    const val HEARTBEAT_INTERVAL_S = 10L
    const val HEARTBEAT_SUSPECT_MISSED_COUNT = 3
    const val PEER_UNAVAILABLE_S = 60L
    const val INVENTORY_REFRESH_S = 120L
    val PEER_ACK_TIMERS_S = listOf(3L, 6L, 12L)
    val PEER_RECONNECT_BACKOFF_S = listOf(30L, 60L, 120L)
    const val CLOUD_RETRY_BASE_S = 2L
    const val CLOUD_RETRY_CAP_S = 60L
    const val CLOUD_RETRY_MAX_ATTEMPTS_PER_CYCLE = 5
    const val ROLE_DWELL_S = 60L
    const val RECOVERY_UNWRAP_BASE_DELAY_S = 30L
    const val RECOVERY_UNWRAP_MAX_DELAY_S = 600L
    const val LINK_QUALITY_WINDOW_S = 120L

    const val CSI_COLD_TEMP_MAX_C = 5.0
    const val CSI_COOL_TEMP_MAX_C = 10.0
    const val CSI_CHARGE_CRITICAL_MAX = 20
    const val CSI_CHARGE_LOW_MAX = 35
    const val CSI_CHARGE_VERY_LOW_MAX = 10
    const val CSI_TEMP_FALL_MIN_DELTA_C = 2.0
    const val CSI_TEMP_FALL_MIN_WINDOW_S = 60L
    const val CSI_VOLTAGE_FALL_MIN_PERCENT = 3.0
    const val CSI_WATCH_MIN_SCORE = 25
    const val CSI_ELEVATED_MIN_SCORE = 50
    const val CSI_HYSTERESIS_UP_SAMPLES = 2
    const val CSI_HYSTERESIS_DOWN_SAMPLES = 3
    const val CSI_HYSTERESIS_DOWN_MARGIN_POINTS = 5

    const val RANK_WEIGHT_CSI_INVERSE = 0.40
    const val RANK_WEIGHT_CHARGE_HEADROOM = 0.20
    const val RANK_WEIGHT_THERMAL_HEADROOM = 0.10
    const val RANK_WEIGHT_LINK_QUALITY = 0.30
    const val RANK_MAX_WORKLOAD_PENALTY = 0.15
    const val RANK_UNCERTAINTY_PENALTY_LIMITED = 0.10
    const val RANK_MIN_SWITCH_MARGIN = 0.10
    const val RANK_MIN_LINK_PROBES = 3
    const val RANK_MAX_LINK_PROBES = 10
    const val RANK_LINK_RTT_TIMEOUT_MS = 3000.0

    const val RECOVERY_CODE_RAW_BYTES = 20
    const val RECOVERY_CODE_GROUPS = 8
    const val RECOVERY_CODE_GROUP_CHARS = 4
    const val RECOVERY_CODE_CHECKSUM_CHARS = 2
    const val RECOVERY_MAX_FAILURES_BEFORE_COOLDOWN = 5
}
