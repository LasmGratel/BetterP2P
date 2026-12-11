package dev.lasm.betterp2p.util.p2p

import appeng.api.networking.IGrid
import appeng.api.networking.IGridService
import appeng.parts.AEBasePart
import dev.lasm.betterp2p.BetterP2P
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import net.minecraft.network.chat.Component

/**
 * Access to the Multi P2P tunnels of Modern AE2 Additions (MAE2, Forge only), through reflection so
 * BetterP2P neither depends on MAE2 nor breaks without it. Written against MAE2 2.x, where every
 * Multi P2P part extends `MultiP2PTunnel.Part` and `MultiP2PService` keeps one set of frequencies
 * per kind of tunnel. Other versions are left alone.
 *
 * A Multi P2P network can have any number of inputs and outputs, and every member is registered
 * with the service, so unlike AE2 P2P tunnels nothing has to be repaired after a change.
 */
object MultiP2P {
    private const val PART_CLASS = "stone.mae2.parts.p2p.multi.MultiP2PTunnel\$Part"
    private const val TUNNEL_CLASS = "stone.mae2.parts.p2p.multi.MultiP2PTunnel"
    private const val SERVICE_CLASS = "stone.mae2.me.service.MultiP2PService"

    private class Api(
        val part: Class<*>,
        val getFrequency: Method,
        val setFrequency: Method,
        val isOutput: Method,
        val setOutput: Method,
        val getTunnelClass: Method,
        val getTunnel: Method,
        val tunnelName: Field,
        val service: Class<out IGridService>,
        val newFrequency: Method,
        val serviceTunnel: Method,
        val addTunnel: Method,
        val removeTunnel: Method
    )

    private val api: Api? by lazy {
        val part =
            try {
                Class.forName(PART_CLASS)
            } catch (e: ClassNotFoundException) {
                return@lazy null
            } catch (e: LinkageError) {
                return@lazy null
            }
        try {
            val tunnel = Class.forName(TUNNEL_CLASS)
            val service = Class.forName(SERVICE_CLASS)
            Api(
                part = part,
                getFrequency = part.getMethod("getFrequency"),
                setFrequency = part.getMethod("setFrequency", Short::class.javaPrimitiveType),
                isOutput = part.getMethod("isOutput"),
                // Package-private in MAE2
                setOutput =
                    part.getDeclaredMethod("setOutput", Boolean::class.javaPrimitiveType).also {
                        it.isAccessible = true
                    },
                getTunnelClass = part.getMethod("getTunnelClass"),
                getTunnel = part.getMethod("getTunnel"),
                tunnelName = tunnel.getDeclaredField("customName").also { it.isAccessible = true },
                service = service.asSubclass(IGridService::class.java),
                newFrequency = service.getMethod("newFrequency", Class::class.java),
                serviceTunnel = service.getMethod("getTunnel", part),
                addTunnel = tunnel.getMethod("addTunnel", part),
                removeTunnel = tunnel.getMethod("removeTunnel", part)
            )
        } catch (e: ReflectiveOperationException) {
            unsupported(e)
        } catch (e: RuntimeException) {
            unsupported(e)
        } catch (e: LinkageError) {
            unsupported(e)
        }
    }

    private fun unsupported(e: Throwable): Api? {
        BetterP2P.logger.warn(
            "Found MAE2 Multi P2P tunnels of an unsupported version, they can't be managed",
            e
        )
        return null
    }

    /** Whether MAE2 Multi P2P tunnels are present and supported. */
    val available: Boolean
        get() = api != null

    fun isMultiPartClass(clazz: Class<*>): Boolean = api?.part?.isAssignableFrom(clazz) == true

    fun isMultiPart(part: Any): Boolean = isMultiPartClass(part.javaClass)

    /** Only tunnels of a registered type are managed, the type gives their frequency space. */
    fun isRegistered(part: AEBasePart): Boolean =
        BetterP2P.proxy.getP2PFromClass(part.javaClass) != null

    private fun call(method: Method, target: Any?, vararg args: Any?): Any? =
        try {
            method.invoke(target, *args)
        } catch (e: InvocationTargetException) {
            throw e.cause ?: e
        }

    private fun api(): Api = api ?: error("MAE2 Multi P2P tunnels are not supported")

    fun frequency(part: AEBasePart): Short = call(api().getFrequency, part) as Short

    fun isOutput(part: AEBasePart): Boolean = call(api().isOutput, part) as Boolean

    /**
     * Sets the frequency and role of a part, and moves it to the matching MAE2 tunnel.
     *
     * MAE2's own setters only move the part while it is online. A part that was just placed (by a
     * type change) has no channel yet, but it already joined the tunnel of its frequency when its
     * node was added to the grid, and nothing moves it later: move it here.
     */
    fun assign(part: AEBasePart, frequency: Short, output: Boolean) {
        val api = api()
        val grid = part.mainNode.grid
        if (part.mainNode.isOnline || grid == null) {
            // Online: the setters move it. Off grid: it joins its tunnel when added to one.
            // Role first: setFrequency moves the part to the new tunnel with its role.
            call(api.setOutput, part, output)
            call(api.setFrequency, part, frequency)
            return
        }
        val service = grid.getService(api.service)
        call(api.removeTunnel, call(api.serviceTunnel, service, part), part)
        // Offline, the setters only change the fields
        call(api.setOutput, part, output)
        call(api.setFrequency, part, frequency)
        call(api.addTunnel, call(api.serviceTunnel, service, part), part)
    }

    /**
     * A frequency no network of this kind of tunnel uses on the grid.
     *
     * @return null if the grid has no Multi P2P service
     */
    fun newFrequency(part: AEBasePart, grid: IGrid): Short? {
        val api = api()
        val service = grid.getService(api.service) ?: return null
        val tunnelClass = call(api.getTunnelClass, part)
        return try {
            call(api.newFrequency, service, tunnelClass) as Short
        } catch (e: NullPointerException) {
            // MAE2 only knows kinds of tunnels that were on the grid: any frequency is free
            (1..0xFFFF).random().toShort()
        }
    }

    /**
     * MAE2 keeps the name of a network from its inputs when they join it, used by Pattern Multi P2P
     * tunnels. Update it after a rename.
     */
    fun refreshName(part: AEBasePart) {
        val api = api()
        val tunnel = call(api.getTunnel, part) ?: return
        val name: Component? = part.customName
        api.tunnelName.set(tunnel, name)
    }
}
