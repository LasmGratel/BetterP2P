package dev.lasm.betterp2p.item

/**
 * How [dev.lasm.betterp2p.network.data.GridServerCache.bind] adds P2Ps to a network. These used to
 * be modes of the card that the player switched between; the GUI now picks one per action. The
 * ordinal is still stored in the item and sent in packets, so keep the order stable.
 */
enum class BetterMemoryCardModes {
    /** Bind targets as outputs of the anchor's network */
    OUTPUT,

    /** Bind targets as inputs of the anchor's network */
    INPUT,

    /** Merge the targets' whole networks into the anchor's network, keeping every role */
    MERGE,

    /** Not a bind: kept for the ordinal stored in old items */
    UNBIND;

    val isBinding: Boolean
        get() = this != UNBIND

    companion object {
        fun fromOrdinal(ordinal: Int): BetterMemoryCardModes =
            values().getOrElse(ordinal) { OUTPUT }
    }
}
