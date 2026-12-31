package com.android_explorer.data.drive

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * A Google Sheets "web page" export: a zip with one HTML page per tab at its root plus a shared
 * `resources/` folder (stylesheet, images, chart scripts). Entries come in the sheet's own tab order.
 */
class SheetExport(file: File) : Closeable {
    private val zip = ZipFile(file)
    private val pages: List<String>
    val tabs: List<String>

    init {
        pages = zip.entries().asSequence().map { it.name }
            .filter { it.endsWith(HTML) && !it.startsWith(RESOURCES) }.toList()
        if (pages.isEmpty()) {
            zip.close()
            throw IOException("No sheets in export")
        }
        tabs = pages.map { it.removeSuffix(HTML) }
    }

    /** The HTML of tab [index], or null when out of range. */
    fun page(index: Int): InputStream? = pages.getOrNull(index)?.let { open(it) }

    /** A file from the shared `resources/` folder; null when missing. */
    fun resource(name: String): InputStream? = open("$RESOURCES$name")

    private fun open(entry: String): InputStream? = zip.getEntry(entry)?.let { zip.getInputStream(it) }

    override fun close() = zip.close()

    private companion object {
        const val HTML = ".html"
        const val RESOURCES = "resources/"
    }
}
