package com.glwarp.app.data

import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.SavedNetworkRecipe
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EndpointStatsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `recordSuccess and recordFailure track counts and running latency average`() = runTest {
        var now = 1_000L
        val file = File(tempFolder.root, "endpoint_stats.json")
        val repo = EndpointStatsRepository(file) { now }
        repo.awaitLoaded()

        repo.recordSuccess("162.159.192.1:2408", handshakeLatencyMs = 100L)
        now = 2_000L
        repo.recordSuccess("162.159.192.1:2408", handshakeLatencyMs = 200L)
        now = 3_000L
        repo.recordFailure("162.159.192.1:2408")

        val entry = repo.stats.value["162.159.192.1:2408"]!!
        assertEquals(2, entry.successCount)
        assertEquals(1, entry.failureCount)
        assertEquals(2_000L, entry.lastSuccessMillis)
        assertEquals(3_000L, entry.lastFailureMillis)
        assertEquals(150L, entry.avgHandshakeLatencyMs)
    }

    @Test
    fun `snapshot ranks verified endpoints and excludes recently failed within cooldown`() = runTest {
        var now = 10_000_000L
        val file = File(tempFolder.root, "endpoint_stats.json")
        val repo = EndpointStatsRepository(file) { now }
        repo.awaitLoaded()

        // Best: net +3, low latency, lastSuccess > lastFailure
        repo.recordSuccess("162.159.192.1:2408", 80L)
        repo.recordSuccess("162.159.192.1:2408", 100L)
        repo.recordSuccess("162.159.192.1:2408", 90L)

        // Second: same net +2 vs another net +2, lower latency wins
        repo.recordSuccess("162.159.192.2:854", 120L)
        repo.recordSuccess("162.159.192.2:854", 120L)

        // Third: net +2, no latency recorded (treated as MAX_VALUE)
        repo.recordSuccess("162.159.192.3:500", null)
        repo.recordSuccess("162.159.192.3:500", null)

        // Recently failed: had success earlier, then failed recently -> excluded from verified
        now = 10_001_000L
        repo.recordSuccess("162.159.192.4:1701", 50L)
        now = 10_002_000L
        repo.recordFailure("162.159.192.4:1701")

        // Never succeeded, only failed -> in recentlyFailed, not verified
        now = 10_003_000L
        repo.recordFailure("162.159.192.5:4500")

        val snap = repo.snapshot()
        assertEquals(
            listOf(
                "162.159.192.1:2408",
                "162.159.192.2:854",
                "162.159.192.3:500"
            ),
            snap.verifiedEndpoints
        )
        assertEquals(
            setOf("162.159.192.4:1701", "162.159.192.5:4500"),
            snap.recentlyFailedEndpoints
        )

        // Advance clock past 30-minute cooldown
        now += EndpointStatsRepository.RECENT_FAILURE_COOLDOWN_MS + 1L
        val afterCooldown = repo.snapshot()
        assertTrue(afterCooldown.recentlyFailedEndpoints.isEmpty())
        assertTrue("162.159.192.4:1701" in afterCooldown.verifiedEndpoints)
        assertFalse("162.159.192.5:4500" in afterCooldown.verifiedEndpoints)
    }

    @Test
    fun `snapshot prioritizes endpoints whose lastSuccessMillis exceeds lastFailureMillis`() = runTest {
        var now = 1_000L
        val file = File(tempFolder.root, "endpoint_stats.json")
        val repo = EndpointStatsRepository(file) { now }
        repo.awaitLoaded()

        // Endpoint A: 4 successes, then 1 failure long ago (outside cooldown)
        repo.recordSuccess("162.159.192.1:2408", 50L)
        repo.recordSuccess("162.159.192.1:2408", 50L)
        repo.recordSuccess("162.159.192.1:2408", 50L)
        repo.recordSuccess("162.159.192.1:2408", 50L)
        now = 2_000L
        repo.recordFailure("162.159.192.1:2408")

        // Endpoint B: 1 success with no failures
        now = 3_000L
        repo.recordSuccess("162.159.192.2:854", 120L)

        // Move past cooldown so Endpoint A is no longer recentlyFailed
        now += EndpointStatsRepository.RECENT_FAILURE_COOLDOWN_MS + 10_000L
        val snap = repo.snapshot()
        assertEquals(
            listOf("162.159.192.2:854", "162.159.192.1:2408"),
            snap.verifiedEndpoints
        )
    }

    @Test
    fun `recordSuccessfulSni trims value, ignores blanks, and persists across reload`() = runTest {
        var now = 5_000L
        val file = File(tempFolder.root, "endpoint_stats.json")
        val repo = EndpointStatsRepository(file) { now }
        repo.awaitLoaded()

        assertNull(repo.getPreferredSni())
        repo.recordSuccessfulSni("   ")
        assertNull(repo.getPreferredSni())

        repo.recordSuccessfulSni("  about.gitlab.com  ")
        repo.recordSuccess("162.159.192.10:2408", 110L)
        now = 6_000L
        repo.recordFailure("162.159.192.11:854")
        repo.awaitIdleForTest()

        val reloaded = EndpointStatsRepository(file) { now }
        reloaded.awaitLoaded()

        assertEquals("about.gitlab.com", reloaded.getPreferredSni())
        assertEquals("about.gitlab.com", reloaded.preferredSni.value)
        val snap = reloaded.snapshot()
        assertEquals("about.gitlab.com", snap.preferredSni)
        assertEquals(listOf("162.159.192.10:2408"), snap.verifiedEndpoints)
        assertEquals(setOf("162.159.192.11:854"), snap.recentlyFailedEndpoints)
    }

    @Test
    fun `stats map is capped at MAX_ENTRIES`() = runTest {
        var now = 1_000L
        val file = File(tempFolder.root, "endpoint_stats.json")
        val repo = EndpointStatsRepository(file) { now }
        repo.awaitLoaded()

        for (i in 1..120) {
            now += 10L
            repo.recordSuccess("162.159.192.$i:2408", handshakeLatencyMs = 100L + i)
        }
        repo.awaitIdleForTest()

        assertEquals(EndpointStatsRepository.MAX_ENTRIES, repo.stats.value.size)

        val reloaded = EndpointStatsRepository(file) { now }
        reloaded.awaitLoaded()
        assertEquals(EndpointStatsRepository.MAX_ENTRIES, reloaded.stats.value.size)
    }

    @Test
    fun `mobile and wifi buckets stay isolated, recordFailedSni applies cooldown, and legacy lastSuccessfulSni does not leak to mobile`() = runTest {
        var now = 10_000L
        val file = File(tempFolder.root, "endpoint_stats.json")
        file.writeText(
            """{"lastSuccessfulSni":"cdnjs.cloudflare.com","endpoints":[{"endpoint":"188.114.97.8:1180","successCount":3,"failureCount":0,"lastSuccessMillis":5000,"lastFailureMillis":0,"avgHandshakeLatencyMs":1200}]}"""
        )

        val repo = EndpointStatsRepository(file) { now }
        repo.awaitLoaded()

        // Legacy lastSuccessfulSni stays in OTHER only and never pollutes MOBILE or WIFI.
        assertEquals("cdnjs.cloudflare.com", repo.snapshot(NetworkBucket.OTHER).preferredSni)
        assertNull(repo.snapshot(NetworkBucket.MOBILE).preferredSni)
        assertNull(repo.snapshot(NetworkBucket.WIFI).preferredSni)

        repo.recordSuccessfulSni("dnevnik.ru", NetworkBucket.MOBILE)
        repo.recordSuccessfulSni("about.gitlab.com", NetworkBucket.WIFI)
        repo.recordSuccess("188.114.97.8:1180", 900L, NetworkBucket.MOBILE)
        repo.recordSuccess("162.159.192.1:2408", 400L, NetworkBucket.WIFI)

        assertEquals("dnevnik.ru", repo.snapshot(NetworkBucket.MOBILE).preferredSni)
        assertEquals("about.gitlab.com", repo.snapshot(NetworkBucket.WIFI).preferredSni)

        // Failed SNI clears preferredSni for that bucket and stays in cooldown for 30 minutes.
        repo.recordFailedSni("dnevnik.ru", NetworkBucket.MOBILE)
        val mobileAfterFail = repo.snapshot(NetworkBucket.MOBILE)
        assertNull(mobileAfterFail.preferredSni)
        assertTrue("dnevnik.ru" in mobileAfterFail.recentlyFailedSni)
        assertEquals("about.gitlab.com", repo.snapshot(NetworkBucket.WIFI).preferredSni)

        repo.awaitIdleForTest()
        val reloaded = EndpointStatsRepository(file) { now }
        reloaded.awaitLoaded()
        assertNull(reloaded.snapshot(NetworkBucket.MOBILE).preferredSni)
        assertTrue("dnevnik.ru" in reloaded.snapshot(NetworkBucket.MOBILE).recentlyFailedSni)
        assertEquals("about.gitlab.com", reloaded.snapshot(NetworkBucket.WIFI).preferredSni)

        // Cooldown expires after 30 minutes.
        now += EndpointStatsRepository.RECENT_FAILURE_COOLDOWN_MS + 1L
        assertFalse("dnevnik.ru" in reloaded.snapshot(NetworkBucket.MOBILE).recentlyFailedSni)
    }

    @Test
    fun `saveNetworkRecipe getNetworkRecipe and clearNetworkRecipe round-trip cleanly`() = runTest {
        val file = File(tempFolder.root, "endpoint_stats.json")
        val repo = EndpointStatsRepository(file) { 5_000L }
        repo.awaitLoaded()

        val recipe = SavedNetworkRecipe(
            profileKey = "mobile:mts",
            networkLabel = "Мобильная сеть • МТС / МГТС",
            recipeName = "МТС / МГТС (QUIC + лёгкий мусор)",
            variant = 2,
            junkPresetId = "light",
            awg3ModeId = "standard",
            mtu = "1200",
            ipv6Enabled = false,
            keepaliveEnabled = true,
            keepaliveSeconds = "20",
            serverId = "def",
            dnsId = "cf",
            endpoint = "162.159.192.1:2408",
            sni = "dnevnik.ru",
            latencyMs = 82L,
            savedAtMillis = 5_000L
        )
        repo.saveNetworkRecipe(recipe)
        assertEquals(recipe, repo.getNetworkRecipe("mobile:mts"))

        repo.awaitIdleForTest()
        val reloaded = EndpointStatsRepository(file) { 5_000L }
        reloaded.awaitLoaded()
        assertEquals(recipe, reloaded.getNetworkRecipe("mobile:mts"))

        reloaded.clearNetworkRecipe("mobile:mts")
        assertNull(reloaded.getNetworkRecipe("mobile:mts"))
        reloaded.awaitIdleForTest()

        val afterClear = EndpointStatsRepository(file) { 5_000L }
        afterClear.awaitLoaded()
        assertNull(afterClear.getNetworkRecipe("mobile:mts"))
    }
}
