package dev.lasm.betterp2p.network.packet

import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext

/**
 * Puts the targets in a new network. See
 * [dev.lasm.betterp2p.network.data.GridServerCache.createNetwork].
 */
class C2SCreateNetwork(val targets: List<P2PLocation>) : IC2SMessage {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload?> = TYPE

    companion object {
        val TYPE =
            CustomPacketPayload.Type<C2SCreateNetwork>(
                ResourceLocation.fromNamespaceAndPath(BetterP2P.MOD_ID, "create_network"),
            )
        val STREAM_CODEC: StreamCodec<ByteBuf, C2SCreateNetwork> =
            StreamCodec.composite(
                P2P_LOCATION_LIST_CODEC,
                C2SCreateNetwork::targets,
                ::C2SCreateNetwork,
            )
    }
}

val ServerCreateNetworkHandler: ((C2SCreateNetwork, IPayloadContext) -> Unit) =
    a@{ message: C2SCreateNetwork, ctx: IPayloadContext ->
        val state = ModNetwork.playerState[ctx.player().uuid] ?: return@a
        state.gridCache.createNetwork(message.targets)
        ModNetwork.sendP2PList(ctx.player())
    }
