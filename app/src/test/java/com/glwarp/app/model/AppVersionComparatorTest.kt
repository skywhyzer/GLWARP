package com.glwarp.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionComparatorTest {

    @Test
    fun `newer semantic versions are detected`() {
        assertTrue(AppVersionComparator.isNewerVersion("1.2.0", "1.1.9"))
        assertTrue(AppVersionComparator.isNewerVersion("v1.10.0", "1.9.0"))
        assertTrue(AppVersionComparator.isNewerVersion("1.0.1", "1.0"))
        assertTrue(AppVersionComparator.isNewerVersion("2.0.0", "2.0.0-beta"))
    }

    @Test
    fun `same and older versions are not newer`() {
        assertFalse(AppVersionComparator.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(AppVersionComparator.isNewerVersion("v1.0", "1.0.0"))
        assertFalse(AppVersionComparator.isNewerVersion("1.0.0", "1.0.1"))
        assertFalse(AppVersionComparator.isNewerVersion("1.0.0-beta", "1.0.0"))
    }

    @Test
    fun `build metadata and tag prefixes are ignored`() {
        assertEquals(0, AppVersionComparator.compare("v1.2.3+build.7", "1.2.3"))
        assertEquals(0, AppVersionComparator.compare("release-1.2.3", "1.2.3"))
        assertTrue(AppVersionComparator.isNewerVersion("release-v1.2.4", "1.2.3"))
    }

    @Test
    fun `normalize strips leading v`() {
        assertEquals("1.2.3", AppVersionComparator.normalize("v1.2.3"))
        assertEquals("1.2.3", AppVersionComparator.normalize(" V1.2.3 "))
    }
}
