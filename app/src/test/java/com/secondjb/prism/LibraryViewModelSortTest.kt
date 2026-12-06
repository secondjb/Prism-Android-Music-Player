package com.secondjb.prism

import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.screens.library.LibraryUiState
import com.secondjb.prism.ui.screens.library.SongSortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LibraryViewModelSortTest {

    @Test
    fun `filteredTracks and pcIndexMap are memoized per LibraryUiState instance`() {
        val tracks = listOf(
            Track(id = "2", uri = "file:///b.mp3", title = "Beta", artist = "Artist", album = "Album", durationMs = 100_000),
            Track(id = "1", uri = "file:///a.mp3", title = "Alpha", artist = "Artist", album = "Album", durationMs = 100_000)
        )
        val state = LibraryUiState(
            tracks = tracks,
            songSortOption = SongSortOption.TITLE_ASC,
            pcTrackOrderList = listOf("a.mp3|Alpha|Artist", "b.mp3|Beta|Artist")
        )

        val firstRead = state.filteredTracks
        val secondRead = state.filteredTracks
        assertSame("filteredTracks should be memoized on LibraryUiState", firstRead, secondRead)
        assertEquals(listOf("1", "2"), firstRead.map { it.id })

        val firstMap = state.pcIndexMap
        val secondMap = state.pcIndexMap
        assertSame("pcIndexMap should be memoized on LibraryUiState", firstMap, secondMap)
    }
}
