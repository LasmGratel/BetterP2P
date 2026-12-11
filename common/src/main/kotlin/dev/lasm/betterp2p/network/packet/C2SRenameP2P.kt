package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.readP2PLocation
import dev.lasm.betterp2p.network.data.writeP2PLocation
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

/** Maximum length of a P2P name. */
const val MAX_NAME_LENGTH = 50

/** Rename a P2P, along with every other P2P on its network. */
class C2SRenameP2P(var p2p: P2PLocation? = null, var name: String = "") : IMessage {

    override fun fromBytes(buf: FriendlyByteBuf) {
        p2p = readP2PLocation(buf)
        name = buf.readUtf(MAX_NAME_LENGTH * 4)
    }

    override fun toBytes(buf: FriendlyByteBuf) {
        writeP2PLocation(buf, p2p!!)
        buf.writeUtf(name, MAX_NAME_LENGTH * 4)
    }
}

val ServerRenameP2PTunnelHandler =
    { message: C2SRenameP2P, ctx: Supplier<NetworkManager.PacketContext> ->
        val player = ctx.get().player
        ctx.get().queue {
            val loc = message.p2p ?: return@queue
            val state = ModNetwork.playerState[player.uuid] ?: return@queue
            if (state.gridCache.rename(loc, message.name.take(MAX_NAME_LENGTH))) {
                ModNetwork.sendP2PList(player)
            }
        }
        Unit
    }
