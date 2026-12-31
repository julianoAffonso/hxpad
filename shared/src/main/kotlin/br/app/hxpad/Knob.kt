package br.app.hxpad

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.stringResource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The arc a knob turns through, in degrees clockwise from three o'clock: it opens at the bottom, as a knob's scale does. */
private const val START = 135f
private const val SWEEP = 270f
/** A finger's way from one end of a continuous value to the other, at full speed. */
private val TRAVEL = 200.dp
/** A stepped value's way per step, and the least and the most for all its steps together. */
private val STEP_TRAVEL = 18.dp
private val STEP_TRAVEL_MIN = 72.dp
/** Fine adjustment: a finger slower than SLOW (dp per millisecond) turns at FINE of the full rate, one faster than FAST at all of it. */
private const val FINE = 0.2f
private const val SLOW = 0.04f
private const val FAST = 0.3f
/** Up to this many steps a knob shows each as a mark on its scale and clicks through them; more, and it turns as a continuous one. */
const val KNOB_DETENTS = 24

/**
 * A rotary knob for one value: an arc lit from the value's lowest end (or from the middle, [fromCentre]) to where it is, the
 * value's text inside, the model's own [default] as a mark on the scale.
 *
 * Its gestures. A drag that starts up or down turns it: up for more, the whole range in about a hand's width; slowly, it turns
 * five times finer. A drag that starts sideways takes hold of the knob: it follows the finger around its centre, and the farther
 * out the finger, the finer. Two taps or a long press ask for the value to be typed ([onType]). A single tap does nothing, so a
 * finger resting on the screen changes nothing.
 *
 * It calls [onChange] as a Slider does: once per movement of the finger that changes the value, with the value already inside
 * [range] and on a step when [steps] (the count of whole steps from one end to the other, 0 for a continuous value) says so. How
 * often the unit is written is the caller's business, as with the slider.
 *
 * To the accessibility services it is a seek bar: it tells its [name], its [text] and its range, takes "set progress" and the
 * forward and backward steps, and offers typing as a named action. With a keyboard, the arrows and + and - step it.
 */
