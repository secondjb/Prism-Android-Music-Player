package com.secondjb.prism.ui.theme

import androidx.compose.ui.graphics.Color

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "System"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light");

    companion object {
        fun fromKey(value: String?): ThemeMode {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: SYSTEM
        }
    }
}

enum class ColorSource(val key: String, val label: String) {
    CURRENT_SONG("CURRENT_SONG", "Current Song"),
    CUSTOM("CUSTOM", "Custom Color");

    companion object {
        fun fromKey(value: String?): ColorSource {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: CURRENT_SONG
        }
    }
}

enum class SeekbarStyle(val key: String, val label: String) {
    WAVY("WAVY", "Wavy"),
    COMET("COMET", "Comet"),
    EXPRESSIVE("EXPRESSIVE", "Expressive"),
    STANDARD("STANDARD", "Standard");

    companion object {
        fun fromKey(value: String?): SeekbarStyle {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: WAVY
        }
    }
}

enum class ArtworkDisplayMode(val key: String, val label: String) {
    POND_REFLECTION("POND_REFLECTION", "Pond Reflection"),
    CLASSIC("CLASSIC", "Classic");

    companion object {
        fun fromKey(value: String?): ArtworkDisplayMode {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: POND_REFLECTION
        }
    }
}

enum class LyricsPresentationMode(val key: String, val label: String) {
    STANDALONE_PAGE("STANDALONE_PAGE", "Standalone Page"),
    IMMERSIVE_OVER_ART("IMMERSIVE_OVER_ART", "Immersive Over Art");

    companion object {
        fun fromKey(value: String?): LyricsPresentationMode {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: STANDALONE_PAGE
        }
    }
}

enum class NavShortcutAction(val key: String, val label: String) {
    NONE("NONE", "None"),
    OPEN_NOW_PLAYING("OPEN_NOW_PLAYING", "Open Now Playing"),
    OPEN_STATS("OPEN_STATS", "Open Listening Stats"),
    OPEN_RECENT_PLAYLIST("OPEN_RECENT_PLAYLIST", "Open Recent Playlist"),
    OPEN_LYRICS("OPEN_LYRICS", "Open Lyrics"),
    OPEN_QUEUE("OPEN_QUEUE", "Open Queue"),
    OPEN_SLEEP_TIMER("OPEN_SLEEP_TIMER", "Open Sleep Timer"),
    OPEN_DEVICE_SWITCHER("OPEN_DEVICE_SWITCHER", "Open Device Switcher"),
    OPEN_ARTISTS("OPEN_ARTISTS", "Open Artists"),
    OPEN_ALBUMS("OPEN_ALBUMS", "Open Albums"),
    OPEN_SEARCH("OPEN_SEARCH", "Open Search");

    companion object {
        fun fromKey(value: String?, fallback: NavShortcutAction = NONE): NavShortcutAction {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: fallback
        }
    }
}

enum class SongsViewStyle(val key: String, val label: String) {
    COMPACT_LIST("COMPACT_LIST", "Compact List"),
    COMFORTABLE_LIST("COMFORTABLE_LIST", "Comfortable List"),
    EDITORIAL_CARD("EDITORIAL_CARD", "Editorial Card"),
    GRID_2COL("GRID_2COL", "2-Column Grid");

    companion object {
        fun fromKey(value: String?): SongsViewStyle {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: COMFORTABLE_LIST
        }
    }
}

enum class CollectionViewStyle(val key: String, val label: String) {
    COMPACT_LIST("COMPACT_LIST", "Compact List"),
    COMFORTABLE_LIST("COMFORTABLE_LIST", "Comfortable List"),
    EDITORIAL_CARD("EDITORIAL_CARD", "Editorial Card"),
    GRID_2COL("GRID_2COL", "2-Column Grid"),
    GRID_3COL("GRID_3COL", "3-Column Grid");

    companion object {
        fun fromKey(value: String?, fallback: CollectionViewStyle = COMFORTABLE_LIST): CollectionViewStyle {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: fallback
        }
    }
}

val DefaultLibraryTabOrder: List<String> = listOf("PLAYLISTS", "ARTISTS", "SONGS", "ALBUMS")

data class PrismSeedPreset(
    val id: String,
    val name: String,
    val argb: Int
) {
    val color: Color get() = Color(argb)
}

val PrismSeedPresets: List<PrismSeedPreset> = listOf(
    PrismSeedPreset("sapphire", "Sapphire", 0xFF4D8BFF.toInt()),
    PrismSeedPreset("violet", "Violet", 0xFF8B5CF6.toInt()),
    PrismSeedPreset("rose", "Rose", 0xFFF43F5E.toInt()),
    PrismSeedPreset("emerald", "Emerald", 0xFF10B981.toInt()),
    PrismSeedPreset("amber", "Amber", 0xFFF59E0B.toInt()),
    PrismSeedPreset("teal", "Teal", 0xFF14B8A6.toInt()),
    PrismSeedPreset("crimson", "Crimson", 0xFFE11D48.toInt()),
    PrismSeedPreset("indigo", "Indigo", 0xFF6366F1.toInt())
)

data class TrackActionSpec(
    val id: String,
    val label: String,
    val shortLabel: String
)

val AllTrackActions: List<TrackActionSpec> = listOf(
    TrackActionSpec("play_now", "Play Now", "Play"),
    TrackActionSpec("play_next", "Play Next", "Next"),
    TrackActionSpec("add_to_playlist", "Add to Playlist", "Playlist"),
    TrackActionSpec("add_to_queue", "Add to Queue", "Queue"),
    TrackActionSpec("go_to_queue", "Go to Queue", "Go Queue"),
    TrackActionSpec("go_to_album", "Go to Album", "Album"),
    TrackActionSpec("go_to_artist", "Go to Artist", "Artist")
)

const val EmptyTrackActionSlot = "_EMPTY_"

val DefaultTrackActionRows: List<List<String>> = listOf(
    listOf("play_now", "play_next"),
    listOf("add_to_playlist", "add_to_queue")
)

val DefaultTrackActionsOrder: List<String> = DefaultTrackActionRows.flatten()
