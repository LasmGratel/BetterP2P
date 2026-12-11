package dev.lasm.betterp2p.client.gui.widget

import appeng.client.gui.widgets.ITooltip
import dev.lasm.betterp2p.client.gui.InfoList
import dev.lasm.betterp2p.client.gui.InfoWrapper
import dev.lasm.betterp2p.client.gui.ListLine
import dev.lasm.betterp2p.client.gui.NetworkGroup
import dev.lasm.betterp2p.client.gui.drawBlockIcon
import dev.lasm.betterp2p.client.gui.drawIcon
import dev.lasm.betterp2p.client.gui.formatFrequency
import dev.lasm.betterp2p.client.gui.isClicked
import dev.lasm.betterp2p.client.gui.withColor
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.packet.C2STypeChange
import dev.lasm.betterp2p.util.p2p.ClientTunnelInfo
import java.util.function.Consumer
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import org.lwjgl.glfw.GLFW

object ListConstants {
    /** Height of the blocks the frame texture is tiled with. A block holds two lines. */
    const val BLOCK_HEIGHT = 41

    const val LINE_HEIGHT = 20
    /** Line height plus the gap between lines. */
    const val LINE_PITCH = 21
    const val WIDTH = 252

    const val CHECKBOX_X = 12
    const val CHECKBOX_Y = 5
    const val CHECKBOX_SIZE = 9
    const val ICON_X = 24
    const val TEXT_X = 43

    const val BUTTON_WIDTH = 30
    const val BUTTON_HEIGHT = 14
    const val ADD_INPUT_X = WIDTH - 2 * BUTTON_WIDTH - 4
    const val ADD_OUTPUT_X = WIDTH - BUTTON_WIDTH - 2

    /** End of the network name of a header, where it can be clicked to rename. */
    const val NAME_END = ADD_INPUT_X - 4

    const val HEADER_COLOR = 0xFFC6C6C6.toInt()
    const val SEPARATOR_COLOR = 0xFF8B8B8B.toInt()
    const val FOCUS_COLOR = 0x5545DA75
    const val SELECTION_COLOR = 0xFFB05CE6.toInt()
    const val SELECTION_TINT = 0x30B05CE6
    const val ERROR_COLOR = 0x45DA4527
    const val HOVER_COLOR = 0x18000000

    const val TEXT_COLOR = 0x404040
    const val SUBTEXT_COLOR = 0x707070
    const val INPUT_COLOR = 0x1F5FC8
    const val OUTPUT_COLOR = 0xC06000
    const val WARNING_COLOR = 0xB02020
}

/**
 * One line of the list: either the header of a network, with buttons to add the selection to it, or
 * one P2P of a network.
 */
