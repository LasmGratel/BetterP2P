package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.TUNNEL_ANY
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

/** Convert the networks of [targets] to [newType]. */
class C2STypeChange(var newType: Int = TUNNEL_ANY, var targets: List<P2PLocation> = emptyList()) :
    IMessage {
    override fun fromBytes(buf: FriendlyByteBuf) {
        newType = buf.readByte().toInt()
        targets = readP2PLocations(buf)
    }

    override fun toBytes(buf: FriendlyByteBuf) {
        buf.writeByte(newType)
        writeP2PLocations(buf, targets)
    }
}

val ServerTypeChangeHandler =
    { message: C2STypeChange, ctx: Supplier<NetworkManager.PacketContext> ->
        val player = ctx.get().player
        ctx.get().queue {
            val state = ModNetwork.playerState[player.uuid] ?: return@queue
            val type = BetterP2P.proxy.getP2PFromIndex(message.newType) ?: return@queue
            if (state.gridCache.changeType(message.targets, type)) {
                ModNetwork.sendP2PList(player)
            }
        }
        Unit
    }
