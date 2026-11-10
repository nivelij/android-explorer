package com.android_explorer.data

import com.android_explorer.data.StorageBreakdown.Companion.MEDIA_TYPE_AUDIO
import com.android_explorer.data.StorageBreakdown.Companion.MEDIA_TYPE_IMAGE
import com.android_explorer.data.StorageBreakdown.Companion.MEDIA_TYPE_VIDEO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StorageBreakdownTest {

    @Test
    fun mediaTypesWinOverExtension() {
        assertEquals(StorageKind.IMAGES, StorageBreakdown.classify(MEDIA_TYPE_IMAGE, "scan.pdf"))
        assertEquals(StorageKind.AUDIO, StorageBreakdown.classify(MEDIA_TYPE_AUDIO, "song.mp3"))
        assertEquals(StorageKind.VIDEO, StorageBreakdown.classify(MEDIA_TYPE_VIDEO, "clip.mp4"))
    }

    @Test
    fun documentsMatchByExtensionCaseInsensitively() {
        assertEquals(StorageKind.DOCUMENTS, StorageBreakdown.classify(0, "Invoice.PDF"))
        assertEquals(StorageKind.DOCUMENTS, StorageBreakdown.classify(0, "notes.md"))
    }

    @Test
    fun everythingElseIsOther() {
        assertNull(StorageBreakdown.classify(0, "game.chd"))
        assertNull(StorageBreakdown.classify(0, "noextension"))
        assertNull(StorageBreakdown.classify(0, null))
    }

    @Test
    fun sumsBytesAndCountsPerKind() {
        val b = StorageBreakdown.sum(
            sequenceOf(
                Triple(MEDIA_TYPE_IMAGE, "a.jpg", 100L),
                Triple(MEDIA_TYPE_IMAGE, "b.png", 50L),
                Triple(0, "c.pdf", 30L),
                Triple(0, "d.chd", 999L),
                Triple(MEDIA_TYPE_VIDEO, "e.mp4", -1L),
            ),
        )
        assertEquals(150L, b.bytesOf(StorageKind.IMAGES))
        assertEquals(2, b.countOf(StorageKind.IMAGES))
        assertEquals(30L, b.bytesOf(StorageKind.DOCUMENTS))
        assertEquals(0L, b.bytesOf(StorageKind.VIDEO))
        assertEquals(1, b.countOf(StorageKind.VIDEO))
        assertEquals(0L, b.bytesOf(StorageKind.AUDIO))
    }
}
