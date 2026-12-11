package dev.lasm.betterp2p.network.data

import appeng.api.networking.IGrid
import appeng.api.parts.IPartItem
import appeng.me.service.P2PService
import appeng.parts.p2p.P2PTunnelPart
import appeng.util.Platform
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.util.p2p.TunnelInfo
import dev.lasm.betterp2p.util.p2p.getTypeIndex
import dev.lasm.betterp2p.util.p2p.setCustomName
import dev.lasm.betterp2p.util.p2p.setOutputState
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player

/**
 * When the player uses the adv memory card, this is cached on the server side to provide access to
 * the Grid when the player performs actions in the GUI.
 *
 * P2P tunnels are managed as many-to-many networks: every tunnel sharing a (non-zero) frequency on
 * the same grid belongs to one network, which may contain any number of inputs and outputs.
 *
 * AE2's [P2PService] only *registers* one input per frequency, but every input that carries the
 * frequency feeds all outputs, because outputs are looked up by frequency. The registration is lost
 * when the registered input leaves the frequency, so every operation here finishes with [repair],
 * which re-registers a remaining input and wakes the others up.
 *
 * All methods must be called on the server thread.
 */
class GridServerCache(private val grid: IGrid, val player: Player, var type: Int) {

    /** Refreshes and gets the p2p list of the targeted type */
    fun retrieveP2PList(): List<P2PInfo> {
        val all = scan()
        repair(all.values, null)
        return all.values.filter { matchesType(it) }.map { it.toInfo() }
    }

    private fun matchesType(p2p: P2PTunnelPart<*>) =
        type == TUNNEL_ANY || p2p.getTypeIndex() == type

    /**
     * Finds every P2P tunnel known to this grid, regardless of the type filter. Tunnels are found
     * through grid machines, so a player can only ever change tunnels of the grid they opened.
     */
    fun scan(): Map<P2PLocation, P2PTunnelPart<*>> {
        val result = LinkedHashMap<P2PLocation, P2PTunnelPart<*>>()
        for (clazz in grid.machineClasses) {
            if (!P2PTunnelPart::class.java.isAssignableFrom(clazz)) continue
            for (machine in grid.getMachines(clazz)) {
                val p2p = machine as? P2PTunnelPart<*> ?: continue
                if (p2p.blockEntity?.level == null) continue
                result[p2p.toLoc()] = p2p
            }
        }
        return result
    }

    /** All tunnels in the same network as [p2p], including itself. */
    private fun networkOf(
        p2p: P2PTunnelPart<*>,
        all: Map<P2PLocation, P2PTunnelPart<*>>
    ): List<P2PTunnelPart<*>> {
        if (p2p.frequency == 0.toShort()) return listOf(p2p)
        val tunnelGrid = p2p.mainNode.grid
        return all.values.filter {
            it === p2p || (it.frequency == p2p.frequency && it.mainNode.grid === tunnelGrid)
        }
    }

    /**
     * Binds every target to the network of [anchorLoc].
     * - [BetterMemoryCardModes.OUTPUT]: targets join as outputs.
     * - [BetterMemoryCardModes.INPUT]: targets join as inputs.
     * - [BetterMemoryCardModes.MERGE]: the whole network of each target joins, keeping roles. An
     * unbound target joins as an output.
     *
     * Existing members of the anchor's network are never disconnected. If the anchor is unbound it
     * gets a new frequency, as an output in INPUT mode, otherwise as an input. Targets are
     * converted to the anchor's type and the network shares a single name.
     *
     * @return the number of tunnels that joined the network
     */
    fun bind(
        anchorLoc: P2PLocation,
        targetLocs: Collection<P2PLocation>,
        mode: BetterMemoryCardModes
    ): Int {
        if (!mode.isBinding) return 0
        val all = scan()
        val anchor = all[anchorLoc] ?: return 0
        val service = serviceOf(anchor) ?: return 0
        val anchorType = BetterP2P.proxy.getP2PFromClass(anchor.javaClass) ?: return 0

        // Resolve what joins, and with which role.
        val joining = LinkedHashMap<P2PLocation, Pair<P2PTunnelPart<*>, Boolean>>()
        for (loc in targetLocs) {
            if (loc == anchorLoc) continue
            val target = all[loc] ?: continue
            when (mode) {
                BetterMemoryCardModes.OUTPUT -> joining[loc] = target to true
                BetterMemoryCardModes.INPUT -> joining[loc] = target to false
                else -> {
                    if (target.frequency != 0.toShort() && target.frequency == anchor.frequency) {
                        continue
                    }
                    for (member in networkOf(target, all)) {
                        if (member === anchor) continue
                        val output = member.frequency == 0.toShort() || member.isOutput
                        joining.putIfAbsent(member.toLoc(), member to output)
                    }
                }
            }
        }
        if (joining.isEmpty()) return 0

        val touched = mutableSetOf<Short>()
        var frequency = anchor.frequency
        if (frequency == 0.toShort()) {
            frequency = service.newFrequency()
            assign(anchor, frequency, mode == BetterMemoryCardModes.INPUT)
        }
        touched += frequency

        val name =
            networkName(anchor, all) ?: joining.values.firstNotNullOfOrNull { it.first.customName }

        var joined = 0
        for ((target, output) in joining.values) {
            if (target.frequency == frequency && target.isOutput == output) continue
            touched += target.frequency
            val converted =
                if (target.javaClass != anchor.javaClass) {
                    changeP2PType(target, anchorType) ?: continue
                } else target
            assign(converted, frequency, output)
            joined++
        }

        if (name != null) {
            applyName(frequency, anchor, name)
        }
        repair(scan().values, touched)
        return joined
    }

