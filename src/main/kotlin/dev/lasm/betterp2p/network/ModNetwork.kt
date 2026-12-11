package dev.lasm.betterp2p.network

import appeng.api.networking.IGrid
import dev.lasm.betterp2p.client.AdvancedMemoryCardMenu
import dev.lasm.betterp2p.network.data.GridServerCache
import dev.lasm.betterp2p.network.data.MemoryInfo
import dev.lasm.betterp2p.network.packet.*
import java.util.*
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.MenuProvider
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.registration.HandlerThread

/** Mod network manager. Handles server <-> client communication. */
object ModNetwork {

    /** Bumped whenever a packet changes, so mismatched clients are rejected cleanly. */
    const val PROTOCOL_VERSION = "2"

    /** for client requests (changing viewed p2p) */
    val playerState: MutableMap<UUID, PlayerRequest> = Collections.synchronizedMap(HashMap())

    fun registerNetwork(event: RegisterPayloadHandlersEvent) {
        // Server handlers change the world, so they must run on the main thread.
        val reg = event.registrar(PROTOCOL_VERSION).executesOn(HandlerThread.MAIN)
        reg.playToClient(S2COpenGui.TYPE, S2COpenGui.STREAM_CODEC, ClientOpenGuiHandler)
        reg.playToClient(S2CUpdateP2P.TYPE, S2CUpdateP2P.STREAM_CODEC, ClientUpdateP2PHandler)
        reg.playToServer(C2SBindP2P.TYPE, C2SBindP2P.STREAM_CODEC, ServerBindP2PHandler)
        reg.playToServer(C2SCloseGui.TYPE, C2SCloseGui.STREAM_CODEC, ServerCloseGuiHandler)
        reg.playToServer(
            C2SUpdateMemoryInfo.TYPE,
            C2SUpdateMemoryInfo.STREAM_CODEC,
            ServerUpdateMemoryInfoHandler,
        )
        reg.playToServer(C2SRenameP2P.TYPE, C2SRenameP2P.STREAM_CODEC, ServerRenameP2PTunnelHandler)
        reg.playToServer(
            C2SRefreshP2PList.TYPE,
            C2SRefreshP2PList.STREAM_CODEC,
            ServerRefreshP2PListHandler,
        )
        reg.playToServer(C2SUnlinkP2P.TYPE, C2SUnlinkP2P.STREAM_CODEC, ServerUnlinkP2PHandler)
        reg.playToServer(
            C2SCreateNetwork.TYPE,
            C2SCreateNetwork.STREAM_CODEC,
            ServerCreateNetworkHandler,
        )
        reg.playToServer(C2SSetRole.TYPE, C2SSetRole.STREAM_CODEC, ServerSetRoleHandler)
        reg.playToServer(
            C2SChangeP2PType.TYPE,
            C2SChangeP2PType.STREAM_CODEC,
            ServerTypeChangeHandler,
        )
    }

    /** Changes the type filter of the player's list and sends the full list. */
    fun requestP2PList(player: Player, type: Int) {
        val state = playerState[player.uuid] ?: return
        state.gridCache.type = type
        sendP2PList(player)
    }

    /** Sends the full, refreshed p2p list to the player. */
    fun sendP2PList(player: Player) {
        val state = playerState[player.uuid] ?: return
        if (player !is ServerPlayer) return
        PacketDistributor.sendToPlayer(
            player,
            S2CUpdateP2P(state.gridCache.retrieveP2PList(), true),
        )
    }

    /** Sets up a connection. */
    fun initConnection(player: Player, grid: IGrid, info: MemoryInfo) {
        val cache = GridServerCache(grid, player, info.type)

        if (player !is ServerPlayer) return
        playerState[player.uuid] = PlayerRequest(gridCache = cache)
        val infos = cache.retrieveP2PList()

        player.openMenu(
            object : MenuProvider {
                override fun createMenu(
                    id: Int,
                    inventory: Inventory,
                    player: Player,
                ): AbstractContainerMenu {
                    return AdvancedMemoryCardMenu(id, inventory).also {
                        it.memoryInfo = info
                        it.infos = infos
                    }
                }

                override fun getDisplayName(): Component {
                    return Component.translatable("item.betterp2p.advanced_memory_card")
                }
            },
        )
        PacketDistributor.sendToPlayer(player, S2COpenGui(infos, info))
    }

    fun removeConnection(player: Player) {
        playerState.remove(player.uuid)
    }
}

/** The server side state of a player with an open advanced memory card GUI. */
data class PlayerRequest(val gridCache: GridServerCache)
