package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

/** Remove each P2P from its network (set freq to 0). The rest of the network stays bound. */
class C2SUnlinkP2P(var targets: List<P2PLocation> = emptyList()) : IMessage {
    override fun fromBytes(buf: FriendlyByteBuf) {
        targets = readP2PLocations(buf)
    }

    override fun toBytes(buf: FriendlyByteBuf) {
        writeP2PLocations(buf, targets)
    }
}

/** Client -> C2SUnlinkP2P -> Server Handler on server side */
val ServerUnlinkP2PHandler = { message: C2SUnlinkP2P, ctx: Supplier<NetworkManager.PacketContext> ->
    val player = ctx.get().player
    ctx.get().queue {
        val state = ModNetwork.playerState[player.uuid] ?: return@queue
        state.gridCache.unbind(message.targets)
        ModNetwork.sendP2PList(player)
    }
    Unit
}
