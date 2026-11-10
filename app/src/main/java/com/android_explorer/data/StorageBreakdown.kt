package com.android_explorer.data

/** The slices of the Home storage bar, in the order they are drawn. Everything else is "other". */
enum class StorageKind { VIDEO, IMAGES, AUDIO, DOCUMENTS }

/** Bytes and file counts per [StorageKind], summed from MediaStore. */
data class StorageBreakdown(
    val bytes: Map<StorageKind, Long>,
    val counts: Map<StorageKind, Int>,
) {
    fun bytesOf(kind: StorageKind): Long = bytes[kind] ?: 0L
    fun countOf(kind: StorageKind): Int = counts[kind] ?: 0

    companion object {
        // MediaStore.Files.FileColumns.MEDIA_TYPE_* values, inlined so the classifier stays pure JVM.
        const val MEDIA_TYPE_IMAGE = 1
        const val MEDIA_TYPE_AUDIO = 2
        const val MEDIA_TYPE_VIDEO = 3

        /**
         * Documents are matched by extension, exactly like the Documents category, so the count on
         * Home agrees with what the category screen lists.
         */
        fun classify(mediaType: Int, displayName: String?): StorageKind? = when (mediaType) {
            MEDIA_TYPE_IMAGE -> StorageKind.IMAGES
            MEDIA_TYPE_AUDIO -> StorageKind.AUDIO
            MEDIA_TYPE_VIDEO -> StorageKind.VIDEO
            else -> {
                val ext = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
                if (ext in MediaStoreRepository.DOC_EXTENSIONS) StorageKind.DOCUMENTS else null
            }
        }

        fun sum(rows: Sequence<Triple<Int, String?, Long>>): StorageBreakdown {
            val bytes = HashMap<StorageKind, Long>()
            val counts = HashMap<StorageKind, Int>()
            for ((mediaType, name, size) in rows) {
                val kind = classify(mediaType, name) ?: continue
                bytes[kind] = (bytes[kind] ?: 0L) + size.coerceAtLeast(0L)
                counts[kind] = (counts[kind] ?: 0) + 1
            }
            return StorageBreakdown(bytes, counts)
        }
    }
}
