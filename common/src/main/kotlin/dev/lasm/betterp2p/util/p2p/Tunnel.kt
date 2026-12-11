package dev.lasm.betterp2p.util.p2p

import appeng.api.networking.IGrid
import appeng.me.GridNode
import appeng.me.service.P2PService
import appeng.parts.AEBasePart
import appeng.parts.p2p.P2PTunnelPart
import appeng.util.Platform
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.data.P2PInfo
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.TUNNEL_ANY
import dev.lasm.betterp2p.network.data.toLoc
import net.minecraft.network.chat.Component

/**
 * A P2P tunnel the card can manage: an AE2 P2P tunnel ([AE2Tunnel]) or a Multi P2P tunnel of Modern
 * AE2 Additions ([MultiTunnel]). Wrappers are made fresh by every scan, compare them by [part].
 *
 * Tunnels of the same [space] that share a frequency on one grid form a network. AE2 P2P tunnels
 * all share one space, whatever their type. Each kind of Multi P2P tunnel has its own frequencies,
 * so a Multi P2P network only ever contains one kind.
 */
sealed class Tunnel(val part: AEBasePart) {
    abstract val frequency: Short
    abstract val isOutput: Boolean

    /** Used channels, or -1 if unknown. */
    abstract val channels: Int

    /** The registered type, or null for tunnels of addons BetterP2P doesn't know. */
    val type: TunnelInfo?
        get() = BetterP2P.proxy.getP2PFromClass(part.javaClass)

    val typeIndex: Int
        get() = type?.index ?: TUNNEL_ANY

    val space: Int
        get() = type?.space ?: AE2_SPACE

    val grid: IGrid?
        get() = part.mainNode.grid

    val customName: Component?
        get() = part.customName

    val loc: P2PLocation
        get() = part.toLoc()

    val hasChannel: Boolean
        get() = part.isPowered && part.isActive

    val bound: Boolean
        get() = frequency != 0.toShort()

    /** Whether [other] is on the same network. Unbound tunnels are only on their own. */
    fun sameNetwork(other: Tunnel): Boolean =
        other.part === part ||
            (bound && other.frequency == frequency && other.space == space && other.grid === grid)

    /**
     * A frequency no network of this tunnel's space uses yet on [grid], the grid of the tunnel. A
     * tunnel that was just placed may not be connected yet, so the grid is given.
     */
    abstract fun newFrequency(grid: IGrid): Short?

    /** Sets the frequency and role of the tunnel, and connects it to the other tunnels. */
    abstract fun assign(frequency: Short, output: Boolean)

    open fun setName(name: Component?) {
        part.setCustomName(name)
    }

    protected fun notifyNeighbors() {
        part.blockEntity?.let { Platform.notifyBlocksOfNeighbors(it.level, it.blockPos) }
    }

    fun toInfo() =
        P2PInfo(
            frequency,
            part.blockEntity.blockPos,
            part.blockEntity.level!!.dimension(),
            part.side,
            customName?.string ?: "",
            isOutput,
            hasChannel,
            channels,
            typeIndex
        )

    companion object {
        /** The frequency space of every AE2 P2P tunnel. */
        const val AE2_SPACE = 0

        /** Wraps a part if it is a tunnel the card can manage. */
        fun of(part: Any?): Tunnel? =
            when {
                part is P2PTunnelPart<*> -> AE2Tunnel(part)
                part is AEBasePart && MultiP2P.isMultiPart(part) && MultiP2P.isRegistered(part) ->
                    MultiTunnel(part)
                else -> null
            }

        /** Whether grid machines of this class may be tunnels, see [of]. */
        fun isTunnelClass(clazz: Class<*>): Boolean =
            P2PTunnelPart::class.java.isAssignableFrom(clazz) || MultiP2P.isMultiPartClass(clazz)
    }
}

/**
 * An AE2 P2P tunnel. AE2's [P2PService] only registers one input per frequency, see
 * [dev.lasm.betterp2p.network.data.GridServerCache.repair].
 */
class AE2Tunnel(val p2p: P2PTunnelPart<*>) : Tunnel(p2p) {
    override val frequency: Short
        get() = p2p.frequency

    override val isOutput: Boolean
        get() = p2p.isOutput

    override val channels: Int
        get() = (p2p.externalFacingNode as? GridNode)?.usedChannels ?: -1

    private val service: P2PService?
        get() = grid?.let { P2PService.get(it) }

    override fun newFrequency(grid: IGrid): Short? = P2PService.get(grid).newFrequency()

    override fun assign(frequency: Short, output: Boolean) {
        p2p.setOutputState(output)
        val service = service
        if (service != null) {
            service.updateFreq(p2p, frequency)
        } else {
            // Not on a grid yet, the service picks the frequency up when the node is added.
            p2p.frequency = frequency
        }
        p2p.onTunnelConfigChange()
        p2p.onTunnelNetworkChange()
        notifyNeighbors()
    }
}

/** A Multi P2P tunnel of Modern AE2 Additions, accessed through [MultiP2P]. */
class MultiTunnel(part: AEBasePart) : Tunnel(part) {
    override val frequency: Short
        get() = MultiP2P.frequency(part)

    override val isOutput: Boolean
        get() = MultiP2P.isOutput(part)

    override val channels: Int
        get() = (part.mainNode.node as? GridNode)?.usedChannels ?: -1

    override fun newFrequency(grid: IGrid): Short? = MultiP2P.newFrequency(part, grid)

    override fun assign(frequency: Short, output: Boolean) {
        MultiP2P.assign(part, frequency, output)
        notifyNeighbors()
    }

    override fun setName(name: Component?) {
        super.setName(name)
        MultiP2P.refreshName(part)
    }
}
