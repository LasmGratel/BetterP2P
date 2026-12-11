package dev.lasm.betterp2p.client.gui

import dev.lasm.betterp2p.client.ClientCache
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.util.p2p.Tunnel
import java.util.*
import kotlin.reflect.KProperty0

/**
 * Identifies a network: a frequency within a frequency space. AE2 P2P tunnels share one space, each
 * kind of MAE2 Multi P2P tunnel has its own (see [dev.lasm.betterp2p.util.p2p.Tunnel.space]).
 */
data class NetworkId(val space: Int, val frequency: Short) {
    companion object {
        /** The group of every unbound P2P, whatever its space. */
        val UNBOUND = NetworkId(0, 0)
    }
}

/**
 * A network: every P2P sharing a frequency, with any number of inputs and outputs. The P2Ps without
 * a frequency are put together in one group, [NetworkId.UNBOUND].
 */
class NetworkGroup(val id: NetworkId, val members: List<InfoWrapper>) {
    val frequency: Short
        get() = id.frequency

    val bound: Boolean
        get() = frequency != 0.toShort()

    /** A network of MAE2 Multi P2P tunnels. */
    val multi: Boolean
        get() = bound && id.space != Tunnel.AE2_SPACE

    val inputs: Int = members.count { !it.output }
    val outputs: Int = members.count { it.output }
    val offline: Int = members.count { !it.hasChannel }

    /** The network name: P2Ps of a network share it, the first one found is used. */
    val name: String
        get() = members.firstOrNull { it.name.isNotEmpty() }?.name ?: ""

    /** Type of the network, the one of its first input. */
    val type: Int = (members.firstOrNull { !it.output } ?: members.first()).type

    val icon
        get() = (members.firstOrNull { it.type == type } ?: members.first()).icon

    /** A bound network that can't work: no input, or no output. */
    val error: Boolean
        get() = bound && (inputs == 0 || outputs == 0)

    /** Members that pass the search, in display order. */
    var shown: List<InfoWrapper> = members
}

/** A line of the list: the header of a network, or one of its P2Ps. */
sealed interface ListLine {
    val group: NetworkGroup

    class Header(override val group: NetworkGroup) : ListLine

    class Member(override val group: NetworkGroup, val info: InfoWrapper) : ListLine
}

/**
 * Holds the P2Ps shown by the GUI, grouped by network, and the selection.
 *
 * The *selection* is any number of P2Ps the actions apply to. The *focus* is a single P2P: the one
 * clicked in the world, or the last one clicked in the list. It is highlighted, and its network is
 * shown in the world.
 */
class InfoList(initList: Collection<InfoWrapper>, private val search: KProperty0<String>) {

    /** The master map, acts as the source of truth for all items in this list. */
    private val masterMap: HashMap<P2PLocation, InfoWrapper> = hashMapOf()

    /** Every network, unbound P2Ps last. Rebuilt by [refresh]. */
    var groups: List<NetworkGroup> = listOf()
        private set

    private val groupById = HashMap<NetworkId, NetworkGroup>()

    /** The visible lines: headers, and the shown members of expanded networks. */
    var lines: List<ListLine> = listOf()
        private set

    /** P2Ps that pass the search, in display order, whether their network is collapsed or not. */
    var filtered: List<InfoWrapper> = listOf()
        private set

    private val filter: InfoFilter = InfoFilter()

    /** The focused P2P, see [InfoList]. */
    var focusedEntry: P2PLocation? = null
        private set

    val focusedInfo: InfoWrapper?
        get() = focusedEntry?.let { masterMap[it] }

    /** Selected P2Ps. Shared with [ClientCache] so the selection survives closing the GUI. */
    private val selection: MutableSet<P2PLocation> = ClientCache.selection

    /** Networks that are collapsed. */
    private val collapsed: MutableSet<NetworkId> = ClientCache.collapsed

    /** The P2P that was selected or deselected last, start of a Shift+Click range. */
    private var rangeStart: P2PLocation? = null

    /** Selected P2Ps known to this list, in selection order. */
    val selectedInfos: List<InfoWrapper>
        get() = selection.mapNotNull { masterMap[it] }

    val selectedCount: Int
        get() = selection.size

    init {
        initList.forEach { masterMap[it.loc] = it }
        refresh()
    }

    fun groupOf(info: InfoWrapper): NetworkGroup? = groupById[info.network]

    /** Every P2P in the same network as [info], including itself. */
    fun networkOf(info: InfoWrapper): List<InfoWrapper> =
        if (!info.bound) listOf(info) else groupOf(info)?.members ?: listOf(info)

    // Selection

    fun isSelected(info: InfoWrapper) = info.loc in selection

    fun toggle(info: InfoWrapper) {
        if (!selection.remove(info.loc)) selection.add(info.loc)
        rangeStart = info.loc
    }

