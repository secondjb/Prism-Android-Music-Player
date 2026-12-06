package com.secondjb.prism

import com.secondjb.prism.core.data.hasLibraryChanged
import com.secondjb.prism.domain.model.Track
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCacheDatabaseTest {

    @Test
    fun `hasLibraryChanged detects additions, removals, and metadata edits`() {
        val t1 = Track(id = "1", uri = "u1", title = "One", artist = "A", album = "Al", durationMs = 1000, filePath = "/1.mp3")
        val t2 = Track(id = "2", uri = "u2", title = "Two", artist = "B", album = "Al", durationMs = 2000, filePath = "/2.mp3")

        assertFalse(hasLibraryChanged(listOf(t1, t2), listOf(t1, t2)))
        assertTrue(hasLibraryChanged(listOf(t1), listOf(t1, t2)))
        assertTrue(hasLibraryChanged(listOf(t1, t2), listOf(t1, t2.copy(title = "Two (Remastered)"))))
    }
}
