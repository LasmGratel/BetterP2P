package dev.lasm.betterp2p.forge.gametest

import appeng.api.parts.IPart
import appeng.api.parts.IPartItem
import appeng.api.parts.PartHelper
import appeng.api.util.AEColor
import appeng.core.definitions.AEBlocks
import appeng.core.definitions.AEParts
import appeng.me.service.P2PService
import appeng.parts.AEBasePart
import appeng.parts.p2p.P2PTunnelPart
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.network.data.GridServerCache
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.TUNNEL_ANY
import dev.lasm.betterp2p.network.data.toLoc
import dev.lasm.betterp2p.util.p2p.MultiTunnel
import dev.lasm.betterp2p.util.p2p.Tunnel
import dev.lasm.betterp2p.util.p2p.TunnelInfo
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Player
import net.minecraftforge.gametest.GameTestHolder
import net.minecraftforge.gametest.PrefixGameTestTemplate

/**
 * Tests of the MAE2 Multi P2P tunnel support, on a real grid with MAE2 installed. MAE2 is Forge
 * only, so these run on Forge: `./gradlew :forge:runGametest`.
 */
@GameTestHolder(BetterP2P.MOD_ID)
@PrefixGameTestTemplate(false)
class MultiP2PGameTests {
    companion object {
        // Forge prefixes the namespace of the holder: betterp2p:empty
        private const val TEMPLATE = "empty"

        /** Ticks for grid nodes to connect and channels to be assigned. */
        private const val SETTLE_TICKS = 20

        private const val ITEM = "ae2:item_p2p_tunnel"
        private const val MULTI_ITEM = "mae2:item_multi_p2p_tunnel"
        private const val MULTI_FLUID = "mae2:fluid_multi_p2p_tunnel"

        /** Sides of each cable bus that get a tunnel. East/west are used by the cable run. */
        private val SIDES = listOf(Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH)
    }

    /** A row of cable buses with the given tunnels on them, all on one grid. */
    private class Setup(val helper: GameTestHelper, items: List<String>) {
        val player: Player = helper.makeMockPlayer()
        val locs: List<P2PLocation>

        init {
            val level = helper.level
            val placed = mutableListOf<P2PLocation>()
            level.setBlockAndUpdate(
                helper.absolutePos(BlockPos(0, 2, 2)),
                AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState()
            )
            for ((i, chunk) in items.chunked(SIDES.size).withIndex()) {
                val pos = helper.absolutePos(BlockPos(1 + i, 2, 2))
                PartHelper.setPart(
                    level,
                    pos,
                    null,
                    player,
                    AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT)
                )
                for ((side, id) in SIDES.zip(chunk)) {
                    @Suppress("UNCHECKED_CAST")
                    val item =
                        BuiltInRegistries.ITEM[ResourceLocation(id)] as? IPartItem<IPart>
                            ?: throw GameTestAssertException("$id is not a part")
                    val part =
                        PartHelper.setPart(level, pos, side, player, item) as? AEBasePart
                            ?: throw GameTestAssertException("Could not place $id at $pos $side")
                    placed.add(part.toLoc())
                }
            }
            locs = placed
        }

        fun part(i: Int): AEBasePart {
            val loc = locs[i]
            return PartHelper.getPart(helper.level, loc.pos, loc.facing) as? AEBasePart
                ?: throw GameTestAssertException("No part at index $i")
        }

        /** The live tunnel at a location. Re-read after type changes, which replace the part. */
        fun tunnel(i: Int): Tunnel =
            Tunnel.of(part(i)) ?: throw GameTestAssertException("Part $i is not a tunnel")

        fun cache(): GridServerCache {
            val grid = part(0).mainNode.grid ?: throw GameTestAssertException("Part has no grid")
            for (i in locs.indices) {
                helper.assertTrue(part(i).mainNode.grid === grid, "Part $i is not on the same grid")
            }
            return GridServerCache(grid, player, TUNNEL_ANY)
        }

        fun locs(vararg indices: Int) = indices.map { locs[it] }

        fun type(id: String): TunnelInfo {
            val item = BuiltInRegistries.ITEM[ResourceLocation(id)] as IPartItem<*>
            return BetterP2P.proxy.getP2PFromClass(item.partClass)
                ?: throw GameTestAssertException("$id is not registered")
        }

        /** The members of the MAE2 tunnel of a Multi P2P part, as (inputs, outputs). */
        fun mae2Members(i: Int): Pair<Int, Int> {
            val part = part(i)
            val tunnel =
                part.javaClass.getMethod("getTunnel").invoke(part)
                    ?: throw GameTestAssertException("Multi P2P $i has no MAE2 tunnel")
            val inputs = tunnel.javaClass.getMethod("getInputs").invoke(tunnel) as Set<*>
            val outputs = tunnel.javaClass.getMethod("getOutputs").invoke(tunnel) as Set<*>
            return inputs.size to outputs.size
        }

