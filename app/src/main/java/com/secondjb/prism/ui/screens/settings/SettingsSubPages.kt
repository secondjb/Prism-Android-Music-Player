package com.secondjb.prism.ui.screens.settings

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferences
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.stats.ListeningStatsRepository
import com.secondjb.prism.core.stats.StatsBackupManager
import com.secondjb.prism.core.update.UpdateChecker
import com.secondjb.prism.core.update.UpdateResult
import com.secondjb.prism.ui.components.CompactProgressIndicator
import com.secondjb.prism.ui.components.InteractivePrismSeekBar
import com.secondjb.prism.ui.components.lyrics.LyricDisplayMode
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.screens.library.TrackActionGrid
import com.secondjb.prism.ui.theme.ArtworkDisplayMode
import com.secondjb.prism.ui.theme.ColorSource
import com.secondjb.prism.ui.theme.DefaultLibraryTabOrder
import com.secondjb.prism.ui.theme.DefaultTrackActionsOrder
import sh.calvin.reorderable.ReorderableColumn
import com.secondjb.prism.ui.theme.LyricsPresentationMode
import com.secondjb.prism.ui.theme.NavShortcutAction
import com.secondjb.prism.ui.theme.PrismSeedPresets
import com.secondjb.prism.ui.theme.SeekbarStyle
import com.secondjb.prism.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class SettingsCategory(
    val title: String,
    val icon: ImageVector
) {
    APPEARANCE("Appearance & UI", PrismIcons.Default.Palette),
    PLAYBACK("Playback & Audio", PrismIcons.Default.Audiotrack),
    LIBRARY("Library & Folders", PrismIcons.Default.Folder),
    COMPANION("Companion Sync", PrismIcons.Default.Sync),
    STATS("Listening Stats", PrismIcons.Default.GraphicEq),
    ABOUT("About & Updates", PrismIcons.Default.Info),
    TRACK_ACTIONS_EDITOR("Track Actions", PrismIcons.Default.Edit)
}

internal fun settingsGroupShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 6.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

@Composable
internal fun SettingsInfoButton(
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    var showDialog by remember { mutableStateOf(false) }

    IconButton(
        onClick = { showDialog = true },
        modifier = modifier.size(28.dp)
    ) {
        Icon(
            imageVector = PrismIcons.Default.Info,
            contentDescription = "Info: $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(16.dp)
        )
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Got it")
                }
            }
        )
    }
}

@Composable
internal fun SettingsSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        trailing?.invoke()
    }
}

@Composable
internal fun SettingsGroupCard(
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            content = content
        )
    }
}

@Composable
internal fun SettingsSubPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(40.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = PrismIcons.AutoMirrored.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    infoTitle: String? = null,
    infoDescription: String? = null,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp)
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (infoTitle != null && infoDescription != null) {
                        SettingsInfoButton(title = infoTitle, description = infoDescription)
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}

