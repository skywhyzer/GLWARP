package com.glwarp.app.data

import com.glwarp.app.model.GeoIpBypassMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoscomGeoIpRepositoryTest {

    @Test
    fun parseIpv4CidrNormalizesHostBitsAndRejectsInvalid() {
        val parsed = RoscomGeoIpRepository.parseIpv4Cidr("192.168.1.42/24")
        assertNotNull(parsed)
        assertEquals("192.168.1.0/24", parsed!!.toCidrString())
        assertEquals(256L, parsed.addressCount)

        assertNull(RoscomGeoIpRepository.parseIpv4Cidr("0.0.0.0/0"))
        assertNull(RoscomGeoIpRepository.parseIpv4Cidr("999.1.2.3/24"))
        assertNull(RoscomGeoIpRepository.parseIpv4Cidr("1.2.3.4/33"))
        assertNull(RoscomGeoIpRepository.parseIpv4Cidr("not-an-ip/24"))
    }

    @Test
    fun selectTopCidrsPrioritizesLargestSubnetsAndCalculatesCoverage() {
        val lines = sequenceOf(
            "# comment",
            "",
            "5.8.43.1/32",
            "2.26.8.0/24",
            "5.8.43.2/32",
            "77.88.0.0/16",
            "77.88.0.5/16", // duplicate after normalization
            "2a02:6b8::/32"
        )
        val result = RoscomGeoIpRepository.selectTopCidrs(lines, maxIpv4 = 2, maxIpv6 = 1)
        assertEquals(5, result.totalRawCount)
        assertEquals(listOf("77.88.0.0/16", "2.26.8.0/24", "2a02:6b8::/32"), result.selectedCidrs)
        // 65536 + 256 = 65792 out of 65794 -> 100%
        assertEquals(100, result.coveragePercent)
    }

    @Test
    fun urlsForModesContainGitHubAndJsDelivrMirrors() {
        val directUrls = RoscomGeoIpRepository.urlsFor(GeoIpBypassMode.RU_BY_DIRECT)
        assertEquals(2, directUrls.size)
        assertTrue(directUrls.any { it.contains("raw.githubusercontent.com") && it.endsWith("direct.txt") })
        assertTrue(directUrls.any { it.contains("cdn.jsdelivr.net") && it.endsWith("direct.txt") })

        val whitelistUrls = RoscomGeoIpRepository.urlsFor(GeoIpBypassMode.RU_WHITELIST)
        assertEquals(2, whitelistUrls.size)
        assertTrue(whitelistUrls.any { it.endsWith("whitelist.txt") })

        assertTrue(RoscomGeoIpRepository.urlsFor(GeoIpBypassMode.OFF).isEmpty())
    }

    @Test
    fun defaultExcludeRouteCapStaysSafelyWithinAsyncBinderBudget() {
        assertTrue(RoscomGeoIpRepository.MAX_TOTAL_EXCLUDE_ROUTES <= 256)
        assertEquals(
            RoscomGeoIpRepository.MAX_IPV4_EXCLUDE_ROUTES + RoscomGeoIpRepository.MAX_IPV6_EXCLUDE_ROUTES,
            RoscomGeoIpRepository.MAX_TOTAL_EXCLUDE_ROUTES
        )
    }

    @Test
    fun selectTopCidrsPinsCoreRuServicesAheadOfLargeIspBlocks() {
        // Simulate large ISP blocks (/13../15) that previously crowded out Yandex/VK/Gosuslugi
        val largeIspBlocks = (1..300).map { i -> "${100 + (i / 4)}.${(i % 4) * 64}.0.0/18" }
        val result = RoscomGeoIpRepository.selectTopCidrs(
            rawLines = largeIspBlocks.asSequence(),
            maxIpv4 = RoscomGeoIpRepository.MAX_IPV4_EXCLUDE_ROUTES,
            maxIpv6 = RoscomGeoIpRepository.MAX_IPV6_EXCLUDE_ROUTES,
            priorityIpv4Cidrs = RoscomGeoIpRepository.CORE_RU_SERVICE_CIDRS
        )
        assertEquals(RoscomGeoIpRepository.MAX_IPV4_EXCLUDE_ROUTES, result.selectedCidrs.size)
        // Verify Yandex (77.88.0.0/18), VK (87.240.128.0/18), Gosuslugi (213.59.192.0/18), Ozon (185.73.192.0/22)
        assertTrue(result.selectedCidrs.contains("77.88.0.0/18"))
        assertTrue(result.selectedCidrs.contains("87.240.128.0/18"))
        assertTrue(result.selectedCidrs.contains("213.59.192.0/18"))
        assertTrue(result.selectedCidrs.contains("185.73.192.0/22"))
        // Every core CIDR must parse cleanly
        for (cidr in RoscomGeoIpRepository.CORE_RU_SERVICE_CIDRS) {
            assertNotNull("Invalid core CIDR: $cidr", RoscomGeoIpRepository.parseIpv4Cidr(cidr))
        }
    }
}
