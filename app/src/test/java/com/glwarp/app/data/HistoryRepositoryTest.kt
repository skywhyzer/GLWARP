package com.glwarp.app.data

import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.resolvedCountryCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `add and reload persists atomically without leftover tmp file`() = runTest {
        val file = File(tempFolder.root, "history.json")
        val repo = HistoryRepository(file)
        repo.awaitLoaded()

        val first = GeneratedConfig(
            id = "id-1",
            fileName = "Proton_NL_Amsterdam_1_51820.conf",
            content = "[Interface]\nPrivateKey = key1\n",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1000L,
            summary = "Proton VPN • AWG 3.1 • NL, Amsterdam • NL-FREE-1",
            usedSniDomain = "about.gitlab.com",
            provider = com.glwarp.app.model.VpnProvider.PROTON_VPN,
            serverName = "NL-FREE-1",
            countryCode = "NL",
            city = "Amsterdam"
        )
        val second = GeneratedConfig(
            id = "id-2",
            fileName = "WARPv4_22.conf",
            content = "[Interface]\nPrivateKey = key2\n",
            target = GeneratorTarget.AWG_V4,
            createdAtMillis = 2000L,
            summary = "AWG 2.0",
            usedSniDomain = null
        )

        repo.add(first)
        repo.add(second)
        repo.awaitIdleForTest()

        assertTrue(file.exists())
        assertFalse(File(tempFolder.root, "history.json.tmp").exists())

        val reloaded = HistoryRepository(file)
        reloaded.awaitLoaded()
        assertEquals(2, reloaded.history.value.size)
        assertEquals("id-2", reloaded.history.value[0].id)
        assertEquals("id-1", reloaded.history.value[1].id)
        assertEquals("about.gitlab.com", reloaded.history.value[1].usedSniDomain)
        assertEquals("NL", reloaded.history.value[1].countryCode)
        assertEquals("Amsterdam", reloaded.history.value[1].city)
        // Legacy entries without country/city fields still load safely.
        assertEquals(null, reloaded.history.value[0].countryCode)
        assertEquals(null, reloaded.history.value[0].city)
    }

    @Test
    fun `update replaces profile in place without spawning duplicates or reordering`() = runTest {
        val file = File(tempFolder.root, "history.json")
        val repo = HistoryRepository(file)
        repo.awaitLoaded()

        val first = GeneratedConfig(
            id = "id-1",
            fileName = "first.conf",
            content = "SNI = old",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1000L,
            summary = "first",
            usedSniDomain = "dnevnik.ru"
        )
        val second = GeneratedConfig(
            id = "id-2",
            fileName = "second.conf",
            content = "SNI = second",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 2000L,
            summary = "second",
            usedSniDomain = "ozon.ru"
        )
        repo.add(first)
        repo.add(second)
        repo.awaitIdleForTest()

        val updatedFirst = first.copy(
            content = "SNI = new",
            summary = "first • SNI: new.ru",
            usedSniDomain = "new.ru"
        )
        repo.update(updatedFirst)
        repo.awaitIdleForTest()

        assertEquals(listOf("id-2", "id-1"), repo.history.value.map { it.id })
        assertEquals(2, repo.history.value.size)
        assertEquals("SNI = new", repo.history.value[1].content)
        assertEquals("new.ru", repo.history.value[1].usedSniDomain)
        assertEquals(1000L, repo.history.value[1].createdAtMillis)

        val reloaded = HistoryRepository(file)
        reloaded.awaitLoaded()
        assertEquals(2, reloaded.history.value.size)
        assertEquals("SNI = new", reloaded.history.value[1].content)
    }

    @Test
    fun `legacy history without country metadata loads and resolves display title`() = runTest {
        val file = File(tempFolder.root, "history.json")
        file.writeText(
            """[{"id":"old","fileName":"Proton_NL_Amsterdam_1_500.conf","content":"[Interface]\n","target":"AWG_V2","createdAtMillis":1000,"summary":"Proton VPN • AWG 3.1 • NL, Amsterdam • NL-FREE-1","usedSniDomain":null,"provider":"proton","serverName":"NL-FREE-1"}]""",
            Charsets.UTF_8
        )
        val repo = HistoryRepository(file)
        repo.awaitLoaded()

        val legacy = repo.history.value.single()
        assertEquals(null, legacy.countryCode)
        assertEquals("NL", legacy.resolvedCountryCode())
        assertEquals("🇳🇱 Нидерланды · Амстердам", legacy.displayTitle())
    }

    @Test
    fun `corrupt history json is backed up as bak before returning empty list`() = runTest {
        val file = File(tempFolder.root, "history.json")
        file.writeText("{not-valid-json", Charsets.UTF_8)

        val repo = HistoryRepository(file)
        repo.awaitLoaded()

        assertTrue(repo.history.value.isEmpty())
        val backup = File(tempFolder.root, "history.json.bak")
        assertTrue(backup.exists())
        assertEquals("{not-valid-json", backup.readText(Charsets.UTF_8))
    }
}
