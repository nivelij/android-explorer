package com.android_explorer.data.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleNativeTest {
    private fun google(type: String) = "application/vnd.google-apps.$type"

    @Test
    fun `docs, slides, sheets and drawings have a viewable export`() {
        assertEquals(DriveExport.PDF, exportFor(google("document")))
        assertEquals(DriveExport.PDF, exportFor(google("presentation")))
        assertEquals(DriveExport.SHEET, exportFor(google("spreadsheet")))
        assertEquals(DriveExport.PNG, exportFor(google("drawing")))
    }

    @Test
    fun `other google types are native but have no export`() {
        for (type in listOf("form", "site", "vid", "script", "map")) {
            assertTrue(type, isGoogleNative(google(type)))
            assertNull(type, exportFor(google(type)))
        }
    }

    @Test
    fun `folders, shortcuts and ordinary files are not native documents`() {
        for (mime in listOf(DRIVE_FOLDER_MIME, DRIVE_SHORTCUT_MIME, "application/pdf", "")) {
            assertFalse(mime, isGoogleNative(mime))
            assertNull(mime, googleTypeLabel(mime))
        }
    }

    @Test
    fun `export name appends the extension and is a valid file name`() {
        assertEquals("Plan v1.2.pdf", exportFileName("Plan v1.2", DriveExport.PDF))
        assertEquals("Q1_Q2 budget.gsheetweb", exportFileName("Q1/Q2 budget", DriveExport.SHEET))
        assertTrue(exportFileName("予".repeat(300), DriveExport.PDF).toByteArray().size <= 255)
    }
}
