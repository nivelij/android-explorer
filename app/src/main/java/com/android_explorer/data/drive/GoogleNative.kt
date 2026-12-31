package com.android_explorer.data.drive

const val DRIVE_SHORTCUT_MIME = "application/vnd.google-apps.shortcut"
private const val NATIVE_PREFIX = "application/vnd.google-apps."

/**
 * Extension of a cached Google Sheets export. Deliberately not `.zip` (which would open as an archive)
 * nor `.gsheet` (which Drive for desktop uses for its own pointer files).
 */
const val SHEET_EXPORT_EXTENSION = "gsheetweb"

/**
 * What a Google-native file is converted to for viewing. These files have no bytes of their own, so
 * Drive refuses a plain download and they have to be exported.
 */
enum class DriveExport(val mimeType: String, val extension: String) {
    PDF("application/pdf", "pdf"),
    PNG("image/png", "png"),

    // The zipped web page rather than PDF (cuts wide sheets into pages) or CSV (first tab only).
    SHEET("application/zip", SHEET_EXPORT_EXTENSION),
}

/** True for Docs, Sheets, Forms, … but not for folders and shortcuts, which Drive also types this way. */
fun isGoogleNative(mimeType: String): Boolean =
    mimeType.startsWith(NATIVE_PREFIX) && mimeType != DRIVE_FOLDER_MIME && mimeType != DRIVE_SHORTCUT_MIME

/** The export to view [mimeType] with, or null when Google offers none we can show (Forms, Sites, …). */
fun exportFor(mimeType: String): DriveExport? = when (mimeType.removePrefix(NATIVE_PREFIX)) {
    "document", "presentation" -> DriveExport.PDF
    "spreadsheet" -> DriveExport.SHEET
    "drawing" -> DriveExport.PNG
    else -> null
}

/** Display name of a Google-native type, or null when [mimeType] is an ordinary file. */
fun googleTypeLabel(mimeType: String): String? = when {
    !isGoogleNative(mimeType) -> null
    else -> when (mimeType.removePrefix(NATIVE_PREFIX)) {
        "document" -> "Google Docs"
        "spreadsheet" -> "Google Sheets"
        "presentation" -> "Google Slides"
        "drawing" -> "Google Drawings"
        "form" -> "Google Forms"
        "site" -> "Google Sites"
        "vid" -> "Google Vids"
        "script" -> "Apps Script"
        "map" -> "Google My Maps"
        else -> "Google file"
    }
}

/** Opens in the matching Google app when installed, else the browser. */
fun driveWebUrl(fileId: String): String = "https://drive.google.com/open?id=$fileId"

// Bytes, not chars, are limited to 255 by the filesystem; 80 chars stays below it in any script.
private const val MAX_EXPORT_NAME = 80

/** Drive allows '/' in names; a local file doesn't. */
fun localFileName(name: String): String = name.replace('/', '_').ifBlank { "Untitled" }

/** Appends the extension instead of replacing one, since "Plan v1.2" has no extension to replace. */
fun exportFileName(name: String, export: DriveExport): String =
    "${localFileName(name).take(MAX_EXPORT_NAME)}.${export.extension}"
