package com.glwarp.app.data

import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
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
            fileName = "WARPv2_11.conf",
            content = "[Interface]\nPrivateKey = key1\n",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1000L,
            summary = "AWG 2.0",
            usedSniDomain = "about.gitlab.com"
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
