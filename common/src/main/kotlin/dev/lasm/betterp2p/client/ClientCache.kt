package dev.lasm.betterp2p.client

import dev.lasm.betterp2p.client.gui.NetworkId
import dev.lasm.betterp2p.network.data.P2PLocation
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction

object ClientCache {
    /** P2Ps on the same network as the focused one, highlighted in the world. */
    val positions = mutableListOf<Pair<BlockPos, Direction>>()

    /** Selected P2Ps, highlighted in the world. */
    val selectedPositions = mutableListOf<Pair<BlockPos, Direction>>()

    /** The focused P2P: the one clicked in the world or last clicked in the GUI. */
    var selectedPosition: BlockPos? = null
    var selectedFacing: Direction? = null
    var searchText: String = ""

    /** P2Ps selected in the GUI, in selection order. Kept while the GUI is closed. */
    val selection: MutableSet<P2PLocation> = linkedSetOf()

    /** Networks collapsed in the GUI. */
    val collapsed: MutableSet<NetworkId> = mutableSetOf()

    fun clear() {
        positions.clear()
        selectedPositions.clear()
        selection.clear()
        selectedPosition = null
        selectedFacing = null
        searchText = ""
    }
}
