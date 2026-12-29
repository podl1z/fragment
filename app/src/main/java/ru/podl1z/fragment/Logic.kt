package ru.podl1z.fragment

import kotlin.math.*

enum class Trigger { INWARD, DOWN, DOUBLE }
data class Options(
    val keys: Boolean = false, val up: Boolean = true, val interval: Int = 300,
    val edge: Boolean = false, val right: Boolean = true, val position: Int = 48,
    val height: Int = 100, val opacity: Int = 45, val gesture: Trigger = Trigger.INWARD,
    val loupe: Boolean = true, val dimensions: Boolean = true, val haptic: Boolean = true,
    val shadeDelay: Int = 650
)

data class Crop(val x: Int, val y: Int, val w: Int, val h: Int)
fun crop(x0: Float, y0: Float, x1: Float, y1: Float, vw: Int, vh: Int, bw: Int, bh: Int): Crop? {
    if (minOf(vw, vh, bw, bh) <= 0) return null
    fun map(p: Float, size: Int, output: Int) =
        (p.coerceIn(0f, size.toFloat()) * output.toDouble() / size).roundToInt()
    val l = map(min(x0, x1), vw, bw)
    val t = map(min(y0, y1), vh, bh)
    val r = map(max(x0, x1), vw, bw)
    val b = map(max(y0, y1), vh, bh)
    return if (r > l && b > t) Crop(l, t, r - l, b - t) else null
}

// One key at a time. Repeats never count as a second press.
class PressSequence {
    enum class Action { WAIT, STEP, CAPTURE, NONE }
    private var pressed = false
    private var pendingSince: Long? = null
    fun down(now: Long, interval: Int): Action {
        val last = pendingSince
        val repeated = !pressed && last != null && now - last in 1..interval.toLong()
        pressed = true
        pendingSince = if (repeated) null else now
        return if (repeated) Action.CAPTURE else Action.WAIT
    }
    fun release() { pressed = false }
    fun timeout(): Action {
        val pending = pendingSince != null
        pendingSince = null
        return if (pending) Action.STEP else Action.NONE
    }
    fun clear() { pressed = false; pendingSince = null }
}

fun matchesSwipe(trigger: Trigger, right: Boolean, dx: Float, dy: Float): Boolean =
    when (trigger) {
        Trigger.INWARD -> (if (right) -dx else dx) >= 38 && abs(dx) > abs(dy) * 1.3f
        Trigger.DOWN -> dy >= 38 && dy > abs(dx) * 1.3f
        Trigger.DOUBLE -> false
    }
