package com.secondjb.prism.ui.screens.settings

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferences
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.update.UpdateChecker
import com.secondjb.prism.core.update.UpdateResult
import com.secondjb.prism.ui.components.CompactProgressIndicator
import com.secondjb.prism.ui.components.InteractivePrismSeekBar
import com.secondjb.prism.ui.components.lyrics.LyricDisplayMode
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.theme.ArtworkDisplayMode
import com.secondjb.prism.ui.theme.ColorSource
import com.secondjb.prism.ui.theme.DefaultTrackActionsOrder
import com.secondjb.prism.ui.theme.LyricsPresentationMode
import com.secondjb.prism.ui.theme.NavShortcutAction
import com.secondjb.prism.ui.theme.PrismSeedPresets
import com.secondjb.prism.ui.theme.SeekbarStyle
import com.secondjb.prism.ui.theme.ThemeMode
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
    ABOUT("About & Updates", PrismIcons.Default.Info)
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
                        LyricsPresentationMode.STANDALONE_PAGE to "Standalone Page",
                        LyricsPresentationMode.IMMERSIVE_OVER_ART to "Immersive Over Art"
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

        // Track Actions Sheet Layout Editor
        item {
            SettingsSectionHeader(
                title = "Track Actions Sheet",
                trailing = {
                    TextButton(
                        onClick = {
                            preferencesRepository.setTrackActionsOrder(DefaultTrackActionsOrder)
                            preferencesRepository.setTrackActionsHidden(emptySet())
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Reset")
                    }
                }
            )
        }
        item {
            TrackActionsEditorCard(
                order = prefs.trackActionsOrder,
                hidden = prefs.trackActionsHidden,
                onOrderChange = { preferencesRepository.setTrackActionsOrder(it) },
                onHiddenChange = { preferencesRepository.setTrackActionsHidden(it) }
            )
        }
    }

    shortcutPickerTarget?.let { target ->
        val currentAction = when (target) {
            "home" -> NavShortcutAction.fromKey(prefs.homeDoubleTapAction, NavShortcutAction.OPEN_STATS)
            "library" -> NavShortcutAction.fromKey(prefs.libraryDoubleTapAction, NavShortcutAction.OPEN_NOW_PLAYING)
            else -> NavShortcutAction.fromKey(prefs.settingsDoubleTapAction, NavShortcutAction.NONE)
        }
        val title = when (target) {
            "home" -> "Home double-tap shortcut"
            "library" -> "Library double-tap shortcut"
            else -> "Settings double-tap shortcut"
        }
        AlertDialog(
            onDismissRequest = { shortcutPickerTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(title, fontWeight = FontWeight.Bold) },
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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SeekbarStyle.entries.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { style ->
                    val isSelected = style == selectedStyle
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = if (isSelected) 1.5.dp else 0.dp,
                                color = if (isSelected) primary else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { onSelect(style) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            if (isMiniPreview) {
                                CompactProgressIndicator(
                                    style = style,
                                    progress = 0.62f,
                                    isPlaying = false,
                                    isAppForeground = false,
                                    accentColor = primary,
                                    trackColor = trackBg,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                InteractivePrismSeekBar(
                                    style = style,
                                    positionMs = 62000L,
                                    durationMs = 100000L,
                                    isPlaying = false,
                                    isAppForeground = false,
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

    SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            fullOrder.forEachIndexed { index, key ->
                val isVisible = key !in hidden
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (isVisible) 0.7f else 0.35f))
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = trackActionLabel(key),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isVisible) FontWeight.Medium else FontWeight.Normal,
                        color = if (isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (index > 0) {
                                val mutable = fullOrder.toMutableList()
                                val tmp = mutable[index - 1]
                                mutable[index - 1] = mutable[index]
                                mutable[index] = tmp
                                onOrderChange(mutable)
                            }
                        },
                        enabled = index > 0,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.KeyboardArrowDown,
                            contentDescription = "Move Up",
                            modifier = Modifier.size(18.dp).rotate(180f)
                        )
                    }
                    IconButton(
                        onClick = {
                            if (index < fullOrder.lastIndex) {
                                val mutable = fullOrder.toMutableList()
                                val tmp = mutable[index + 1]
                                mutable[index + 1] = mutable[index]
                                mutable[index] = tmp
                                onOrderChange(mutable)
                            }
                        },
                        enabled = index < fullOrder.lastIndex,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.KeyboardArrowDown,
                            contentDescription = "Move Down",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Switch(
                        checked = isVisible,
                        onCheckedChange = { checked ->
                            val next = hidden.toMutableSet()
                            if (checked) next.remove(key) else next.add(key)
                            onHiddenChange(next)
                        },
                        modifier = Modifier.padding(start = 4.dp)
                    )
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
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Off", 2 to "2s", 4 to "4s", 6 to "6s").forEach { (sec, label) ->
                        FilterChip(
                            selected = prefs.crossfadeDurationSeconds == sec,
                            onClick = { preferencesRepository.setCrossfadeDuration(sec) },
                            label = { Text(label) }
                        )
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
                            label = { Text(label) }
                        )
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
                            leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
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
                                }
                            )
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
                                }
                            )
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
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
        item {
            SettingsGroupCard(shape = settingsGroupShape(1, 3)) {
                Text("Supported Audio Formats", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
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
                            } else null
                        )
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
                OutlinedButton(
                    onClick = onSyncStatsNow,
                    enabled = isDesktopConnected,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(PrismIcons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Stats Now")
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
                shape = settingsGroupShape(1, 2)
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
    var showClearConfirm by remember { mutableStateOf(false) }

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
                title = "Prevent Double-Counting",
                checked = prefs.preventDoubleCounting,
                onCheckedChange = { preferencesRepository.setPreventDoubleCounting(it) },
                infoTitle = "Prevent Double-Counting",
                infoDescription = "Deduplicates listening sessions across synced devices so a single playback session is only counted once in your stats.",
                shape = settingsGroupShape(1, 3)
            )
        }
        item {
            SettingsSwitchRow(
                title = "Auto-Sync Listening Stats",
                checked = prefs.autoSyncStats,
                onCheckedChange = { preferencesRepository.setAutoSyncStats(it) },
                shape = settingsGroupShape(2, 3)
            )
        }

        item { SettingsSectionHeader("Actions") }
        item {
            SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onSyncStatsNow,
                        enabled = isDesktopConnected,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(PrismIcons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync Now", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(PrismIcons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear History", maxLines = 1)
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Clear Listening Stats?") },
            text = { Text("This permanently deletes your local listening history on this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearStatsHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Clear") }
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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { SettingsSubPageHeader(title = "About & Updates", onBack = onBack) }

        item { SettingsSectionHeader("Application") }
        item {
            SettingsGroupCard(shape = settingsGroupShape(0, 2)) {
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
            SettingsSwitchRow(
                title = "Check for updates on launch",
                checked = prefs.checkUpdatesOnStartup,
                onCheckedChange = { preferencesRepository.setCheckUpdatesOnStartup(it) },
                shape = settingsGroupShape(1, 2)
            )
        }

        item { SettingsSectionHeader("Updates") }
        item {
            SettingsGroupCard(shape = RoundedCornerShape(24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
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
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Checking...")
                        } else {
                            Icon(PrismIcons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Check for Updates")
                        }
                    }

                    if (updateCheckStatus is UpdateResult.UpdateAvailable) {
                        val available = updateCheckStatus as UpdateResult.UpdateAvailable
                        Button(onClick = { uriHandler.openUri(available.releaseUrl) }) {
                            Text("View ${available.latestVersion}")
                        }
                    }
                }

                updateCheckStatus?.let { status ->
                    Spacer(Modifier.height(10.dp))
                    when (status) {
                        is UpdateResult.UpdateAvailable -> Text(
                            text = "Update available: ${status.latestVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        is UpdateResult.UpToDate -> Text(
                            text = "Prism is up to date (v${UpdateChecker.CURRENT_VERSION})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        is UpdateResult.Error -> Text(
                            text = "Update check failed: ${status.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
