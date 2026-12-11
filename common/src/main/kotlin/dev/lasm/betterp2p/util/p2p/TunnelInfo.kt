package dev.lasm.betterp2p.util.p2p

import appeng.parts.AEBasePart
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * Common tunnel info to be used on server
 *
 * @param space frequency space of the type, see [Tunnel.space]
 */
open class TunnelInfo(
    val index: Int,
    val stack: ItemStack,
    val clazz: Class<out AEBasePart>,
    val space: Int = Tunnel.AE2_SPACE
) {
    val dispName: String = stack.displayName.string ?: "§c<Unknown P2P Type>"

    /** Whether this is a MAE2 Multi P2P tunnel. */
    val multi: Boolean
        get() = space != Tunnel.AE2_SPACE

    override fun toString(): String {
        return "TunnelInfo(index=$index, stack=$stack, clazz=$clazz, space=$space, dispName='$dispName')"
    }
}

/**
 * Client tunnel info contains icon info too. Because textures are not loaded until after postInit,
 * we need to use a supplier, unfortunately.
 */
class ClientTunnelInfo(
    index: Int,
    stack: ItemStack,
    clazz: Class<out AEBasePart>,
    space: Int,
    val icon: () -> ResourceLocation
) : TunnelInfo(index, stack, clazz, space) {
    override fun toString(): String {
        return "ClientTunnelInfo(icon=${icon()}) ${super.toString()}"
    }
}
