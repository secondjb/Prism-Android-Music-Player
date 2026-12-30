package com.secondjb.prism.core.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.theme.ArtworkDisplayMode
import com.secondjb.prism.ui.theme.CollectionViewStyle
import com.secondjb.prism.ui.theme.ColorSource
import com.secondjb.prism.ui.theme.DefaultLibraryTabOrder
import com.secondjb.prism.ui.theme.DefaultTrackActionRows
import com.secondjb.prism.ui.theme.DefaultTrackActionsOrder
import com.secondjb.prism.ui.theme.EmptyTrackActionSlot
import com.secondjb.prism.ui.theme.LyricsPresentationMode
import com.secondjb.prism.ui.theme.NavShortcutAction
import com.secondjb.prism.ui.theme.SeekbarStyle
import com.secondjb.prism.ui.theme.SongsViewStyle
import com.secondjb.prism.ui.theme.ThemeMode
import java.io.File
import java.util.UUID

@Serializable
data class PairedDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val token: String,
    val isFamilyMember: Boolean = false,
    val lastConnectedTimeMs: Long = System.currentTimeMillis(),
    val deviceId: String? = null
)

@Serializable
data class PersistedQueueState(
    val userQueue: List<Track> = emptyList(),
    val contextQueue: List<Track> = emptyList(),
    val originalQueue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrackId: String? = null,
    val activePlaylistId: String? = null,
    val positionMs: Long = 0L,
    val isShuffled: Boolean = false,
    val repeatMode: String = "OFF"
)

enum class AllSongsQuickAction(val key: String, val label: String) {
    FAVORITE("FAVORITE", "Favorite"),
    ADD_TO_QUEUE("ADD_TO_QUEUE", "Add to Queue"),
    PLAY_NEXT("PLAY_NEXT", "Play Next");

    companion object {
        fun fromKey(value: String?): AllSongsQuickAction {
            return entries.firstOrNull {
                it.key.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: FAVORITE
        }
    }
}

/**
 * Manages persisted user preferences for Prism Android with feature parity to Prism Windows.
 */
data class PrismPreferences(
    // Library
    val minDurationSeconds: Int = 10,
    val enabledFormats: Set<String> = setOf("FLAC", "MP3", "M4A", "WAV", "OGG", "OPUS"),
    val autoScanOnStartup: Boolean = true,
    val includedFolders: Set<String> = emptySet(),
    val excludedFolders: Set<String> = emptySet(),

    // Audio & Playback
    val isGaplessEnabled: Boolean = true,
    val replayGainMode: String = "track", // "track", "album", "off"
    val crossfadeDurationSeconds: Int = 0, // 0, 2, 4, 6
    val isShuffleEnabled: Boolean = false,
    val repeatMode: String = "OFF", // "OFF", "ALL", "ONE"

    // Navigation & View
    val defaultStartupScreen: String = "Home",
    val librarySortOrder: String = "title_asc",
    val songSortOption: String = "TITLE_ASC",
    val albumSortOption: String = "TITLE_ASC",
    val artistSortOption: String = "NAME_ASC",
    val playlistSortOption: String = "NAME_ASC",
    val libraryFilterChip: String = "ALL_SONGS",
    val allSongsQuickAction: String = AllSongsQuickAction.FAVORITE.key,
    val sleepTimerFinishLastSong: Boolean = false,
    val downloadArtistImages: Boolean = true,
    val artistImagesWifiOnly: Boolean = true,

    // Lyrics & Visuals
    val lrclibAutoFetch: Boolean = false, // Offline-first default
    val preferOnlineLyrics: Boolean = false,
    val isRomanizationEnabled: Boolean = true,
    val isWavySeekbarEnabled: Boolean = true,
    val lyricsRomanizationMode: String = "OFF",
    val lyricsTranslationMode: String = "OFF",
    val lyricsFontScale: Float = 1.0f,
    val colorOsLiveLyricsEnabled: Boolean = false,

    // Theme & Appearance
    val isDynamicThemingEnabled: Boolean = true,
    val darkThemeMode: String = "system", // "system", "dark", "light"
    val themeMode: String = ThemeMode.SYSTEM.key,
    val oledBlack: Boolean = false,
    val colorSource: String = ColorSource.CURRENT_SONG.key,
    val customSeedColorArgb: Int = 0xFF4D8BFF.toInt(),
    val nowPlayingSeekbarStyle: String = SeekbarStyle.WAVY.key,
    val miniPlayerSeekbarStyle: String = SeekbarStyle.COMET.key,
    val nowPlayingArtworkMode: String = ArtworkDisplayMode.POND_REFLECTION.key,
    val lyricsPresentationMode: String = LyricsPresentationMode.STANDALONE_PAGE.key,
    val showStatsNavTab: Boolean = false,
    val homeDoubleTapAction: String = NavShortcutAction.OPEN_STATS.key,
    val libraryDoubleTapAction: String = NavShortcutAction.OPEN_NOW_PLAYING.key,
    val settingsDoubleTapAction: String = NavShortcutAction.NONE.key,
    val songsViewStyle: String = SongsViewStyle.COMFORTABLE_LIST.key,
    val artistsViewStyle: String = CollectionViewStyle.COMFORTABLE_LIST.key,
    val albumsViewStyle: String = CollectionViewStyle.GRID_2COL.key,
    val playlistsViewStyle: String = CollectionViewStyle.GRID_2COL.key,
    val showFormatBadgeInLibrary: Boolean = true,
    val libraryTabOrder: List<String> = DefaultLibraryTabOrder,
    val hiddenLibraryTabs: Set<String> = emptySet(),
    val trackActionsOrder: List<String> = DefaultTrackActionsOrder,
    val trackActionRows: List<List<String>> = DefaultTrackActionRows,
    val trackActionsHidden: Set<String> = emptySet(),

    // Listening Stats & Companion Sync
    val autoSyncStats: Boolean = true,
    val autoBackupStats: Boolean = true,
    val preventDoubleCounting: Boolean = true,
    val isStatsCollectionEnabled: Boolean = true,
    val statsOnlySync: Boolean = false,
    val isDeviceFamilyEnabled: Boolean = false,
    val simultaneousConflictMode: String = "DESYNC", // "DESYNC", "REMOTE", "LOCAL"

    // App Updates
    val checkUpdatesOnStartup: Boolean = true
)

class PrismPreferencesRepository internal constructor(
    private val prefs: SharedPreferences,
    private val filesDir: File
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        filesDir = context.applicationContext.filesDir
    )

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val queueFileLock = Any()
    private val persistedQueueFile: File by lazy {
        File(filesDir, PERSISTED_QUEUE_FILE)
    }

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<PrismPreferences> = _preferences.asStateFlow()

