package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

/** Makes bound targets inputs or outputs of their own network. */
class C2SSetRole(var targets: List<P2PLocation> = emptyList(), var output: Boolean = true) :
    IMessage {
    override fun fromBytes(buf: FriendlyByteBuf) {
        targets = readP2PLocations(buf)
        output = buf.readBoolean()
    }

    override fun toBytes(buf: FriendlyByteBuf) {
        writeP2PLocations(buf, targets)
        buf.writeBoolean(output)
    }
}

val ServerSetRoleHandler = { message: C2SSetRole, ctx: Supplier<NetworkManager.PacketContext> ->
    val player = ctx.get().player
    ctx.get().queue {
        val state = ModNetwork.playerState[player.uuid] ?: return@queue
        state.gridCache.setRole(message.targets, message.output)
        ModNetwork.sendP2PList(player)
    }
    Unit
}