    /**
     * Removes the tunnels from their networks. Every other member stays connected.
     *
     * @return the number of tunnels that were unbound
     */
    fun unbind(locs: Collection<P2PLocation>): Int {
        val all = scan()
        val touched = mutableSetOf<Short>()
        var count = 0
        for (loc in locs.toSet()) {
            val p2p = all[loc] ?: continue
            if (p2p.frequency == 0.toShort()) continue
            touched += p2p.frequency
            assign(p2p, 0, false)
            count++
        }
        if (count > 0) repair(scan().values, touched)
        return count
    }

    /**
     * Puts the tunnels in a new network, taking them out of their current ones. Bound tunnels keep
     * their role, unbound ones become outputs, and if that leaves the network without an input the
     * first tunnel becomes the input. Every tunnel takes the type of the first one. The network is
     * named after the first unbound tunnel that has a name, so it doesn't copy the name of a
     * network it was split from.
     *
     * @return the frequency of the new network, or null if nothing was found
     */
    fun createNetwork(locs: Collection<P2PLocation>): Short? {
        val all = scan()
        val members = locs.distinct().mapNotNull { all[it] }
        val first = members.firstOrNull() ?: return null
        val service = serviceOf(first) ?: return null
        val type = BetterP2P.proxy.getP2PFromClass(first.javaClass) ?: return null

        val roles = LinkedHashMap<P2PTunnelPart<*>, Boolean>()
        for (p2p in members) {
            roles[p2p] = p2p.frequency == 0.toShort() || p2p.isOutput
        }
        if (roles.values.all { it }) roles[first] = false
        val name = members.firstOrNull { it.frequency == 0.toShort() && it.customName != null }

        val touched = members.mapTo(mutableSetOf()) { it.frequency }
        val frequency = service.newFrequency()
        touched += frequency
        val nameComponent = name?.customName
        for ((p2p, output) in roles) {
            val converted =
                if (p2p.javaClass != first.javaClass) changeP2PType(p2p, type) ?: continue else p2p
            converted.setCustomName(nameComponent)
            assign(converted, frequency, output)
        }
        repair(scan().values, touched)
        return frequency
    }

    /**
     * Makes bound tunnels inputs or outputs of their own network. Unbound tunnels are skipped.
     *
     * @return the number of tunnels that changed role
     */
    fun setRole(locs: Collection<P2PLocation>, output: Boolean): Int {
        val all = scan()
        val touched = mutableSetOf<Short>()
        var count = 0
        for (loc in locs.toSet()) {
            val p2p = all[loc] ?: continue
            if (p2p.frequency == 0.toShort() || p2p.isOutput == output) continue
            touched += p2p.frequency
            assign(p2p, p2p.frequency, output)
            count++
        }
        if (count > 0) repair(scan().values, touched)
        return count
    }

    /** Renames the tunnel and every other tunnel of its network. An empty name clears it. */
    fun rename(loc: P2PLocation, name: String): Boolean {
        val all = scan()
        val p2p = all[loc] ?: return false
        val component = name.trim().takeIf { it.isNotEmpty() }?.let { Component.literal(it) }
        for (member in networkOf(p2p, all)) {
            member.setCustomName(component)
        }
        return true
    }

