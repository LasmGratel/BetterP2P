package dev.lasm.betterp2p

import appeng.api.parts.IPartItem
import appeng.core.definitions.AEParts
import appeng.core.definitions.ItemDefinition
import appeng.parts.AEBasePart
import appeng.parts.p2p.*
import dev.architectury.platform.Platform
import dev.lasm.betterp2p.util.p2p.ClientTunnelInfo
import dev.lasm.betterp2p.util.p2p.MultiP2P
import dev.lasm.betterp2p.util.p2p.Tunnel
import dev.lasm.betterp2p.util.p2p.TunnelInfo
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/** A proxy for the server */
open class CommonProxy {
    /**
     * Tunnels available in this instance. These are used to communicate p2p information between
     * server/client.
     */
    protected val tunnelTypes = mutableMapOf<Class<*>, TunnelInfo>()

    /** Same as above, but maps ints -> tunnel info. */
    protected val tunnelIndices = mutableMapOf<Int, TunnelInfo>()

    /**
     * Discover what tunnels are available. Indices are sent to the client: only append new types,
     * and keep counting the types of mods that are not installed.
     */
    fun initTunnels() {
        var typeId = 0
        registerTunnel(
            AEParts.ME_P2P_TUNNEL,
            typeId++,
            MEP2PTunnelPart::class.java,
            "ae2:block/quartz_block"
        )
        registerTunnel(
            AEParts.FE_P2P_TUNNEL,
            typeId++,
            FEP2PTunnelPart::class.java,
            "block/gold_block"
        )
        registerTunnel(
            AEParts.REDSTONE_P2P_TUNNEL,
            typeId++,
            RedstoneP2PTunnelPart::class.java,
            "block/redstone_block"
        )
        registerTunnel(
            AEParts.FLUID_P2P_TUNNEL,
            typeId++,
            FluidP2PTunnelPart::class.java,
            "block/lapis_block"
        )
        registerTunnel(
            AEParts.ITEM_P2P_TUNNEL,
            typeId++,
            ItemP2PTunnelPart::class.java,
            "block/hopper_outside"
        )
        registerTunnel(
            AEParts.LIGHT_P2P_TUNNEL,
            typeId++,
            LightP2PTunnelPart::class.java,
            "block/quartz_block_top"
        )

        registerModTunnel(
            "appmek:chemical_p2p_tunnel",
            typeId++,
            "me.ramidzkh.mekae2.ae2.ChemicalP2PTunnelPart",
            "mekanism:block/block_osmium"
        )
        registerModTunnel(
            "mae2:pattern_p2p_tunnel",
            typeId++,
            "stone.mae2.parts.p2p.PatternP2PTunnelPart",
            "ae2:block/pattern_provider"
        )
        if (Platform.isModLoaded("gtceu"))
            registerModTunnel(
                "mae2:eu_p2p_tunnel",
                typeId++,
                "stone.mae2.parts.p2p.EUP2PTunnelPart",
                "block/copper_block"
            )

        // MAE2 Multi P2P tunnels, each kind with its own frequencies
        val multi = "stone.mae2.parts.p2p.multi"
        registerMultiTunnel(
            "mae2:item_multi_p2p_tunnel",
            typeId++,
            "$multi.ItemMultiP2PTunnel\$Part",
            "block/hopper_outside"
        )
        registerMultiTunnel(
            "mae2:fluid_multi_p2p_tunnel",
            typeId++,
            "$multi.FluidMultiP2PTunnel\$Part",
            "block/lapis_block"
        )
        registerMultiTunnel(
            "mae2:fe_multi_p2p_tunnel",
            typeId++,
            "$multi.FEMultiP2PTunnel\$Part",
            "block/gold_block"
        )
        registerMultiTunnel(
            "mae2:redstone_multi_p2p_tunnel",
            typeId++,
            "$multi.RedstoneMultiP2PTunnel\$Part",
            "block/redstone_block"
        )
        registerMultiTunnel(
            "mae2:pattern_multi_p2p_tunnel",
            typeId++,
            "$multi.PatternMultiP2PTunnel\$Part",
            "ae2:block/pattern_provider"
        )
        registerMultiTunnel(
            "mae2:eu_multi_p2p_tunnel",
            typeId++,
            "$multi.EUMultiP2PTunnel\$Part",
            "block/copper_block"
        )

        BetterP2P.logger.info("Registered tunnel types: {}", tunnelTypes.values.joinToString(","))
    }

