package dev.lasm.betterp2p.client.gui

import appeng.client.gui.style.Blitter
import appeng.client.gui.widgets.ITooltip
import appeng.parts.p2p.FluidP2PTunnelPart
import appeng.parts.p2p.MEP2PTunnelPart
import com.mojang.blaze3d.systems.RenderSystem
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.BetterP2P.MOD_ID
import dev.lasm.betterp2p.client.AdvancedMemoryCardMenu
import dev.lasm.betterp2p.client.ClientCache
import dev.lasm.betterp2p.client.gui.widget.*
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.network.data.MemoryInfo
import dev.lasm.betterp2p.network.data.P2PInfo
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.TUNNEL_ANY
import dev.lasm.betterp2p.network.packet.C2SBindP2P
import dev.lasm.betterp2p.network.packet.C2SChangeP2PType
import dev.lasm.betterp2p.network.packet.C2SCloseGui
import dev.lasm.betterp2p.network.packet.C2SCreateNetwork
import dev.lasm.betterp2p.network.packet.C2SRefreshP2PList
import dev.lasm.betterp2p.network.packet.C2SUnlinkP2P
import dev.lasm.betterp2p.network.packet.C2SUpdateMemoryInfo
import dev.lasm.betterp2p.util.p2p.ClientTunnelInfo
import java.util.Optional
import kotlin.jvm.optionals.getOrNull
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.ComponentRenderUtils
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.events.ContainerEventHandler
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.MenuAccess
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FormattedCharSequence
import net.neoforged.neoforge.network.PacketDistributor
import org.lwjgl.glfw.GLFW

val TEXTURE = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/gui/advanced_memory_card.png")
const val GUI_WIDTH = 288
const val GUI_TEX_HEIGHT = 264

val TEXTURE_BLITTER = Blitter.texture(TEXTURE, GUI_WIDTH, GUI_TEX_HEIGHT)

/** Height of the frame around the list: header, footer and borders. */
private const val FRAME_HEIGHT = 75

/** Colour of the selection in text. */
private const val SELECTION_TEXT_COLOR = 0x8A2BB8

/** Background of the list, the colour of the list area of the texture. */
private const val LIST_BACKGROUND = 0xFFDBDBDB.toInt()