        private fun assertMembers(inputs: List<Int>, outputs: List<Int>): Short {
            val first = tunnel(inputs.first())
            val freq = first.frequency
            helper.assertTrue(freq != 0.toShort(), "Network is unbound")
            for (i in inputs) {
                helper.assertTrue(tunnel(i).frequency == freq, "Input $i is on another frequency")
                helper.assertFalse(tunnel(i).isOutput, "Input $i is an output")
            }
            for (o in outputs) {
                helper.assertTrue(tunnel(o).frequency == freq, "Output $o is on another frequency")
                helper.assertTrue(tunnel(o).isOutput, "Output $o is an input")
            }
            val members = locs.indices.filter { first.sameNetwork(tunnel(it)) }.toSet()
            helper.assertTrue(
                members == (inputs + outputs).toSet(),
                "Network members are $members, expected ${inputs + outputs}"
            )
            return freq
        }

        /** Asserts a Multi P2P network, and that MAE2 has every member in its tunnel. */
        fun assertMultiNetwork(type: String, inputs: List<Int>, outputs: List<Int>) {
            assertMembers(inputs, outputs)
            val clazz = type(type).clazz
            for (i in inputs + outputs) {
                helper.assertTrue(tunnel(i) is MultiTunnel, "Tunnel $i is not a Multi P2P")
                helper.assertTrue(part(i).javaClass == clazz, "Tunnel $i is not a $type")
                helper.assertTrue(
                    mae2Members(i) == inputs.size to outputs.size,
                    "MAE2 tunnel of $i has ${mae2Members(i)} members, expected " +
                        "${inputs.size} inputs and ${outputs.size} outputs"
                )
            }
        }