@Composable
internal fun <T> SegmentedPillRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val bg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    animationSpec = tween(160),
                    label = "segBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "segFg"
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .clickable { onSelect(value) }
                        .padding(vertical = 10.dp, horizontal = 6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun AppearanceAndUiSettingsPage(
    prefs: PrismPreferences,
    preferencesRepository: PrismPreferencesRepository,
    onOpenTrackActionsEditor: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val themeMode = ThemeMode.fromKey(prefs.themeMode)
    val colorSource = ColorSource.fromKey(prefs.colorSource)
    val artworkMode = ArtworkDisplayMode.fromKey(prefs.nowPlayingArtworkMode)
    val lyricsMode = LyricsPresentationMode.fromKey(prefs.lyricsPresentationMode)
    val npSeekbarStyle = SeekbarStyle.fromKey(prefs.nowPlayingSeekbarStyle)
    val miniSeekbarStyle = SeekbarStyle.fromKey(prefs.miniPlayerSeekbarStyle)

    var shortcutPickerTarget by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item {
            SettingsSubPageHeader(title = "Appearance & UI", onBack = onBack)
        }

        // Theme & Colors
        item { SettingsSectionHeader("Theme & Colors") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 3)) {
                Text(
                    text = "Theme Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                SegmentedPillRow(
                    options = listOf(
                        ThemeMode.DARK to "Dark",
                        ThemeMode.LIGHT to "Light",
                        ThemeMode.SYSTEM to "System"
                    ),
                    selected = themeMode,
                    onSelect = { preferencesRepository.setThemeMode(it) }
                )
            }
        }
        item {
            SettingsSwitchRow(
                title = "OLED Black",
                subtitle = "Pure black backgrounds in dark mode",
                checked = prefs.oledBlack,
                onCheckedChange = { preferencesRepository.setOledBlack(it) },
                shape = settingsGroupShape(1, 3)
            )
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(2, 3)) {
                Text(
                    text = "Color Source",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                SegmentedPillRow(
                    options = listOf(
                        ColorSource.CURRENT_SONG to "Current Song",
                        ColorSource.CUSTOM to "Custom"
                    ),
                    selected = colorSource,
                    onSelect = {
                        preferencesRepository.setColorSource(it)
                        preferencesRepository.setDynamicThemingEnabled(it == ColorSource.CURRENT_SONG)
                    }
                )

                if (colorSource == ColorSource.CUSTOM) {
                    Spacer(Modifier.height(14.dp))
                    CustomSeedColorChooser(
                        selectedArgb = prefs.customSeedColorArgb,
                        onSelectArgb = { preferencesRepository.setCustomSeedColorArgb(it) }
                    )
                }
            }
        }

        // Now Playing & Lyrics
        item { SettingsSectionHeader("Now Playing & Lyrics") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 2)) {
                Text(
                    text = "Artwork Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                SegmentedPillRow(
                    options = listOf(
                        ArtworkDisplayMode.POND_REFLECTION to "Pond Reflection",
                        ArtworkDisplayMode.CLASSIC to "Classic"
                    ),
                    selected = artworkMode,
                    onSelect = { preferencesRepository.setNowPlayingArtworkMode(it) }
                )
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 2)) {
                Text(
                    text = "Lyrics Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                SegmentedPillRow(
                    options = listOf(
                        LyricsPresentationMode.STANDALONE_PAGE to "Standalone",
                        LyricsPresentationMode.IMMERSIVE_OVER_ART to "Immersive"
                    ),
                    selected = lyricsMode,
                    onSelect = { preferencesRepository.setLyricsPresentationMode(it) }
                )
            }
        }

        // Seekbar Styles
        item { SettingsSectionHeader("Seekbar Styles") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 2)) {
                Text(
                    text = "Now Playing Seekbar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                SeekbarStylePickerGrid(
                    selectedStyle = npSeekbarStyle,
                    isMiniPreview = false,
                    onSelect = { preferencesRepository.setNowPlayingSeekbarStyle(it) }
                )
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 2)) {
                Text(
                    text = "Mini-Player Progress Bar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                SeekbarStylePickerGrid(
                    selectedStyle = miniSeekbarStyle,
                    isMiniPreview = true,
                    onSelect = { preferencesRepository.setMiniPlayerSeekbarStyle(it) }
                )
            }
        }

        // Navigation & Shortcuts
        item { SettingsSectionHeader("Navigation & Shortcuts") }
        item {
            SettingsSwitchRow(
                title = "Show Stats tab",
                subtitle = "Add Listening Stats as a 4th bottom navigation tab",
                checked = prefs.showStatsNavTab,
                onCheckedChange = { preferencesRepository.setShowStatsNavTab(it) },
                shape = settingsGroupShape(0, 4)
            )
        }
        item {
            NavShortcutRow(
                label = "Home double-tap",
                action = NavShortcutAction.fromKey(prefs.homeDoubleTapAction, NavShortcutAction.OPEN_STATS),
                onClick = { shortcutPickerTarget = "home" },
                shape = settingsGroupShape(1, 4)
            )
        }
        item {
            NavShortcutRow(
                label = "Library double-tap",
                action = NavShortcutAction.fromKey(prefs.libraryDoubleTapAction, NavShortcutAction.OPEN_NOW_PLAYING),
                onClick = { shortcutPickerTarget = "library" },
                shape = settingsGroupShape(2, 4)
            )
        }
        item {
            NavShortcutRow(
                label = "Settings double-tap",
                action = NavShortcutAction.fromKey(prefs.settingsDoubleTapAction, NavShortcutAction.NONE),
                onClick = { shortcutPickerTarget = "settings" },
                shape = settingsGroupShape(3, 4)
            )
        }

        // Library Tabs Reorder & Toggle
        item { SettingsSectionHeader("Library Tabs") }
        item {
            LibraryTabsCustomizationCard(
                tabOrder = prefs.libraryTabOrder,
                hiddenTabs = prefs.hiddenLibraryTabs,
                onOrderChange = { preferencesRepository.setLibraryTabOrder(it) },
                onHiddenChange = { preferencesRepository.setHiddenLibraryTabs(it) }
            )
        }

        // Track Actions Editor Entry
        item {
            SettingsSectionHeader(title = "Track Actions Editor")
        }
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onOpenTrackActionsEditor)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Track Actions Editor",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val count = prefs.trackActionRows.flatten().size
                        val rowCount = prefs.trackActionRows.size
                        Text(
                            text = "$count actions in $rowCount row${if (rowCount == 1) "" else "s"} • Open Editor",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = PrismIcons.Default.ChevronRight,
                        contentDescription = "Open Editor",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    shortcutPickerTarget?.let { target ->
        val currentAction = when (target) {
            "home" -> NavShortcutAction.fromKey(prefs.homeDoubleTapAction, NavShortcutAction.OPEN_STATS)
            "library" -> NavShortcutAction.fromKey(prefs.libraryDoubleTapAction, NavShortcutAction.OPEN_NOW_PLAYING)
            else -> NavShortcutAction.fromKey(prefs.settingsDoubleTapAction, NavShortcutAction.NONE)
        }
        val title = when (target) {
            "home" -> "Home Double-Tap Shortcut"
            "library" -> "Library Double-Tap Shortcut"
            else -> "Settings Double-Tap Shortcut"
        }
        AlertDialog(
            onDismissRequest = { shortcutPickerTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    NavShortcutAction.entries.forEach { action ->
                        val isSelected = action == currentAction
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    when (target) {
                                        "home" -> preferencesRepository.setHomeDoubleTapAction(action)
                                        "library" -> preferencesRepository.setLibraryDoubleTapAction(action)
                                        else -> preferencesRepository.setSettingsDoubleTapAction(action)
                                    }
                                    shortcutPickerTarget = null
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { shortcutPickerTarget = null }) {
                    Text("Close")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryTabsCustomizationCard(
    tabOrder: List<String>,
    hiddenTabs: Set<String>,
    onOrderChange: (List<String>) -> Unit,
    onHiddenChange: (Set<String>) -> Unit
) {
    val orderedTabs = remember(tabOrder) {
        val valid = tabOrder.filter { it in DefaultLibraryTabOrder }.distinct()
        val missing = DefaultLibraryTabOrder.filterNot { it in valid }
        (valid + missing).ifEmpty { DefaultLibraryTabOrder }
    }
    var localOrder by remember(orderedTabs) { mutableStateOf(orderedTabs) }
    val visibleTabs = localOrder.filterNot { it in hiddenTabs }

    fun tabLabel(key: String): String = when (key) {
        "PLAYLISTS" -> "Playlists"
        "ARTISTS" -> "Artists"
        "SONGS" -> "Songs"
        "ALBUMS" -> "Albums"
        else -> key
    }

    fun tabIcon(key: String): ImageVector = when (key) {
        "PLAYLISTS" -> PrismIcons.AutoMirrored.QueueMusic
        "ARTISTS" -> PrismIcons.Default.Person
        "SONGS" -> PrismIcons.Default.MusicNote
        "ALBUMS" -> PrismIcons.Default.Album
        else -> PrismIcons.Default.MusicNote
    }

    SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
        // Live Preview of the Library icon tab bar
        Text(
            text = "Preview",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                visibleTabs.forEachIndexed { idx, key ->
                    val isSelected = idx == 0
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = tabIcon(key),
                                contentDescription = tabLabel(key),
                                tint = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = tabLabel(key),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Reorderable list with drag handles and visibility Switches
        var draggingKey by remember { mutableStateOf<String?>(null) }
        var dragAccumY by remember { mutableStateOf(0f) }
        val rowStepPx = with(androidx.compose.ui.platform.LocalDensity.current) { 54.dp.toPx() }
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            localOrder.forEachIndexed { index, key ->
                val isDragging = draggingKey == key
                val isVisible = key !in hiddenTabs
                val canHide = !isVisible || visibleTabs.size > 1
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .pointerInput(key) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            draggingKey = key
                                            dragAccumY = 0f
                                        },
                                        onDragEnd = {
                                            draggingKey = null
                                            dragAccumY = 0f
                                        },
                                        onDragCancel = {
                                            draggingKey = null
                                            dragAccumY = 0f
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            dragAccumY += dragAmount
                                            val curIdx = localOrder.indexOf(key)
                                            if (curIdx != -1) {
                                                if (dragAccumY > rowStepPx && curIdx < localOrder.lastIndex) {
                                                    val updated = localOrder.toMutableList().apply {
                                                        add(curIdx + 1, removeAt(curIdx))
                                                    }
                                                    localOrder = updated
                                                    onOrderChange(updated)
                                                    dragAccumY -= rowStepPx
                                                } else if (dragAccumY < -rowStepPx && curIdx > 0) {
                                                    val updated = localOrder.toMutableList().apply {
                                                        add(curIdx - 1, removeAt(curIdx))
                                                    }
                                                    localOrder = updated
                                                    onOrderChange(updated)
                                                    dragAccumY += rowStepPx
                                                }
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = PrismIcons.Default.DragHandle,
                                contentDescription = "Drag to reorder ${tabLabel(key)}",
                                tint = if (isDragging) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }

                    Icon(
                        imageVector = tabIcon(key),
                        contentDescription = null,
                        tint = if (isVisible) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.size(20.dp)
                    )

                    Text(
                        text = tabLabel(key),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (isVisible) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        },
                        modifier = Modifier.weight(1f)
                    )

                    Switch(
                        checked = isVisible,
                        enabled = canHide,
                        onCheckedChange = { checked ->
                            val updatedHidden = hiddenTabs.toMutableSet()
                            if (checked) {
                                updatedHidden.remove(key)
                            } else if (visibleTabs.size > 1) {
                                updatedHidden.add(key)
                            }
                            onHiddenChange(updatedHidden)
                        }
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun CustomSeedColorChooser(
    selectedArgb: Int,
    onSelectArgb: (Int) -> Unit
) {
    val hsv = remember(selectedArgb) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(selectedArgb, arr)
        arr
    }
    var hue by remember(selectedArgb) { mutableFloatStateOf(hsv[0]) }
    val activeColor = Color(selectedArgb)
    val hueRainbow = remember {
        Brush.horizontalGradient(
            listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red
            )
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Horizontal preset swatches
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrismSeedPresets.forEach { preset ->
                val isSelected = preset.argb == selectedArgb
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(preset.color)
                        .border(
                            width = if (isSelected) 2.5.dp else 0.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                            shape = CircleShape
                        )
                        .clickable { onSelectArgb(preset.argb) }
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = PrismIcons.Default.Check,
                            contentDescription = preset.name,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Interactive Hue Slider
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Custom Hue",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${hue.toInt()}°",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(CircleShape)
                    .background(hueRainbow)
            )
            Slider(
                value = hue,
                onValueChange = { newHue ->
                    hue = newHue
                    val newArgb = android.graphics.Color.HSVToColor(floatArrayOf(newHue, 0.72f, 0.96f))
                    onSelectArgb(newArgb)
                },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(
                    thumbColor = activeColor,
                    activeTrackColor = activeColor
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Live tonal preview pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "Primary" to MaterialTheme.colorScheme.primary,
                "Secondary" to MaterialTheme.colorScheme.secondary,
                "Tertiary" to MaterialTheme.colorScheme.tertiary,
                "Surface" to MaterialTheme.colorScheme.surfaceContainerHighest
            ).forEach { (label, swatchColor) ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = swatchColor,
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (label == "Surface") MaterialTheme.colorScheme.onSurface else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Collapsible "More" / Advanced Hex Input
        var showMoreHex by remember { mutableStateOf(false) }
        val currentHex = remember(selectedArgb) {
            String.format("#%06X", 0xFFFFFF and selectedArgb)
        }
        var hexInput by remember(currentHex) { mutableStateOf(currentHex) }
        val parsedPreviewArgb = remember(hexInput) {
            val cleaned = hexInput.trim().removePrefix("#")
            if (cleaned.length == 6 && cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                try {
                    android.graphics.Color.parseColor("#$cleaned")
                } catch (_: Exception) {
                    null
                }
            } else null
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { showMoreHex = !showMoreHex }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "More",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
            Icon(
                imageVector = PrismIcons.Default.KeyboardArrowDown,
                contentDescription = if (showMoreHex) "Collapse hex input" else "Expand hex input",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (showMoreHex) 180f else 0f)
            )
        }

        AnimatedVisibility(visible = showMoreHex) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(parsedPreviewArgb ?: selectedArgb))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(10.dp)
                        )
                )
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { value ->
                        if (value.length <= 7) hexInput = value
                    },
                    label = { Text("Hex") },
                    placeholder = { Text("#4D8BFF") },
                    singleLine = true,
                    isError = hexInput.isNotBlank() && parsedPreviewArgb == null,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        parsedPreviewArgb?.let { onSelectArgb(it) }
                    },
                    enabled = parsedPreviewArgb != null,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text("Apply")
                }
            }
        }
    }
}

@Composable
private fun SeekbarStylePickerGrid(
    selectedStyle: SeekbarStyle,
    isMiniPreview: Boolean,
    onSelect: (SeekbarStyle) -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val trackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    val infiniteTransition = rememberInfiniteTransition(label = "seekbarStylePreviewLoop")
    val animatedProgress by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.5f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 4500
                0.5f at 0 using LinearEasing
                1.0f at 2250 using LinearEasing
                0.0f at 2251 using LinearEasing
                0.5f at 4500 using LinearEasing
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "previewProgress"
    )
    val previewPositionMs = (animatedProgress * 100000f).toLong().coerceIn(0L, 100000L)

    val availableStyles = remember(isMiniPreview) {
        if (isMiniPreview) {
            listOf(SeekbarStyle.STANDARD, SeekbarStyle.COMET)
        } else {
            SeekbarStyle.entries
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        availableStyles.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { style ->
                    val isSelected = style == selectedStyle
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(94.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = if (isSelected) 1.5.dp else 0.dp,
                                color = if (isSelected) primary else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = style.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = PrismIcons.Default.Check,
                                            contentDescription = null,
                                            tint = primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isMiniPreview) {
                                        CompactProgressIndicator(
                                            style = style,
                                            progress = animatedProgress,
                                            isPlaying = true,
                                            isAppForeground = true,
                                            accentColor = primary,
                                            trackColor = trackBg,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        InteractivePrismSeekBar(
                                            style = style,
                                            positionMs = previewPositionMs,
                                            durationMs = 100000L,
                                            isPlaying = true,
                                            isAppForeground = true,
                                            onSeek = {},
                                            showTimeLabels = false,
                                            primaryColor = primary,
                                            secondaryColor = secondary,
                                            tertiaryColor = tertiary,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                        // Full-card click overlay so the seekbar preview never steals taps
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelect(style) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NavShortcutRow(
    label: String,
    action: NavShortcutAction,
    onClick: () -> Unit,
    shape: RoundedCornerShape
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = action.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = PrismIcons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun trackActionLabel(key: String): String = when (key) {
    "PLAY_NEXT" -> "Play Next"
    "ADD_TO_QUEUE" -> "Add to Queue"
    "TOGGLE_FAVORITE" -> "Favorite"
    "ADD_TO_PLAYLIST" -> "Add to Playlist"
    "GO_TO_ALBUM" -> "Go to Album"
    "GO_TO_ARTIST" -> "Go to Artist"
    "SONG_INFO" -> "Song Info"
    "SHARE" -> "Share"
    "DELETE" -> "Delete"
    else -> key.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}

@Composable
private fun TrackActionsEditorCard(
    order: List<String>,
    hidden: Set<String>,
    onOrderChange: (List<String>) -> Unit,
    onHiddenChange: (Set<String>) -> Unit
) {
    val fullOrder = remember(order) {
        val missing = DefaultTrackActionsOrder.filterNot { it in order }
        order + missing
    }
    var selectedActionId by remember { mutableStateOf<String?>(null) }
    val visibleIds = remember(fullOrder, hidden) { fullOrder.filterNot { it in hidden } }
    val hiddenIds = remember(fullOrder, hidden) { fullOrder.filter { it in hidden } }

    fun swapActions(firstId: String, secondId: String) {
        val mutable = fullOrder.toMutableList()
        val i = mutable.indexOf(firstId)
        val j = mutable.indexOf(secondId)
        if (i != -1 && j != -1 && i != j) {
            val tmp = mutable[i]
            mutable[i] = mutable[j]
            mutable[j] = tmp
            onOrderChange(mutable)
        }
    }

    fun moveSelected(delta: Int) {
        val id = selectedActionId ?: return
        val visIdx = visibleIds.indexOf(id)
        if (visIdx == -1) return
        val targetVisIdx = visIdx + delta
        if (targetVisIdx !in visibleIds.indices) return
        swapActions(id, visibleIds[targetVisIdx])
    }

    SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Sample Track Header Preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.Audiotrack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sample Track",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Tap two tiles to swap • Double-tap to hide",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Shared Live TrackActionGrid Preview
            TrackActionGrid(
                actionIds = fullOrder,
                hiddenIds = hidden,
                isInPlaylist = true,
                onActionClick = { clickedId ->
                    val current = selectedActionId
                    if (current == null) {
                        selectedActionId = clickedId
                    } else if (current == clickedId) {
                        selectedActionId = null
                    } else {
                        swapActions(current, clickedId)
                        selectedActionId = null
                    }
                },
                onActionDoubleClick = { clickedId ->
                    val next = hidden.toMutableSet()
                    next.add(clickedId)
                    onHiddenChange(next)
                    if (selectedActionId == clickedId) selectedActionId = null
                },
                selectedActionId = selectedActionId
            )

            // Compact < / > reorder bar when a tile is selected
            AnimatedVisibility(visible = selectedActionId != null) {
                val activeId = selectedActionId
                val visIdx = if (activeId != null) visibleIds.indexOf(activeId) else -1
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = activeId?.let { trackActionLabel(it) } ?: "",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { moveSelected(-1) },
                            enabled = visIdx > 0,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = PrismIcons.AutoMirrored.ArrowBack,
                                contentDescription = "Move Left",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { moveSelected(1) },
                            enabled = visIdx in 0 until visibleIds.lastIndex,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = PrismIcons.AutoMirrored.ArrowForward,
                                contentDescription = "Move Right",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        TextButton(
                            onClick = { selectedActionId = null },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Done", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Hidden Actions Tray (tap to add back)
            if (hiddenIds.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Hidden (tap to restore)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        hiddenIds.forEach { key ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        val next = hidden.toMutableSet()
                                        next.remove(key)
                                        onHiddenChange(next)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = PrismIcons.Default.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = trackActionLabel(key),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackAndAudioSettingsPage(
    prefs: PrismPreferences,
    preferencesRepository: PrismPreferencesRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var syncJustCompleted by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { SettingsSubPageHeader(title = "Playback & Audio", onBack = onBack) }

        item { SettingsSectionHeader("Audio Engine") }
        item {
            SettingsSwitchRow(
                title = "Gapless Playback",
                subtitle = "Seamless transitions between album tracks",
                checked = prefs.isGaplessEnabled,
                onCheckedChange = { preferencesRepository.setGaplessEnabled(it) },
                shape = settingsGroupShape(0, 3)
            )
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 3)) {
                Text(
                    text = "ReplayGain Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                SegmentedPillRow(
                    options = listOf(
                        "track" to "Track",
                        "album" to "Album",
                        "off" to "Off"
                    ),
                    selected = prefs.replayGainMode,
                    onSelect = { preferencesRepository.setReplayGainMode(it) }
                )
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(2, 3)) {
                Text(
                    text = "Crossfade",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "Off", 2 to "2s", 4 to "4s", 6 to "6s").forEach { (sec, label) ->
                            FilterChip(
                                selected = prefs.crossfadeDurationSeconds == sec,
                                onClick = { preferencesRepository.setCrossfadeDuration(sec) },
                                label = { Text(label) },
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }
        }

        item { SettingsSectionHeader("Behavior & Defaults") }
        item {
            SettingsSwitchRow(
                title = "Finish last song on Sleep Timer",
                subtitle = "Wait for the current track to end before pausing",
                checked = prefs.sleepTimerFinishLastSong,
                onCheckedChange = { preferencesRepository.setSleepTimerFinishLastSong(it) },
                shape = settingsGroupShape(0, 3)
            )
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 3)) {
                Text(
                    text = "Default Startup Screen",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Home" to "Home",
                            "Library: Songs" to "Songs",
                            "Library: Playlists" to "Playlists",
                            "Library: Albums" to "Albums",
                            "Library: Artists" to "Artists",
                            "Settings" to "Settings"
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = prefs.defaultStartupScreen == key,
                                onClick = { preferencesRepository.setDefaultStartupScreen(key) },
                                label = { Text(label) },
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(2, 3)) {
                Text(
                    text = "All Songs Quick Action",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                val currentQuick = AllSongsQuickAction.fromKey(prefs.allSongsQuickAction)
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AllSongsQuickAction.entries.forEach { action ->
                            val icon = when (action) {
                                AllSongsQuickAction.FAVORITE -> PrismIcons.Default.FavoriteBorder
                                AllSongsQuickAction.ADD_TO_QUEUE -> PrismIcons.AutoMirrored.QueueMusic
                                AllSongsQuickAction.PLAY_NEXT -> PrismIcons.AutoMirrored.PlaylistPlay
                            }
                            FilterChip(
                                selected = currentQuick == action,
                                onClick = { preferencesRepository.setAllSongsQuickAction(action.key) },
                                label = { Text(action.label) },
                                leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }
        }

        item { SettingsSectionHeader("Lyrics") }
        item {
            val isRomOn = LyricDisplayMode.fromString(prefs.lyricsRomanizationMode) != LyricDisplayMode.OFF
            SettingsSwitchRow(
                title = "Romanized Lyrics",
                checked = isRomOn,
                onCheckedChange = { enabled ->
                    preferencesRepository.setLyricsRomanizationMode(
                        if (enabled) LyricDisplayMode.BELOW.name else LyricDisplayMode.OFF.name
                    )
                },
                shape = settingsGroupShape(0, 3)
            )
        }
        item {
            SettingsSwitchRow(
                title = "Auto-fetch Missing Lyrics",
                subtitle = "Query LRCLIB when no embedded lyrics exist",
                checked = prefs.lrclibAutoFetch,
                onCheckedChange = { preferencesRepository.setLrclibAutoFetch(it) },
                shape = settingsGroupShape(1, 3)
            )
        }
        item {
            SettingsSwitchRow(
                title = "ColorOS Live Lyrics",
                checked = prefs.colorOsLiveLyricsEnabled,
                onCheckedChange = { preferencesRepository.setColorOsLiveLyricsEnabled(it) },
                infoTitle = "ColorOS Live Lyrics",
                infoDescription = "Publishes the active lyric line into MediaMetadata (lyricInfo) so ColorOS / OnePlus Live Alerts can display synchronized lyrics in the status bar.",
                shape = settingsGroupShape(2, 3)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryAndFoldersSettingsPage(
    prefs: PrismPreferences,
    preferencesRepository: PrismPreferencesRepository,
    totalTrackCount: Int,
    onRescanLibrary: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isSelectingIncludeFolder by remember { mutableStateOf(true) }
    val openDocumentTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val folderPath = if (docId.contains(':')) docId.substringAfter(':') else (uri.lastPathSegment ?: docId)
            if (folderPath.isNotBlank()) {
                if (isSelectingIncludeFolder) {
                    preferencesRepository.addIncludedFolder(folderPath)
                } else {
                    preferencesRepository.addExcludedFolder(folderPath)
                }
                onRescanLibrary()
            }
        }
    }
    var showAddFolderDialog by remember { mutableStateOf<Boolean?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { SettingsSubPageHeader(title = "Library & Folders", onBack = onBack) }

        item { SettingsSectionHeader("Indexing") }
        item {
            SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "$totalTrackCount tracks indexed",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Local MediaStore audio library",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onRescanLibrary,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(PrismIcons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Rescan")
                    }
                }
            }
        }

        item { SettingsSectionHeader("Folders") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 2)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Included Folders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (prefs.includedFolders.isEmpty()) {
                            Text("All device audio", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            isSelectingIncludeFolder = true
                            openDocumentTreeLauncher.launch(null)
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(PrismIcons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Include")
                    }
                }
                if (prefs.includedFolders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            prefs.includedFolders.forEach { folder ->
                                InputChip(
                                    selected = true,
                                    onClick = {},
                                    label = { Text(folder) },
                                    leadingIcon = { Icon(PrismIcons.Default.Folder, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                preferencesRepository.removeIncludedFolder(folder)
                                                onRescanLibrary()
                                            },
                                            modifier = Modifier.size(16.dp)
                                        ) {
                                            Icon(PrismIcons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(12.dp))
                                        }
                                    },
                                    modifier = Modifier.height(32.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 2)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Excluded Folders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (prefs.excludedFolders.isEmpty()) {
                            Text("None excluded", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            isSelectingIncludeFolder = false
                            openDocumentTreeLauncher.launch(null)
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(PrismIcons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Exclude")
                    }
                }
                if (prefs.excludedFolders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            prefs.excludedFolders.forEach { folder ->
                                InputChip(
                                    selected = true,
                                    onClick = {},
                                    label = { Text(folder) },
                                    leadingIcon = { Icon(PrismIcons.Default.FolderOff, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                preferencesRepository.removeExcludedFolder(folder)
                                                onRescanLibrary()
                                            },
                                            modifier = Modifier.size(16.dp)
                                        ) {
                                            Icon(PrismIcons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(12.dp))
                                        }
                                    },
                                    modifier = Modifier.height(32.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item { SettingsSectionHeader("Filters & Artwork") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 3)) {
                Text("Minimum Duration Filter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "All", 10 to "10s", 30 to "30s", 60 to "60s").forEach { (sec, label) ->
                            FilterChip(
                                selected = prefs.minDurationSeconds == sec,
                                onClick = {
                                    preferencesRepository.setMinDurationSeconds(sec)
                                    onRescanLibrary()
                                },
                                label = { Text(label) },
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 3)) {
                Text("Supported Audio Formats", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("FLAC", "MP3", "M4A", "WAV", "OGG", "OPUS").forEach { fmt ->
                            val isEnabled = prefs.enabledFormats.contains(fmt)
                            FilterChip(
                                selected = isEnabled,
                                onClick = {
                                    preferencesRepository.toggleFormat(fmt)
                                    onRescanLibrary()
                                },
                                label = { Text(fmt) },
                                leadingIcon = if (isEnabled) {
                                    { Icon(PrismIcons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                } else null,
                                modifier = Modifier.height(32.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsSwitchRow(
                title = "Download Artist Artwork",
                subtitle = "Fetch artist portraits automatically via Deezer API",
                checked = prefs.downloadArtistImages,
                onCheckedChange = { preferencesRepository.setDownloadArtistImages(it) },
                shape = settingsGroupShape(2, 3)
            )
        }
    }

    showAddFolderDialog?.let { isIncluded ->
        var inputPath by remember { mutableStateOf("") }
        val presets = listOf("Music", "Download", "Podcasts", "Audiobooks", "Recordings", "Prism")
        AlertDialog(
            onDismissRequest = { showAddFolderDialog = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(if (isIncluded) "Include Specific Folder" else "Exclude Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = inputPath,
                        onValueChange = { inputPath = it },
                        label = { Text("Folder Name or Substring") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        presets.forEach { preset ->
                            FilterChip(
                                selected = inputPath.equals(preset, ignoreCase = true),
                                onClick = { inputPath = preset },
                                label = { Text(preset) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (inputPath.isNotBlank()) {
                            if (isIncluded) preferencesRepository.addIncludedFolder(inputPath.trim())
                            else preferencesRepository.addExcludedFolder(inputPath.trim())
                            onRescanLibrary()
                        }
                        showAddFolderDialog = null
                    },
                    enabled = inputPath.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFolderDialog = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
internal fun CompanionSyncSettingsPage(
    prefs: PrismPreferences,
    preferencesRepository: PrismPreferencesRepository,
    pairedDevices: List<PairedDevice>,
    connectedDeviceName: String?,
    connectedDeviceId: String?,
    isDesktopConnected: Boolean,
    isStatsOnlyActive: Boolean,
    statsOnlyStatusMessage: String?,
    onScanQrClick: () -> Unit,
    onConnectToPairedDevice: (PairedDevice) -> Unit,
    onDeletePairedDevice: (PairedDevice) -> Unit,
    onStartFileSync: () -> Unit,
    onSyncStatsNow: () -> Unit,
    onToggleStatsOnlySync: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var syncJustCompleted by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { SettingsSubPageHeader(title = "Companion Sync", onBack = onBack) }

        item { SettingsSectionHeader("Pairing & Actions") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 2)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onScanQrClick,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(PrismIcons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pair via QR", maxLines = 1)
                    }
                    if (isDesktopConnected && !isStatsOnlyActive) {
                        FilledTonalButton(
                            onClick = onStartFileSync,
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(PrismIcons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("File Sync", maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val syncBg by animateColorAsState(
                    targetValue = if (syncJustCompleted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    animationSpec = tween(180),
                    label = "companionSyncBg"
                )
                val syncFg by animateColorAsState(
                    targetValue = if (syncJustCompleted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                    animationSpec = tween(180),
                    label = "companionSyncFg"
                )
                OutlinedButton(
                    onClick = {
                        onSyncStatsNow()
                        syncJustCompleted = true
                        scope.launch {
                            delay(2500L)
                            syncJustCompleted = false
                        }
                    },
                    enabled = isDesktopConnected,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = syncBg,
                        contentColor = syncFg
                    )
                ) {
                    Icon(
                        imageVector = if (syncJustCompleted) PrismIcons.Default.Check else PrismIcons.Default.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (syncJustCompleted) "Synced" else "Sync Stats Now")
                }
            }
        }
        item {
            SettingsSwitchRow(
                title = "Stats-Only Sync",
                checked = prefs.statsOnlySync,
                onCheckedChange = onToggleStatsOnlySync,
                infoTitle = "Stats-Only Sync",
                infoDescription = "Sync listening history and analytics with your paired desktop without showing the remote device or syncing/affecting playback.",
                shape = settingsGroupShape(1, 4)
            )
        }
        item {
            SettingsSwitchRow(
                title = "Auto-sync listening stats",
                checked = prefs.autoSyncStats,
                onCheckedChange = { preferencesRepository.setAutoSyncStats(it) },
                shape = settingsGroupShape(2, 4)
            )
        }
        item {
            SettingsSwitchRow(
                title = "Prevent double-counting",
                checked = prefs.preventDoubleCounting,
                onCheckedChange = { preferencesRepository.setPreventDoubleCounting(it) },
                infoTitle = "Prevent Double-Counting",
                infoDescription = "Deduplicates listening sessions across synced devices so a single playback session is only counted once in your stats.",
                shape = settingsGroupShape(3, 4)
            )
        }

        val activeNotice = statsOnlyStatusMessage ?: if (prefs.statsOnlySync && isDesktopConnected) {
            "Stats-Only Sync active — playback sharing hidden"
        } else null
        if (activeNotice != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(PrismIcons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(activeNotice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }

        item { SettingsSectionHeader("Paired Devices") }
        if (pairedDevices.isEmpty()) {
            item {
                SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(PrismIcons.Default.Computer, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column {
                            Text("No paired devices yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Scan your desktop QR code to pair over LAN.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            items(pairedDevices.indices.toList(), key = { pairedDevices[it].id }) { idx ->
                val device = pairedDevices[idx]
                val isConnected = isDesktopConnected && (
                    (!connectedDeviceId.isNullOrBlank() && (device.deviceId == connectedDeviceId || device.id == connectedDeviceId)) ||
                        connectedDeviceName == device.name
                    )
                PairedDeviceRow(
                    device = device,
                    isConnected = isConnected,
                    onConnect = { onConnectToPairedDevice(device) },
                    onDelete = { onDeletePairedDevice(device) },
                    shape = settingsGroupShape(idx, pairedDevices.size)
                )
            }
        }
    }
}

@Composable
private fun PairedDeviceRow(
    device: PairedDevice,
    isConnected: Boolean,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
    shape: RoundedCornerShape
) {
    Surface(
        shape = shape,
        color = if (isConnected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = PrismIcons.Default.Computer,
                        contentDescription = null,
                        tint = if (isConnected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name.trim().ifBlank { "Prism Desktop" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${device.host}:${device.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isConnected) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = "CONNECTED",
                        style = MaterialTheme.typography.labelSmall.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onConnect,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Connect", style = MaterialTheme.typography.labelMedium)
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(PrismIcons.Default.Delete, contentDescription = "Delete Pairing", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun ListeningStatsSettingsPage(
    prefs: PrismPreferences,
    preferencesRepository: PrismPreferencesRepository,
    isDesktopConnected: Boolean,
    onSyncStatsNow: () -> Unit,
    onClearStatsHistory: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statsRepository = remember(context) { ListeningStatsRepository(context) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var isBackingUp by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var syncJustCompleted by remember { mutableStateOf(false) }
    var lastBackupSummary by remember { mutableStateOf(StatsBackupManager.getLastBackupSummary(context)) }
    var backupError by remember { mutableStateOf<String?>(null) }
    var restoreMessage by remember { mutableStateOf<String?>(null) }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && !isRestoring) {
            isRestoring = true
            backupError = null
            restoreMessage = null
            scope.launch {
                StatsBackupManager.restoreStatsFromUri(context, uri, statsRepository)
                    .onSuccess { count ->
                        restoreMessage = "Imported $count listening events"
                    }
                    .onFailure { err ->
                        backupError = err.message ?: "Import failed"
                    }
                isRestoring = false
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { SettingsSubPageHeader(title = "Listening Stats", onBack = onBack) }

        item { SettingsSectionHeader("Collection & Sync") }
        item {
            SettingsSwitchRow(
                title = "Record Listening Stats",
                subtitle = "Track plays, listening time, top songs, and artists",
                checked = prefs.isStatsCollectionEnabled,
                onCheckedChange = { preferencesRepository.setStatsCollectionEnabled(it) },
                shape = settingsGroupShape(0, 3)
            )
        }
        item {
            SettingsSwitchRow(
                title = "Prevent double-counting",
                checked = prefs.preventDoubleCounting,
                onCheckedChange = { preferencesRepository.setPreventDoubleCounting(it) },
                infoTitle = "Prevent Double-Counting",
                infoDescription = "Deduplicates listening sessions across synced devices so a single playback session is only counted once in your stats.",
                shape = settingsGroupShape(1, 3)
            )
        }
        item {
            SettingsSwitchRow(
                title = "Auto-sync listening stats",
                checked = prefs.autoSyncStats,
                onCheckedChange = { preferencesRepository.setAutoSyncStats(it) },
                shape = settingsGroupShape(2, 3)
            )
        }

        item { SettingsSectionHeader("Backup") }
        item {
            SettingsSwitchRow(
                title = "Auto-backup stats",
                subtitle = "Keep a rolling local JSON backup of listening history",
                checked = prefs.autoBackupStats,
                onCheckedChange = { preferencesRepository.setAutoBackupStats(it) },
                shape = settingsGroupShape(0, 2)
            )
        }
        item {
            Surface(
                shape = settingsGroupShape(1, 2),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Back up now",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = backupError ?: restoreMessage ?: lastBackupSummary?.let { "Last backup: $it" } ?: "No backup yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                backupError != null -> MaterialTheme.colorScheme.error
                                restoreMessage != null -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (!isBackingUp) {
                                    isBackingUp = true
                                    backupError = null
                                    restoreMessage = null
                                    scope.launch {
                                        val result = StatsBackupManager.backupStats(context, statsRepository)
                                        result.onSuccess {
                                            lastBackupSummary = StatsBackupManager.getLastBackupSummary(context)
                                        }.onFailure { err ->
                                            backupError = err.message ?: "Backup failed"
                                        }
                                        isBackingUp = false
                                    }
                                }
                            },
                            enabled = !isBackingUp,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            if (isBackingUp) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Back up now", maxLines = 1)
                            }
                        }
                        FilledTonalButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                            enabled = !isRestoring,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            if (isRestoring) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Import", maxLines = 1)
                            }
                        }
                        if (lastBackupSummary != null) {
                            FilledTonalButton(
                                onClick = {
                                    if (!isRestoring) {
                                        isRestoring = true
                                        backupError = null
                                        restoreMessage = null
                                        scope.launch {
                                            StatsBackupManager.restoreLatestBackup(context, statsRepository)
                                                .onSuccess { count ->
                                                    restoreMessage = "Restored $count listening events"
                                                }
                                                .onFailure { err ->
                                                    backupError = err.message ?: "Restore failed"
                                                }
                                            isRestoring = false
                                        }
                                    }
                                },
                                enabled = !isRestoring,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text("Restore latest", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item { SettingsSectionHeader("Actions") }
        item {
            SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val syncBg by animateColorAsState(
                        targetValue = if (syncJustCompleted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        animationSpec = tween(180),
                        label = "statsSyncBg"
                    )
                    val syncFg by animateColorAsState(
                        targetValue = if (syncJustCompleted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(180),
                        label = "statsSyncFg"
                    )
                    FilledTonalButton(
                        onClick = {
                            onSyncStatsNow()
                            syncJustCompleted = true
                            scope.launch {
                                delay(2500L)
                                syncJustCompleted = false
                            }
                        },
                        enabled = isDesktopConnected,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = syncBg,
                            contentColor = syncFg
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (syncJustCompleted) PrismIcons.Default.Check else PrismIcons.Default.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (syncJustCompleted) "Synced" else "Sync Now", maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(PrismIcons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear History", maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Clear Listening History?") },
            text = {
                Text("This clears listening history on this phone only. To clear both devices, disconnect from Desktop first and clear each individually.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearStatsHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Clear History") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
internal fun AboutSettingsPage(
    prefs: PrismPreferences,
    preferencesRepository: PrismPreferencesRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var updateCheckStatus by remember { mutableStateOf<UpdateResult?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val checkScope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(updateCheckStatus) {
        if (updateCheckStatus != null) {
            delay(5000L)
            updateCheckStatus = null
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { SettingsSubPageHeader(title = "About & Updates", onBack = onBack) }

        item { SettingsSectionHeader("Application") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 3)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PrismIcons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Column {
                        Text("Prism for Android", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Version ${UpdateChecker.CURRENT_VERSION} • Media3 ExoPlayer",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            Surface(
                shape = settingsGroupShape(1, 3),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(settingsGroupShape(1, 3))
                    .clickable {
                        uriHandler.openUri("https://github.com/secondjb/Prism-Android-Music-Player")
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PrismIcons.Default.GitHub,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GitHub Repository",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "secondjb/Prism-Android-Music-Player",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = PrismIcons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        item {
            SettingsSwitchRow(
                title = "Check for updates on launch",
                checked = prefs.checkUpdatesOnStartup,
                onCheckedChange = { preferencesRepository.setCheckUpdatesOnStartup(it) },
                shape = settingsGroupShape(2, 3)
            )
        }

        item { SettingsSectionHeader("Updates") }
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Check for updates",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(
                            onClick = {
                                if (!isCheckingUpdate) {
                                    isCheckingUpdate = true
                                    updateCheckStatus = null
                                    checkScope.launch {
                                        updateCheckStatus = UpdateChecker.checkForUpdates()
                                        isCheckingUpdate = false
                                    }
                                }
                            },
                            enabled = !isCheckingUpdate,
                            modifier = Modifier.size(36.dp)
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = PrismIcons.Default.Refresh,
                                    contentDescription = "Check for updates",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = updateCheckStatus != null) {
                        updateCheckStatus?.let { status ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                when (status) {
                                    is UpdateResult.UpdateAvailable -> {
                                        Text(
                                            text = "Update available: ${status.latestVersion}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        TextButton(
                                            onClick = { uriHandler.openUri(status.releaseUrl) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("View")
                                        }
                                    }
                                    is UpdateResult.UpToDate -> Text(
                                        text = "Up to date",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    is UpdateResult.Error -> Text(
                                        text = "Check failed",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
