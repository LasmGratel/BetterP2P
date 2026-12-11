package dev.lasm.betterp2p.client.gui

import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.data.P2PInfo
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.util.p2p.ClientTunnelInfo
import dev.lasm.betterp2p.util.p2p.Tunnel
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

class InfoWrapper(info: P2PInfo) {
    var frequency: Short = info.frequency

    val hasChannel = info.hasChannel
    val loc: P2PLocation = P2PLocation(info.pos, info.facing, info.dim)
    val output: Boolean = info.output
    val type: Int = info.type
    var name: String = info.name

    /** True if this P2P is bound, but its network has no input or no output. */
    var error: Boolean = false

    /** Number of inputs on this P2P's network (including itself). */
    var networkInputs: Int = 0

    /** Number of outputs on this P2P's network (including itself). */
    var networkOutputs: Int = 0

    val bound: Boolean
        get() = frequency != 0.toShort()

    /** Frequency space of the type, see [dev.lasm.betterp2p.util.p2p.Tunnel.space]. */
    val space: Int

    /** A MAE2 Multi P2P tunnel. */
    val multi: Boolean
        get() = space != Tunnel.AE2_SPACE

    /** The network of this P2P. */
    val network: NetworkId
        get() = if (bound) NetworkId(space, frequency) else NetworkId.UNBOUND

    /** The backing p2p icon/feature */
    var icon: ResourceLocation

    /** p2p frame */
    var overlay: ResourceLocation = ResourceLocation("ae2", "textures/part/p2p_tunnel_front.png")

    /** Name of the P2P type. */
    val typeName: Component

    /** "x, y, z" of the block. */
    val positionText: String
        get() = "${loc.pos.x}, ${loc.pos.y}, ${loc.pos.z}"

    /** Side of the block the P2P is on. */
    val sideText: String
        get() = loc.facing.serializedName

    val hoverInfo: List<Component>
        get() {
            val lines =
                mutableListOf<Component>(
                    Component.literal("P2P - ").withStyle(ChatFormatting.AQUA).append(typeName),
                    Component.translatable(
                            "gui.advanced_memory_card.pos",
                            loc.pos.x,
                            loc.pos.y,
                            loc.pos.z
                        )
                        .withStyle(ChatFormatting.YELLOW),
                    Component.translatable("gui.advanced_memory_card.side", loc.facing.name)
                        .withStyle(ChatFormatting.YELLOW),
                    Component.translatable(
                            "gui.advanced_memory_card.dim",
                            loc.dim.location().toString()
                        )
                        .withStyle(ChatFormatting.YELLOW)
                )
            if (!bound) {
                lines.add(
                    Component.translatable("gui.advanced_memory_card.p2p_status.unbound")
                        .withStyle(ChatFormatting.RED)
                )
            } else {
                lines.add(
                    Component.translatable(
                            if (output) "gui.advanced_memory_card.p2p_status.output"
                            else "gui.advanced_memory_card.p2p_status.input"
                        )
                        .withStyle(ChatFormatting.GREEN)
                )
                lines.add(
                    Component.translatable(
                            "gui.advanced_memory_card.network.detail",
                            networkInputs,
                            networkOutputs
                        )
                        .withStyle(ChatFormatting.GRAY)
                )
            }
            if (!hasChannel) {
                lines.add(
                    Component.translatable("gui.advanced_memory_card.p2p_status.offline")
                        .withStyle(ChatFormatting.RED)
                )
            }
            return lines
        }

    val channels: Component? =
        if (info.channels >= 0) {
            Component.translatable("gui.advanced_memory_card.extra.channel", info.channels)
        } else {
            null
        }

    init {
        val p2pType: ClientTunnelInfo =
            BetterP2P.proxy.getP2PFromIndex(info.type) as ClientTunnelInfo
        icon = p2pType.icon()
        space = p2pType.space
        typeName = Component.literal(p2pType.dispName)
    }

    override fun hashCode(): Int {
        return loc.hashCode()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (this.javaClass != other?.javaClass) return false
        other as InfoWrapper

        return this.loc == other.loc
    }
}

/** Formats a frequency the same way AE2 does, as 4 hex digits. */
fun formatFrequency(frequency: Short): String = "%04X".format(frequency.toInt() and 0xFFFF)
