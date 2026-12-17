package com.cybercodezilla.lastpulse

import com.cybercodezilla.lastpulse.di.FlavorEnvironmentProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Verifies T27 / T40 / E134: Production build contains NO synthetic cold replay entry point
 * and NO mock cloud adapter, and stays disabled when cloud config is unconfigured.
 */
class ProductionFlavorSafetyTest {

    @Test
    fun t27_t40_productionHasNoReplayHarnessOrMockCloud() {
        val env = FlavorEnvironmentProvider.create()
        assertNull(env.syntheticColdHarness)
        assertNull(env.mockFaultControl)
        assertFalse(env.cloudBackupPort.isLocalTestAdapter)
        assertFalse(env.authProvider.isLocalTestOnly)
        assertFalse(BuildConfig.IS_DEMO_BUILD)
    }
}
