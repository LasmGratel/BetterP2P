package dev.lasm.betterp2p.network.data

import appeng.api.networking.IGrid
import appeng.api.parts.IPartItem
import appeng.me.service.P2PService
import appeng.parts.AEBasePart
import appeng.util.Platform
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.util.p2p.AE2Tunnel
import dev.lasm.betterp2p.util.p2p.Tunnel
import dev.lasm.betterp2p.util.p2p.TunnelInfo
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player

/**
 * When the player uses the adv memory card, this is cached on the server side to provide access to
 * the Grid when the player performs actions in the GUI.
 *
 * P2P tunnels are managed as many-to-many networks: every tunnel sharing a (non-zero) frequency on
 * the same grid belongs to one network, which may contain any number of inputs and outputs. AE2 P2P
 * tunnels and MAE2 Multi P2P tunnels are both handled, see [Tunnel].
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

    private fun matchesType(tunnel: Tunnel) = type == TUNNEL_ANY || tunnel.typeIndex == type

    /**
     * Finds every P2P tunnel known to this grid, regardless of the type filter. Tunnels are found
     * through grid machines, so a player can only ever change tunnels of the grid they opened.
     */
    fun scan(): Map<P2PLocation, Tunnel> {
        val result = LinkedHashMap<P2PLocation, Tunnel>()
        for (clazz in grid.machineClasses) {
            if (!Tunnel.isTunnelClass(clazz)) continue
            for (machine in grid.getMachines(clazz)) {
                val tunnel = Tunnel.of(machine) ?: continue
                if (tunnel.part.blockEntity?.level == null) continue
                result[tunnel.loc] = tunnel
            }
        }
        return result
    }

    /** All tunnels in the same network as [tunnel], including itself. */
    private fun networkOf(tunnel: Tunnel, all: Map<P2PLocation, Tunnel>): List<Tunnel> =
        if (!tunnel.bound) listOf(tunnel) else all.values.filter { tunnel.sameNetwork(it) }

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
        val anchorType = anchor.type ?: return 0

        // Resolve what joins, and with which role.
        val joining = LinkedHashMap<P2PLocation, Pair<Tunnel, Boolean>>()
        for (loc in targetLocs) {
            if (loc == anchorLoc) continue
            val target = all[loc] ?: continue
            when (mode) {
                BetterMemoryCardModes.OUTPUT -> joining[loc] = target to true
                BetterMemoryCardModes.INPUT -> joining[loc] = target to false
                else -> {
                    if (target.bound && anchor.sameNetwork(target)) continue
                    for (member in networkOf(target, all)) {
                        if (member.part === anchor.part) continue
                        val output = !member.bound || member.isOutput
                        joining.putIfAbsent(member.loc, member to output)
                    }
                }
            }
        }
        if (joining.isEmpty()) return 0

        val touched = mutableSetOf<Short>()
        var frequency = anchor.frequency
        if (frequency == 0.toShort()) {
            frequency = anchor.newFrequency(grid) ?: return 0
            anchor.assign(frequency, mode == BetterMemoryCardModes.INPUT)
        }
        touched += frequency

        val name =
            networkName(anchor, all) ?: joining.values.firstNotNullOfOrNull { it.first.customName }

        var joined = 0
        for ((target, output) in joining.values) {
            if (anchor.sameNetwork(target) && target.isOutput == output) continue
            touched += target.frequency
            val converted =
                if (target.part.javaClass != anchor.part.javaClass) {
                    val keep = target.space == anchorType.space
                    changeP2PType(target, anchorType, keepFrequency = keep) ?: continue
                } else target
            converted.assign(frequency, output)
            joined++
        }

        if (name != null) {
            applyName(anchor, name)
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
            val tunnel = all[loc] ?: continue
            if (!tunnel.bound) continue
            touched += tunnel.frequency
            tunnel.assign(0, false)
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
        val type = first.type ?: return null

        val roles = LinkedHashMap<Tunnel, Boolean>()
        for (tunnel in members) {
            roles[tunnel] = !tunnel.bound || tunnel.isOutput
        }
        if (roles.values.all { it }) roles[first] = false
        val name = members.firstOrNull { !it.bound && it.customName != null }?.customName

        val touched = members.mapTo(mutableSetOf()) { it.frequency }
        val frequency = first.newFrequency(grid) ?: return null
        touched += frequency
        for ((tunnel, output) in roles) {
            val converted =
                if (tunnel.part.javaClass != first.part.javaClass) {
                    val keep = tunnel.space == type.space
                    changeP2PType(tunnel, type, keepFrequency = keep) ?: continue
                } else tunnel
            converted.setName(name)
            converted.assign(frequency, output)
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
            val tunnel = all[loc] ?: continue
            if (!tunnel.bound || tunnel.isOutput == output) continue
            touched += tunnel.frequency
            tunnel.assign(tunnel.frequency, output)
            count++
        }
        if (count > 0) repair(scan().values, touched)
        return count
    }

    /** Renames the tunnel and every other tunnel of its network. An empty name clears it. */
    fun rename(loc: P2PLocation, name: String): Boolean {
        val all = scan()
        val tunnel = all[loc] ?: return false
        val component = name.trim().takeIf { it.isNotEmpty() }?.let { Component.literal(it) }
        for (member in networkOf(tunnel, all)) {
            member.setName(component)
        }
        return true
    }

    /**
     * Converts the networks of the given tunnels to a new type. Unbound tunnels are converted on
     * their own. A network that changes frequency space (between AE2 P2P tunnels and a kind of MAE2
     * Multi P2P tunnel) gets a new frequency there, so it doesn't join a network that already uses
     * its frequency.
     */
    fun changeType(locs: Collection<P2PLocation>, newType: TunnelInfo): Boolean {
        val all = scan()
        val networks = LinkedHashMap<P2PLocation, List<Tunnel>>()
        val seen = mutableSetOf<P2PLocation>()
        for (loc in locs) {
            val tunnel = all[loc] ?: continue
            if (tunnel.loc in seen) continue
            val network = networkOf(tunnel, all)
            network.forEach { seen += it.loc }
            networks[tunnel.loc] = network
        }
        val toChange =
            networks.values.map { net -> net.filter { it.part.javaClass != newType.clazz } }
        if (toChange.all { it.isEmpty() }) {
            if (networks.isNotEmpty()) {
                player.displayClientMessage(
                    Component.translatable("gui.advanced_memory_card.error.same_type"),
                    false
                )
            }
            return false
        }
        val touched = toChange.flatten().mapTo(mutableSetOf()) { it.frequency }
        var changed = false
        for (changing in toChange) {
            if (changing.isEmpty()) continue
            // Moving to another space: the whole network moves, to a frequency free over there
            var frequency: Short? = null
            for (tunnel in changing) {
                val moves = tunnel.bound && tunnel.space != newType.space
                val replaced = changeP2PType(tunnel, newType, keepFrequency = !moves) ?: continue
                changed = true
                if (moves) {
                    frequency = frequency ?: replaced.newFrequency(grid) ?: continue
                    replaced.assign(frequency, replaced.isOutput)
                    touched += frequency
                }
            }
        }
        repair(scan().values, touched)
        return changed
    }

    /**
     * The name of a network: the anchor's own name, or else the first name found among its members.
     */
    private fun networkName(anchor: Tunnel, all: Map<P2PLocation, Tunnel>): Component? =
        anchor.customName ?: networkOf(anchor, all).firstNotNullOfOrNull { it.customName }

    private fun applyName(anchor: Tunnel, name: Component) {
        val fresh = scan()
        val current = fresh[anchor.loc] ?: return
        for (tunnel in networkOf(current, fresh)) {
            if (tunnel.customName?.string != name.string) tunnel.setName(name)
        }
    }

    /**
     * Makes sure every AE2 P2P frequency with inputs has one of them registered in the P2P service,
     * then notifies all inputs so that unregistered ones also refresh their outputs. MAE2 Multi P2P
     * tunnels register every member and need nothing.
     *
     * @param frequencies only repair these frequencies, or all of them if null
     */
    fun repair(tunnels: Collection<Tunnel>, frequencies: Set<Short>?) {
        val networks =
            tunnels
                .filterIsInstance<AE2Tunnel>()
                .filter { it.bound }
                .filter { frequencies == null || it.frequency in frequencies }
                .groupBy { it.grid to it.frequency }
        for ((key, members) in networks) {
            val (tunnelGrid, frequency) = key
            if (tunnelGrid == null) continue
            val inputs = members.filter { !it.isOutput }
            if (inputs.isEmpty()) continue
            val service = P2PService.get(tunnelGrid)
            val registered = service.getInput(frequency)
            if (registered == null || inputs.none { it.p2p === registered }) {
                service.updateFreq(inputs.first().p2p, frequency)
            }
            if (frequencies != null) {
                inputs.forEach { it.p2p.onTunnelNetworkChange() }
            }
        }
    }

    /**
     * Converts one tunnel into the type, keeping its role and name, and its frequency unless
     * [keepFrequency] is false: then it is left unbound, for the caller to assign.
     *
     * @return the new tunnel, or null if it was not changed
     * @see appeng.parts.p2p.P2PTunnelPart.onUseItemOn
     */
    private fun changeP2PType(
        tunnel: Tunnel,
        newType: TunnelInfo,
        keepFrequency: Boolean = true
    ): Tunnel? {
        if (tunnel.part.javaClass == newType.clazz) return null
        val partItem = newType.stack.item as? IPartItem<*>
        if (partItem == null || !Tunnel.isTunnelClass(partItem.partClass)) {
            BetterP2P.logger.error(
                "Attempt to assign a invalid type {} to tunnel {}, this shouldn't happen!",
                newType,
                tunnel.part.blockEntity
            )
            return null
        }
        val blockEntity = tunnel.part.blockEntity ?: return null

        val output = tunnel.isOutput
        val frequency = tunnel.frequency
        val name = tunnel.customName

        val replacedPart =
            tunnel.part.host.replacePart(
                partItem,
                tunnel.part.side,
                player,
                InteractionHand.MAIN_HAND
            ) as? AEBasePart
                ?: return null
        val replaced = Tunnel.of(replacedPart) ?: return null
        replaced.setName(name)
        replaced.assign(if (keepFrequency) frequency else 0, output)
        Platform.notifyBlocksOfNeighbors(blockEntity.level, blockEntity.blockPos)
        return replaced
    }
}
