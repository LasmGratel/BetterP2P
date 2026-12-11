package dev.lasm.betterp2p.gametest

import appeng.api.parts.PartHelper
import appeng.api.util.AEColor
import appeng.core.definitions.AEBlocks
import appeng.core.definitions.AEParts
import appeng.me.service.P2PService
import appeng.parts.p2p.FluidP2PTunnelPart
import appeng.parts.p2p.ItemP2PTunnelPart
import appeng.parts.p2p.P2PTunnelPart
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.item.BetterMemoryCardModes
import dev.lasm.betterp2p.network.data.GridServerCache
import dev.lasm.betterp2p.network.data.P2PLocation
import dev.lasm.betterp2p.network.data.TUNNEL_ANY
import dev.lasm.betterp2p.network.data.toLoc
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.GameType
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate

/**
 * Server side tests of many-to-many P2P management. They build a real AE2 grid and drive it through
 * [GridServerCache], like the advanced memory card GUI does.
 *
 * Run with `./gradlew runGameTestServer`.
 */
@GameTestHolder(BetterP2P.MOD_ID)
@PrefixGameTestTemplate(false)
object P2PNetworkGameTests {
    private const val TEMPLATE = "empty"

    /** Ticks for grid nodes to connect and channels to be assigned. */
    private const val SETTLE_TICKS = 20

    /** Sides of each cable bus that get a P2P tunnel. East/west are used by the cable run. */
    private val SIDES = listOf(Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH)

    /** A row of cable buses with item P2P tunnels on them, all on one grid. */
    private class Setup(val helper: GameTestHelper, count: Int) {
        val player: Player = helper.makeMockPlayer(GameType.CREATIVE)
        val locs: List<P2PLocation>

        init {
            val level = helper.level
            val buses = (count + SIDES.size - 1) / SIDES.size
            val placed = mutableListOf<P2PLocation>()
            // Tunnels only report outputs while online, so power the ad-hoc network
            level.setBlockAndUpdate(
                helper.absolutePos(BlockPos(0, 2, 2)),
                AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState()
            )
            for (i in 0 until buses) {
                val pos = helper.absolutePos(BlockPos(1 + i, 2, 2))
                PartHelper.setPart(
                    level,
                    pos,
                    null,
                    player,
                    AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT)
                )
                for (side in SIDES) {
                    if (placed.size == count) break
                    val part =
                        PartHelper.setPart(level, pos, side, player, AEParts.ITEM_P2P_TUNNEL.get())
                            ?: throw GameTestAssertException("Could not place P2P at $pos $side")
                    placed.add(part.toLoc())
                }
            }
            locs = placed
        }

        /** The live tunnel at a location. Re-read after type changes, which replace the part. */
        fun p2p(i: Int): P2PTunnelPart<*> {
            val loc = locs[i]
            return PartHelper.getPart(helper.level, loc.pos, loc.facing) as? P2PTunnelPart<*>
                ?: throw GameTestAssertException("No P2P at index $i")
        }

        fun cache(): GridServerCache {
            val grid = p2p(0).mainNode.grid ?: throw GameTestAssertException("P2P has no grid")
            for (i in locs.indices) {
                helper.assertTrue(p2p(i).mainNode.grid === grid, "P2P $i is not on the same grid")
            }
            return GridServerCache(grid, player, TUNNEL_ANY)
        }

        /** The P2P service of the grid, found through any tunnel that still exists. */
        fun service(): P2PService {
            val any =
                locs.firstNotNullOfOrNull {
                    PartHelper.getPart(helper.level, it.pos, it.facing) as? P2PTunnelPart<*>
                }
                    ?: throw GameTestAssertException("No P2P left")
            return P2PService.get(any.mainNode.grid!!)
        }

        fun locs(vararg indices: Int) = indices.map { locs[it] }

