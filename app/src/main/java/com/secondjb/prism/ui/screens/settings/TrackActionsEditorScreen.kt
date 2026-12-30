package com.secondjb.prism.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.screens.library.TrackActionGrid
import com.secondjb.prism.ui.screens.library.resolveTrackActionSpec
import com.secondjb.prism.ui.theme.AllTrackActions
import com.secondjb.prism.ui.theme.DefaultTrackActionRows
import com.secondjb.prism.ui.theme.PillShape

private enum class TrackActionsEditorMode {
    LAYOUT,
    VISIBILITY
}

@Composable
fun TrackActionsEditorScreen(
    initialRows: List<List<String>>,
    preferencesRepository: PrismPreferencesRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val allIds = remember { AllTrackActions.map { it.id } }
    var rows by remember {
        mutableStateOf(
            initialRows
                .map { r -> r.filter { it in allIds }.take(4) }
                .filter { it.isNotEmpty() }
                .ifEmpty { DefaultTrackActionRows }
        )
    }
    var mode by remember { mutableStateOf(TrackActionsEditorMode.LAYOUT) }
    var selectedActionId by remember { mutableStateOf<String?>(null) }

    val activeIds = remember(rows) { rows.flatten().distinct() }
    val dockIds = remember(activeIds) { allIds.filterNot { it in activeIds } }

    fun persist(nextRows: List<List<String>>) {
        val cleaned = nextRows
            .map { r -> r.distinct().take(4) }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(listOf(allIds.first())) }
        rows = cleaned
        preferencesRepository.setTrackActionRows(cleaned)
    }

    fun moveActionToDock(actionId: String) {
        if (activeIds.size <= 1) return
        val nextRows = rows.map { row -> row.filterNot { it == actionId } }.filter { it.isNotEmpty() }
        persist(nextRows)
        if (selectedActionId == actionId) selectedActionId = null
    }

    fun restoreActionFromDock(actionId: String, targetRowIndex: Int? = null) {
        if (actionId in activeIds) return
        val mutable = rows.map { it.toMutableList() }.toMutableList()
        val desiredIdx = targetRowIndex?.coerceIn(0, (mutable.size - 1).coerceAtLeast(0))
        if (desiredIdx != null && mutable.isNotEmpty() && mutable[desiredIdx].size < 4) {
            mutable[desiredIdx].add(actionId)
        } else {
            val openIdx = mutable.indexOfFirst { it.size < 4 }
            if (openIdx != -1) {
                mutable[openIdx].add(actionId)
            } else {
                mutable.add(mutableListOf(actionId))
            }
        }
        persist(mutable)
    }

    fun swapActions(firstId: String, secondId: String) {
        if (firstId == secondId) return
        val mutable = rows.map { it.toMutableList() }
        var r1 = -1; var c1 = -1
        var r2 = -1; var c2 = -1
        mutable.forEachIndexed { r, row ->
            val i1 = row.indexOf(firstId)
            if (i1 != -1) { r1 = r; c1 = i1 }
            val i2 = row.indexOf(secondId)
            if (i2 != -1) { r2 = r; c2 = i2 }
        }
        if (r1 != -1 && r2 != -1) {
            mutable[r1][c1] = secondId
            mutable[r2][c2] = firstId
            persist(mutable)
        }
    }

    fun moveSelectedInOrder(delta: Int) {
        val id = selectedActionId ?: return
        val mutable = rows.map { it.toMutableList() }.toMutableList()
        val rowIdx = mutable.indexOfFirst { id in it }
        if (rowIdx == -1) return
        val colIdx = mutable[rowIdx].indexOf(id)
        val newCol = colIdx + delta
        if (newCol in mutable[rowIdx].indices) {
            val tmp = mutable[rowIdx][newCol]
            mutable[rowIdx][newCol] = id
            mutable[rowIdx][colIdx] = tmp
            persist(mutable)
        } else if (delta < 0 && rowIdx > 0 && mutable[rowIdx - 1].size < 4) {
            mutable[rowIdx].removeAt(colIdx)
            mutable[rowIdx - 1].add(id)
            persist(mutable)
        } else if (delta > 0 && rowIdx < mutable.lastIndex && mutable[rowIdx + 1].size < 4) {
            mutable[rowIdx].removeAt(colIdx)
            mutable[rowIdx + 1].add(0, id)
            persist(mutable)
        }
    }

    fun setRowColumnCount(rowIndex: Int, targetColumns: Int) {
        val clamped = targetColumns.coerceIn(1, 4)
        val flat = rows.flatten().toMutableList()
        val mutable = rows.map { it.toMutableList() }.toMutableList()
        if (rowIndex !in mutable.indices) return
        val currentSize = mutable[rowIndex].size
        if (clamped == currentSize) return

        if (clamped < currentSize) {
            val overflow = mutable[rowIndex].subList(clamped, currentSize).toList()
            repeat(overflow.size) { mutable[rowIndex].removeAt(mutable[rowIndex].lastIndex) }
            if (rowIndex + 1 in mutable.indices && mutable[rowIndex + 1].size + overflow.size <= 4) {
                mutable[rowIndex + 1].addAll(0, overflow)
            } else {
                mutable.add(rowIndex + 1, overflow.toMutableList())
            }
        } else {
            val needed = clamped - currentSize
            var added = 0
            // Pull from subsequent rows first
            var scan = rowIndex + 1
            while (added < needed && scan < mutable.size) {
                while (added < needed && mutable[scan].isNotEmpty()) {
                    mutable[rowIndex].add(mutable[scan].removeAt(0))
                    added++
                }
                scan++
            }
            // If still short, pull from inactive dock
            if (added < needed) {
                val inactive = allIds.filterNot { it in mutable.flatten() }
                for (id in inactive) {
                    if (added >= needed) break
                    mutable[rowIndex].add(id)
                    added++
                }
            }
            // Ignore unused flat reference
            if (flat.isEmpty()) return
        }
        persist(mutable)
    }

    fun addRow() {
        val inactive = allIds.firstOrNull { it !in activeIds }
        val mutable = rows.map { it.toMutableList() }.toMutableList()
        if (inactive != null) {
            mutable.add(mutableListOf(inactive))
            persist(mutable)
        } else {
            val donorIdx = mutable.indexOfLast { it.size > 1 }
            if (donorIdx != -1) {
                val moved = mutable[donorIdx].removeAt(mutable[donorIdx].lastIndex)
                mutable.add(mutableListOf(moved))
                persist(mutable)
            }
        }
    }

    fun removeRow(rowIndex: Int) {
        if (rows.size <= 1 || rowIndex !in rows.indices) return
        val mutable = rows.map { it.toMutableList() }.toMutableList()
        mutable.removeAt(rowIndex)
        persist(mutable)
    }

    fun toggleActionVisibility(actionId: String) {
        if (actionId in activeIds) {
            moveActionToDock(actionId)
        } else {
            restoreActionFromDock(actionId)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        // Top Bar with Back + 3 Tools (Layout Edit, Visibility Toggle, Reset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.size(40.dp)
            ) {
                IconButton(onClick = {
                    preferencesRepository.setTrackActionRows(rows)
                    onBack()
                }) {
                    Icon(
                        imageVector = PrismIcons.AutoMirrored.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Text(
                text = "Track Actions",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            // Tool 1: Edit / Layout Mode
            EditorToolIconButton(
                icon = PrismIcons.Default.Edit,
                contentDescription = "Layout Edit Mode",
                selected = mode == TrackActionsEditorMode.LAYOUT,
                onClick = {
                    mode = TrackActionsEditorMode.LAYOUT
                    selectedActionId = null
                }
            )

            // Tool 2: Visibility / Selection Mode
            EditorToolIconButton(
                icon = PrismIcons.Default.Tune,
                contentDescription = "Visibility Mode",
                selected = mode == TrackActionsEditorMode.VISIBILITY,
                onClick = {
                    mode = TrackActionsEditorMode.VISIBILITY
                    selectedActionId = null
                }
            )

            // Tool 3: Reset
            EditorToolIconButton(
                icon = PrismIcons.Default.Refresh,
                contentDescription = "Reset to default 2x2 layout",
                selected = false,
                onClick = {
                    selectedActionId = null
                    persist(DefaultTrackActionRows)
                }
            )
        }

        // Scrollable Body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sample Track Header Preview
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.Audiotrack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp)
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
                            text = if (mode == TrackActionsEditorMode.LAYOUT) {
                                "Tap two tiles to swap • Adjust 1–4 columns per row"
                            } else {
                                "Tap any tile to show or hide it from the sheet"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = mode,
                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
                label = "trackEditorMode"
            ) { currentMode ->
                if (currentMode == TrackActionsEditorMode.LAYOUT) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Live Shared TrackActionGrid Preview
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Live Preview",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TrackActionGrid(
                                    rows = rows,
                                    isInPlaylist = false,
                                    selectedActionId = selectedActionId,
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
                                        moveActionToDock(clickedId)
                                    }
                                )
                            }
                        }

                        // Compact Selected Tile Action Bar
                        AnimatedVisibility(visible = selectedActionId != null) {
                            val activeId = selectedActionId
                            val activeLabel = activeId?.let { id ->
                                AllTrackActions.firstOrNull { it.id == id }?.label ?: id
                            } ?: ""
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = activeLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = { moveSelectedInOrder(-1) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(PrismIcons.AutoMirrored.ArrowBack, contentDescription = "Move Earlier", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { moveSelectedInOrder(1) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(PrismIcons.AutoMirrored.ArrowForward, contentDescription = "Move Later", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { activeId?.let(::moveActionToDock) },
                                        enabled = activeIds.size > 1,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            PrismIcons.Default.Close,
                                            contentDescription = "Move to Dock",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Row Column Controls
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Row Columns",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    TextButton(
                                        onClick = ::addRow,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Icon(PrismIcons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Row")
                                    }
                                }

                                rows.forEachIndexed { rowIdx, rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Row ${rowIdx + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.width(48.dp)
                                        )
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                                .padding(3.dp),
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            (1..4).forEach { count ->
                                                val isSelected = rowItems.size == count
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(
                                                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                                                        )
                                                        .clickable { setRowColumnCount(rowIdx, count) }
                                                        .padding(vertical = 6.dp)
                                                ) {
                                                    Text(
                                                        text = "$count",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = { removeRow(rowIdx) },
                                            enabled = rows.size > 1,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = PrismIcons.Default.Delete,
                                                contentDescription = "Remove Row ${rowIdx + 1}",
                                                tint = if (rows.size > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Visibility / Selection Mode: Active + Inactive tiles with error X badge
                    val orderedAll = remember(activeIds, dockIds) { activeIds + dockIds }
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            orderedAll.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    pair.forEach { actionId ->
                                        val isActive = actionId in activeIds
                                        val spec = resolveTrackActionSpec(actionId)
                                        if (spec != null) {
                                            Box(modifier = Modifier.weight(1f)) {
                                                Surface(
                                                    shape = RoundedCornerShape(20.dp),
                                                    color = spec.containerColor,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(82.dp)
                                                        .alpha(if (isActive) 1f else 0.48f)
                                                        .clip(RoundedCornerShape(20.dp))
                                                        .clickable { toggleActionVisibility(actionId) }
                                                ) {
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                                        verticalArrangement = Arrangement.Center,
                                                        horizontalAlignment = Alignment.CenterHorizontally
                                                    ) {
                                                        Icon(
                                                            imageVector = spec.icon,
                                                            contentDescription = null,
                                                            tint = spec.contentColor,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                        Spacer(Modifier.height(5.dp))
                                                        Text(
                                                            text = spec.label,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = spec.contentColor,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                                if (!isActive) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .offset(x = (-6).dp, y = 6.dp)
                                                            .size(22.dp)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.error)
                                                    ) {
                                                        Icon(
                                                            imageVector = PrismIcons.Default.Close,
                                                            contentDescription = "Hidden",
                                                            tint = MaterialTheme.colorScheme.onError,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }

        // Centered Icon-Only Bottom Holding Dock (in Layout Mode)
        if (mode == TrackActionsEditorMode.LAYOUT) {
            Surface(
                shape = PillShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp, bottom = 16.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), PillShape)
            ) {
                if (dockIds.isEmpty()) {
                    Text(
                        text = "Holding Dock empty",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dockIds.forEach { id ->
                            val spec = resolveTrackActionSpec(id)
                            if (spec != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .clickable { restoreActionFromDock(id) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = spec.icon,
                                            contentDescription = "Add ${spec.label}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            FilledTonalButton(
                onClick = { mode = TrackActionsEditorMode.LAYOUT },
                shape = PillShape,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp, bottom = 16.dp)
            ) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun EditorToolIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        animationSpec = tween(160),
        label = "editorToolBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(160),
        label = "editorToolFg"
    )
    Surface(
        shape = CircleShape,
        color = bg,
        modifier = Modifier.size(40.dp)
    ) {
        IconButton(onClick = onClick) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