@Composable
fun Knob(
    value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, name: String, text: String,
    modifier: Modifier = Modifier, enabled: Boolean = true, steps: Int = 0, default: Float? = null, fromCentre: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 64.dp, onType: (() -> Unit)? = null,
    /** what the accessibility services are told the value is, where the ring has no room for it all (a unit) */
    state: String = text,
    /** the value's unit, small in the opening of the ring */
    unit: String = "",
) {
    val lo = range.start
    val span = (range.endInclusive - lo).takeIf { it > 0f } ?: 1f
    val now by rememberUpdatedState(value.coerceIn(lo, lo + span))
    val change by rememberUpdatedState(onChange)
    val type by rememberUpdatedState(onType)
    val haptic = LocalHapticFeedback.current
    val clicks = steps in 1..KNOB_DETENTS
    /** The value at a place along the arc, 0 to 1: on a whole step when the value has steps. */
    fun at(place: Float): Float = place.coerceIn(0f, 1f).let { if (steps > 0) lo + Math.round(it * steps) * span / steps else lo + it * span }
    /** One step more or less, for the keys: a whole step, or a hundredth of the range. */
    fun nudge(by: Int): Boolean {
        val v = at((now - lo) / span + by * (if (steps > 0) 1f / steps else 0.01f))
        if (v != now) change(v)
        return true
    }

    var focused by remember { mutableStateOf(false) }
    val typeText = stringResource(R.string.type_value)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val lit = if (enabled) tint else tint.copy(alpha = 0.9f)
    Box(
        modifier.size(size)
            .semantics(mergeDescendants = true) {
                contentDescription = name
                stateDescription = state
                progressBarRangeInfo = ProgressBarRangeInfo(now, lo..lo + span, if (steps > 0) steps - 1 else 0)
                if (!enabled) disabled() else {
                    setProgress { wanted -> at((wanted - lo) / span).let { v -> if (v == now) false else { change(v); true } } }
                    type?.let { ask ->
                        onLongClick(typeText) { ask(); true }
                        customActions = listOf(CustomAccessibilityAction(typeText) { ask(); true })
                    }
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable(enabled)
            .onKeyEvent {
                if (!enabled || it.type != KeyEventType.KeyDown) false else when (it.key) {
                    Key.DirectionUp, Key.DirectionRight, Key.Plus, Key.Equals -> nudge(1)
                    Key.DirectionDown, Key.DirectionLeft, Key.Minus -> nudge(-1)
                    Key.Enter, Key.NumPadEnter -> type?.let { ask -> ask(); true } ?: false
                    else -> false
                }
            }
            // the mouse's right button asks to type the value, as a finger held does
            .rightClick(enabled) { type?.invoke() }
            .pointerInput(enabled, lo, span, steps) {
                if (!enabled) return@pointerInput
                val slop = viewConfiguration.touchSlop
                val travel = if (clicks) (STEP_TRAVEL * steps).coerceIn(STEP_TRAVEL_MIN, TRAVEL).toPx() else TRAVEL.toPx()
                val centre = Offset(this.size.width / 2f, this.size.height / 2f)
                val dead = 8.dp.toPx()             // this near the centre a finger's angle means nothing
                var tappedAt = -1L                 // when the tap before this one was let go
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (currentEvent.buttons.isSecondaryPressed) { tappedAt = -1; return@awaitEachGesture }      // it asked to type the value
                    // what this touch turns out to be: a tap (let go in place), a hold (kept in place) or a drag (moved away)
                    var moved: Offset? = null
                    var up = -1L
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (moved == null && up < 0) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (c == null || !c.pressed) up = c?.uptimeMillis ?: down.uptimeMillis
                            else if ((c.position - down.position).getDistance() > slop) { moved = c.position; c.consume() }
                        }
                    }
                    val from = moved
                    if (from == null) {
                        val held = up < 0
                        if (held || (tappedAt >= 0 && down.uptimeMillis - tappedAt <= viewConfiguration.doubleTapTimeoutMillis)) {
                            tappedAt = -1
                            if (held) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            type?.invoke()
                            // the finger that is still down belongs to this gesture: nothing under it takes it for its own
                            if (held) do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                        } else tappedAt = up
                        return@awaitEachGesture
                    }
                    tappedAt = -1
                    val around = abs(from.x - down.position.x) > abs(from.y - down.position.y)      // it started sideways: by the arc
                    var place = (now - lo) / span        // kept apart from the value, so a stepped one does not lose the way between steps
                    var sent = now
                    var last: Offset = from
                    var lastAt = down.uptimeMillis
                    Grip.hold()
                    try { while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        val by = c.position - last
                        if (around) {
                            val a = last - centre
                            val b = c.position - centre
                            if (a.getDistance() > dead && b.getDistance() > dead) {
                                var turn = Math.toDegrees((atan2(b.y, b.x) - atan2(a.y, a.x)).toDouble()).toFloat()
                                if (turn > 180f) turn -= 360f else if (turn < -180f) turn += 360f
                                place += turn / SWEEP
                            }
                        } else {
                            val speed = by.getDistance().toDp().value / (c.uptimeMillis - lastAt).coerceAtLeast(1)
                            val rate = if (clicks) 1f else FINE + (1f - FINE) * ((speed - SLOW) / (FAST - SLOW)).coerceIn(0f, 1f)
                            place += -by.y / travel * rate
                        }
                        place = place.coerceIn(0f, 1f)
                        last = c.position
                        lastAt = c.uptimeMillis
                        c.consume()
                        val v = at(place)
                        if (v != sent) {
                            sent = v
                            if (clicks) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            change(v)
                        }
                    } } finally { Grip.letGo() }
                }
            }
            .drawBehind {
                val d = this.size.minDimension
                val marks = d * 0.06f                    // the room outside the arc for the steps' and the default's marks
                val w = d * 0.09f
                val r = d / 2 - marks - w / 2
                val c = Offset(this.size.width / 2, this.size.height / 2)
                val box = Size(2 * r, 2 * r)
                val corner = Offset(c.x - r, c.y - r)
                fun on(place: Float, radius: Float): Offset = ((START + SWEEP * place) * PI / 180).let { Offset(c.x + radius * cos(it).toFloat(), c.y + radius * sin(it).toFloat()) }
                val place = (now - lo) / span
                drawArc(track, START, SWEEP, false, corner, box, style = Stroke(w, cap = StrokeCap.Round))
                val origin = if (fromCentre) 0.5f else 0f
                if (place != origin) drawArc(lit, START + SWEEP * minOf(origin, place), SWEEP * abs(place - origin), false, corner, box, style = Stroke(w, cap = StrokeCap.Round))
                if (clicks) for (i in 0..steps) drawCircle(ink.copy(alpha = 0.5f), marks * 0.34f, on(i / steps.toFloat(), r + w / 2 + marks * 0.55f))
                // where the model itself puts this value
                if (default != null && default in lo..lo + span) ((default - lo) / span).let { drawLine(ink.copy(alpha = 0.9f), on(it, r + w / 2 + marks * 0.1f), on(it, r + w / 2 + marks), d * 0.03f, StrokeCap.Round) }
                // the pointer: a bead on the arc where the value is
                drawCircle(if (enabled) ink else ink.copy(alpha = 0.6f), w * 0.72f, on(place, r))
                if (focused) drawCircle(ink.copy(alpha = 0.5f), d / 2, c, style = Stroke(1.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        // inside a ring of a fixed size the text takes the ring's measure, not the reader's font scale: it must never spill over the arc
        // a name longer than the ring's seven characters goes on two lines where it has two words, and smaller
        val fit = remember(text) { ringText(text) }
        val height = size * fit.second
        Text(fit.first, Modifier.clearAndSetSemantics {}, fontSize = with(LocalDensity.current) { height.toSp() }, fontWeight = FontWeight.SemiBold,
            softWrap = false, textAlign = TextAlign.Center, color = ink.copy(alpha = if (enabled) 1f else 0.8f),
            lineHeight = with(LocalDensity.current) { (height * 1.1f).toSp() }, maxLines = 2)
        if (unit.isNotEmpty()) Text(unit, Modifier.align(Alignment.BottomCenter).clearAndSetSemantics {}, fontSize = with(LocalDensity.current) { (size * 0.14f).toSp() },
            lineHeight = with(LocalDensity.current) { (size * 0.16f).toSp() }, fontWeight = FontWeight.Bold, softWrap = false, maxLines = 1, color = ink.copy(alpha = 0.6f))
    }
}

/**
 * A value's text as it fits inside a knob's ring, and the height of its letters as a share of the knob's size. Up to seven
 * characters stand on one line, as on the unit's screen; a longer name ("Melodic Minor", "47 Cond FET") is broken in two
 * where its halves come out most even, and written as small as its longer line needs, down to a size still read.
 */
internal fun ringText(text: String): Pair<String, Float> {
    if (text.length <= 7) return text to when { text.length <= 4 -> 0.25f; text.length == 5 -> 0.21f; else -> 0.18f }
    val words = text.split(' ').filter { it.isNotEmpty() }
    val lines = (1 until words.size).map { words.take(it).joinToString(" ") to words.drop(it).joinToString(" ") }
        .minByOrNull { maxOf(it.first.length, it.second.length) }
    val longest = lines?.let { maxOf(it.first.length, it.second.length) } ?: text.length
    return (lines?.let { it.first + "\n" + it.second } ?: text) to (1.15f / longest).coerceIn(0.1f, if (lines == null) 0.18f else 0.17f)
}
