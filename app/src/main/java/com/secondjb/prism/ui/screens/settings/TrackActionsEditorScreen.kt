package com.secondjb.prism.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.screens.library.resolveTrackActionSpec
import com.secondjb.prism.ui.theme.AllTrackActions
import com.secondjb.prism.ui.theme.DefaultTrackActionRows
import com.secondjb.prism.ui.theme.EmptyTrackActionSlot
import com.secondjb.prism.ui.theme.PillShape

private enum class TrackActionsEditorMode(val label: String) {
    LAYOUT("Edit Layout"),
    VISIBILITY("Show / Hide")
}

private data class EditorSlotTarget(
    val rowIndex: Int,
    val colIndex: Int
)

private sealed interface DragSource {
    data class Slot(val rowIndex: Int, val colIndex: Int, val actionId: String) : DragSource
    data class Dock(val actionId: String) : DragSource
}

@Composable
fun TrackActionsEditorScreen(
    initialRows: List<List<String>>,
    preferencesRepository: PrismPreferencesRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val allIds = remember { AllTrackActions.map { it.id } }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    // Each row has 1..4 slots; null represents an unfilled dotted empty slot.
    var editorRows by remember {
        val mapped = initialRows
            .map { r ->
                r.take(4).map { id ->
                    when {
                        id == EmptyTrackActionSlot -> null
                        id in allIds -> id
                        else -> null
                    }
                }
            }
            .filter { row -> row.any { it != null } }
            .ifEmpty { DefaultTrackActionRows.map { row -> row.map { it as String? } } }
        mutableStateOf<List<List<String?>>>(mapped)
    }

    var mode by remember { mutableStateOf(TrackActionsEditorMode.LAYOUT) }
    var selectedSlot by remember { mutableStateOf<EditorSlotTarget?>(null) }

    // Live drag-and-drop state (root coordinates)
    var rootOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    var activeDrag by remember { mutableStateOf<DragSource?>(null) }
    var dragPointerInRoot by remember { mutableStateOf(Offset.Zero) }
    val slotBounds = remember { mutableStateMapOf<EditorSlotTarget, Rect>() }
    var dockBounds by remember { mutableStateOf<Rect?>(null) }

    val activeIds = remember(editorRows) {
        editorRows.flatten().filterNotNull().distinct()
    }
    val dockIds = remember(activeIds) {
        allIds.filterNot { it in activeIds }
    }

    // Prune stale slotBounds whenever row/column counts change so empty slots hit-test cleanly
    LaunchedEffect(editorRows) {
        val validTargets = buildSet {
            editorRows.forEachIndexed { rIdx, row ->
                row.indices.forEach { cIdx ->
                    add(EditorSlotTarget(rIdx, cIdx))
                }
            }
        }
        slotBounds.keys.retainAll(validTargets)
    }

    // Determine currently hovered drop target while dragging (reads SnapshotStateMap directly so every rect update triggers recomposition)
    val hoveredSlot: EditorSlotTarget? = if (activeDrag == null) {
        null
    } else {
        slotBounds.entries.firstOrNull { (_, rect) -> rect.contains(dragPointerInRoot) }?.key
    }
    val isHoveringDock: Boolean = activeDrag != null && dockBounds?.contains(dragPointerInRoot) == true

    fun persist(nextRows: List<List<String?>>) {
        editorRows = nextRows
        val seen = mutableSetOf<String>()
        val serialized = nextRows
            .filter { row -> row.any { it != null } }
            .map { row ->
                row.take(4).mapNotNull { id ->
                    if (id == null) {
                        EmptyTrackActionSlot
                    } else if (seen.add(id)) {
                        id
                    } else {
                        EmptyTrackActionSlot
                    }
                }
            }
            .filter { row -> row.any { it != EmptyTrackActionSlot } }
            .ifEmpty { DefaultTrackActionRows }
        preferencesRepository.setTrackActionRows(serialized)
    }

    fun handleDrop(source: DragSource, targetSlot: EditorSlotTarget?, dropOnDock: Boolean) {
        val mutable = editorRows.map { it.toMutableList() }.toMutableList()

        if (dropOnDock) {
            if (source is DragSource.Slot && activeIds.size > 1) {
                if (source.rowIndex in mutable.indices && source.colIndex in mutable[source.rowIndex].indices) {
                    mutable[source.rowIndex][source.colIndex] = null
                    persist(mutable)
                }
            }
            return
        }

        if (targetSlot == null) return
        if (targetSlot.rowIndex !in mutable.indices || targetSlot.colIndex !in mutable[targetSlot.rowIndex].indices) return

        when (source) {
            is DragSource.Slot -> {
                if (source.rowIndex == targetSlot.rowIndex && source.colIndex == targetSlot.colIndex) return
                val targetExisting = mutable[targetSlot.rowIndex][targetSlot.colIndex]
                mutable[targetSlot.rowIndex][targetSlot.colIndex] = source.actionId
                mutable[source.rowIndex][source.colIndex] = targetExisting
                persist(mutable)
            }
            is DragSource.Dock -> {
                mutable[targetSlot.rowIndex][targetSlot.colIndex] = source.actionId
                persist(mutable)
            }
        }
    }

    fun finishDrag() {
        val src = activeDrag ?: return
        val pt = dragPointerInRoot
        val dropOnDock = dockBounds?.contains(pt) == true
        val dropSlot = slotBounds.entries.firstOrNull { (_, rect) -> rect.contains(pt) }?.key
        handleDrop(src, dropSlot, dropOnDock)
        activeDrag = null
    }

    val currentFinishDrag by rememberUpdatedState(::finishDrag)

    fun setRowColumns(rowIndex: Int, targetColumns: Int) {
        val clamped = targetColumns.coerceIn(1, 4)
        val mutable = editorRows.map { it.toMutableList() }.toMutableList()
        if (rowIndex !in mutable.indices) return
        val row = mutable[rowIndex]
        if (clamped == row.size) return

        if (clamped < row.size) {
            // Shrink row: any overflow actions go to the dock (inactive unless placed)
            while (row.size > clamped) {
                row.removeAt(row.lastIndex)
            }
        } else {
            // Expand row with dotted empty slots!
            while (row.size < clamped) {
                row.add(null)
            }
        }
        selectedSlot = null
        persist(mutable)
    }

    fun addRow() {
        if (editorRows.size >= 4) return
        val mutable = editorRows.map { it.toMutableList() }.toMutableList()
        // New row starts with 2 dotted empty slots (or 1 if user wants to change it)
        mutable.add(mutableListOf(null, null))
        persist(mutable)
    }

    fun removeRow(rowIndex: Int) {
        if (editorRows.size <= 1 || rowIndex !in editorRows.indices) return
        val mutable = editorRows.map { it.toMutableList() }.toMutableList()
        val remainingActive = mutable.filterIndexed { idx, _ -> idx != rowIndex }.flatten().filterNotNull()
        if (remainingActive.isEmpty()) return
        mutable.removeAt(rowIndex)
        selectedSlot = null
        persist(mutable)
    }

    fun toggleActionVisibility(actionId: String) {
        val mutable = editorRows.map { it.toMutableList() }.toMutableList()
        if (actionId in activeIds) {
            if (activeIds.size <= 1) return
            mutable.forEach { row ->
                for (i in row.indices) {
                    if (row[i] == actionId) row[i] = null
                }
            }
            persist(mutable)
        } else {
            // Place into first empty slot, else first row with < 4 slots, else new row
            var placed = false
            for (row in mutable) {
                val emptyIdx = row.indexOfFirst { it == null }
                if (emptyIdx != -1) {
                    row[emptyIdx] = actionId
                    placed = true
                    break
                }
            }
            if (!placed) {
                val openRow = mutable.firstOrNull { it.size < 4 }
                if (openRow != null) {
                    openRow.add(actionId)
                } else {
                    mutable.add(mutableListOf(actionId))
                }
            }
            persist(mutable)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootOriginInWindow = coords.boundsInRoot().topLeft
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            // Row 1: Full clean title (never truncated!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    IconButton(onClick = {
                        persist(editorRows)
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
                    text = "Track Actions Editor",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 2: Mode label + 3 Tools (Edit Layout, Show/Hide, Reset)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Mode:",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EditorToolIconButton(
                            icon = PrismIcons.Default.Edit,
                            contentDescription = "Edit Layout",
                            selected = mode == TrackActionsEditorMode.LAYOUT,
                            onClick = {
                                mode = TrackActionsEditorMode.LAYOUT
                                selectedSlot = null
                            }
                        )
                        EditorToolIconButton(
                            icon = PrismIcons.Default.Tune,
                            contentDescription = "Show / Hide Actions",
                            selected = mode == TrackActionsEditorMode.VISIBILITY,
                            onClick = {
                                mode = TrackActionsEditorMode.VISIBILITY
                                selectedSlot = null
                            }
                        )
                        EditorToolIconButton(
                            icon = PrismIcons.Default.Refresh,
                            contentDescription = "Reset to Default",
                            selected = false,
                            onClick = {
                                selectedSlot = null
                                persist(DefaultTrackActionRows.map { r -> r.map { it as String? } })
                            }
                        )
                    }
                }
            }

            // Main Scrollable Editor Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnimatedContent(
                    targetState = mode,
                    transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                    label = "trackEditorModeSwitch"
                ) { currentMode ->
                    if (currentMode == TrackActionsEditorMode.LAYOUT) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // Interactive Drag-and-Drop Grid Preview
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Sample Track Header
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = PrismIcons.Default.Audiotrack,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Live Preview",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Drag handles or tap two slots to move",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // Rows of Draggable Tiles & Dotted Empty Slots
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        editorRows.forEachIndexed { rowIdx, rowSlots ->
                                            val isCompact = rowSlots.size >= 3
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                rowSlots.forEachIndexed { colIdx, actionId ->
                                                    val target = EditorSlotTarget(rowIdx, colIdx)
                                                    val isSelected = selectedSlot == target
                                                    val isHovered = hoveredSlot == target
                                                    val isBeingDragged = (activeDrag as? DragSource.Slot)?.let {
                                                        it.rowIndex == rowIdx && it.colIndex == colIdx
                                                    } == true

                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .onGloballyPositioned { coords ->
                                                                slotBounds[target] = coords.boundsInRoot()
                                                            }
                                                    ) {
                                                        if (actionId == null) {
                                                            EmptyDottedSlot(
                                                                isHighlighted = isHovered || isSelected,
                                                                compact = isCompact,
                                                                onClick = {
                                                                    val sel = selectedSlot
                                                                    if (sel != null) {
                                                                        val srcId = editorRows.getOrNull(sel.rowIndex)?.getOrNull(sel.colIndex)
                                                                        if (srcId != null) {
                                                                            handleDrop(DragSource.Slot(sel.rowIndex, sel.colIndex, srcId), target, false)
                                                                        }
                                                                        selectedSlot = null
                                                                    } else {
                                                                        selectedSlot = target
                                                                    }
                                                                }
                                                            )
                                                        } else {
                                                            DraggableActionTile(
                                                                actionId = actionId,
                                                                compact = isCompact,
                                                                isSelected = isSelected,
                                                                isHovered = isHovered && !isBeingDragged,
                                                                isBeingDragged = isBeingDragged,
                                                                onClick = {
                                                                    val sel = selectedSlot
                                                                    if (sel == null) {
                                                                        selectedSlot = target
                                                                    } else if (sel == target) {
                                                                        selectedSlot = null
                                                                    } else {
                                                                        val srcId = editorRows.getOrNull(sel.rowIndex)?.getOrNull(sel.colIndex)
                                                                        if (srcId != null) {
                                                                            handleDrop(DragSource.Slot(sel.rowIndex, sel.colIndex, srcId), target, false)
                                                                        } else {
                                                                            // Selected was an empty slot, move clicked tile into it!
                                                                            handleDrop(DragSource.Slot(rowIdx, colIdx, actionId), sel, false)
                                                                        }
                                                                        selectedSlot = null
                                                                    }
                                                                },
                                                                onDragStart = { startOffsetInSlot ->
                                                                    selectedSlot = null
                                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    val rect = slotBounds[target]
                                                                    dragPointerInRoot = if (rect != null) {
                                                                        rect.topLeft + startOffsetInSlot
                                                                    } else {
                                                                        startOffsetInSlot
                                                                    }
                                                                    activeDrag = DragSource.Slot(rowIdx, colIdx, actionId)
                                                                },
                                                                onDragDelta = { delta ->
                                                                    dragPointerInRoot += delta
                                                                },
                                                                onDragEnd = {
                                                                    currentFinishDrag()
                                                                },
                                                                onDragCancel = {
                                                                    activeDrag = null
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Per-Row Column Configuration Card (with "+" icon button!)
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
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Row Columns",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = if (editorRows.size < 4) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .clickable(enabled = editorRows.size < 4) { addRow() }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = PrismIcons.Default.Add,
                                                    contentDescription = "Add Row",
                                                    tint = if (editorRows.size < 4) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }

                                    editorRows.forEachIndexed { rowIdx, rowSlots ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = "Row ${rowIdx + 1}",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.width(50.dp)
                                            )
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                (1..4).forEach { count ->
                                                    val active = rowSlots.size == count
                                                    Surface(
                                                        shape = PillShape,
                                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(32.dp)
                                                            .clip(PillShape)
                                                            .clickable { setRowColumns(rowIdx, count) }
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Text(
                                                                text = "$count",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (editorRows.size > 1) {
                                                IconButton(
                                                    onClick = { removeRow(rowIdx) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = PrismIcons.Default.Close,
                                                        contentDescription = "Remove Row ${rowIdx + 1}",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            } else {
                                                Spacer(Modifier.width(30.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            // Centered Icon-Only Holding Dock (cleared well above Mini-Player!)
                            val dockBorderColor by animateColorAsState(
                                targetValue = if (isHoveringDock) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                animationSpec = tween(120),
                                label = "dockBorder"
                            )
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = if (isHoveringDock) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.5.dp, dockBorderColor, RoundedCornerShape(22.dp))
                                    .onGloballyPositioned { coords ->
                                        dockBounds = coords.boundsInRoot()
                                    }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (isHoveringDock) "Drop here to hold / hide" else "Holding Dock",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isHoveringDock) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (dockIds.isEmpty()) {
                                        Text(
                                            text = "Drag any tile here to hold it",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            dockIds.forEach { dockId ->
                                                val spec = resolveTrackActionSpec(dockId) ?: return@forEach
                                                val isDraggingThis = (activeDrag as? DragSource.Dock)?.actionId == dockId
                                                var dockItemBounds by remember(dockId) { mutableStateOf<Rect?>(null) }

                                                Surface(
                                                    shape = CircleShape,
                                                    color = spec.containerColor,
                                                    modifier = Modifier
                                                        .size(46.dp)
                                                        .alpha(if (isDraggingThis) 0.3f else 1f)
                                                        .clip(CircleShape)
                                                        .onGloballyPositioned { dockItemBounds = it.boundsInRoot() }
                                                        .pointerInput(dockId) {
                                                            detectDragGestures(
                                                                onDragStart = { startOffset ->
                                                                    selectedSlot = null
                                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    val rect = dockItemBounds
                                                                    dragPointerInRoot = if (rect != null) rect.topLeft + startOffset else startOffset
                                                                    activeDrag = DragSource.Dock(dockId)
                                                                },
                                                                onDrag = { change, dragAmount ->
                                                                    change.consume()
                                                                    dragPointerInRoot += dragAmount
                                                                },
                                                                onDragEnd = {
                                                                    currentFinishDrag()
                                                                },
                                                                onDragCancel = { activeDrag = null }
                                                            )
                                                        }
                                                        .clickable {
                                                            val sel = selectedSlot
                                                            if (sel != null) {
                                                                handleDrop(DragSource.Dock(dockId), sel, false)
                                                                selectedSlot = null
                                                            } else {
                                                                toggleActionVisibility(dockId)
                                                            }
                                                        }
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = spec.icon,
                                                            contentDescription = spec.label,
                                                            tint = spec.contentColor,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // VISIBILITY MODE: Fixed canonical order (AllTrackActions), never re-sorted, NO red X badges!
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
                                    text = "Tap any action to show or hide it",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                AllTrackActions.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        pair.forEach { actionSpec ->
                                            val isVisible = actionSpec.id in activeIds
                                            val tileSpec = resolveTrackActionSpec(actionSpec.id) ?: return@forEach
                                            Surface(
                                                shape = RoundedCornerShape(20.dp),
                                                color = if (isVisible) tileSpec.containerColor else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(74.dp)
                                                    .alpha(if (isVisible) 1f else 0.40f)
                                                    .clip(RoundedCornerShape(20.dp))
                                                    .clickable { toggleActionVisibility(actionSpec.id) }
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalArrangement = Arrangement.Center,
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Icon(
                                                        imageVector = tileSpec.icon,
                                                        contentDescription = null,
                                                        tint = if (isVisible) tileSpec.contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = tileSpec.label,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (isVisible) tileSpec.contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        textAlign = TextAlign.Center
                                                    )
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

                // Generous bottom spacer so the Holding Dock is NEVER hidden behind the floating Mini-Player!
                Spacer(Modifier.height(140.dp))
            }
        }

        // Floating Drag Ghost Overlay
        val currentDrag = activeDrag
        if (currentDrag != null) {
            val dragActionId = when (currentDrag) {
                is DragSource.Slot -> currentDrag.actionId
                is DragSource.Dock -> currentDrag.actionId
            }
            val spec = resolveTrackActionSpec(dragActionId)
            if (spec != null) {
            val localPos = dragPointerInRoot - rootOriginInWindow
            val ghostWidthPx = with(density) { 124.dp.toPx() }
            val ghostHeightPx = with(density) { 64.dp.toPx() }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = spec.containerColor,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .zIndex(10f)
                    .size(width = 124.dp, height = 64.dp)
                    .graphicsLayer {
                        translationX = localPos.x - ghostWidthPx / 2f
                        translationY = localPos.y - ghostHeightPx / 2f
                        scaleX = 1.06f
                        scaleY = 1.06f
                        alpha = 0.94f
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = spec.contentColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = spec.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = spec.contentColor,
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
private fun DraggableActionTile(
    actionId: String,
    compact: Boolean,
    isSelected: Boolean,
    isHovered: Boolean,
    isBeingDragged: Boolean,
    onClick: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    val spec = resolveTrackActionSpec(actionId) ?: return
    val borderColor = when {
        isHovered -> MaterialTheme.colorScheme.primary
        isSelected -> MaterialTheme.colorScheme.primary
        else -> Color.Transparent
    }
    val shape = RoundedCornerShape(if (compact) 16.dp else 20.dp)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    Surface(
        shape = shape,
        color = spec.containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 70.dp else 74.dp)
            .alpha(if (isBeingDragged) 0.28f else 1f)
            .then(
                if (isSelected || isHovered) {
                    Modifier.border(2.dp, borderColor, shape)
                } else Modifier
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .pointerInput(actionId) {
                detectDragGestures(
                    onDragStart = { startOffset -> latestOnDragStart(startOffset) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        latestOnDragDelta(dragAmount)
                    },
                    onDragEnd = { latestOnDragEnd() },
                    onDragCancel = { latestOnDragCancel() }
                )
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 6-dot Drag Handle on the left without shifting centered icon/text
            Icon(
                imageVector = PrismIcons.Default.DragIndicator,
                contentDescription = "Drag to reorder",
                tint = spec.contentColor.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = if (compact) 3.dp else 6.dp)
                    .size(if (compact) 14.dp else 16.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (compact) 6.dp else 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = spec.contentColor,
                    modifier = Modifier.size(if (compact) 21.dp else 24.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (compact) spec.shortLabel else spec.label,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = spec.contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun EmptyDottedSlot(
    isHighlighted: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val dashColor = if (isHighlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    }
    val fillColor = if (isHighlighted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    } else {
        Color.Transparent
    }
    val radius = if (compact) 16.dp else 20.dp
    val shape = RoundedCornerShape(radius)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 70.dp else 74.dp)
            .clip(shape)
            .background(fillColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 1.5.dp.toPx()
            val radiusPx = radius.toPx()
            drawRoundRect(
                color = dashColor,
                style = Stroke(
                    width = strokePx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                ),
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
        }
        Text(
            text = "Empty",
            style = MaterialTheme.typography.labelSmall,
            color = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1
        )
    }
}

@Composable
private fun EditorToolIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val container by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = tween(140),
        label = "editorToolContainer"
    )
    val content by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(140),
        label = "editorToolContent"
    )
    Surface(
        shape = CircleShape,
        color = container,
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = content,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