    /** Selects every visible P2P between the last toggled one and [info]. */
    fun selectRange(info: InfoWrapper) {
        val visible = lines.mapNotNull { (it as? ListLine.Member)?.info }
        val from = visible.indexOfFirst { it.loc == rangeStart }
        val to = visible.indexOf(info)
        if (from == -1 || to == -1) {
            toggle(info)
            return
        }
        for (i in minOf(from, to)..maxOf(from, to)) {
            selection.add(visible[i].loc)
        }
        rangeStart = info.loc
    }

    enum class GroupSelection {
        NONE,
        SOME,
        ALL
    }

    fun selectionOf(group: NetworkGroup): GroupSelection {
        val count = group.shown.count { isSelected(it) }
        return when (count) {
            0 -> GroupSelection.NONE
            group.shown.size -> GroupSelection.ALL
            else -> GroupSelection.SOME
        }
    }

    /** Selects every shown member of the group, or deselects them if they all are selected. */
    fun toggleGroup(group: NetworkGroup) {
        if (selectionOf(group) == GroupSelection.ALL) {
            group.shown.forEach { selection.remove(it.loc) }
        } else {
            group.shown.forEach { selection.add(it.loc) }
        }
    }

    fun selectAllShown() {
        filtered.forEach { selection.add(it.loc) }
    }

    fun clearSelection() {
        selection.clear()
        rangeStart = null
    }

    fun focus(which: P2PLocation?) {
        focusedEntry = masterMap[which]?.loc
    }

    /** Adds the focused P2P to the selection, used when the GUI is opened on a P2P. */
    fun selectFocused() {
        focusedEntry?.let { selection.add(it) }
    }

    // Collapsing

    fun isCollapsed(group: NetworkGroup) = group.id in collapsed

    fun toggleCollapsed(group: NetworkGroup) {
        if (!collapsed.remove(group.id)) collapsed.add(group.id)
        rebuildLines()
    }

    /** Expands the network of the focused P2P, and returns the index of its line. */
    fun revealFocused(): Int {
        val info = focusedInfo ?: return -1
        groupOf(info)?.let { if (collapsed.remove(it.id)) rebuildLines() }
        return lines.indexOfFirst { it is ListLine.Member && it.info == info }
    }

    // Updates

    private fun groupSortKey(group: NetworkGroup): String =
        when {
            !group.bound -> "\u0002"
            group.name.isNotEmpty() -> "\u0000" + group.name.lowercase()
            else -> "\u0001" + formatFrequency(group.frequency)
        }

    private companion object {
        /**
         * Order of the P2Ps in a network. In the companion object because [refresh] runs from
         * `init`, before the properties declared after it are set.
         */
        val memberOrder: Comparator<InfoWrapper> =
            compareBy<InfoWrapper>(
                { it.output },
                { it.name.lowercase() },
                { it.loc.dim.location().toString() },
                { it.loc.pos.x },
                { it.loc.pos.y },
                { it.loc.pos.z },
                { it.loc.facing.ordinal }
            )
    }

    /** Regroups, applies the search and rebuilds the lines. */
    fun refresh() {
        filter.updateFilter(search.get().lowercase(Locale.getDefault()))
        groups =
            masterMap.values
                .groupBy { it.network }
                .map { (id, members) -> NetworkGroup(id, members.sortedWith(memberOrder)) }
                .sortedWith(compareBy(::groupSortKey, { it.id.space }))
        groupById.clear()
        groups.forEach { group ->
            groupById[group.id] = group
            for (info in group.members) {
                info.networkInputs = if (group.bound) group.inputs else 0
                info.networkOutputs = if (group.bound) group.outputs else 0
                info.error = group.error
            }
            group.shown = group.members.filter(::matches)
        }
        filtered = groups.flatMap { it.shown }
        rebuildLines()
    }

    private fun matches(info: InfoWrapper): Boolean {
        if (info.loc == focusedEntry) return true
        for ((f, strs) in filter.activeFilters) {
            if (!f.filter(info, strs?.toList())) return false
        }
        return true
    }

    private fun rebuildLines() {
        val result = ArrayList<ListLine>()
        for (group in groups) {
            if (group.shown.isEmpty()) continue
            result.add(ListLine.Header(group))
            if (!isCollapsed(group)) {
                group.shown.forEach { result.add(ListLine.Member(group, it)) }
            }
        }
        lines = result
    }

    /** Replaces the whole list. */
    fun rebuild(updateList: Collection<InfoWrapper>) {
        masterMap.clear()
        update(updateList)
    }

    /** Updates P2Ps of the list and forgets the selection of P2Ps that are gone. */
    fun update(updateList: Collection<InfoWrapper>) {
        updateList.forEach { masterMap[it.loc] = it }
        selection.retainAll(masterMap.keys)
        refresh()
    }
}
