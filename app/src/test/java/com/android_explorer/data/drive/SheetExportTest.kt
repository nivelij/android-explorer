package com.android_explorer.data.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SheetExportTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun zipOf(vararg entries: Pair<String, String>): File = tmp.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, body) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray())
            }
        }
    }

    @Test
    fun `tabs keep the sheet's own order, not alphabetical`() {
        val file = zipOf("1.7.html" to "a", "ホーム.html" to "b", "1.4.html" to "c", "resources/sheet.css" to "css")
        SheetExport(file).use { sheet ->
            assertEquals(listOf("1.7", "ホーム", "1.4"), sheet.tabs)
            assertEquals("b", sheet.page(1)?.reader()?.readText())
            assertEquals("css", sheet.resource("sheet.css")?.reader()?.readText())
            assertNull(sheet.page(3))
            assertNull(sheet.resource("missing.png"))
        }
    }

    @Test
    fun `an archive without pages is rejected`() {
        assertThrows(IOException::class.java) { SheetExport(zipOf("resources/sheet.css" to "css")) }
    }
}
