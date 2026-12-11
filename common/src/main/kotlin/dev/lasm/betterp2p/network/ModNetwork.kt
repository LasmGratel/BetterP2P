package dev.lasm.betterp2p.network

import appeng.api.networking.IGrid
import dev.architectury.networking.NetworkChannel
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.data.GridServerCache
import dev.lasm.betterp2p.network.data.MemoryInfo
import dev.lasm.betterp2p.network.packet.*
import java.util.*
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player

/** Mod network manager. Handles server <-> client communication. */
object ModNetwork {
    /**
     * Versioned channel name: packets changed in v2, so mismatched clients and servers ignore each
     * other instead of misreading packets.
     */
    val channel = NetworkChannel.create(ResourceLocation(BetterP2P.MOD_ID, "networking_channel_v2"))

    /** for client requests (changing viewed p2p) */
    val playerState: MutableMap<UUID, PlayerRequest> = Collections.synchronizedMap(HashMap())

    val encoder = { packet: IMessage, buf: FriendlyByteBuf -> packet.toBytes(buf) }

    fun <T : IMessage> decoder(factory: () -> T) = { buf: FriendlyByteBuf ->
        factory().also { it.fromBytes(buf) }
    }

    fun registerNetwork() {
        channel.register(
            S2COpenGui::class.java,
            encoder,
            decoder(::S2COpenGui),
            ClientOpenGuiHandler
        )

        channel.register(
            S2CUpdateP2P::class.java,
            encoder,
            decoder(::S2CUpdateP2P),
            ClientUpdateP2PHandler
        )

        channel.register(
            C2SBindP2P::class.java,
            encoder,
            decoder(::C2SBindP2P),
            ServerBindP2PHandler
        )
        channel.register(
            C2SCloseGui::class.java,
            encoder,
            decoder(::C2SCloseGui),
            ServerCloseGuiHandler
        )
        channel.register(
            C2SUpdateMemoryInfo::class.java,
            encoder,
            decoder(::C2SUpdateMemoryInfo),
            ServerUpdateMemoryInfoHandler
        )

        channel.register(
            C2SRenameP2P::class.java,
            encoder,
            decoder(::C2SRenameP2P),
            ServerRenameP2PTunnelHandler
        )
        channel.register(
            C2SRefreshP2PList::class.java,
            encoder,
            decoder(::C2SRefreshP2PList),
            ServerRefreshP2PListHandler
        )
        channel.register(
            C2SUnlinkP2P::class.java,
            encoder,
            decoder(::C2SUnlinkP2P),
            ServerUnlinkP2PHandler
        )
        channel.register(
            C2SCreateNetwork::class.java,
            encoder,
            decoder(::C2SCreateNetwork),
            ServerCreateNetworkHandler
        )
        channel.register(
            C2SSetRole::class.java,
            encoder,
            decoder(::C2SSetRole),
            ServerSetRoleHandler
        )
        channel.register(
            C2STypeChange::class.java,
            encoder,
            decoder(::C2STypeChange),
            ServerTypeChangeHandler
        )
    }

    /** Changes the type filter of the player's list and sends the full list. */
    fun requestP2PList(player: Player, type: Int) {
        val state = playerState[player.uuid] ?: return
        state.gridCache.type = type
        sendP2PList(player)
    }

    /** Sends the full, refreshed p2p list to the player. Must be called on the server thread. */
    fun sendP2PList(player: Player) {
        val state = playerState[player.uuid] ?: return
        if (player !is ServerPlayer) return
        channel.sendToPlayer(player, S2CUpdateP2P(state.gridCache.retrieveP2PList(), true))
    }

    /** Sets up a connection. */
    fun initConnection(player: Player, grid: IGrid, info: MemoryInfo) {
        val cache = GridServerCache(grid, player, info.type)

        if (player !is ServerPlayer) return
        playerState[player.uuid] = PlayerRequest(gridCache = cache)
        /*
        MenuRegistry.openMenu(player, object : MenuProvider {
            override fun createMenu(
                id: Int,
                inventory: Inventory,
                player: Player
            ): AbstractContainerMenu {
                return AdvancedMemoryCardMenu(id, inventory).also { it.memoryInfo = info; it.infos = cache.retrieveP2PList() }
            }

            override fun getDisplayName(): Component {
                return Component.translatable("container.examplemod.example_menu")
            }
        })
        */
        channel.sendToPlayer(player, S2COpenGui(cache.retrieveP2PList(), info))
    }

    fun removeConnection(player: Player) {
        playerState.remove(player.uuid)
    }
}

/** The server side state of a player with an open advanced memory card GUI. */
data class PlayerRequest(val gridCache: GridServerCache)