    /** Makes the info of a type. [icon] is a texture, without "textures/" and ".png". */
    protected open fun makeInfo(
        index: Int,
        stack: ItemStack,
        clazz: Class<out AEBasePart>,
        space: Int,
        icon: ResourceLocation
    ): TunnelInfo = TunnelInfo(index, stack, clazz, space)

    private fun add(
        index: Int,
        stack: ItemStack,
        clazz: Class<out AEBasePart>,
        space: Int,
        icon: String
    ) {
        val iconId = ResourceLocation(icon)
        val texture = ResourceLocation(iconId.namespace, "textures/${iconId.path}.png")
        val info = makeInfo(index, stack, clazz, space, texture)
        tunnelTypes[clazz] = info
        tunnelIndices[index] = info
    }

    private fun registerTunnel(
        def: ItemDefinition<*>,
        type: Int,
        classType: Class<out P2PTunnelPart<*>>,
        icon: String
    ) {
        add(type, def.stack(1), classType, Tunnel.AE2_SPACE, icon)
    }

    /** Finds the part item and class of an addon, or null if the addon is not installed. */
    private fun findModTunnel(item: String, classType: String): Pair<ItemStack, Class<*>>? {
        val clazz =
            try {
                Class.forName(classType)
            } catch (e: ClassNotFoundException) {
                return null
            } catch (e: LinkageError) {
                return null
            }
        val itemId = ResourceLocation(item)
        if (!BuiltInRegistries.ITEM.containsKey(itemId)) return null
        val partItem = BuiltInRegistries.ITEM[itemId]
        if (partItem !is IPartItem<*> || !clazz.isAssignableFrom(partItem.partClass)) {
            BetterP2P.logger.error(
                "Found mod support {} but it's not a P2P tunnel, this indicates a mod update, please report it to BetterP2P repository",
                classType
            )
            return null
        }
        return ItemStack(partItem) to clazz
    }

    private fun registerModTunnel(item: String, type: Int, classType: String, icon: String) {
        val (stack, clazz) = findModTunnel(item, classType) ?: return
        if (!P2PTunnelPart::class.java.isAssignableFrom(clazz)) {
            BetterP2P.logger.error("Mod support for {} is not a P2P tunnel", classType)
            return
        }
        add(type, stack, clazz.asSubclass(AEBasePart::class.java), Tunnel.AE2_SPACE, icon)
    }

    private fun registerMultiTunnel(item: String, type: Int, classType: String, icon: String) {
        if (!MultiP2P.available) return
        val (stack, clazz) = findModTunnel(item, classType) ?: return
        if (!MultiP2P.isMultiPartClass(clazz)) {
            BetterP2P.logger.error("Mod support for {} is not a Multi P2P tunnel", classType)
            return
        }
        // Every kind of Multi P2P tunnel has its own frequencies: give it a space of its own
        add(type, stack, clazz.asSubclass(AEBasePart::class.java), type + 1, icon)
    }

    fun getP2PFromIndex(index: Int): TunnelInfo? {
        if (tunnelTypes.isEmpty()) initTunnels()
        return tunnelIndices[index]
    }

    fun getP2PFromClass(clazz: Class<*>): TunnelInfo? {
        if (tunnelTypes.isEmpty()) initTunnels()
        return tunnelTypes[clazz]
    }

    fun getP2PTypeList(): List<TunnelInfo> {
        if (tunnelTypes.isEmpty()) initTunnels()
        return tunnelIndices.values.toList()
    }
}

/** A proxy for the client */
class ClientProxy : CommonProxy() {
    /** Keeps a cache of icons to use in GUI. */
    override fun makeInfo(
        index: Int,
        stack: ItemStack,
        clazz: Class<out AEBasePart>,
        space: Int,
        icon: ResourceLocation
    ): TunnelInfo = ClientTunnelInfo(index, stack, clazz, space) { icon }
}
