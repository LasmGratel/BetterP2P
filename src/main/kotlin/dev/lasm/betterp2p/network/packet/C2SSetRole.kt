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

/** Makes bound targets inputs or outputs of their own network. */
class C2SSetRole(val targets: List<P2PLocation>, val output: Boolean) : IC2SMessage {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload?> = TYPE

    companion object {
        val TYPE =
            CustomPacketPayload.Type<C2SSetRole>(
                ResourceLocation.fromNamespaceAndPath(BetterP2P.MOD_ID, "set_role"),
            )
        val STREAM_CODEC: StreamCodec<ByteBuf, C2SSetRole> =
            StreamCodec.composite(
                P2P_LOCATION_LIST_CODEC,
                C2SSetRole::targets,
                ByteBufCodecs.BOOL,
                C2SSetRole::output,
                ::C2SSetRole,
            )
    }
}

val ServerSetRoleHandler: ((C2SSetRole, IPayloadContext) -> Unit) =
    a@{ message: C2SSetRole, ctx: IPayloadContext ->
        val state = ModNetwork.playerState[ctx.player().uuid] ?: return@a
        state.gridCache.setRole(message.targets, message.output)
        ModNetwork.sendP2PList(ctx.player())
    }