    /**
     * Converts the networks of the given tunnels to a new type. Unbound tunnels are converted on
     * their own.
     */
    fun changeType(locs: Collection<P2PLocation>, newType: TunnelInfo): Boolean {
        val all = scan()
        val affected = LinkedHashMap<P2PLocation, P2PTunnelPart<*>>()
        for (loc in locs) {
            val p2p = all[loc] ?: continue
            networkOf(p2p, all).forEach { affected.putIfAbsent(it.toLoc(), it) }
        }
        val toChange = affected.values.filter { it.javaClass != newType.clazz }
        if (toChange.isEmpty()) {
            if (affected.isNotEmpty()) {
                player.displayClientMessage(
                    Component.translatable("gui.advanced_memory_card.error.same_type"),
                    false
                )
            }
            return false
        }
        val touched = toChange.mapTo(mutableSetOf()) { it.frequency }
        var changed = false
        for (p2p in toChange) {
            changed = changeP2PType(p2p, newType) != null || changed
        }
        repair(scan().values, touched)
        return changed
    }

    /**
     * The name of a network: the anchor's own name, or else the first name found among its members.
     */
    private fun networkName(
        anchor: P2PTunnelPart<*>,
        all: Map<P2PLocation, P2PTunnelPart<*>>
    ): Component? =
        anchor.customName ?: networkOf(anchor, all).firstNotNullOfOrNull { it.customName }

    private fun applyName(frequency: Short, anchor: P2PTunnelPart<*>, name: Component) {
        val tunnelGrid = anchor.mainNode.grid
        for (p2p in scan().values) {
            if (p2p.frequency == frequency && p2p.mainNode.grid === tunnelGrid) {
                if (p2p.customName?.string != name.string) p2p.setCustomName(name)
            }
        }
    }

    private fun serviceOf(p2p: P2PTunnelPart<*>): P2PService? =
        p2p.mainNode.grid?.let { P2PService.get(it) }

    /**
     * Sets the frequency and role of a tunnel, and registers it with the P2P service of its grid.
     */
    private fun assign(p2p: P2PTunnelPart<*>, frequency: Short, output: Boolean) {
        p2p.setOutputState(output)
        val service = serviceOf(p2p)
        if (service != null) {
            service.updateFreq(p2p, frequency)
        } else {
            // Not on a grid yet, the service picks the frequency up when the node is added.
            p2p.frequency = frequency
        }
        p2p.onTunnelConfigChange()
        p2p.onTunnelNetworkChange()
        p2p.blockEntity?.let { Platform.notifyBlocksOfNeighbors(it.level, it.blockPos) }
    }

    /**
     * Makes sure every frequency with inputs has one of them registered in the P2P service, then
     * notifies all inputs so that unregistered ones also refresh their outputs.
     *
     * @param frequencies only repair these frequencies, or all of them if null
     */
    fun repair(tunnels: Collection<P2PTunnelPart<*>>, frequencies: Set<Short>?) {
        val networks =
            tunnels
                .filter { it.frequency != 0.toShort() }
                .filter { frequencies == null || it.frequency in frequencies }
                .groupBy { it.mainNode.grid to it.frequency }
        for ((key, members) in networks) {
            val (tunnelGrid, frequency) = key
            if (tunnelGrid == null) continue
            val inputs = members.filter { !it.isOutput }
            if (inputs.isEmpty()) continue
            val service = P2PService.get(tunnelGrid)
            val registered = service.getInput(frequency)
            if (registered == null || inputs.none { it === registered }) {
                service.updateFreq(inputs.first(), frequency)
            }
            if (frequencies != null) {
                inputs.forEach { it.onTunnelNetworkChange() }
            }
        }
    }

    /**
     * Converts one P2P into the type, keeping its frequency, role and name.
     *
     * @return the new tunnel, or null if it was not changed
     * @see P2PTunnelPart.onUseItemOn
     */
    private fun changeP2PType(tunnel: P2PTunnelPart<*>, newType: TunnelInfo): P2PTunnelPart<*>? {
        if (tunnel.javaClass == newType.clazz) return null
        val partItem = newType.stack.item as? IPartItem<*>
        if (partItem == null || !P2PTunnelPart::class.java.isAssignableFrom(partItem.partClass)) {
            BetterP2P.logger.error(
                "Attempt to assign a invalid type {} to tunnel {}, this shouldn't happen!",
                newType,
                tunnel.blockEntity
            )
            return null
        }
        val blockEntity = tunnel.blockEntity ?: return null

        val output = tunnel.isOutput
        val frequency = tunnel.frequency
        val name = tunnel.customName

        val replaced =
            tunnel.host.replacePart(partItem, tunnel.side, player, InteractionHand.MAIN_HAND)
                as? P2PTunnelPart<*>
                ?: return null
        replaced.setCustomName(name)
        assign(replaced, frequency, output)
        Platform.notifyBlocksOfNeighbors(blockEntity.level, blockEntity.blockPos)
        return replaced
    }
}
