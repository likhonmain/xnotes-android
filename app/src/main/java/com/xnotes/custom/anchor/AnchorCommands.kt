package com.xnotes.custom.anchor

import com.xnotes.core.history.Command
import com.xnotes.core.model.CanvasItem

/**
 * Undoable snapshot of [AnchorRegistry] mutations (character offset shifts, split/merge migrations,
 * manual Pin/Unpin actions, or re-anchoring after dragging an item).
 */
class AnchorSnapshotCommand(
    private val registry: AnchorRegistry,
    private val before: Map<CanvasItem, FlowAnchor>,
    private val after: Map<CanvasItem, FlowAnchor>,
    private val beforeSpacers: List<FlowSpacer>? = null,
    private val afterSpacers: List<FlowSpacer>? = null,
) : Command {
    override fun undo() {
        registry.restore(before)
        beforeSpacers?.let(registry::restoreSpacers)
    }

    override fun redo() {
        registry.restore(after)
        afterSpacers?.let(registry::restoreSpacers)
    }
}
