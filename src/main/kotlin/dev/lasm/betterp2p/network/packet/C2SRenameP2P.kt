package dev.lasm.betterp2p.network.packet

import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.ModNetwork
import dev.lasm.betterp2p.network.data.P2PLocation
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext

/** Maximum length of a P2P name. */
const val MAX_NAME_LENGTH = 50

/** Rename a P2P, along with every other P2P on its network. */
class C2SRenameP2P(val p2p: P2PLocation, val name: String) : IC2SMessage {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload?> = TYPE

    companion object {
        val TYPE =
            CustomPacketPayload.Type<C2SRenameP2P>(
                ResourceLocation.fromNamespaceAndPath(BetterP2P.MOD_ID, "rename_p2p"),
            )
        val STREAM_CODEC: StreamCodec<ByteBuf, C2SRenameP2P> =
            StreamCodec.composite(
                P2PLocation.STREAM_CODEC,
                C2SRenameP2P::p2p,
                ByteBufCodecs.stringUtf8(MAX_NAME_LENGTH * 4),
                C2SRenameP2P::name,
                ::C2SRenameP2P,
            )
    }
}

val ServerRenameP2PTunnelHandler: (C2SRenameP2P, IPayloadContext) -> Unit =
    a@{ message: C2SRenameP2P, ctx: IPayloadContext ->
        val state = ModNetwork.playerState[ctx.player().uuid] ?: return@a
        if (state.gridCache.rename(message.p2p, message.name.take(MAX_NAME_LENGTH))) {
            ModNetwork.sendP2PList(ctx.player())
        }
    }
