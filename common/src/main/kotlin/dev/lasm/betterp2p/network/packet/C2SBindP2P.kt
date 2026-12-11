package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.readP2PLocation
import dev.lasm.betterp2p.network.data.writeP2PLocation
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

/** Maximum amount of P2P tunnels a single batch packet may target. */
const val MAX_BATCH_SIZE = 4096

fun writeP2PLocations(buf: FriendlyByteBuf, locs: List<P2PLocation>) {
    buf.writeVarInt(locs.size)
    locs.forEach { writeP2PLocation(buf, it) }
}

fun readP2PLocations(buf: FriendlyByteBuf): List<P2PLocation> {
    val size = buf.readVarInt()
    require(size in 0..MAX_BATCH_SIZE) { "Too many P2P locations: $size" }
    return (0 until size).mapNotNull { readP2PLocation(buf) }
}

/**
 * Bind [targets] to the network of [anchor], according to [mode]. See
 * [dev.lasm.betterp2p.network.data.GridServerCache.bind].
 */
class C2SBindP2P(
    var anchor: P2PLocation? = null,
    var targets: List<P2PLocation> = emptyList(),
    var mode: BetterMemoryCardModes = BetterMemoryCardModes.OUTPUT
) : IMessage {
    override fun fromBytes(buf: FriendlyByteBuf) {
        anchor = readP2PLocation(buf)
        targets = readP2PLocations(buf)
        mode = BetterMemoryCardModes.fromOrdinal(buf.readVarInt())
    }

    override fun toBytes(buf: FriendlyByteBuf) {
        writeP2PLocation(buf, anchor!!)
        writeP2PLocations(buf, targets)
        buf.writeVarInt(mode.ordinal)
    }
}

val ServerBindP2PHandler = { message: C2SBindP2P, ctx: Supplier<NetworkManager.PacketContext> ->
    val player = ctx.get().player
    ctx.get().queue {
        val anchor = message.anchor ?: return@queue
        val state = ModNetwork.playerState[player.uuid] ?: return@queue
        state.gridCache.bind(anchor, message.targets, message.mode)
        ModNetwork.sendP2PList(player)
    }
    Unit
}
