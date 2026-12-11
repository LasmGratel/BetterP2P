package dev.lasm.betterp2p.client.gui.widget

import dev.lasm.betterp2p.client.gui.GuiAdvancedMemoryCard
import dev.lasm.betterp2p.client.gui.InfoList
import dev.lasm.betterp2p.client.gui.InfoWrapper
import dev.lasm.betterp2p.client.gui.NetworkGroup
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.network.packet.C2SBindP2P
import dev.lasm.betterp2p.network.packet.C2SRenameP2P
import dev.lasm.betterp2p.network.packet.C2SSetRole
import dev.lasm.betterp2p.network.packet.MAX_NAME_LENGTH
import java.util.function.Consumer
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.network.PacketDistributor

/** The list: a column of [WidgetP2PLine]s showing [InfoList.lines] from the scroll position. */
class WidgetP2PColumn(
    val gui: GuiAdvancedMemoryCard,
    val infos: InfoList,
    x: Int,
    y: Int,
    val scrollBar: WidgetScrollBar,
) : AbstractWidget(x, y, ListConstants.WIDTH, 0, Component.empty()) {

    val lines: MutableList<WidgetP2PLine> = mutableListOf()

    private val renameBar by lazy {
        object :
            EditBox(
                font,
                0,
                0,
                ListConstants.NAME_END - ListConstants.TEXT_X,
                10,
                Component.empty(),
            ) {
            var group: NetworkGroup? = null
            var line: WidgetP2PLine? = null
        }
    }

    fun getRenameBar(): EditBox = renameBar

    val font: Font
        get() = gui.getFont()

    init {
        renameBar.setMaxLength(MAX_NAME_LENGTH)
        renameBar.visible = false
        renameBar.setCanLoseFocus(true)
        renameBar.setBordered(false)
        renameBar.setTextColor(0xFFFFFF)
    }

    /** Creates the lines. */
    fun resize(numLines: Int) {
        finishRename()
        lines.clear()
        for (i in 0 until numLines) {
            lines.add(WidgetP2PLine(i, this, x, y + i * ListConstants.LINE_PITCH))
        }
    }

    override fun setPosition(x: Int, y: Int) {
        super.setPosition(x, y)
        for ((i, line) in lines.withIndex()) {
            line.setPosition(x, y + i * ListConstants.LINE_PITCH)
        }
    }

    override fun renderWidget(guiGraphics: GuiGraphics, i: Int, j: Int, f: Float) {}

    override fun updateWidgetNarration(narrationElementOutput: NarrationElementOutput) {}

    // Renaming

    /** Edits the name of a network in place of its header title. */
    fun startRename(group: NetworkGroup, line: WidgetP2PLine) {
        finishRename()
        renameBar.visible = true
        renameBar.setPosition(line.x + ListConstants.TEXT_X, line.y + 2)
        renameBar.value = group.name
        renameBar.isFocused = true
        renameBar.moveCursorToEnd(false)
        renameBar.group = group
        renameBar.line = line
        line.renaming = true
        gui.focused = renameBar
    }

    /** Sends the new name. The server renames every P2P of the network. */
    fun finishRename() {
        if (!renameBar.visible) return
        val group = renameBar.group
        val newName = renameBar.value.trim()
        if (group != null && group.name != newName) {
            PacketDistributor.sendToServer(C2SRenameP2P(group.members.first().loc, newName))
            // Show the new name right away. The list is sorted again when the server confirms,
            // not now: a click being handled must not land on another line.
            group.members.forEach { it.name = newName }
        }
        renameBar.line?.renaming = false
        renameBar.visible = false
        renameBar.value = ""
        renameBar.isFocused = false
        renameBar.group = null
        renameBar.line = null
        gui.focused = this
    }

    /** Stops renaming without saving, used when the list scrolls or changes. */
    fun cancelRename() {
        renameBar.value = renameBar.group?.name ?: ""
        finishRename()
    }

    override fun onClick(mouseX: Double, mouseY: Double, button: Int) {
        finishRename()
        super.onClick(mouseX, mouseY, button)
    }

    // Actions

    /** Selected P2Ps that [addTo] would change: everything but members already in that role. */
    private fun addable(group: NetworkGroup, output: Boolean): List<InfoWrapper> =
        infos.selectedInfos.filter { !(it.frequency == group.frequency && it.output == output) }

    fun addableCount(group: NetworkGroup, output: Boolean) = addable(group, output).size

    /**
     * Adds the selected P2Ps to the network, as inputs or outputs. Members of the network that are
     * selected change role; P2Ps of other networks move.
     */
    fun addTo(group: NetworkGroup, output: Boolean) {
        val targets = addable(group, output)
        if (targets.isEmpty() || !group.bound) return
        val (own, others) = targets.partition { it.frequency == group.frequency }
        if (others.isNotEmpty()) {
            val mode = if (output) BetterMemoryCardModes.OUTPUT else BetterMemoryCardModes.INPUT
            PacketDistributor.sendToServer(
                C2SBindP2P(group.members.first().loc, others.map { it.loc }, mode),
            )
        }
        if (own.isNotEmpty()) {
            PacketDistributor.sendToServer(C2SSetRole(own.map { it.loc }, output))
        }
        gui.afterAction()
    }

    /** Switches a P2P between input and output, staying on its network. */
    fun setRole(info: InfoWrapper, output: Boolean) {
        if (!info.bound) return
        PacketDistributor.sendToServer(C2SSetRole(listOf(info.loc), output))
    }

    override fun visitWidgets(consumer: Consumer<AbstractWidget>) {
        super.visitWidgets(consumer)
        lines.forEach { it.visitWidgets(consumer) }
        consumer.accept(renameBar)
    }

    fun onGuiClosed() {
        finishRename()
    }
}