        /** Asserts the exact members of a network, and that every input feeds every output. */
        fun assertNetwork(inputs: List<Int>, outputs: List<Int>) {
            val freq = p2p(inputs.first()).frequency
            helper.assertTrue(freq != 0.toShort(), "Network is unbound")
            for (i in inputs) {
                helper.assertTrue(p2p(i).frequency == freq, "Input $i is on another frequency")
                helper.assertFalse(p2p(i).isOutput, "Input $i is an output")
            }
            for (o in outputs) {
                helper.assertTrue(p2p(o).frequency == freq, "Output $o is on another frequency")
                helper.assertTrue(p2p(o).isOutput, "Output $o is an input")
            }
            val members = locs.indices.filter { p2p(it).frequency == freq }.toSet()
            helper.assertTrue(
                members == (inputs + outputs).toSet(),
                "Network members are $members, expected ${inputs + outputs}"
            )
            val registered = service().getInput(freq)
            helper.assertTrue(
                registered != null && inputs.any { p2p(it) === registered },
                "No input of the network is registered with the P2P service"
            )
            val expectedOutputs = outputs.map { locs[it] }.toSet()
            for (i in inputs) {
                val fed = p2p(i).outputs.map { it.toLoc() }.toSet()
                helper.assertTrue(
                    fed == expectedOutputs,
                    "Input $i feeds ${fed.size} outputs, expected ${expectedOutputs.size}"
                )
            }
            for (o in outputs) {
                helper.assertTrue(p2p(o).getInput() != null, "Output $o has no input")
            }
        }
    }

    private fun GameTestHelper.test(count: Int, body: (Setup) -> Unit) {
        // Grid nodes connect over the first ticks after placement
        lateinit var setup: Setup
        startSequence()
            .thenExecute { setup = Setup(this, count) }
            .thenIdle(SETTLE_TICKS)
            .thenExecute { body(setup) }
            .thenSucceed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun bindManyInputsAndOutputs(helper: GameTestHelper) =
        helper.test(6) { s ->
            val cache = s.cache()
            helper.assertTrue(
                cache.bind(s.locs[0], s.locs(1, 2, 3), BetterMemoryCardModes.OUTPUT) == 3,
                "Expected 3 outputs to be bound"
            )
            s.assertNetwork(inputs = listOf(0), outputs = listOf(1, 2, 3))

            // Adding inputs must not disconnect the existing input or outputs
            helper.assertTrue(
                cache.bind(s.locs[0], s.locs(4, 5), BetterMemoryCardModes.INPUT) == 2,
                "Expected 2 inputs to be bound"
            )
            s.assertNetwork(inputs = listOf(0, 4, 5), outputs = listOf(1, 2, 3))

            // Binding from an output adds siblings to its network
            cache.unbind(s.locs(3))
            cache.bind(s.locs[1], s.locs(3), BetterMemoryCardModes.OUTPUT)
            s.assertNetwork(inputs = listOf(0, 4, 5), outputs = listOf(1, 2, 3))
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun unboundAnchorStartsNetwork(helper: GameTestHelper) =
        helper.test(4) { s ->
            val cache = s.cache()
            // Input mode with an unbound anchor: the anchor becomes an output
            cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.INPUT)
            s.assertNetwork(inputs = listOf(1, 2), outputs = listOf(0))
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun unbindRegisteredInputKeepsNetwork(helper: GameTestHelper) =
        helper.test(5) { s ->
            val cache = s.cache()
            cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.INPUT)
            cache.bind(s.locs[0], s.locs(3, 4), BetterMemoryCardModes.OUTPUT)
            // 0 became an output anchor: inputs 1, 2; outputs 0, 3, 4
            s.assertNetwork(inputs = listOf(1, 2), outputs = listOf(0, 3, 4))

            val freq = s.p2p(1).frequency
            val registered = s.service().getInput(freq)!!
            val registeredIndex = s.locs.indexOf(registered.toLoc())
            helper.assertTrue(cache.unbind(listOf(registered.toLoc())) == 1, "Expected 1 unbind")
            helper.assertTrue(s.p2p(registeredIndex).frequency == 0.toShort(), "Not unbound")

            val remaining = listOf(1, 2).filter { it != registeredIndex }
            s.assertNetwork(inputs = remaining, outputs = listOf(0, 3, 4))
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun mergeNetworksKeepsRoles(helper: GameTestHelper) =
        helper.test(6) { s ->
            val cache = s.cache()
            cache.bind(s.locs[0], s.locs(1), BetterMemoryCardModes.OUTPUT)
            cache.bind(s.locs[2], s.locs(3), BetterMemoryCardModes.INPUT)
            cache.bind(s.locs[2], s.locs(4), BetterMemoryCardModes.OUTPUT)
            // A: 0 -> 1, B: 3 -> 2, 4
            s.assertNetwork(inputs = listOf(0), outputs = listOf(1))
            s.assertNetwork(inputs = listOf(3), outputs = listOf(2, 4))
            val oldFreq = s.p2p(3).frequency

            // Merging through any member of B moves all of B, and an unbound target joins as output
            cache.bind(s.locs[0], s.locs(4, 5), BetterMemoryCardModes.MERGE)
            s.assertNetwork(inputs = listOf(0, 3), outputs = listOf(1, 2, 4, 5))
            helper.assertTrue(
                s.locs.indices.none { s.p2p(it).frequency == oldFreq },
                "Old network still has members"
            )
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun renameAppliesToWholeNetwork(helper: GameTestHelper) =
        helper.test(6) { s ->
            val cache = s.cache()
            cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.OUTPUT)
            cache.bind(s.locs[0], s.locs(3), BetterMemoryCardModes.INPUT)

            cache.rename(s.locs[2], "Furnace Array")
            for (i in 0..3) {
                helper.assertTrue(
                    s.p2p(i).customName?.string == "Furnace Array",
                    "P2P $i was not renamed"
                )
            }
            helper.assertTrue(s.p2p(4).customName == null, "Unrelated P2P was renamed")

            // New members take the network's name
            cache.bind(s.locs[1], s.locs(4), BetterMemoryCardModes.OUTPUT)
            helper.assertTrue(
                s.p2p(4).customName?.string == "Furnace Array",
                "New member did not take the network name"
            )

            // An empty name clears the whole network
            cache.rename(s.locs[0], "")
            for (i in 0..4) {
                helper.assertTrue(s.p2p(i).customName == null, "P2P $i still has a name")
            }
            // Unbound P2Ps are renamed alone
            cache.rename(s.locs[5], "Lonely")
            helper.assertTrue(s.p2p(5).customName?.string == "Lonely", "Unbound P2P not renamed")
            helper.assertTrue(s.p2p(0).customName == null, "Rename leaked out of unbound P2P")
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun changeTypeConvertsWholeNetwork(helper: GameTestHelper) {
        lateinit var s: Setup
        helper
            .startSequence()
            .thenExecute { s = Setup(helper, 5) }
            .thenIdle(SETTLE_TICKS)
            .thenExecute {
                val cache = s.cache()
                cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.OUTPUT)
                cache.bind(s.locs[0], s.locs(3), BetterMemoryCardModes.INPUT)
                cache.rename(s.locs[0], "Tank Line")
                val fluid = BetterP2P.proxy.getP2PFromClass(FluidP2PTunnelPart::class.java)!!
                helper.assertTrue(cache.changeType(s.locs(2), fluid), "Type was not changed")
            }
            .thenIdle(SETTLE_TICKS)
            .thenExecute {
                for (i in 0..3) {
                    helper.assertTrue(s.p2p(i) is FluidP2PTunnelPart, "P2P $i was not converted")
                    helper.assertTrue(
                        s.p2p(i).customName?.string == "Tank Line",
                        "P2P $i lost its name"
                    )
                }
                helper.assertTrue(s.p2p(4) is ItemP2PTunnelPart, "Unrelated P2P was converted")
                s.cache().repair(s.cache().scan().values, null)
                s.assertNetwork(inputs = listOf(0, 3), outputs = listOf(1, 2))
            }
            .thenSucceed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun bindConvertsTargetType(helper: GameTestHelper) {
        lateinit var s: Setup
        helper
            .startSequence()
            .thenExecute { s = Setup(helper, 3) }
            .thenIdle(SETTLE_TICKS)
            .thenExecute {
                val fluid = BetterP2P.proxy.getP2PFromClass(FluidP2PTunnelPart::class.java)!!
                s.cache().changeType(s.locs(2), fluid)
            }
            .thenIdle(SETTLE_TICKS)
            .thenExecute {
                helper.assertTrue(s.p2p(2) is FluidP2PTunnelPart, "Setup failed")
                s.cache().bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.OUTPUT)
            }
            .thenIdle(SETTLE_TICKS)
            .thenExecute {
                helper.assertTrue(s.p2p(2) is ItemP2PTunnelPart, "Target was not converted")
                s.assertNetwork(inputs = listOf(0), outputs = listOf(1, 2))
            }
            .thenSucceed()
    }

    /**
     * AE2 drops the registered input of a frequency whenever *any* input of it is removed. Opening
     * or refreshing the GUI must register a remaining input again.
     */
    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun refreshRepairsLostRegistration(helper: GameTestHelper) =
        helper.test(4) { s ->
            val cache = s.cache()
            cache.bind(s.locs[0], s.locs(1), BetterMemoryCardModes.OUTPUT)
            cache.bind(s.locs[0], s.locs(2, 3), BetterMemoryCardModes.INPUT)
            s.assertNetwork(inputs = listOf(0, 2, 3), outputs = listOf(1))

            val freq = s.p2p(0).frequency
            val registered = s.service().getInput(freq)!!
            val victim = listOf(0, 2, 3).first { s.p2p(it) !== registered }
            val victimLoc = s.locs[victim]
            PartHelper.getPartHost(helper.level, victimLoc.pos)!!.removePartFromSide(
                victimLoc.facing
            )
            helper.assertTrue(
                s.service().getInput(freq) == null,
                "AE2 kept the registration, this test no longer reproduces the issue"
            )

            cache.retrieveP2PList()
            val remaining = listOf(0, 2, 3).filter { it != victim }
            val registeredAgain = s.service().getInput(freq)
            helper.assertTrue(
                registeredAgain != null && remaining.any { s.p2p(it) === registeredAgain },
                "Registration was not repaired"
            )
            for (i in remaining) {
                helper.assertTrue(s.p2p(i).outputs.size == 1, "Input $i does not feed the output")
            }
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun createNetworkFromSelection(helper: GameTestHelper) =
        helper.test(6) { s ->
            val cache = s.cache()
            // Unbound only: the first one becomes the input
            cache.createNetwork(s.locs(2, 0, 1))
            s.assertNetwork(inputs = listOf(2), outputs = listOf(0, 1))
            val old = s.p2p(2).frequency

            // Split an input and an output off, together with an unbound one
            cache.createNetwork(s.locs(5, 2, 1))
            s.assertNetwork(inputs = listOf(2), outputs = listOf(5, 1))
            helper.assertTrue(s.p2p(2).frequency != old, "The new network reused the frequency")
            helper.assertTrue(s.p2p(0).frequency == old, "The rest of the old network was unbound")
            helper.assertTrue(s.p2p(0).isOutput, "The rest of the old network changed role")
        }

    @JvmStatic
    @GameTest(template = TEMPLATE)
    fun setRoleKeepsNetworkWorking(helper: GameTestHelper) =
        helper.test(4) { s ->
            val cache = s.cache()
            cache.bind(s.locs[0], s.locs(1, 2), BetterMemoryCardModes.OUTPUT)
            cache.bind(s.locs[0], s.locs(3), BetterMemoryCardModes.INPUT)
            s.assertNetwork(inputs = listOf(0, 3), outputs = listOf(1, 2))

            // Turn the registered input into an output: the other input takes over
            val registered = s.service().getInput(s.p2p(0).frequency)!!
            val reg = listOf(0, 3).first { s.p2p(it) === registered }
            val other = if (reg == 0) 3 else 0
            helper.assertTrue(cache.setRole(s.locs(reg), true) == 1, "Role was not changed")
            s.assertNetwork(inputs = listOf(other), outputs = listOf(reg, 1, 2))

            helper.assertTrue(cache.setRole(s.locs(1, 2), false) == 2, "Roles were not changed")
            s.assertNetwork(inputs = listOf(other, 1, 2), outputs = listOf(reg))
            // Already in that role: nothing to do
            helper.assertTrue(cache.setRole(s.locs(1), false) == 0, "Changed an input to input")
        }
}
