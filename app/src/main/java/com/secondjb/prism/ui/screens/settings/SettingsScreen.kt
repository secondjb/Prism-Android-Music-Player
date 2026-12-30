package com.secondjb.prism.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.update.UpdateChecker
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.theme.ColorSource
import com.secondjb.prism.ui.theme.SeekbarStyle
import com.secondjb.prism.ui.theme.ThemeMode

/**
 * Multi-page M3 Expressive Settings Hub for Prism Android.
 * Signature is kept backward-compatible with MainActivity.kt.
 */
@Composable
fun SettingsScreen(
    preferencesRepository: PrismPreferencesRepository,
    totalTrackCount: Int = 0,
    onRescanLibrary: () -> Unit = {},
    onScanQrClick: () -> Unit = {},
    connectedDeviceName: String? = null,
    connectedDeviceId: String? = null,
    isDesktopConnected: Boolean = false,
    isStatsOnlyActive: Boolean = false,
    statsOnlyStatusMessage: String? = null,
    pairedDevices: List<PairedDevice> = emptyList(),
    onConnectToPairedDevice: (PairedDevice) -> Unit = {},
    onDeletePairedDevice: (PairedDevice) -> Unit = {},
    onStartFileSync: () -> Unit = {},
    onSyncStatsNow: () -> Unit = {},
    onClearStatsHistory: () -> Unit = {},
    onToggleStatsOnlySync: (Boolean) -> Unit = { preferencesRepository.setStatsOnlySync(it) },
    resetToHubNonce: Int = 0,
    onSubPageStateChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val prefs by preferencesRepository.preferences.collectAsState()
    var activeCategory by remember { mutableStateOf<SettingsCategory?>(null) }

    LaunchedEffect(resetToHubNonce) {
        if (resetToHubNonce > 0) activeCategory = null
    }
    LaunchedEffect(activeCategory) {
        onSubPageStateChange?.invoke(activeCategory != null)
    }

    BackHandler(enabled = activeCategory != null) {
        activeCategory = if (activeCategory == SettingsCategory.TRACK_ACTIONS_EDITOR) {
            SettingsCategory.APPEARANCE
        } else {
            null
        }
    }

    AnimatedContent(
        targetState = activeCategory,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally { it / 6 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 6 } + fadeOut())
            } else {
                (slideInHorizontally { -it / 6 } + fadeIn()) togetherWith
                    (slideOutHorizontally { it / 6 } + fadeOut())
            }
        },
        label = "SettingsNavigation",
        modifier = modifier.fillMaxSize()
    ) { category ->
        when (category) {
            null -> {
                val themeLabel = ThemeMode.fromKey(prefs.themeMode).label
                val colorLabel = if (ColorSource.fromKey(prefs.colorSource) == ColorSource.CURRENT_SONG) {
                    "Current Song"
                } else {
                    "Custom Color"
                }
                val seekbarLabel = SeekbarStyle.fromKey(prefs.nowPlayingSeekbarStyle).label
                val appearanceSubtitle = "$themeLabel • $colorLabel • $seekbarLabel"

                val replayGainLabel = when (prefs.replayGainMode) {
                    "album" -> "Album Gain"
                    "off" -> "ReplayGain Off"
                    else -> "Track Gain"
                }
                val playbackSubtitle = buildString {
                    append(if (prefs.isGaplessEnabled) "Gapless" else "Standard")
                    append(" • $replayGainLabel")
                    if (prefs.crossfadeDurationSeconds > 0) append(" • ${prefs.crossfadeDurationSeconds}s fade")
                }

                val librarySubtitle = "$totalTrackCount tracks • ${prefs.enabledFormats.size} formats"
                val statsSubtitle = if (prefs.isStatsCollectionEnabled) {
                    if (prefs.preventDoubleCounting) "Recording • Deduplicated" else "Recording enabled"
                } else {
                    "Recording paused"
                }
                val aboutSubtitle = "Version ${UpdateChecker.CURRENT_VERSION}"

                val pairedDeviceName = connectedDeviceName?.takeIf { it.isNotBlank() }
                    ?: pairedDevices.firstOrNull()?.name?.takeIf { it.isNotBlank() }
                    ?: "Not paired"
                val syncModeLabel = if (prefs.statsOnlySync || isStatsOnlyActive) "Stats Only" else "Full Sync"

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item {
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 4.dp, bottom = 14.dp)
                        )
                    }

                    // Group 1: Personalization & Media
                    item {
                        SettingsHubRow(
                            title = SettingsCategory.APPEARANCE.title,
                            subtitle = appearanceSubtitle,
                            icon = SettingsCategory.APPEARANCE.icon,
                            iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = settingsGroupShape(0, 3),
                            onClick = { activeCategory = SettingsCategory.APPEARANCE }
                        )
                    }
                    item {
                        SettingsHubRow(
                            title = SettingsCategory.PLAYBACK.title,
                            subtitle = playbackSubtitle,
                            icon = SettingsCategory.PLAYBACK.icon,
                            iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = settingsGroupShape(1, 3),
                            onClick = { activeCategory = SettingsCategory.PLAYBACK }
                        )
                    }
                    item {
                        SettingsHubRow(
                            title = SettingsCategory.LIBRARY.title,
                            subtitle = librarySubtitle,
                            icon = SettingsCategory.LIBRARY.icon,
                            iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = settingsGroupShape(2, 3),
                            onClick = { activeCategory = SettingsCategory.LIBRARY }
                        )
                    }

                    item { Spacer(Modifier.height(10.dp)) }

                    // Group 2: Companion Sync + Attached Status Row
                    item {
                        SettingsHubRow(
                            title = SettingsCategory.COMPANION.title,
                            subtitle = if (pairedDevices.isEmpty()) "Pair desktop over LAN" else "${pairedDevices.size} paired device${if (pairedDevices.size == 1) "" else "s"}",
                            icon = SettingsCategory.COMPANION.icon,
                            iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = settingsGroupShape(0, 2),
                            onClick = { activeCategory = SettingsCategory.COMPANION }
                        )
                    }
                    item {
                        CompanionAttachedStatusRow(
                            deviceName = pairedDeviceName,
                            isConnected = isDesktopConnected,
                            modeLabel = syncModeLabel,
                            shape = settingsGroupShape(1, 2),
                            onClick = { activeCategory = SettingsCategory.COMPANION }
                        )
                    }

                    item { Spacer(Modifier.height(10.dp)) }

                    // Group 3: Stats & About
                    item {
                        SettingsHubRow(
                            title = SettingsCategory.STATS.title,
                            subtitle = statsSubtitle,
                            icon = SettingsCategory.STATS.icon,
                            iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = settingsGroupShape(0, 2),
                            onClick = { activeCategory = SettingsCategory.STATS }
                        )
                    }
                    item {
                        SettingsHubRow(
                            title = SettingsCategory.ABOUT.title,
                            subtitle = aboutSubtitle,
                            icon = SettingsCategory.ABOUT.icon,
                            iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = settingsGroupShape(1, 2),
                            onClick = { activeCategory = SettingsCategory.ABOUT }
                        )
                    }
                }
            }

            SettingsCategory.APPEARANCE -> AppearanceAndUiSettingsPage(
                prefs = prefs,
                preferencesRepository = preferencesRepository,
                onOpenTrackActionsEditor = { activeCategory = SettingsCategory.TRACK_ACTIONS_EDITOR },
                onBack = { activeCategory = null }
            )

            SettingsCategory.TRACK_ACTIONS_EDITOR -> TrackActionsEditorScreen(
                initialRows = prefs.trackActionRows,
                preferencesRepository = preferencesRepository,
                onBack = { activeCategory = SettingsCategory.APPEARANCE }
            )

            SettingsCategory.PLAYBACK -> PlaybackAndAudioSettingsPage(
                prefs = prefs,
                preferencesRepository = preferencesRepository,
                onBack = { activeCategory = null }
            )

            SettingsCategory.LIBRARY -> LibraryAndFoldersSettingsPage(
                prefs = prefs,
                preferencesRepository = preferencesRepository,
                totalTrackCount = totalTrackCount,
                onRescanLibrary = onRescanLibrary,
                onBack = { activeCategory = null }
            )

            SettingsCategory.COMPANION -> CompanionSyncSettingsPage(
                prefs = prefs,
                preferencesRepository = preferencesRepository,
                pairedDevices = pairedDevices,
                connectedDeviceName = connectedDeviceName,
                connectedDeviceId = connectedDeviceId,
                isDesktopConnected = isDesktopConnected,
                isStatsOnlyActive = isStatsOnlyActive,
                statsOnlyStatusMessage = statsOnlyStatusMessage,
                onScanQrClick = onScanQrClick,
                onConnectToPairedDevice = onConnectToPairedDevice,
                onDeletePairedDevice = onDeletePairedDevice,
                onStartFileSync = onStartFileSync,
                onSyncStatsNow = onSyncStatsNow,
                onToggleStatsOnlySync = onToggleStatsOnlySync,
                onBack = { activeCategory = null }
            )

            SettingsCategory.STATS -> ListeningStatsSettingsPage(
                prefs = prefs,
                preferencesRepository = preferencesRepository,
                isDesktopConnected = isDesktopConnected,
                onSyncStatsNow = onSyncStatsNow,
                onClearStatsHistory = onClearStatsHistory,
                onBack = { activeCategory = null }
            )

            SettingsCategory.ABOUT -> AboutSettingsPage(
                prefs = prefs,
                preferencesRepository = preferencesRepository,
                onBack = { activeCategory = null }
            )
        }
    }
}

@Composable
private fun SettingsHubRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconContainerColor: Color,
    iconTint: Color,
    shape: RoundedCornerShape,
    onClick: () -> Unit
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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = iconContainerColor,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = PrismIcons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CompanionAttachedStatusRow(
    deviceName: String,
    isConnected: Boolean,
    modeLabel: String,
    shape: RoundedCornerShape,
    onClick: () -> Unit
) {
    val dotColor = if (isConnected) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val statusText = if (isConnected) "Connected" else "Offline"

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = "$deviceName • $statusText",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isConnected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                }
            ) {
                Text(
                    text = modeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
