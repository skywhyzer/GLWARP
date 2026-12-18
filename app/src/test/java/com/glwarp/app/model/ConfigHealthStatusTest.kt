package com.glwarp.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigHealthStatusTest {

    private fun status(
        state: ConfigHealthState = ConfigHealthState.WORKING,
        checkedAtMillis: Long = 1_000L,
        bucket: NetworkBucket? = NetworkBucket.WIFI
    ) = ConfigHealthStatus(
        configId = "cfg-1",
        state = state,
        checkedAtMillis = checkedAtMillis,
        bucket = bucket
    )

    @Test
    fun `fresh status for the same bucket is reused`() {
        assertTrue(status().isFreshFor(NetworkBucket.WIFI, maxAgeMillis = 1_000L, nowMillis = 1_500L))
        // Exactly at the age limit is still considered fresh
        assertTrue(status().isFreshFor(NetworkBucket.WIFI, maxAgeMillis = 500L, nowMillis = 1_500L))
    }

    @Test
    fun `status older than max age is stale`() {
        assertFalse(status().isFreshFor(NetworkBucket.WIFI, maxAgeMillis = 499L, nowMillis = 1_500L))
        assertFalse(status().isFreshFor(NetworkBucket.WIFI, maxAgeMillis = 1_000L, nowMillis = 2_001L))
    }

    @Test
    fun `status from another network bucket is not fresh`() {
        assertFalse(status(bucket = NetworkBucket.MOBILE).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
        assertFalse(status(bucket = null).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
        assertFalse(status(bucket = NetworkBucket.WIFI).isFreshFor(null, 10_000L, 1_500L))
        // Both sides unknown still match each other
        assertTrue(status(bucket = null).isFreshFor(null, 10_000L, 1_500L))
    }

    @Test
    fun `unknown and checking states are never fresh`() {
        assertFalse(status(state = ConfigHealthState.UNKNOWN).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
        assertFalse(status(state = ConfigHealthState.CHECKING).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
    }

    @Test
    fun `failed and partial results are cached while fresh`() {
        assertTrue(status(state = ConfigHealthState.FAILED).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
        assertTrue(status(state = ConfigHealthState.PARTIAL).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
    }

    @Test
    fun `status without a timestamp is never fresh`() {
        assertFalse(status(checkedAtMillis = 0L).isFreshFor(NetworkBucket.WIFI, 10_000L, 1_500L))
    }
}