    private val _pcTrackOrder = MutableStateFlow<List<String>>(getPcTrackOrderList())
    val pcTrackOrderFlow: StateFlow<List<String>> = _pcTrackOrder.asStateFlow()

    private fun loadPreferences(): PrismPreferences {
        return PrismPreferences(
            minDurationSeconds = prefs.getInt(KEY_MIN_DURATION, 10),
            enabledFormats = prefs.getStringSet(KEY_FORMATS, setOf("FLAC", "MP3", "M4A", "WAV", "OGG", "OPUS")) ?: setOf("FLAC", "MP3", "M4A", "WAV", "OGG", "OPUS"),
            autoScanOnStartup = prefs.getBoolean(KEY_AUTO_SCAN, true),
            includedFolders = prefs.getStringSet(KEY_INCLUDED_FOLDERS, emptySet()) ?: emptySet(),
            excludedFolders = prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet()) ?: emptySet(),
            isGaplessEnabled = prefs.getBoolean(KEY_GAPLESS, true),
            replayGainMode = prefs.getString(KEY_REPLAY_GAIN, "track") ?: "track",
            crossfadeDurationSeconds = prefs.getInt(KEY_CROSSFADE, 0),
            lrclibAutoFetch = prefs.getBoolean(KEY_LRCLIB, false),
            preferOnlineLyrics = prefs.getBoolean(KEY_PREFER_ONLINE, false),
            isRomanizationEnabled = prefs.getBoolean(KEY_ROMANIZATION, true),
            isWavySeekbarEnabled = prefs.getBoolean(KEY_WAVY_SEEKBAR, true),
            lyricsRomanizationMode = prefs.getString(KEY_LYRICS_ROMANIZATION_MODE, "OFF") ?: "OFF",
            lyricsTranslationMode = prefs.getString(KEY_LYRICS_TRANSLATION_MODE, "OFF") ?: "OFF",
            lyricsFontScale = prefs.getFloat(KEY_LYRICS_FONT_SCALE, 1.0f),
            colorOsLiveLyricsEnabled = prefs.getBoolean(KEY_COLOROS_LIVE_LYRICS_ENABLED, false),
            isDynamicThemingEnabled = prefs.getBoolean(KEY_DYNAMIC_THEME, true),
            darkThemeMode = prefs.getString(KEY_DARK_THEME_MODE, "system") ?: "system",
            themeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, prefs.getString(KEY_DARK_THEME_MODE, ThemeMode.SYSTEM.key))).key,
            oledBlack = prefs.getBoolean(KEY_OLED_BLACK, false),
            colorSource = ColorSource.fromKey(prefs.getString(KEY_COLOR_SOURCE, ColorSource.CURRENT_SONG.key)).key,
            customSeedColorArgb = prefs.getInt(KEY_CUSTOM_SEED_COLOR_ARGB, 0xFF4D8BFF.toInt()),
            nowPlayingSeekbarStyle = SeekbarStyle.fromKey(prefs.getString(KEY_NOW_PLAYING_SEEKBAR_STYLE, SeekbarStyle.WAVY.key)).key,
            miniPlayerSeekbarStyle = SeekbarStyle.fromKey(prefs.getString(KEY_MINI_PLAYER_SEEKBAR_STYLE, SeekbarStyle.COMET.key)).key,
            nowPlayingArtworkMode = ArtworkDisplayMode.fromKey(prefs.getString(KEY_NOW_PLAYING_ARTWORK_MODE, ArtworkDisplayMode.POND_REFLECTION.key)).key,
            lyricsPresentationMode = LyricsPresentationMode.fromKey(prefs.getString(KEY_LYRICS_PRESENTATION_MODE, LyricsPresentationMode.STANDALONE_PAGE.key)).key,
            showStatsNavTab = prefs.getBoolean(KEY_SHOW_STATS_NAV_TAB, false),
            homeDoubleTapAction = NavShortcutAction.fromKey(prefs.getString(KEY_HOME_DOUBLE_TAP_ACTION, NavShortcutAction.OPEN_STATS.key), NavShortcutAction.OPEN_STATS).key,
            libraryDoubleTapAction = NavShortcutAction.fromKey(prefs.getString(KEY_LIBRARY_DOUBLE_TAP_ACTION, NavShortcutAction.OPEN_NOW_PLAYING.key), NavShortcutAction.OPEN_NOW_PLAYING).key,
            settingsDoubleTapAction = NavShortcutAction.fromKey(prefs.getString(KEY_SETTINGS_DOUBLE_TAP_ACTION, NavShortcutAction.NONE.key), NavShortcutAction.NONE).key,
            songsViewStyle = SongsViewStyle.fromKey(prefs.getString(KEY_SONGS_VIEW_STYLE, SongsViewStyle.COMFORTABLE_LIST.key)).key,
            artistsViewStyle = CollectionViewStyle.fromKey(prefs.getString(KEY_ARTISTS_VIEW_STYLE, CollectionViewStyle.COMFORTABLE_LIST.key), CollectionViewStyle.COMFORTABLE_LIST).key,
            albumsViewStyle = CollectionViewStyle.fromKey(prefs.getString(KEY_ALBUMS_VIEW_STYLE, CollectionViewStyle.GRID_2COL.key), CollectionViewStyle.GRID_2COL).key,
            playlistsViewStyle = CollectionViewStyle.fromKey(prefs.getString(KEY_PLAYLISTS_VIEW_STYLE, CollectionViewStyle.GRID_2COL.key), CollectionViewStyle.GRID_2COL).key,
            showFormatBadgeInLibrary = prefs.getBoolean(KEY_SHOW_FORMAT_BADGE_IN_LIBRARY, true),
            libraryTabOrder = loadLibraryTabOrder(),
            hiddenLibraryTabs = prefs.getStringSet(KEY_HIDDEN_LIBRARY_TABS, emptySet())?.toSet() ?: emptySet(),
            trackActionsOrder = loadTrackActionsOrder(),
            trackActionRows = loadTrackActionRows(),
            trackActionsHidden = prefs.getStringSet(KEY_TRACK_ACTIONS_HIDDEN, emptySet())?.toSet() ?: emptySet(),
            autoSyncStats = prefs.getBoolean(KEY_AUTO_SYNC_STATS, true),
            autoBackupStats = prefs.getBoolean(KEY_AUTO_BACKUP_STATS, true),
            preventDoubleCounting = prefs.getBoolean(KEY_PREVENT_DOUBLE_COUNTING, true),
            isStatsCollectionEnabled = prefs.getBoolean(KEY_STATS_COLLECTION_ENABLED, true),
            statsOnlySync = prefs.getBoolean(KEY_STATS_ONLY_SYNC, false),
            isDeviceFamilyEnabled = prefs.getBoolean(KEY_DEVICE_FAMILY_ENABLED, false),
            simultaneousConflictMode = prefs.getString(KEY_SIMULTANEOUS_CONFLICT_MODE, "DESYNC") ?: "DESYNC",
            checkUpdatesOnStartup = prefs.getBoolean(KEY_CHECK_UPDATES_ON_STARTUP, true),
            isShuffleEnabled = prefs.getBoolean(KEY_SHUFFLE_ENABLED, false),
            repeatMode = prefs.getString(KEY_REPEAT_MODE, "OFF") ?: "OFF",
            defaultStartupScreen = prefs.getString(KEY_DEFAULT_STARTUP_SCREEN, "Home") ?: "Home",
            librarySortOrder = prefs.getString(KEY_LIBRARY_SORT_ORDER, "title_asc") ?: "title_asc",
            songSortOption = prefs.getString(KEY_SONG_SORT_OPTION, "TITLE_ASC") ?: "TITLE_ASC",
            albumSortOption = prefs.getString(KEY_ALBUM_SORT_OPTION, "TITLE_ASC") ?: "TITLE_ASC",
            artistSortOption = prefs.getString(KEY_ARTIST_SORT_OPTION, "NAME_ASC") ?: "NAME_ASC",
            playlistSortOption = prefs.getString(KEY_PLAYLIST_SORT_OPTION, "NAME_ASC") ?: "NAME_ASC",
            libraryFilterChip = prefs.getString(KEY_LIBRARY_FILTER_CHIP, "ALL_SONGS") ?: "ALL_SONGS",
            allSongsQuickAction = AllSongsQuickAction.fromKey(prefs.getString(KEY_ALL_SONGS_QUICK_ACTION, AllSongsQuickAction.FAVORITE.key)).key,
            sleepTimerFinishLastSong = prefs.getBoolean(KEY_SLEEP_TIMER_FINISH_LAST_SONG, false),
            downloadArtistImages = prefs.getBoolean(KEY_DOWNLOAD_ARTIST_IMAGES, true),
            artistImagesWifiOnly = prefs.getBoolean(KEY_ARTIST_IMAGES_WIFI_ONLY, true)
        )
    }

    fun setDownloadArtistImages(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DOWNLOAD_ARTIST_IMAGES, enabled).apply()
        _preferences.value = _preferences.value.copy(downloadArtistImages = enabled)
    }

    fun setArtistImagesWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ARTIST_IMAGES_WIFI_ONLY, enabled).apply()
        _preferences.value = _preferences.value.copy(artistImagesWifiOnly = enabled)
    }

    fun setShuffleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHUFFLE_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(isShuffleEnabled = enabled)
    }

    fun setRepeatMode(mode: String) {
        prefs.edit().putString(KEY_REPEAT_MODE, mode).apply()
        _preferences.value = _preferences.value.copy(repeatMode = mode)
    }

    fun setDefaultStartupScreen(screen: String) {
        prefs.edit().putString(KEY_DEFAULT_STARTUP_SCREEN, screen).apply()
        _preferences.value = _preferences.value.copy(defaultStartupScreen = screen)
    }

    fun setLibrarySortOrder(sort: String) {
        prefs.edit().putString(KEY_LIBRARY_SORT_ORDER, sort).apply()
        _preferences.value = _preferences.value.copy(librarySortOrder = sort)
    }

    fun setSongSortOption(sort: String) {
        prefs.edit().putString(KEY_SONG_SORT_OPTION, sort).apply()
        _preferences.value = _preferences.value.copy(songSortOption = sort)
    }

    fun setAlbumSortOption(sort: String) {
        prefs.edit().putString(KEY_ALBUM_SORT_OPTION, sort).apply()
        _preferences.value = _preferences.value.copy(albumSortOption = sort)
    }

    fun setArtistSortOption(sort: String) {
        prefs.edit().putString(KEY_ARTIST_SORT_OPTION, sort).apply()
        _preferences.value = _preferences.value.copy(artistSortOption = sort)
    }

    fun setPlaylistSortOption(sort: String) {
        prefs.edit().putString(KEY_PLAYLIST_SORT_OPTION, sort).apply()
        _preferences.value = _preferences.value.copy(playlistSortOption = sort)
    }

    fun setLibraryFilterChip(chip: String) {
        prefs.edit().putString(KEY_LIBRARY_FILTER_CHIP, chip).apply()
        _preferences.value = _preferences.value.copy(libraryFilterChip = chip)
    }

    fun setAllSongsQuickAction(action: String) {
        val normalized = AllSongsQuickAction.fromKey(action).key
        prefs.edit().putString(KEY_ALL_SONGS_QUICK_ACTION, normalized).apply()
        _preferences.value = _preferences.value.copy(allSongsQuickAction = normalized)
    }

    fun setSleepTimerFinishLastSong(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SLEEP_TIMER_FINISH_LAST_SONG, enabled).apply()
        _preferences.value = _preferences.value.copy(sleepTimerFinishLastSong = enabled)
    }

    fun savePcTrackOrderList(order: List<String>) {
        try {
            val serialized = json.encodeToString(order)
            prefs.edit().putString(KEY_PC_TRACK_ORDER, serialized).apply()
            _pcTrackOrder.value = order
        } catch (e: Exception) {
            // ignore
        }
    }

    fun getPcTrackOrderList(): List<String> {
        val raw = prefs.getString(KEY_PC_TRACK_ORDER, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<String>>(raw)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun setMinDurationSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_MIN_DURATION, seconds).apply()
        _preferences.value = _preferences.value.copy(minDurationSeconds = seconds)
    }

    fun toggleFormat(format: String) {
        val current = _preferences.value.enabledFormats.toMutableSet()
        if (current.contains(format)) {
            if (current.size > 1) current.remove(format)
        } else {
            current.add(format)
        }
        prefs.edit().putStringSet(KEY_FORMATS, current).apply()
        _preferences.value = _preferences.value.copy(enabledFormats = current)
    }

    fun setGaplessEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GAPLESS, enabled).apply()
        _preferences.value = _preferences.value.copy(isGaplessEnabled = enabled)
    }

    fun setReplayGainMode(mode: String) {
        prefs.edit().putString(KEY_REPLAY_GAIN, mode).apply()
        _preferences.value = _preferences.value.copy(replayGainMode = mode)
    }

    fun setCrossfadeDuration(seconds: Int) {
        prefs.edit().putInt(KEY_CROSSFADE, seconds).apply()
        _preferences.value = _preferences.value.copy(crossfadeDurationSeconds = seconds)
    }

    fun setLrclibAutoFetch(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LRCLIB, enabled).apply()
        _preferences.value = _preferences.value.copy(lrclibAutoFetch = enabled)
    }

    fun setWavySeekbarEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAVY_SEEKBAR, enabled).apply()
        _preferences.value = _preferences.value.copy(isWavySeekbarEnabled = enabled)
    }

    fun setDynamicThemingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_THEME, enabled).apply()
        _preferences.value = _preferences.value.copy(isDynamicThemingEnabled = enabled)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _pairedDevices = MutableStateFlow(loadPairedDevices())
    val pairedDevices: StateFlow<List<PairedDevice>> = _pairedDevices.asStateFlow()

    private fun loadPairedDevices(): List<PairedDevice> {
        val raw = prefs.getString(KEY_PAIRED_DEVICES, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<PairedDevice>>(raw)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun savePairedDevice(device: PairedDevice) {
        val stableDeviceId = device.deviceId?.takeIf { it.isNotBlank() }
        val normalized = if (stableDeviceId != null) {
            device.copy(id = stableDeviceId, deviceId = stableDeviceId)
        } else {
            device
        }

        val current = _pairedDevices.value.filterNot { existing ->
            val existingStableId = existing.deviceId?.takeIf { it.isNotBlank() }
            val matchesStableId = stableDeviceId != null && (
                existingStableId == stableDeviceId || existing.id == stableDeviceId
            )
            val matchesToken = normalized.token.isNotBlank() && existing.token == normalized.token
            val matchesLegacyId = normalized.id.isNotBlank() && (
                existing.id == normalized.id || existingStableId == normalized.id
            )
            val matchesHostPort = existing.host == normalized.host && existing.port == normalized.port && (
                stableDeviceId == null || existingStableId == null || existingStableId == stableDeviceId
            )
            matchesStableId || matchesToken || matchesLegacyId || matchesHostPort
        }.toMutableList()
        current.add(0, normalized) // most recent at top
        val serialized = json.encodeToString(current)
        prefs.edit().putString(KEY_PAIRED_DEVICES, serialized).apply()
        _pairedDevices.value = current
    }

    fun removePairedDevice(deviceIdOrHost: String) {
        val updated = _pairedDevices.value.filter {
            it.id != deviceIdOrHost &&
                it.deviceId != deviceIdOrHost &&
                it.host != deviceIdOrHost &&
                it.token != deviceIdOrHost
        }
        val serialized = json.encodeToString(updated)
        prefs.edit().putString(KEY_PAIRED_DEVICES, serialized).apply()
        _pairedDevices.value = updated
    }

    fun addIncludedFolder(folder: String) {
        val clean = folder.trim()
        if (clean.isEmpty()) return
        val current = _preferences.value.includedFolders.toMutableSet().apply { add(clean) }
        prefs.edit().putStringSet(KEY_INCLUDED_FOLDERS, current).apply()
        _preferences.value = _preferences.value.copy(includedFolders = current)
    }

    fun removeIncludedFolder(folder: String) {
        val current = _preferences.value.includedFolders.toMutableSet().apply { remove(folder) }
        prefs.edit().putStringSet(KEY_INCLUDED_FOLDERS, current).apply()
        _preferences.value = _preferences.value.copy(includedFolders = current)
    }

    fun addExcludedFolder(folder: String) {
        val clean = folder.trim()
        if (clean.isEmpty()) return
        val current = _preferences.value.excludedFolders.toMutableSet().apply { add(clean) }
        prefs.edit().putStringSet(KEY_EXCLUDED_FOLDERS, current).apply()
        _preferences.value = _preferences.value.copy(excludedFolders = current)
    }

    fun removeExcludedFolder(folder: String) {
        val current = _preferences.value.excludedFolders.toMutableSet().apply { remove(folder) }
        prefs.edit().putStringSet(KEY_EXCLUDED_FOLDERS, current).apply()
        _preferences.value = _preferences.value.copy(excludedFolders = current)
    }

    fun setDarkThemeMode(mode: String) {
        val normalized = ThemeMode.fromKey(mode).key
        prefs.edit()
            .putString(KEY_DARK_THEME_MODE, normalized)
            .putString(KEY_THEME_MODE, normalized)
            .apply()
        _preferences.value = _preferences.value.copy(darkThemeMode = normalized, themeMode = normalized)
    }

    fun setThemeMode(mode: ThemeMode) {
        setDarkThemeMode(mode.key)
    }

    fun setOledBlack(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OLED_BLACK, enabled).apply()
        _preferences.value = _preferences.value.copy(oledBlack = enabled)
    }

    fun setColorSource(source: ColorSource) {
        prefs.edit().putString(KEY_COLOR_SOURCE, source.key).apply()
        _preferences.value = _preferences.value.copy(colorSource = source.key)
    }

    fun setCustomSeedColorArgb(argb: Int) {
        prefs.edit().putInt(KEY_CUSTOM_SEED_COLOR_ARGB, argb).apply()
        _preferences.value = _preferences.value.copy(customSeedColorArgb = argb)
    }

    fun setNowPlayingSeekbarStyle(style: SeekbarStyle) {
        prefs.edit().putString(KEY_NOW_PLAYING_SEEKBAR_STYLE, style.key).apply()
        _preferences.value = _preferences.value.copy(nowPlayingSeekbarStyle = style.key)
    }

    fun setMiniPlayerSeekbarStyle(style: SeekbarStyle) {
        prefs.edit().putString(KEY_MINI_PLAYER_SEEKBAR_STYLE, style.key).apply()
        _preferences.value = _preferences.value.copy(miniPlayerSeekbarStyle = style.key)
    }

    fun setNowPlayingArtworkMode(mode: ArtworkDisplayMode) {
        prefs.edit().putString(KEY_NOW_PLAYING_ARTWORK_MODE, mode.key).apply()
        _preferences.value = _preferences.value.copy(nowPlayingArtworkMode = mode.key)
    }

    fun setLyricsPresentationMode(mode: LyricsPresentationMode) {
        prefs.edit().putString(KEY_LYRICS_PRESENTATION_MODE, mode.key).apply()
        _preferences.value = _preferences.value.copy(lyricsPresentationMode = mode.key)
    }

    fun setShowStatsNavTab(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_STATS_NAV_TAB, show).apply()
        _preferences.value = _preferences.value.copy(showStatsNavTab = show)
    }

    fun setHomeDoubleTapAction(action: NavShortcutAction) {
        prefs.edit().putString(KEY_HOME_DOUBLE_TAP_ACTION, action.key).apply()
        _preferences.value = _preferences.value.copy(homeDoubleTapAction = action.key)
    }

    fun setLibraryDoubleTapAction(action: NavShortcutAction) {
        prefs.edit().putString(KEY_LIBRARY_DOUBLE_TAP_ACTION, action.key).apply()
        _preferences.value = _preferences.value.copy(libraryDoubleTapAction = action.key)
    }

    fun setSettingsDoubleTapAction(action: NavShortcutAction) {
        prefs.edit().putString(KEY_SETTINGS_DOUBLE_TAP_ACTION, action.key).apply()
        _preferences.value = _preferences.value.copy(settingsDoubleTapAction = action.key)
    }

    fun setSongsViewStyle(style: SongsViewStyle) {
        prefs.edit().putString(KEY_SONGS_VIEW_STYLE, style.key).apply()
        _preferences.value = _preferences.value.copy(songsViewStyle = style.key)
    }

    fun setArtistsViewStyle(style: CollectionViewStyle) {
        prefs.edit().putString(KEY_ARTISTS_VIEW_STYLE, style.key).apply()
        _preferences.value = _preferences.value.copy(artistsViewStyle = style.key)
    }

    fun setAlbumsViewStyle(style: CollectionViewStyle) {
        prefs.edit().putString(KEY_ALBUMS_VIEW_STYLE, style.key).apply()
        _preferences.value = _preferences.value.copy(albumsViewStyle = style.key)
    }

    fun setPlaylistsViewStyle(style: CollectionViewStyle) {
        prefs.edit().putString(KEY_PLAYLISTS_VIEW_STYLE, style.key).apply()
        _preferences.value = _preferences.value.copy(playlistsViewStyle = style.key)
    }

    fun setShowFormatBadgeInLibrary(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_FORMAT_BADGE_IN_LIBRARY, show).apply()
        _preferences.value = _preferences.value.copy(showFormatBadgeInLibrary = show)
    }

    private fun loadLibraryTabOrder(): List<String> {
        val raw = prefs.getString(KEY_LIBRARY_TAB_ORDER, null) ?: return DefaultLibraryTabOrder
        val parsed = raw.split(',').map { it.trim().uppercase() }.filter { it in DefaultLibraryTabOrder }.distinct()
        val missing = DefaultLibraryTabOrder.filterNot { it in parsed }
        return (parsed + missing).ifEmpty { DefaultLibraryTabOrder }
    }

    fun setLibraryTabOrder(order: List<String>) {
        val cleaned = order.map { it.trim().uppercase() }.filter { it in DefaultLibraryTabOrder }.distinct()
        val missing = DefaultLibraryTabOrder.filterNot { it in cleaned }
        val normalized = (cleaned + missing).ifEmpty { DefaultLibraryTabOrder }
        prefs.edit().putString(KEY_LIBRARY_TAB_ORDER, normalized.joinToString(",")).apply()
        _preferences.value = _preferences.value.copy(libraryTabOrder = normalized)
    }

    fun setHiddenLibraryTabs(hidden: Set<String>) {
        val cleaned = hidden.map { it.trim().uppercase() }.filter { it in DefaultLibraryTabOrder }.toSet()
        // Never allow hiding all library tabs
        val normalized = if (cleaned.size >= DefaultLibraryTabOrder.size) {
            cleaned.take(DefaultLibraryTabOrder.size - 1).toSet()
        } else {
            cleaned
        }
        prefs.edit().putStringSet(KEY_HIDDEN_LIBRARY_TABS, normalized).apply()
        _preferences.value = _preferences.value.copy(hiddenLibraryTabs = normalized)
    }

    private fun loadTrackActionsOrder(): List<String> {
        val raw = prefs.getString(KEY_TRACK_ACTIONS_ORDER, null) ?: return DefaultTrackActionsOrder
        val parsed = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parsed.isEmpty()) return DefaultTrackActionsOrder
        val isLegacyDefault = parsed.firstOrNull()?.equals("play_next", ignoreCase = true) == true &&
            (parsed.any { it.equals("go_to_album", ignoreCase = true) } ||
                parsed.any { it.equals("go_to_artist", ignoreCase = true) })
        if (isLegacyDefault) {
            prefs.edit().putString(KEY_TRACK_ACTIONS_ORDER, DefaultTrackActionsOrder.joinToString(",")).apply()
            return DefaultTrackActionsOrder
        }
        return parsed
    }

    private fun loadTrackActionRows(): List<List<String>> {
        val rawRows = prefs.getString(KEY_TRACK_ACTION_ROWS, null)
        if (!rawRows.isNullOrBlank()) {
            val parsedRows = rawRows.split('|')
                .map { row ->
                    row.split(',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .take(4)
                }
                .filter { row -> row.any { it != EmptyTrackActionSlot } }
            if (parsedRows.isNotEmpty()) return parsedRows
        }
        // Auto-migrate legacy order to clean 2x2 DefaultTrackActionRows
        val legacyRaw = prefs.getString(KEY_TRACK_ACTIONS_ORDER, null)
        if (!legacyRaw.isNullOrBlank()) {
            val parsed = legacyRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val isLegacyDefault = parsed.firstOrNull()?.equals("play_next", ignoreCase = true) == true &&
                (parsed.any { it.equals("go_to_album", ignoreCase = true) } ||
                    parsed.any { it.equals("go_to_artist", ignoreCase = true) })
            if (isLegacyDefault) {
                saveTrackActionRowsInternal(DefaultTrackActionRows)
                return DefaultTrackActionRows
            }
        }
        return DefaultTrackActionRows
    }

    private fun saveTrackActionRowsInternal(rows: List<List<String>>) {
        val serialized = rows.joinToString("|") { row -> row.joinToString(",") }
        prefs.edit().putString(KEY_TRACK_ACTION_ROWS, serialized).apply()
    }

    fun setTrackActionRows(rows: List<List<String>>) {
        val normalized = rows
            .map { row ->
                row.map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .take(4)
            }
            .filter { row -> row.any { it != EmptyTrackActionSlot } }
            .ifEmpty { DefaultTrackActionRows }
        saveTrackActionRowsInternal(normalized)
        val flattened = normalized.flatten().filter { it != EmptyTrackActionSlot }
        prefs.edit().putString(KEY_TRACK_ACTIONS_ORDER, flattened.joinToString(",")).apply()
        _preferences.value = _preferences.value.copy(
            trackActionRows = normalized,
            trackActionsOrder = flattened
        )
    }

    fun setTrackActionsOrder(order: List<String>) {
        val normalized = if (order.isEmpty()) DefaultTrackActionsOrder else order
        val rows = normalized.chunked(2)
        prefs.edit().putString(KEY_TRACK_ACTIONS_ORDER, normalized.joinToString(",")).apply()
        saveTrackActionRowsInternal(rows)
        _preferences.value = _preferences.value.copy(
            trackActionsOrder = normalized,
            trackActionRows = rows
        )
    }

    fun setTrackActionsHidden(hidden: Set<String>) {
        prefs.edit().putStringSet(KEY_TRACK_ACTIONS_HIDDEN, hidden).apply()
        _preferences.value = _preferences.value.copy(trackActionsHidden = hidden)
    }

    fun setAutoSyncStats(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC_STATS, enabled).apply()
        _preferences.value = _preferences.value.copy(autoSyncStats = enabled)
    }

    fun setAutoBackupStats(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_BACKUP_STATS, enabled).apply()
        _preferences.value = _preferences.value.copy(autoBackupStats = enabled)
    }

    fun setPreventDoubleCounting(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREVENT_DOUBLE_COUNTING, enabled).apply()
        _preferences.value = _preferences.value.copy(preventDoubleCounting = enabled)
    }

    fun setStatsCollectionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STATS_COLLECTION_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(isStatsCollectionEnabled = enabled)
    }

    fun setStatsOnlySync(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STATS_ONLY_SYNC, enabled).apply()
        _preferences.value = _preferences.value.copy(statsOnlySync = enabled)
    }

    @Volatile
    private var cachedLocalDeviceId: String? = null

    @Synchronized
    fun getOrCreateLocalDeviceId(): String {
        cachedLocalDeviceId?.let { return it }
        val existing = prefs.getString(KEY_LOCAL_DEVICE_ID, null)?.trim()
        if (!existing.isNullOrBlank()) {
            cachedLocalDeviceId = existing
            return existing
        }
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_LOCAL_DEVICE_ID, generated).apply()
        cachedLocalDeviceId = generated
        return generated
    }

    fun setLyricsRomanizationMode(mode: String) {
        prefs.edit().putString(KEY_LYRICS_ROMANIZATION_MODE, mode).apply()
        _preferences.value = _preferences.value.copy(lyricsRomanizationMode = mode)
    }

    fun setLyricsTranslationMode(mode: String) {
        prefs.edit().putString(KEY_LYRICS_TRANSLATION_MODE, mode).apply()
        _preferences.value = _preferences.value.copy(lyricsTranslationMode = mode)
    }

    fun setLyricsFontScale(scale: Float) {
        prefs.edit().putFloat(KEY_LYRICS_FONT_SCALE, scale).apply()
        _preferences.value = _preferences.value.copy(lyricsFontScale = scale)
    }

    fun setColorOsLiveLyricsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COLOROS_LIVE_LYRICS_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(colorOsLiveLyricsEnabled = enabled)
    }

    fun setDeviceFamilyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEVICE_FAMILY_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(isDeviceFamilyEnabled = enabled)
    }

    fun setSimultaneousConflictMode(mode: String) {
        prefs.edit().putString(KEY_SIMULTANEOUS_CONFLICT_MODE, mode).apply()
        _preferences.value = _preferences.value.copy(simultaneousConflictMode = mode)
    }

    fun saveQueueState(
        userQueue: List<Track>,
        contextQueue: List<Track>,
        originalQueue: List<Track> = contextQueue,
        currentIndex: Int,
        currentTrackId: String?,
        activePlaylistId: String?,
        positionMs: Long = 0L,
        isShuffled: Boolean = false,
        repeatMode: String = "OFF"
    ) {
        val state = PersistedQueueState(
            userQueue = userQueue,
            contextQueue = contextQueue,
            originalQueue = originalQueue,
            currentIndex = currentIndex,
            currentTrackId = currentTrackId,
            activePlaylistId = activePlaylistId,
            positionMs = positionMs,
            isShuffled = isShuffled,
            repeatMode = repeatMode
        )
        ioScope.launch {
            writePersistedQueueStateToFile(state)
        }
    }

    private fun writePersistedQueueStateToFile(state: PersistedQueueState) {
        synchronized(queueFileLock) {
            try {
                val jsonStr = json.encodeToString(state)
                val parent = persistedQueueFile.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                val tmpFile = File(parent, "${persistedQueueFile.name}.tmp")
                tmpFile.writeText(jsonStr, Charsets.UTF_8)
                if (!tmpFile.renameTo(persistedQueueFile)) {
                    persistedQueueFile.writeText(jsonStr, Charsets.UTF_8)
                    tmpFile.delete()
                }
            } catch (_: Exception) {
                // Ignore serialization/write failure
            }
        }
    }

    fun loadPersistedQueueState(): PersistedQueueState? {
        synchronized(queueFileLock) {
            return try {
                if (persistedQueueFile.exists()) {
                    val jsonStr = persistedQueueFile.readText(Charsets.UTF_8)
                    json.decodeFromString<PersistedQueueState>(jsonStr)
                } else {
                    val legacyJson = prefs.getString(KEY_PERSISTED_QUEUE, null) ?: return null
                    val parsed = json.decodeFromString<PersistedQueueState>(legacyJson)
                    writePersistedQueueStateToFile(parsed)
                    prefs.edit().remove(KEY_PERSISTED_QUEUE).apply()
                    parsed
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun setCheckUpdatesOnStartup(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CHECK_UPDATES_ON_STARTUP, enabled).apply()
        _preferences.value = _preferences.value.copy(checkUpdatesOnStartup = enabled)
    }

    companion object {
        private const val PREFS_NAME = "prism_user_preferences"
        private const val PERSISTED_QUEUE_FILE = "persisted_queue.json"
        private const val KEY_MIN_DURATION = "key_min_duration"
        private const val KEY_FORMATS = "key_formats"
        private const val KEY_AUTO_SCAN = "key_auto_scan"
        private const val KEY_INCLUDED_FOLDERS = "key_included_folders"
        private const val KEY_EXCLUDED_FOLDERS = "key_excluded_folders"
        private const val KEY_GAPLESS = "key_gapless"
        private const val KEY_REPLAY_GAIN = "key_replay_gain"
        private const val KEY_CROSSFADE = "key_crossfade"
        private const val KEY_LRCLIB = "key_lrclib"
        private const val KEY_PREFER_ONLINE = "key_prefer_online"
        private const val KEY_ROMANIZATION = "key_romanization"
        private const val KEY_WAVY_SEEKBAR = "key_wavy_seekbar"
        private const val KEY_DYNAMIC_THEME = "key_dynamic_theme"
        private const val KEY_DARK_THEME_MODE = "key_dark_theme_mode"
        private const val KEY_THEME_MODE = "key_theme_mode"
        private const val KEY_OLED_BLACK = "key_oled_black"
        private const val KEY_COLOR_SOURCE = "key_color_source"
        private const val KEY_CUSTOM_SEED_COLOR_ARGB = "key_custom_seed_color_argb"
        private const val KEY_NOW_PLAYING_SEEKBAR_STYLE = "key_now_playing_seekbar_style"
        private const val KEY_MINI_PLAYER_SEEKBAR_STYLE = "key_mini_player_seekbar_style"
        private const val KEY_NOW_PLAYING_ARTWORK_MODE = "key_now_playing_artwork_mode"
        private const val KEY_LYRICS_PRESENTATION_MODE = "key_lyrics_presentation_mode"
        private const val KEY_SHOW_STATS_NAV_TAB = "key_show_stats_nav_tab"
        private const val KEY_HOME_DOUBLE_TAP_ACTION = "key_home_double_tap_action"
        private const val KEY_LIBRARY_DOUBLE_TAP_ACTION = "key_library_double_tap_action"
        private const val KEY_SETTINGS_DOUBLE_TAP_ACTION = "key_settings_double_tap_action"
        private const val KEY_SONGS_VIEW_STYLE = "key_songs_view_style"
        private const val KEY_ARTISTS_VIEW_STYLE = "key_artists_view_style"
        private const val KEY_ALBUMS_VIEW_STYLE = "key_albums_view_style"
        private const val KEY_PLAYLISTS_VIEW_STYLE = "key_playlists_view_style"
        private const val KEY_SHOW_FORMAT_BADGE_IN_LIBRARY = "key_show_format_badge_in_library"
        private const val KEY_LIBRARY_TAB_ORDER = "key_library_tab_order"
        private const val KEY_HIDDEN_LIBRARY_TABS = "key_hidden_library_tabs"
        private const val KEY_TRACK_ACTIONS_ORDER = "key_track_actions_order"
        private const val KEY_TRACK_ACTION_ROWS = "key_track_action_rows"
        private const val KEY_TRACK_ACTIONS_HIDDEN = "key_track_actions_hidden"
        private const val KEY_PAIRED_DEVICES = "key_paired_devices"
        private const val KEY_AUTO_SYNC_STATS = "key_auto_sync_stats"
        private const val KEY_AUTO_BACKUP_STATS = "key_auto_backup_stats"
        private const val KEY_PREVENT_DOUBLE_COUNTING = "key_prevent_double_counting"
        private const val KEY_STATS_COLLECTION_ENABLED = "key_stats_collection_enabled"
        private const val KEY_STATS_ONLY_SYNC = "key_stats_only_sync"
        private const val KEY_LOCAL_DEVICE_ID = "key_local_device_id"
        private const val KEY_DEVICE_FAMILY_ENABLED = "key_device_family_enabled"
        private const val KEY_SIMULTANEOUS_CONFLICT_MODE = "key_simultaneous_conflict_mode"
        private const val KEY_PERSISTED_QUEUE = "key_persisted_queue"
        private const val KEY_LYRICS_ROMANIZATION_MODE = "key_lyrics_romanization_mode"
        private const val KEY_LYRICS_TRANSLATION_MODE = "key_lyrics_translation_mode"
        private const val KEY_LYRICS_FONT_SCALE = "key_lyrics_font_scale"
        private const val KEY_COLOROS_LIVE_LYRICS_ENABLED = "key_coloros_live_lyrics_enabled"
        private const val KEY_CHECK_UPDATES_ON_STARTUP = "key_check_updates_on_startup"
        private const val KEY_SHUFFLE_ENABLED = "key_shuffle_enabled"
        private const val KEY_REPEAT_MODE = "key_repeat_mode"
        private const val KEY_DEFAULT_STARTUP_SCREEN = "key_default_startup_screen"
        private const val KEY_LIBRARY_SORT_ORDER = "key_library_sort_order"
        private const val KEY_SONG_SORT_OPTION = "key_song_sort_option"
        private const val KEY_ALBUM_SORT_OPTION = "key_album_sort_option"
        private const val KEY_ARTIST_SORT_OPTION = "key_artist_sort_option"
        private const val KEY_PLAYLIST_SORT_OPTION = "key_playlist_sort_option"
        private const val KEY_LIBRARY_FILTER_CHIP = "key_library_filter_chip"
        private const val KEY_ALL_SONGS_QUICK_ACTION = "key_all_songs_quick_action"
        private const val KEY_SLEEP_TIMER_FINISH_LAST_SONG = "key_sleep_timer_finish_last_song"
        private const val KEY_PC_TRACK_ORDER = "key_pc_track_order"
        private const val KEY_DOWNLOAD_ARTIST_IMAGES = "key_download_artist_images"
        private const val KEY_ARTIST_IMAGES_WIFI_ONLY = "key_artist_images_wifi_only"
    }
}
