package com.cybercodezilla.lastpulse.di

import com.cybercodezilla.lastpulse.cloud.AuthProvider
import com.cybercodezilla.lastpulse.cloud.CloudBackupPort
import com.cybercodezilla.lastpulse.cloud.CognitoPkceAuthProvider
import com.cybercodezilla.lastpulse.cloud.HttpCloudBackupClient

/**
 * Production flavor environment: real Cognito PKCE + HTTPS client (disabled when unconfigured),
 * with zero synthetic replay harness and zero mock cloud adapter (T27 / T40 / E134).
 */
object FlavorEnvironmentProvider {
    fun create(): FlavorCloudEnvironment {
        val auth = CognitoPkceAuthProvider()
        val client = HttpCloudBackupClient(authProvider = auth)
        return object : FlavorCloudEnvironment {
            override val authProvider: AuthProvider = auth
            override val cloudBackupPort: CloudBackupPort = client
            override val syntheticColdHarness: SyntheticColdHarness? = null
            override val mockFaultControl: MockFaultControl? = null
        }
    }
}
