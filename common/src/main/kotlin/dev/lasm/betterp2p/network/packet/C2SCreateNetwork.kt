package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

/**
 * Puts the targets in a new network. See
 * [dev.lasm.betterp2p.network.data.GridServerCache.createNetwork].
 */
class C2SCreateNetwork(var targets: List<P2PLocation> = emptyList()) : IMessage {
    override fun fromBytes(buf: FriendlyByteBuf) {
        targets = readP2PLocations(buf)
    }

    override fun toBytes(buf: FriendlyByteBuf) {
        writeP2PLocations(buf, targets)
    }
}

val ServerCreateNetworkHandler =
    { message: C2SCreateNetwork, ctx: Supplier<NetworkManager.PacketContext> ->
        val player = ctx.get().player
        ctx.get().queue {
            val state = ModNetwork.playerState[player.uuid] ?: return@queue
            state.gridCache.createNetwork(message.targets)
            ModNetwork.sendP2PList(player)
        }
        Unit
    }
