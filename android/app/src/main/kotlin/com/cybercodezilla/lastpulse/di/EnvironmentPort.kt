package com.cybercodezilla.lastpulse.di

import com.cybercodezilla.lastpulse.cloud.AuthProvider
import com.cybercodezilla.lastpulse.cloud.CloudBackupPort
import com.cybercodezilla.lastpulse.domain.BatteryHealthFlag
import com.cybercodezilla.lastpulse.domain.BatterySample
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ColdStressEngine
import com.cybercodezilla.lastpulse.domain.ColdStressState
import com.cybercodezilla.lastpulse.domain.LinkProbeSample
import com.cybercodezilla.lastpulse.domain.RoleCandidateInput
import com.cybercodezilla.lastpulse.domain.RoleRecommendation
import com.cybercodezilla.lastpulse.domain.RoleScheduler
import com.cybercodezilla.lastpulse.domain.TelemetryQuality

/**
 * Isolated interface for demo-only synthetic cold trace replay (§9.5, §10.3, T27/T40).
 * Always null in production builds so no replay entry point ships in release APKs.
 */
interface SyntheticColdHarness {
    val activeBannerLabel: String
    fun runWorkedPolicy2Scenario(nowElapsedMs: Long): Pair<ColdObservation, RoleRecommendation>
}

interface MockFaultControl {
    val currentFaultLabel: String
    fun cycleFaultMode(): String
    fun availableModes(): List<String>
    fun selectMode(mode: String)
}

interface FlavorCloudEnvironment {
    val authProvider: AuthProvider
    val cloudBackupPort: CloudBackupPort
    val syntheticColdHarness: SyntheticColdHarness?
    val mockFaultControl: MockFaultControl?
}