class WidgetP2PLine(private val index: Int, val col: WidgetP2PColumn, x: Int, y: Int) :
    AbstractWidget(x, y, ListConstants.WIDTH, ListConstants.LINE_HEIGHT, Component.empty()),
    ITypeReceiver,
    ITooltip {

    private val font: Font
        get() = Minecraft.getInstance().font

    private val infos: InfoList
        get() = col.infos

    val line: ListLine?
        get() = infos.lines.getOrNull(index + col.scrollBar.currentScroll)

    /** True while this header's name is edited, so the edit box is drawn instead. */
    var renaming = false

    /** The part of the line under the mouse, recorded while rendering for the tooltip. */
    private var hoveredZone = Zone.NONE

    private enum class Zone {
        NONE,
        ICON,
        NAME
    }

    val addInputButton: Button =
        Button.builder(Component.translatable("gui.advanced_memory_card.add_input")) {
                (line as? ListLine.Header)?.let { col.addTo(it.group, false) }
            }
            .size(ListConstants.BUTTON_WIDTH, ListConstants.BUTTON_HEIGHT)
            .build()

    val addOutputButton: Button =
        Button.builder(Component.translatable("gui.advanced_memory_card.add_output")) {
                (line as? ListLine.Header)?.let { col.addTo(it.group, true) }
            }
            .size(ListConstants.BUTTON_WIDTH, ListConstants.BUTTON_HEIGHT)
            .build()

    /** Shows the add buttons on network headers, enabled when the selection can be added. */
    fun updateButtons() {
        val header = line as? ListLine.Header
        val group = header?.group?.takeIf { it.bound }
        addInputButton.visible = group != null
        addOutputButton.visible = group != null
        if (group == null) return
        updateAddButton(addInputButton, group, false)
        updateAddButton(addOutputButton, group, true)
    }

    private fun updateAddButton(button: Button, group: NetworkGroup, output: Boolean) {
        val count = col.addableCount(group, output)
        button.active = count > 0
        val role = if (output) "add_output" else "add_input"
        val tooltip =
            if (count > 0) {
                Component.translatable("gui.advanced_memory_card.$role.desc", count)
                    .append("\n")
                    .append(
                        Component.translatable("gui.advanced_memory_card.add.info")
                            .withStyle(ChatFormatting.GRAY)
                    )
            } else {
                Component.translatable("gui.advanced_memory_card.add.none")
            }
        button.setTooltip(Tooltip.create(tooltip))
    }

    override fun updateWidgetNarration(narrationElementOutput: NarrationElementOutput) {}

    private fun inside(mouseX: Double, mouseY: Double, x0: Int, x1: Int) =
        mouseX >= x + x0 && mouseX < x + x1 && mouseY >= y && mouseY < y + height

    private fun isOverCheckbox(mouseX: Double, mouseY: Double) =
        inside(mouseX, mouseY, ListConstants.CHECKBOX_X - 2, ListConstants.ICON_X - 1)

    private fun isOverIcon(mouseX: Double, mouseY: Double) =
        inside(mouseX, mouseY, ListConstants.ICON_X - 1, ListConstants.TEXT_X - 1)

    private fun isOverName(mouseX: Double, mouseY: Double, group: NetworkGroup): Boolean {
        if (!group.bound) return false
        val nameWidth = font.width(headerTitle(group)).coerceAtMost(nameSpace())
        return inside(
            mouseX,
            mouseY,
            ListConstants.TEXT_X - 2,
            ListConstants.TEXT_X + nameWidth.coerceAtLeast(30) + 2
        ) && mouseY < y + 11
    }

    private fun nameSpace() = ListConstants.NAME_END - ListConstants.TEXT_X

    // Rendering

    override fun renderWidget(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partial: Float) {
        updateButtons()
        hoveredZone = Zone.NONE
        val line = line ?: return
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()
        when (line) {
            is ListLine.Header -> renderHeader(graphics, line.group, mx, my)
            is ListLine.Member -> renderMember(graphics, line.group, line.info, mx, my)
        }
    }

    private fun renderHeader(
        graphics: GuiGraphics,
        group: NetworkGroup,
        mouseX: Double,
        mouseY: Double
    ) {
        if (index > 0) {
            graphics.fill(x, y - 1, x + width, y, ListConstants.SEPARATOR_COLOR)
        }
        graphics.fill(x, y, x + width, y + height, ListConstants.HEADER_COLOR)
        if (group.error) {
            graphics.fill(x, y, x + width, y + height, ListConstants.ERROR_COLOR)
        }
        if (isHovered && !isOverCheckbox(mouseX, mouseY) && !isOverName(mouseX, mouseY, group)) {
            graphics.fill(x, y, x + width, y + height, ListConstants.HOVER_COLOR)
        }

        graphics.drawString(
            font,
            if (infos.isCollapsed(group)) "▶" else "▼",
            x + 3,
            y + 6,
            ListConstants.TEXT_COLOR,
            false
        )
        drawCheckbox(graphics, infos.selectionOf(group), isOverCheckbox(mouseX, mouseY))

        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f)
        if (group.bound) {
            drawBlockIcon(
                graphics,
                group.icon,
                x = x + ListConstants.ICON_X,
                y = y + 2,
                multi = group.multi
            )
        }
        if (isHovered && isOverIcon(mouseX, mouseY)) hoveredZone = Zone.ICON

        val textX = x + ListConstants.TEXT_X
        if (renaming) {
            // Background of the edit box, which is drawn by the column
            graphics.fill(
                textX - 2,
                y + 1,
                x + ListConstants.NAME_END + 2,
                y + 11,
                0xFF404040.toInt()
            )
        } else {
            val overName = isHovered && isOverName(mouseX, mouseY, group)
            val title = ellipsize(headerTitle(group), if (group.bound) nameSpace() else 200)
            if (overName) {
                hoveredZone = Zone.NAME
                graphics.fill(
                    textX - 2,
                    y + 1,
                    textX + font.width(title).coerceAtLeast(30) + 2,
                    y + 11,
                    0x30000000
                )
            }
            graphics.drawString(font, title, textX, y + 2, ListConstants.TEXT_COLOR, false)
        }

        // Unnamed networks show their frequency in the title, named ones in the tooltip
        val status: MutableComponent =
            if (group.bound) {
                Component.translatable(
                        "gui.advanced_memory_card.network",
                        group.inputs,
                        group.outputs
                    )
                    .withColor(
                        if (group.error) ListConstants.WARNING_COLOR
                        else ListConstants.SUBTEXT_COLOR
                    )
            } else {
                Component.translatable(
                    "gui.advanced_memory_card.group.unbound.count",
                    group.members.size
                )
            }
        for (warning in groupWarnings(group)) {
            status.append(Component.literal(" · ").withColor(ListConstants.SUBTEXT_COLOR))
            status.append(warning)
        }
        val statusSpace = if (group.bound) nameSpace() else width - ListConstants.TEXT_X - 3
        graphics.drawString(
            font,
            ellipsize(status, statusSpace),
            textX,
            y + 11,
            ListConstants.SUBTEXT_COLOR,
            false
        )
    }

    private fun renderMember(
        graphics: GuiGraphics,
        group: NetworkGroup,
        info: InfoWrapper,
        mouseX: Double,
        mouseY: Double
    ) {
        val selected = infos.isSelected(info)
        when {
            infos.focusedEntry == info.loc ->
                graphics.fill(x, y, x + width, y + height, ListConstants.FOCUS_COLOR)
            selected -> graphics.fill(x, y, x + width, y + height, ListConstants.SELECTION_TINT)
        }
        val overIcon = isOverIcon(mouseX, mouseY)
        if (isHovered && !(group.bound && overIcon)) {
            graphics.fill(x, y, x + width, y + height, ListConstants.HOVER_COLOR)
        }
        // Thin guide that ties the P2Ps to their header
        graphics.fill(
            x + 6,
            if (index > 0) y - 1 else y,
            x + 7,
            y + height,
            ListConstants.SEPARATOR_COLOR
        )

        drawCheckbox(
            graphics,
            if (selected) InfoList.GroupSelection.ALL else InfoList.GroupSelection.NONE,
            isHovered && isOverCheckbox(mouseX, mouseY)
        )

        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f)
        val iconX = x + ListConstants.ICON_X
        if (isHovered && overIcon) hoveredZone = Zone.ICON
        if (group.bound) {
            if (isHovered && overIcon) {
                graphics.fill(iconX - 1, y + 1, iconX + 17, y + 19, 0x50FFFFFF)
                graphics.renderOutline(iconX - 1, y + 1, 18, 18, ListConstants.SEPARATOR_COLOR)
            }
            if (info.output) graphics.drawIcon(144, 200, iconX, y + 2)
            else graphics.drawIcon(128, 200, iconX, y + 2)
        } else {
            drawBlockIcon(graphics, info.icon, info.overlay, iconX, y + 2, multi = info.multi)
        }

        val textX = x + ListConstants.TEXT_X
        val first: MutableComponent
        val second = mutableListOf<Component>()
        val place = Component.literal(info.positionText + " " + info.sideText)
        if (group.bound) {
            first =
                if (info.output) {
                    Component.translatable("gui.advanced_memory_card.p2p_status.output")
                        .withColor(ListConstants.OUTPUT_COLOR)
                } else {
                    Component.translatable("gui.advanced_memory_card.p2p_status.input")
                        .withColor(ListConstants.INPUT_COLOR)
                }
            first.append(Component.literal("  ").append(place).withColor(ListConstants.TEXT_COLOR))
        } else if (info.name.isNotEmpty()) {
            first = Component.literal(info.name)
            second.add(place)
        } else {
            first = place
        }
        val player = Minecraft.getInstance().player
        if (player != null && player.level().dimension() != info.loc.dim) {
            second.add(Component.literal(info.loc.dim.location().path))
        }
        info.channels?.let { second.add(it) }
        if (!info.hasChannel) {
            second.add(
                Component.translatable("gui.advanced_memory_card.p2p_status.offline")
                    .withColor(ListConstants.WARNING_COLOR)
            )
        }

        // Distance, right aligned
        var textEnd = x + width - 3
        if (player != null && player.level().dimension() == info.loc.dim) {
            val distance = Math.sqrt(info.loc.pos.distToCenterSqr(player.position())).toInt()
            val text = Component.translatable("gui.advanced_memory_card.distance", distance)
            val w = font.width(text)
            graphics.drawString(font, text, textEnd - w, y + 6, ListConstants.SUBTEXT_COLOR, false)
            textEnd -= w + 4
        }

        val firstY = if (second.isEmpty()) y + 6 else y + 2
        graphics.drawString(
            font,
            ellipsize(first, textEnd - textX),
            textX,
            firstY,
            ListConstants.TEXT_COLOR,
            false
        )
        if (second.isNotEmpty()) {
            val text = Component.empty()
            second.forEachIndexed { i, part ->
                if (i > 0) text.append(" · ")
                text.append(part)
            }
            graphics.drawString(
                font,
                ellipsize(text, textEnd - textX),
                textX,
                y + 11,
                ListConstants.SUBTEXT_COLOR,
                false
            )
        }
    }

    private fun drawCheckbox(
        graphics: GuiGraphics,
        state: InfoList.GroupSelection,
        hovered: Boolean
    ) {
        val cx = x + ListConstants.CHECKBOX_X
        val cy = y + ListConstants.CHECKBOX_Y
        val size = ListConstants.CHECKBOX_SIZE
        graphics.fill(
            cx,
            cy,
            cx + size,
            cy + size,
            if (hovered) 0xFFFFFFFF.toInt() else 0xFF373737.toInt()
        )
        graphics.fill(cx + 1, cy + 1, cx + size - 1, cy + size - 1, 0xFF8B8B8B.toInt())
        when (state) {
            InfoList.GroupSelection.ALL ->
                graphics.fill(
                    cx + 2,
                    cy + 2,
                    cx + size - 2,
                    cy + size - 2,
                    ListConstants.SELECTION_COLOR
                )
            InfoList.GroupSelection.SOME ->
                graphics.fill(cx + 2, cy + 4, cx + size - 2, cy + 5, ListConstants.SELECTION_COLOR)
            InfoList.GroupSelection.NONE -> {}
        }
    }

    private fun ellipsize(text: Component, maxWidth: Int): Component {
        if (font.width(text) <= maxWidth) return text
        val cut = font.substrByWidth(text, maxWidth - font.width("…"))
        val result = Component.empty()
        cut.visit(
            { style, part ->
                result.append(Component.literal(part).withStyle(style))
                java.util.Optional.empty<Unit>()
            },
            net.minecraft.network.chat.Style.EMPTY
        )
        return result.append("…")
    }

    // Input

    override fun clicked(mouseX: Double, mouseY: Double): Boolean {
        return addInputButton.isClicked(mouseX, mouseY) ||
            addOutputButton.isClicked(mouseX, mouseY) ||
            super.clicked(mouseX, mouseY)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val bar = col.getRenameBar()
        if (renaming && bar.isMouseOver(mouseX, mouseY))
            return bar.mouseClicked(mouseX, mouseY, button)
        if (addInputButton.mouseClicked(mouseX, mouseY, button)) return true
        if (addOutputButton.mouseClicked(mouseX, mouseY, button)) return true
        if (line != null && clicked(mouseX, mouseY) && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            playDownSound(Minecraft.getInstance().soundManager)
            col.gui.openTypeSelector(this, false)
            return true
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun onClick(mouseX: Double, mouseY: Double) {
        val line = line ?: return
        col.finishRename()
        when (line) {
            is ListLine.Header -> {
                val group = line.group
                when {
                    isOverCheckbox(mouseX, mouseY) -> {
                        infos.toggleGroup(group)
                        col.gui.onSelectionChanged()
                    }
                    isOverName(mouseX, mouseY, group) -> col.startRename(group, this)
                    // Disabled add buttons
                    group.bound && mouseX >= x + ListConstants.ADD_INPUT_X -> {}
                    else -> {
                        infos.toggleCollapsed(group)
                        col.gui.onListLayoutChanged()
                    }
                }
            }
            is ListLine.Member -> {
                val info = line.info
                if (line.group.bound && isOverIcon(mouseX, mouseY)) {
                    col.setRole(info, !info.output)
                    return
                }
                if (Screen.hasShiftDown()) infos.selectRange(info) else infos.toggle(info)
                col.gui.focus(info.loc)
                col.gui.onSelectionChanged()
            }
        }
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        val bar = col.getRenameBar()
        if (bar.visible) {
            bar.isFocused = true
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                col.finishRename()
            } else {
                return bar.keyPressed(keyCode, scanCode, modifiers)
            }
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun charTyped(codePoint: Char, modifiers: Int): Boolean {
        val bar = col.getRenameBar()
        if (bar.visible) {
            bar.isFocused = true
            return bar.charTyped(codePoint, modifiers)
        }
        return super.charTyped(codePoint, modifiers)
    }

    override fun visitWidgets(consumer: Consumer<AbstractWidget>) {
        super.visitWidgets(consumer)
        addInputButton.setPosition(x + ListConstants.ADD_INPUT_X, y + 3)
        addOutputButton.setPosition(x + ListConstants.ADD_OUTPUT_X, y + 3)
        consumer.accept(addInputButton)
        consumer.accept(addOutputButton)
    }

    override fun setPosition(x: Int, y: Int) {
        super<AbstractWidget>.setPosition(x, y)
        addInputButton.setPosition(x + ListConstants.ADD_INPUT_X, y + 3)
        addOutputButton.setPosition(x + ListConstants.ADD_OUTPUT_X, y + 3)
    }

    /** Right-click: changes the type of this network, or of every selected one if it's selected. */
    override fun accept(type: ClientTunnelInfo?) {
        val line = line
        if (line != null && type != null) {
            val targets =
                when (line) {
                    is ListLine.Member ->
                        if (infos.isSelected(line.info)) infos.selectedInfos.map { it.loc }
                        else listOf(line.info.loc)
                    is ListLine.Header ->
                        if (infos.selectionOf(line.group) != InfoList.GroupSelection.NONE) {
                            infos.selectedInfos.map { it.loc }
                        } else line.group.members.map { it.loc }
                }
            ModNetwork.channel.sendToServer(C2STypeChange(type.index, targets))
        }
        col.gui.afterTypeChange(type)
    }

    // Tooltips

    override fun getTooltipMessage(): List<Component> {
        val line = line ?: return emptyList()
        return when (line) {
            is ListLine.Header ->
                when (hoveredZone) {
                    Zone.ICON -> headerTooltip(line.group)
                    Zone.NAME ->
                        listOf(Component.translatable("gui.advanced_memory_card.group.rename"))
                    Zone.NONE -> emptyList()
                }
            is ListLine.Member ->
                if (hoveredZone == Zone.ICON) memberTooltip(line.group, line.info) else emptyList()
        }
    }

    private fun headerTitle(group: NetworkGroup): Component =
        when {
            !group.bound -> Component.translatable("gui.advanced_memory_card.group.unbound")
            group.name.isNotEmpty() -> Component.literal(group.name)
            else ->
                Component.translatable(
                    "gui.advanced_memory_card.group.unnamed",
                    formatFrequency(group.frequency)
                )
        }

    private fun groupWarnings(group: NetworkGroup): List<Component> {
        val warnings = mutableListOf<Component>()
        if (group.bound && group.inputs == 0) {
            warnings.add(
                Component.translatable("gui.advanced_memory_card.group.no_input")
                    .withColor(ListConstants.WARNING_COLOR)
            )
        }
        if (group.bound && group.outputs == 0) {
            warnings.add(
                Component.translatable("gui.advanced_memory_card.group.no_output")
                    .withColor(ListConstants.WARNING_COLOR)
            )
        }
        if (group.offline > 0) {
            warnings.add(
                Component.translatable("gui.advanced_memory_card.group.offline", group.offline)
                    .withColor(ListConstants.WARNING_COLOR)
            )
        }
        return warnings
    }

    private fun headerTooltip(group: NetworkGroup): List<Component> {
        val lines = mutableListOf(headerTitle(group))
        if (group.bound) {
            val typeName = group.members.first { it.type == group.type }.typeName
            lines.add(Component.literal("P2P - ").withStyle(ChatFormatting.AQUA).append(typeName))
            lines.add(
                Component.translatable(
                    "gui.advanced_memory_card.group.frequency",
                    formatFrequency(group.frequency)
                )
            )
            lines.add(
                Component.translatable(
                    "gui.advanced_memory_card.network.detail",
                    group.inputs,
                    group.outputs
                )
            )
        }
        lines.addAll(groupWarnings(group))
        lines.add(
            Component.translatable("gui.advanced_memory_card.group.hint")
                .withStyle(ChatFormatting.DARK_GRAY)
        )
        return lines
    }

    private fun memberTooltip(group: NetworkGroup, info: InfoWrapper): List<Component> {
        val lines = info.hoverInfo.toMutableList()
        if (group.bound) {
            lines.add(
                Component.translatable(
                        if (info.output) "gui.advanced_memory_card.role.to_input"
                        else "gui.advanced_memory_card.role.to_output"
                    )
                    .withStyle(ChatFormatting.DARK_GRAY)
            )
        }
        lines.add(
            Component.translatable("gui.advanced_memory_card.row.hint")
                .withStyle(ChatFormatting.DARK_GRAY)
        )
        return lines
    }

    override fun getTooltipArea(): Rect2i = Rect2i(x, y, width, height)

    override fun isTooltipAreaVisible(): Boolean = visible && line != null
}
