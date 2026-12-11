package dev.lasm.betterp2p.network.packet

import dev.architectury.networking.NetworkManager
import dev.lasm.betterp2p.network.ModNetwork
import java.util.function.Supplier
import net.minecraft.network.FriendlyByteBuf

class C2SCloseGui : IMessage {
    override fun toBytes(buf: FriendlyByteBuf) {}

    override fun fromBytes(buf: FriendlyByteBuf) {}
}

val ServerCloseGuiHandler = { message: C2SCloseGui, ctx: Supplier<NetworkManager.PacketContext> ->
    val player = ctx.get().player
    ctx.get().queue { ModNetwork.playerState.remove(player.uuid) }
    Unit
}
