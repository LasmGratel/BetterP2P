package dev.lasm.betterp2p.util.p2p

import appeng.parts.AEBasePart
import appeng.parts.p2p.P2PTunnelPart
import dev.lasm.betterp2p.BetterP2P
import dev.lasm.betterp2p.network.data.TUNNEL_ANY
import java.lang.reflect.Field
import net.minecraft.network.chat.Component

val P2PTunnelPart<*>.hasChannel
    get() = isPowered && isActive

/** Get the type index or use TUNNEL_ANY */
fun P2PTunnelPart<*>.getTypeIndex() =
    BetterP2P.proxy.getP2PFromClass(this.javaClass)?.index ?: TUNNEL_ANY

private val CUSTOM_NAME_FIELD: Field by lazy {
    AEBasePart::class.java.getDeclaredField("customName").also { it.isAccessible = true }
}

private val OUTPUT_FIELD: Field by lazy {
    P2PTunnelPart::class.java.getDeclaredField("output").also { it.isAccessible = true }
}

/** AE2 has no public setter for a part's custom name, so it is set through reflection. */
fun AEBasePart.setCustomName(value: Component?) {
    CUSTOM_NAME_FIELD.set(this, value)
    host?.markForSave()
}

/**
 * Sets whether the tunnel is an output without touching its frequency. Callers must re-register the
 * tunnel with the P2P service afterwards (see `GridServerCache.assign`).
 */
fun P2PTunnelPart<*>.setOutputState(output: Boolean) {
    OUTPUT_FIELD.set(this, output)
    host?.markForSave()
}
