package dev.lasm.betterp2p.network.packet

import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext

/** Remove each P2P from its network (set freq to 0). The rest of the network stays bound. */
class C2SUnlinkP2P(val targets: List<P2PLocation>) : IC2SMessage {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload?> = TYPE

    companion object {
        val TYPE =
            CustomPacketPayload.Type<C2SUnlinkP2P>(
                ResourceLocation.fromNamespaceAndPath(BetterP2P.MOD_ID, "unlink_p2p"),
            )
        val STREAM_CODEC: StreamCodec<ByteBuf, C2SUnlinkP2P> =
            StreamCodec.composite(P2P_LOCATION_LIST_CODEC, C2SUnlinkP2P::targets, ::C2SUnlinkP2P)
    }
}

/** Client -> C2SUnlinkP2P -> Server Handler on server side */
val ServerUnlinkP2PHandler: ((C2SUnlinkP2P, IPayloadContext) -> Unit) =
    a@{ message: C2SUnlinkP2P, ctx: IPayloadContext ->
        val state = ModNetwork.playerState[ctx.player().uuid] ?: return@a
        state.gridCache.unbind(message.targets)
        ModNetwork.sendP2PList(ctx.player())
    }
