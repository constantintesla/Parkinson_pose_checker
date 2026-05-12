package com.parkinson.posechecker.framing

class PlacementHysteresis(
    val window: Int = 10,
    val requiredOk: Int = 8,
) {
    private val buf = ArrayDeque<Boolean>(window + 1)

    fun push(ok: Boolean) {
        buf.addLast(ok)
        if (buf.size > window) buf.removeFirst()
    }

    fun clear() {
        buf.clear()
    }

    val filled: Int get() = buf.size

    val okCountInWindow: Int get() = buf.count { it }

    val isStableOk: Boolean
        get() = buf.size == window && okCountInWindow >= requiredOk
}