        /** Asserts an AE2 P2P network, and that every input feeds every output. */
        fun assertAE2Network(inputs: List<Int>, outputs: List<Int>) {
            val freq = assertMembers(inputs, outputs)
            val service = P2PService.get(part(0).mainNode.grid!!)
            val registered = service.getInput(freq)
            helper.assertTrue(
                registered != null && inputs.any { part(it) === registered },
                "No input of the network is registered with the P2P service"
            )
            val expected = outputs.map { locs[it] }.toSet()
            for (i in inputs) {
                val p2p = part(i) as P2PTunnelPart<*>
                val fed = p2p.outputs.map { it.toLoc() }.toSet()
                helper.assertTrue(fed == expected, "Input $i feeds ${fed.size} outputs")
            }
        }
    }

    /**
     * Places the tunnels, then runs the steps. Parts replaced by a type change are only online
     * after a few ticks, so each step after the first waits for them.
     */
    private fun GameTestHelper.test(items: List<String>, body: (Setup) -> Unit) = steps(items, body)

    private fun GameTestHelper.steps(items: List<String>, vararg steps: (Setup) -> Unit) {
        lateinit var setup: Setup
        var sequence = startSequence().thenExecute { setup = Setup(this, items) }
        for (step in steps) {
            sequence = sequence.thenIdle(SETTLE_TICKS).thenExecute { step(setup) }
        }
        sequence.thenSucceed()
    }

    @GameTest(template = TEMPLATE)
    fun multiTunnelsAreListed(helper: GameTestHelper) =
        helper.test(listOf(ITEM, MULTI_ITEM, MULTI_FLUID)) { s ->
            val list = s.cache().retrieveP2PList().associateBy { it.pos to it.facing }
            for (i in s.locs.indices) {
                val loc = s.locs[i]
                val info =
                    list[loc.pos to loc.facing]
                        ?: throw GameTestAssertException("Tunnel $i is not listed")
                helper.assertTrue(info.type == s.tunnel(i).typeIndex, "Tunnel $i has a wrong type")
            }
            val item = s.type(ITEM)
            val multiItem = s.type(MULTI_ITEM)
            val multiFluid = s.type(MULTI_FLUID)
            helper.assertFalse(item.multi, "Item P2P is registered as Multi P2P")
            helper.assertTrue(multiItem.multi && multiFluid.multi, "Multi P2P is not registered")
            helper.assertTrue(
                setOf(item.space, multiItem.space, multiFluid.space).size == 3,
                "Frequency spaces are shared"
            )
        }

    @GameTest(template = TEMPLATE)
    fun multiNetworkOperations(helper: GameTestHelper) =
        helper.test(List(5) { MULTI_ITEM }) { s ->
            val cache = s.cache()
            helper.assertTrue(
                cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.OUTPUT) == 2,
                "Expected 2 outputs to join"
            )
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0), outputs = listOf(1, 2))

            // A second input keeps the first one
            cache.bind(s.locs[0], s.locs(3), BetterMemoryCardModes.INPUT)
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0, 3), outputs = listOf(1, 2))

            helper.assertTrue(cache.setRole(s.locs(3), true) == 1, "Role was not changed")
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0), outputs = listOf(1, 2, 3))

            helper.assertTrue(cache.unbind(s.locs(2)) == 1, "Expected 1 unbind")
            helper.assertTrue(s.tunnel(2).frequency == 0.toShort(), "Tunnel 2 is still bound")
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0), outputs = listOf(1, 3))

            // Split one output off with the unbound tunnel 4: it becomes the input
            val old = s.tunnel(0).frequency
            cache.createNetwork(s.locs(4, 3))
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(4), outputs = listOf(3))
            helper.assertTrue(s.tunnel(4).frequency != old, "The new network reused the frequency")
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0), outputs = listOf(1))
        }

    @GameTest(template = TEMPLATE)
    fun multiRenameAndMerge(helper: GameTestHelper) =
        helper.test(List(4) { MULTI_ITEM }) { s ->
            val cache = s.cache()
            cache.bind(s.locs[0], s.locs(1), BetterMemoryCardModes.OUTPUT)
            cache.bind(s.locs[2], s.locs(3), BetterMemoryCardModes.OUTPUT)
            helper.assertTrue(s.tunnel(0).frequency != s.tunnel(2).frequency, "Same network")

            cache.rename(s.locs[1], "Alpha")
            for (i in 0..1) {
                helper.assertTrue(s.tunnel(i).customName?.string == "Alpha", "$i not renamed")
            }
            for (i in 2..3) {
                helper.assertTrue(s.tunnel(i).customName == null, "$i of another network renamed")
            }

            helper.assertTrue(
                cache.bind(s.locs[0], s.locs(2), BetterMemoryCardModes.MERGE) == 2,
                "Expected the 2 tunnels of the other network to join"
            )
            s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0, 2), outputs = listOf(1, 3))
            for (i in 0..3) {
                helper.assertTrue(s.tunnel(i).customName?.string == "Alpha", "$i has no name")
            }
        }

    @GameTest(template = TEMPLATE)
    fun frequencySpacesAreSeparate(helper: GameTestHelper) =
        helper.steps(
            listOf(ITEM, ITEM, MULTI_ITEM, MULTI_ITEM, MULTI_FLUID, MULTI_FLUID),
            { s ->
                val cache = s.cache()
                cache.bind(s.locs[0], s.locs(1), BetterMemoryCardModes.OUTPUT)
                val freq = s.tunnel(0).frequency
                // Put every kind on the same frequency: three unrelated networks
                s.tunnel(2).assign(freq, false)
                s.tunnel(3).assign(freq, true)
                s.tunnel(4).assign(freq, false)
                s.tunnel(5).assign(freq, true)
                s.assertAE2Network(inputs = listOf(0), outputs = listOf(1))
                s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(2), outputs = listOf(3))
                s.assertMultiNetwork(MULTI_FLUID, inputs = listOf(4), outputs = listOf(5))

                cache.rename(s.locs[0], "Items")
                helper.assertTrue(
                    s.tunnel(1).customName?.string == "Items",
                    "AE2 output not renamed"
                )
                for (i in 2..5) {
                    helper.assertTrue(s.tunnel(i).customName == null, "Multi P2P $i was renamed")
                }

                // Merging the Multi Item network converts it, the Multi Fluid one stays
                cache.bind(s.locs[0], s.locs(2), BetterMemoryCardModes.MERGE)
            },
            { s ->
                s.assertAE2Network(inputs = listOf(0, 2), outputs = listOf(1, 3))
                s.assertMultiNetwork(MULTI_FLUID, inputs = listOf(4), outputs = listOf(5))
            }
        )

    @GameTest(template = TEMPLATE)
    fun changeTypeBetweenSpaces(helper: GameTestHelper) =
        helper.steps(
            listOf(ITEM, ITEM, ITEM, MULTI_ITEM, MULTI_ITEM),
            { s ->
                val cache = s.cache()
                cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.OUTPUT)
                cache.bind(s.locs[3], s.locs(4), BetterMemoryCardModes.OUTPUT)

                // AE2 -> Multi P2P: the network moves to a frequency that is free there
                helper.assertTrue(
                    s.cache().changeType(s.locs(1), s.type(MULTI_ITEM)),
                    "Not changed"
                )
            },
            { s ->
                s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(0), outputs = listOf(1, 2))
                s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(3), outputs = listOf(4))

                // Multi P2P -> another kind, then back to AE2
                s.cache().changeType(s.locs(0), s.type(MULTI_FLUID))
            },
            { s ->
                s.assertMultiNetwork(MULTI_FLUID, inputs = listOf(0), outputs = listOf(1, 2))
                s.cache().changeType(s.locs(2), s.type(ITEM))
            },
            { s ->
                s.assertAE2Network(inputs = listOf(0), outputs = listOf(1, 2))
                s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(3), outputs = listOf(4))

                // A new network of Multi P2P tunnels from AE2 ones and a Multi P2P
                s.cache().createNetwork(s.locs(4, 1))
            },
            { s -> s.assertMultiNetwork(MULTI_ITEM, inputs = listOf(4), outputs = listOf(1)) }
        )
}
