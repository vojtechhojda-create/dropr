package com.example

import com.example.core.about.Licenses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LicensesTest {

    @Test
    fun `all declared libraries use only Apache 2, MIT, or BSD licenses`() {
        assertTrue(Licenses.all.isNotEmpty())
        for (lib in Licenses.all) {
            assertTrue(
                "Disallowed license ${lib.licenseName} for ${lib.name}",
                lib.licenseName in Licenses.allowedLicenses,
            )
            assertFalse("GPL forbidden for ${lib.name}", lib.licenseName.contains("GPL", ignoreCase = true))
        }
        val names = Licenses.all.map { it.name }.joinToString(" ")
        assertTrue("CameraX must be attributed", names.contains("CameraX"))
        assertTrue("Coil must be attributed", names.contains("Coil"))
        assertFalse("Test-only JUnit should not be listed as runtime APK lib", names.contains("JUnit"))
        assertEquals(
            com.example.core.prefs.SaveDestinationMode.DOWNLOADS,
            com.example.core.prefs.UserPreferences().saveMode,
        )
    }
}