class GuiAdvancedMemoryCard(val theMenu: AdvancedMemoryCardMenu) :
    Screen(Component.empty()), MenuAccess<AdvancedMemoryCardMenu>, ContainerEventHandler {
    private var ySize: Int = 0
    private var leftPos: Int = 0
    private var topPos: Int = 0

    /** Size of the list in blocks of the frame texture, each block holds two lines. */
    private var numBlocks: Int = 0

    private val numLines: Int
        get() = numBlocks * 2

    private val tableX = 9
    private val tableY = 19

    private var type: ClientTunnelInfo? =
        BetterP2P.proxy.getP2PFromIndex(menu.memoryInfo.type) as? ClientTunnelInfo

    /** The type filter of the list, null for all types. */
    val currentType: ClientTunnelInfo?
        get() = type

    var memoryInfo = theMenu.memoryInfo
        private set

    /** Focus the P2P of [memoryInfo] on the next [init]: once per opening, not on resizes. */
    private var focusPending = true

    var scale = memoryInfo.guiScale

    val resizeButton = IconButton(scale.ordinal * 32, 200, this::onResize)

    val typeButton = P2PTypeButton(::type, this::onChangeType, this::openTypeSelector)

    val refreshButton = IconButton(160, 200, this::onRefresh)

    fun onRefresh(_button: Button?) {
        PacketDistributor.sendToServer(C2SRefreshP2PList(type?.index ?: TUNNEL_ANY))
    }

    private fun onChangeType(button: Button) {
        val button = button as P2PTypeButton
        type = button.nextType(false)
        button.commitType()
    }

    private val typeSelector: WidgetTypeSelector

    private val sortRules: List<Component> by lazy {
        listOf(
            Component.translatable("gui.advanced_memory_card.sortinfo1")
                .withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)),
            Component.literal("@in")
                .withStyle(ChatFormatting.BLUE)
                .append(
                    Component.literal(" - ")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.translatable("gui.advanced_memory_card.sortinfo2")),
                ),
            Component.literal("@out")
                .withStyle(ChatFormatting.GOLD)
                .append(
                    Component.literal(" - ")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.translatable("gui.advanced_memory_card.sortinfo3")),
                ),
            Component.literal("@b")
                .withStyle(ChatFormatting.GREEN)
                .append(
                    Component.literal(" - ")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.translatable("gui.advanced_memory_card.sortinfo4")),
                ),
            Component.literal("@u")
                .withStyle(ChatFormatting.RED)
                .append(
                    Component.literal(" - ")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.translatable("gui.advanced_memory_card.sortinfo5")),
                ),
            Component.literal("@type=<name1>[;<name2>;]...")
                .withStyle(ChatFormatting.YELLOW)
                .append(
                    Component.literal(" - ")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.translatable("gui.advanced_memory_card.sortinfo6")),
                ),
            Component.translatable("gui.advanced_memory_card.sortinfo7")
                .withStyle(ChatFormatting.GRAY),
        )
    }

    val scrollBar = WidgetScrollBar(tableX, tableY)

    val searchBar: EditBox by lazy {
        object : EditBox(getFont(), 0, 0, 100, 10, Component.empty()), ITooltip {
            override fun getTooltipMessage(): MutableList<Component> {
                return sortRules.toMutableList()
            }

            override fun getTooltipArea(): Rect2i {
                return Rect2i(x, y, width, height)
            }

            override fun isTooltipAreaVisible(): Boolean {
                return isVisible
            }

            override fun renderWidget(
                guiGraphics: GuiGraphics,
                mouseX: Int,
                mouseY: Int,
                partialTick: Float
            ) {
                super.renderWidget(guiGraphics, mouseX, mouseY, partialTick)
            }
        }
    }

    fun getFont(): Font = font ?: Minecraft.getInstance().font

    private val searchText: String
        get() = searchBar.value

    /** Declared after [searchBar]: it applies the search as soon as it is made. */
    private val infos = InfoList(menu.infos.map(::InfoWrapper), ::searchText)

    val col by lazy { WidgetP2PColumn(this, infos, 0, 0, scrollBar) }

    // Actions on the selection, in the footer

    private fun actionButton(key: String, width: Int, onPress: () -> Unit): Button =
        Button.builder(Component.translatable(key)) { onPress() }.size(width, 20).build()

    private val newNetworkButton =
        actionButton("gui.advanced_memory_card.action.new", 70, ::createNetwork)
    private val mergeButton = actionButton("gui.advanced_memory_card.action.merge", 46, ::merge)
    private val unbindButton = actionButton("gui.advanced_memory_card.unbind", 48, ::unbind)
    private val clearButton =
        actionButton("gui.advanced_memory_card.action.clear", 36) {
            infos.clearSelection()
            onSelectionChanged()
        }

    /** Changes the type of the selected networks through the type selector. */
    private val typeActionButton =
        object :
            Button(
                0,
                0,
                44,
                20,
                Component.translatable("gui.advanced_memory_card.action.type"),
                { openTypeSelector(it as ITypeReceiver, false) },
                DEFAULT_NARRATION,
            ),
            ITypeReceiver {
            override fun accept(type: ClientTunnelInfo?) {
                val targets = infos.selectedInfos.map { it.loc }
                if (type != null && targets.isNotEmpty()) {
                    PacketDistributor.sendToServer(C2SChangeP2PType(type.index, targets))
                }
                afterTypeChange(type)
            }
        }

    private val footerButtons: List<Button>
        get() = listOf(newNetworkButton, mergeButton, unbindButton, typeActionButton, clearButton)

    init {
        val typeSelectorList = mutableListOf<ClientTunnelInfo>()
        var toAdd =
            BetterP2P.proxy.getP2PFromClass(MEP2PTunnelPart::class.java) as? ClientTunnelInfo
        if (toAdd != null) {
            typeSelectorList.add(toAdd)
        }
        toAdd = BetterP2P.proxy.getP2PFromClass(FluidP2PTunnelPart::class.java) as? ClientTunnelInfo
        if (toAdd != null) {
            typeSelectorList.add(toAdd)
        }
        BetterP2P.proxy.getP2PTypeList().forEach {
            if (!typeSelectorList.contains(it)) {
                typeSelectorList.add(it as ClientTunnelInfo)
            }
        }
        typeSelector = WidgetTypeSelector(0, 0, this, typeSelectorList)
        scrollBar.onScroll = { col.cancelRename() }
    }

    fun onResize(button: Button) {
        scale =
            when (scale) {
                GuiScale.DYNAMIC -> GuiScale.LARGE
                GuiScale.LARGE -> GuiScale.NORMAL
                GuiScale.NORMAL -> GuiScale.SMALL
                GuiScale.SMALL -> GuiScale.DYNAMIC
            }
        repositionElements()
    }

    private fun updateScrollRange() {
        scrollBar.height = numBlocks * (ListConstants.BLOCK_HEIGHT + 1) - 8
        scrollBar.setRange(0, (infos.lines.size - numLines).coerceAtLeast(0), 23)
    }

    /** Scrolls so that the line is visible, a bit below the top. */
    private fun scrollTo(lineIndex: Int) {
        if (lineIndex < 0) return
        val scroll = scrollBar.currentScroll
        if (lineIndex < scroll || lineIndex >= scroll + numLines) {
            scrollBar.currentScroll =
                (lineIndex - 2).coerceIn(scrollBar.minScroll, scrollBar.maxScroll)
        }
    }

    override fun init() {
        val h = height.coerceAtLeast(256)
        if (scale.minHeight > h) {
            scale = GuiScale.DYNAMIC
        }

        numBlocks = scale.size(height - FRAME_HEIGHT).coerceAtLeast(2)
        this.ySize = numBlocks * (ListConstants.BLOCK_HEIGHT + 1) - 1 + FRAME_HEIGHT

        this.leftPos = (this.width - GUI_WIDTH) / 2
        this.topPos = (this.height - ySize) / 2

        searchBar.x = leftPos + 163
        searchBar.y = topPos + 5
        searchBar.setResponder {
            col.cancelRename()
            infos.refresh()
            onListLayoutChanged()
        }

        scrollBar.x = leftPos + 268
        scrollBar.y = topPos + 19

        resizeButton.x = leftPos - 32
        resizeButton.y = topPos + 2
        resizeButton.texX = scale.ordinal * 32
        resizeButton.messages =
            mutableListOf(
                Component.translatable("gui.advanced_memory_card.resize"),
                Component.translatable(scale.unlocalizedName),
            )

        typeButton.setPosition(leftPos - 32, topPos + 34)
        typeButton.sync()

        refreshButton.setPosition(leftPos - 32, topPos + 66)
        refreshButton.messages =
            mutableListOf(Component.translatable("gui.advanced_memory_card.refresh"))

        col.setPosition(leftPos + tableX, topPos + tableY)
        col.resize(numLines)

        // Footer, below the list
        var buttonX = leftPos + tableX
        val footerY = topPos + tableY + numBlocks * (ListConstants.BLOCK_HEIGHT + 1) + 15
        for (button in footerButtons) {
            button.setPosition(buttonX, footerY)
            buttonX += button.width + 2
        }

        if (focusPending) {
            focusPending = false
            val entry = memoryInfo.selectedEntry.getOrNull()
            infos.focus(entry)
            // Opened by clicking a P2P: select it, ready to be added to a network
            if (entry != null && theMenu.synced) infos.selectFocused()
            infos.refresh()
            updateScrollRange()
            scrollTo(infos.revealFocused())
        } else {
            infos.refresh()
        }
        updateScrollRange()

        typeSelector.parent = typeButton
        typeSelector.visible = false

        col.visitWidgets(::addRenderableWidget)
        addRenderableWidget(refreshButton)
        addRenderableWidget(scrollBar)
        addRenderableWidget(typeButton)
        addRenderableWidget(resizeButton)
        addRenderableWidget(searchBar)
        footerButtons.forEach(::addRenderableWidget)
        addRenderableWidget(typeSelector)
        onSelectionChanged()
    }

    override fun isPauseScreen(): Boolean {
        return false
    }

    override fun renderMenuBackground(graphics: GuiGraphics) {
        super.renderMenuBackground(graphics)
        graphics.blit(TEXTURE, leftPos, topPos, 0, 0.0f, 0.0f, GUI_WIDTH, 60, 288, 264)

        val blockHeight = ListConstants.BLOCK_HEIGHT + 1
        for (i in 0 until numBlocks - 2) {
            graphics.blit(
                TEXTURE,
                leftPos,
                topPos + 60 + blockHeight * i,
                0,
                0.0f,
                60.0f,
                GUI_WIDTH,
                102 - 60,
                288,
                264,
            )
        }
        graphics.blit(
            TEXTURE,
            leftPos,
            topPos + ySize - 98,
            0,
            0.0f,
            102.0f,
            GUI_WIDTH,
            98,
            288,
            264,
        )
        // The texture has separators every two lines; the list draws its own
        graphics.fill(
            leftPos + tableX,
            topPos + tableY,
            leftPos + tableX + ListConstants.WIDTH + 1,
            topPos + tableY + numLines * ListConstants.LINE_PITCH - 1,
            LIST_BACKGROUND,
        )
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        return scrollBar.mouseScrolled(mouseX, mouseY, scrollX, scrollY) ||
            super<Screen>.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    /**
     * Blur, panel, then the texts of the panel. [Screen.render] calls this before drawing the
     * widgets, so texts drawn here stay visible and below popups.
     */
    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partial: Float) {
        super.renderBackground(graphics, mouseX, mouseY, partial)
        graphics.drawString(
            font,
            Component.translatable("item.betterp2p.advanced_memory_card"),
            leftPos + tableX,
            topPos + 6,
            0x404040,
            false,
        )
        renderFooterStatus(graphics)
        if (infos.lines.isEmpty()) {
            graphics.drawCenteredString(
                font,
                Component.translatable("gui.advanced_memory_card.empty"),
                leftPos + tableX + ListConstants.WIDTH / 2,
                topPos + tableY + 20,
                0x808080,
            )
        }
    }

    override fun render(graphics: GuiGraphics, i: Int, j: Int, f: Float) {
        RenderSystem.disableDepthTest()
        RenderSystem.depthMask(false)

        super.render(graphics, i, j, f)

        renderTooltips(graphics, i, j)

        RenderSystem.depthMask(true)
        RenderSystem.enableDepthTest()
    }

    /** Status line above the action buttons: size of the selection, or how to select. */
    private fun renderFooterStatus(graphics: GuiGraphics) {
        val y = topPos + tableY + numBlocks * (ListConstants.BLOCK_HEIGHT + 1) + 4
        val selected = infos.selectedCount
        val text =
            if (selected == 0) {
                Component.translatable("gui.advanced_memory_card.selection.hint")
                    .withStyle(ChatFormatting.DARK_GRAY)
            } else {
                val hidden = infos.selectedInfos.count { it !in infos.filtered }
                val line =
                    Component.translatable("gui.advanced_memory_card.selection.count", selected)
                        .withColor(SELECTION_TEXT_COLOR)
                if (hidden > 0) {
                    line
                        .append(" ")
                        .append(
                            Component.translatable(
                                    "gui.advanced_memory_card.selection.hidden",
                                    hidden,
                                )
                                .withStyle(ChatFormatting.DARK_GRAY),
                        )
                }
                line
            }
        graphics.drawString(font, text, leftPos + tableX, y, 0x404040, false)
    }

    private fun syncMemoryInfo() {
        // The screen opened by the vanilla menu packet has no data until S2COpenGui arrives
        if (!theMenu.synced) return
        PacketDistributor.sendToServer(
            C2SUpdateMemoryInfo(
                MemoryInfo(
                    Optional.ofNullable(infos.focusedEntry),
                    infos.focusedInfo?.frequency ?: 0,
                    memoryInfo.mode,
                    scale,
                    type?.index ?: TUNNEL_ANY,
                ),
            ),
        )
    }

    /** Applies the memory card state sent by the server when the GUI opens. */
    fun applyMemoryInfo(info: MemoryInfo) {
        theMenu.synced = true
        memoryInfo = info
        scale = info.guiScale
        type = BetterP2P.proxy.getP2PFromIndex(info.type) as? ClientTunnelInfo
        focusPending = true
        rebuildWidgets()
    }

    /** Replaces the whole list. */
    fun refreshInfo(infos: List<P2PInfo>) {
        col.cancelRename()
        this.infos.rebuild(infos.map(::InfoWrapper))
        onListLayoutChanged()
    }

    fun updateInfo(infos: List<P2PInfo>) {
        col.cancelRename()
        this.infos.update(infos.map(::InfoWrapper))
        onListLayoutChanged()
    }

    /** Called when lines were added, removed, collapsed or expanded. */
    fun onListLayoutChanged() {
        updateScrollRange()
        onSelectionChanged()
    }

    /** Called whenever P2Ps are selected or deselected. */
    fun onSelectionChanged() {
        refreshOverlay()
        updateFooter()
    }

    /** Clears the selection after it was sent to the server. */
    fun afterAction() {
        infos.clearSelection()
        onSelectionChanged()
    }

    /** Networks touched by the selection, largest first. */
    private fun selectedNetworks(): List<NetworkGroup> =
        infos.selectedInfos
            .filter { it.bound }
            .mapNotNull { infos.groupOf(it) }
            .distinct()
            .sortedByDescending { it.members.size }

    /** Updates the state and tooltips of the action buttons. */
    private fun updateFooter() {
        val selected = infos.selectedInfos
        val any = selected.isNotEmpty()
        fun tooltip(button: Button, key: String, enabled: Boolean, disabledKey: String? = null) {
            button.active = enabled
            val text = Component.translatable(key)
            if (!enabled && disabledKey != null) {
                text
                    .append("\n")
                    .append(Component.translatable(disabledKey).withStyle(ChatFormatting.RED))
            }
            button.setTooltip(Tooltip.create(text))
        }
        val none = "gui.advanced_memory_card.selection.none"
        tooltip(newNetworkButton, "gui.advanced_memory_card.action.new.desc", any, none)
        tooltip(
            mergeButton,
            "gui.advanced_memory_card.action.merge.desc",
            selectedNetworks().size >= 2,
            "gui.advanced_memory_card.action.merge.none",
        )
        tooltip(
            unbindButton,
            "gui.advanced_memory_card.action.unbind.desc",
            selected.any { it.bound },
            none,
        )
        tooltip(typeActionButton, "gui.advanced_memory_card.action.type.desc", any, none)
        tooltip(clearButton, "gui.advanced_memory_card.action.clear.desc", any)
        col.lines.forEach { it.updateButtons() }
    }

    private fun createNetwork() {
        val targets = infos.selectedInfos.map { it.loc }
        if (targets.isEmpty()) return
        PacketDistributor.sendToServer(C2SCreateNetwork(targets))
        afterAction()
    }

    /**
     * Merges every network of the selection into the largest one. Every P2P keeps its role, the
     * selected unbound P2Ps join as outputs.
     */
    private fun merge() {
        val networks = selectedNetworks()
        if (networks.size < 2) return
        val target = networks.first()
        val others = infos.selectedInfos.filter { it.frequency != target.frequency }
        PacketDistributor.sendToServer(
            C2SBindP2P(
                target.members.first().loc,
                others.map { it.loc },
                BetterMemoryCardModes.MERGE,
            ),
        )
        afterAction()
    }

    private fun unbind() {
        val targets = infos.selectedInfos.filter { it.bound }.map { it.loc }
        if (targets.isEmpty()) return
        PacketDistributor.sendToServer(C2SUnlinkP2P(targets))
        afterAction()
    }

    private fun renderTooltips(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (typeSelector.visible) return
        for (c in children()) {
            if (c is ITooltip) {
                if (!c.isTooltipAreaVisible) {
                    continue
                }

                val area: Rect2i = c.tooltipArea
                if (
                    mouseX >= area.x &&
                        mouseY >= area.y &&
                        mouseX < area.x + area.width &&
                        mouseY < area.y + area.height
                ) {
                    val content = c.tooltipMessage
                    if (content.isNotEmpty()) {
                        drawTooltipWithHeader(guiGraphics, mouseX, mouseY, content)
                    }
                }
            }
        }
    }

    override fun onClose() {
        ClientCache.searchText = searchBar.value
        col.onGuiClosed()
        syncMemoryInfo()
        PacketDistributor.sendToServer(C2SCloseGui())
        super.onClose()
    }

    fun drawTooltip(guiGraphics: GuiGraphics, x: Int, y: Int, lines: List<Component>) {
        if (lines.isEmpty()) {
            return
        }

        // Max width should be half screen with some padding.
        // Vanilla will place the tooltip on the right or left of the cursor
        // automatically, but uses a 12px offset (we use 40px for some extra space)
        val maxWidth = width / 2 - 40

        val styledLines: MutableList<FormattedCharSequence> = java.util.ArrayList(lines.size)
        for (line in lines) {
            styledLines.addAll(ComponentRenderUtils.wrapComponents(line, maxWidth, font))
        }
        guiGraphics.renderTooltip(font, styledLines, x, y)
    }

    /** Make the first line white, all lines after the first are colored gray */
    fun drawTooltipWithHeader(guiGraphics: GuiGraphics, x: Int, y: Int, lines: List<Component>) {
        if (lines.isEmpty()) {
            return
        }

        val formattedLines = ArrayList<Component>(lines.size)
        for (i in lines.indices) {
            if (i == 0) {
                formattedLines.add(
                    lines[i].copy().withStyle { s: Style -> s.withColor(ChatFormatting.WHITE) },
                )
            } else {
                formattedLines.add(
                    lines[i].copy().withStyle { s: Style ->
                        if (s.color != null) {
                            return@withStyle s
                        } else {
                            return@withStyle s.withColor(ChatFormatting.GRAY)
                        }
                    },
                )
            }
        }
        drawTooltip(guiGraphics, x, y, formattedLines)
    }

    /** Highlights the focused P2P, its network and the selection in the world. */
    private fun refreshOverlay() {
        val focused = infos.focusedInfo
        ClientCache.selectedPosition = focused?.loc?.pos
        ClientCache.selectedFacing = focused?.loc?.facing

        val player = minecraft?.player
        fun nearby(info: InfoWrapper): Boolean {
            if (player == null || info.loc.dim != player.level().dimension()) return false
            return info.loc.pos.distSqr(player.blockPosition()) < 50.0 * 50.0
        }

        ClientCache.positions.clear()
        if (focused != null && focused.bound) {
            ClientCache.positions.addAll(
                infos
                    .networkOf(focused)
                    .filter { it != focused && nearby(it) }
                    .map { it.loc.pos to it.loc.facing }
                    .take(200),
            )
        }
        ClientCache.selectedPositions.clear()
        ClientCache.selectedPositions.addAll(
            infos.selectedInfos
                .filter { it != focused && nearby(it) }
                .map { it.loc.pos to it.loc.facing }
                .take(200),
        )
    }

    fun openTypeSelector(parent: ITypeReceiver, useAny: Boolean) {
        typeSelector.parent = parent
        when {
            parent is WidgetP2PLine ->
                typeSelector.setPosition(parent.x + 40, parent.y + parent.height)
            parent === typeActionButton ->
                typeSelector.setPosition(parent.x, parent.y - typeSelector.height - 2)
            else -> typeSelector.setPosition(parent.x + parent.width, parent.y)
        }
        // Keep it on screen
        typeSelector.setPosition(
            typeSelector.x.coerceIn(0, (width - typeSelector.width).coerceAtLeast(0)),
            typeSelector.y.coerceIn(0, (height - typeSelector.height).coerceAtLeast(0)),
        )
        typeSelector.useAny = useAny
        typeSelector.visible = true
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        // Clicking anywhere else saves the name being edited
        val renameBar = col.getRenameBar()
        if (renameBar.visible && !renameBar.isMouseOver(mouseX, mouseY)) col.finishRename()
        if (typeSelector.visible) {
            if (typeSelector.mouseClicked(mouseX, mouseY, button)) return true
            closeTypeSelector(type)
            return true
        }
        return super<Screen>.mouseClicked(mouseX, mouseY, button)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        val typing = searchBar.isFocused || col.getRenameBar().visible
        if (!typing && keyCode == GLFW.GLFW_KEY_A && hasControlDown()) {
            infos.selectAllShown()
            onSelectionChanged()
            return true
        }
        if (col.getRenameBar().visible) {
            when (keyCode) {
                GLFW.GLFW_KEY_ESCAPE -> {
                    col.cancelRename()
                    return true
                }
                GLFW.GLFW_KEY_ENTER,
                GLFW.GLFW_KEY_KP_ENTER -> {
                    col.finishRename()
                    return true
                }
            }
        }
        return super<Screen>.keyPressed(keyCode, scanCode, modifiers)
    }

    /**
     * Closes the type selector after a type change. Keeps showing all types, or follows the
     * converted P2Ps to their new type.
     */
    fun afterTypeChange(newType: ClientTunnelInfo?) {
        closeTypeSelector(if (type == null) null else newType ?: type)
    }

    /** Hides the type selector and applies [type] as the list filter. */
    fun closeTypeSelector(type: ClientTunnelInfo?) {
        if (this.type != type) {
            this.type = type
            typeButton.sync()
            PacketDistributor.sendToServer(C2SRefreshP2PList(type?.index ?: TUNNEL_ANY))
        }

        typeSelector.visible = false
    }

    override fun getMenu(): AdvancedMemoryCardMenu = theMenu

    fun openTypeSelector(button: Button) {
        openTypeSelector(typeButton, true)
    }

    /** Focuses a P2P: it is highlighted, with its network, in the world. */
    fun focus(loc: P2PLocation?) {
        infos.focus(loc)
        syncMemoryInfo()
        refreshOverlay()
    }
}

/** Title line followed by one line per description key. Long lines are wrapped when drawn. */
fun fmtTooltips(title: String, vararg keys: String): List<Component> {
    val result: MutableList<Component> = mutableListOf()
    result.add(Component.translatable(title))
    for (key in keys) {
        result.add(Component.translatable(key).withStyle(ChatFormatting.GRAY))
    }
    return result
}
