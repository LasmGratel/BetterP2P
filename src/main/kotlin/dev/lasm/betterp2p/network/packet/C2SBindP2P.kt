package dev.lasm.betterp2p.network.packet

import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext

/** Maximum amount of P2P tunnels a single batch packet may target. */
const val MAX_BATCH_SIZE = 4096

/** Codec for a batch of P2P locations. */
val P2P_LOCATION_LIST_CODEC: StreamCodec<ByteBuf, List<P2PLocation>> =
    ByteBufCodecs.collection(::ArrayList, P2PLocation.STREAM_CODEC, MAX_BATCH_SIZE)

/**
 * Bind [targets] to the network of [anchor], according to [mode]. See
 * [dev.lasm.betterp2p.network.data.GridServerCache.bind].
 */
class C2SBindP2P(
    val anchor: P2PLocation,
    val targets: List<P2PLocation>,
    val mode: BetterMemoryCardModes,
) : IC2SMessage {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload?> = TYPE

    companion object {
        val TYPE =
            CustomPacketPayload.Type<C2SBindP2P>(
                ResourceLocation.fromNamespaceAndPath(BetterP2P.MOD_ID, "bind_p2p"),
            )
        val STREAM_CODEC: StreamCodec<ByteBuf, C2SBindP2P> =
            StreamCodec.composite(
                P2PLocation.STREAM_CODEC,
                C2SBindP2P::anchor,
                P2P_LOCATION_LIST_CODEC,
                C2SBindP2P::targets,
                ByteBufCodecs.VAR_INT.map(
                    BetterMemoryCardModes::fromOrdinal,
                    BetterMemoryCardModes::ordinal,
                ),
                C2SBindP2P::mode,
                ::C2SBindP2P,
            )
    }
}

val ServerBindP2PHandler: ((C2SBindP2P, IPayloadContext) -> Unit) =
    a@{ message: C2SBindP2P, ctx: IPayloadContext ->
        val state = ModNetwork.playerState[ctx.player().uuid] ?: return@a
        state.gridCache.bind(message.anchor, message.targets, message.mode)
        ModNetwork.sendP2PList(ctx.player())
    }
