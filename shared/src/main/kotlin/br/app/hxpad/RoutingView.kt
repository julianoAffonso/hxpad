package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.app.hxpad.core.Blocked
import br.app.hxpad.core.Custom
import br.app.hxpad.core.Heard
import br.app.hxpad.core.JackIn
import br.app.hxpad.core.JackOut
import br.app.hxpad.core.Line
import br.app.hxpad.core.LineIn
import br.app.hxpad.core.LineOut
import br.app.hxpad.core.Models
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Parting
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Routes
import br.app.hxpad.core.Shape
import br.app.hxpad.core.Side
import br.app.hxpad.core.ToB
import br.app.hxpad.core.Why as For
import br.app.hxpad.core.Wiring
import br.app.hxpad.core.blocked
import br.app.hxpad.core.custom
import br.app.hxpad.core.heard
import br.app.hxpad.core.routingBlocks
import br.app.hxpad.core.wiring
import br.app.hxpad.platform.stringResource

/** The preset's routing as the screen shows it: what it is, or why it is custom, and what of the choices cannot be made. */
class RouteState(val wiring: Wiring?, val custom: Custom?,
                 /** path A has blocks before the point where B leaves it */ val lateSplit: Boolean,
                 /** the cells of the blocks that are there for the routing, as the app puts them */ val put: Map<Int, For>,
                 /** what is certain of a path that comes in by one side alone, A's and B's */ val heard: List<Heard?>,
                 private val why: (Wiring) -> Blocked?) {
    val routes: Routes? = wiring?.routes
    private val asked = HashMap<Wiring, Blocked?>()
    /** Why a choice cannot be made; null when it can. */
    fun blocked(to: Wiring): Blocked? = synchronized(asked) { if (to in asked) asked[to] else why(to).also { asked[to] = it } }

    companion object {
        fun of(p: Preset, models: Models): RouteState {
            val now = p.wiring(models.symbol)
            val late = p.blocks.any { it.row == 1 } && p.blocks.any { it.row == 0 && it.cell < p.routingPosition(Preset.SPLIT) }
            return RouteState(now, p.custom(models.symbol), late, now?.let { p.routingBlocks(it, models) } ?: emptyMap(),
                listOf(false, true).map { b -> now?.let { p.heard(it, b, models.symbol) } }) { p.blocked(it, models) }
        }
    }
}

/** A cost as the list of blocks writes it. */
internal fun dspShare(cost: Int): String = String.format(java.util.Locale.ROOT, "%.1f%%", cost / 100f)

/** The paths as the chain ends them when B does not come back to A: what A's end and B's end are called; null while they join. */
val UiState.ownEnds: Pair<String, String>? get() = if (ownSend) "OUT" to "SEND" else route?.wiring?.let { w ->
    val b = w.b?.to ?: return@let null
    if (w.a.to.jack != JackOut.MAIN || b.jack != JackOut.MAIN || w.a.to.side == b.side) null else end(w.a.to.side) to end(b.side)
}
private fun end(s: Side) = when (s) { Side.BOTH -> "OUT"; Side.LEFT -> "L"; Side.RIGHT -> "R" }

/**
 * How the two paths go out, chosen where the split and the mixer are: one tap each, the same choices as the Routing window's.
 * On a custom routing none is chosen and why is said.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PathsOut(st: UiState, onPick: (Wiring) -> Unit, modifier: Modifier = Modifier) {
    val route = st.route ?: return
    val w = route.wiring
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val choices = listOf(ToB.MIXER to R.string.paths_together, ToB.MAIN_RIGHT to R.string.paths_left_right,
            ToB.MAIN_LEFT to R.string.paths_right_left, ToB.SEND_BOTH to R.string.paths_send)
        val whys = LinkedHashSet<Blocked>()
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            for ((to, name) in choices) {
                val asked = w?.going(to)
                val chosen = asked != null && (asked == w || to.send != null && w.b?.to?.jack == JackOut.SEND)
                val why = if (chosen || asked == null) null else route.blocked(asked)
                why?.let { whys += it }
                FilterChip(selected = chosen, enabled = asked != null && why == null, onClick = { if (!chosen && asked != null) onPick(asked) }, label = { Text(stringResource(name), textAlign = TextAlign.Center) })
            }
        }
        val said = when {
            w == null -> route.custom?.let { listOf(stringResource(R.string.route_custom) + ". " + stringResource(customText(it))) } ?: emptyList()
            w.b == null -> listOf(stringResource(R.string.route_no_block_b))
            eachOnOneSide(w) -> listOf(stringResource(R.string.route_cables))
            else -> whys.map { stringResource(blockedText(it)) }
        }
        for (s in said) Text(s, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

private fun eachOnOneSide(w: Wiring) = w.b?.to.let { b -> b != null && b.jack == JackOut.MAIN && w.a.to.jack == JackOut.MAIN && b.side != w.a.to.side && b.side != Side.BOTH && w.a.to.side != Side.BOTH }

/** Global Setting 158, Phones Monitor: 1 the Main L/R, 2 the Send (its options in the settings catalog). */
private const val PHONES_MONITOR = 158

/** How one line runs: over the first row, or over both as one of sixteen (HXtra's More Blocks). */
enum class Lines { ONE, LONG }

/** The colour of what is both paths': neither A's nor B's. */
private val BOTH_PATHS = Color(0xFFE6E0E9)

/**
 * The present routing: the five shapes two paths make, one tap each; the drawing, which stays in sight; the jacks each path comes
 * in by and goes out by, lit where it does; the blocks the app uses for it, and one sentence of what goes where. What cannot be
 * done is dimmed, and tapped it says why in the sentence's place.
 */
@Composable
fun RoutingDialog(st: UiState, onPick: (Wiring) -> Unit, onDismiss: () -> Unit, /** the blocks' names, colours and costs */ catalog: Catalog,
                  onShape: (Shape) -> Unit = {}, onLines: (Lines) -> Unit = {}) {
    val route = st.route
    val w = route?.wiring
    /** why what was tapped last cannot be, until something else is */
    var said by remember(w, st.wish, st.rows) { mutableStateOf<String?>(null) }
    /** a choice that takes the preset's own kind of split, told before it is made */
    var asking by remember { mutableStateOf<Wiring?>(null) }
    /** where the two do not fit side by side: the outputs are in sight, not the inputs */
    var out by remember { mutableStateOf(false) }
    val window = windowClass()
    // a phone lying down has no room for a title over the rest
    val lying = window.compactHeight && !window.compactWidth
    // a phone standing gives the window its whole screen: with a dialog's margins the third pair of jacks went to a line of its own
    val standing = window.compactWidth && !lying
    // a tablet lying down: the whole screen and smaller jacks, so that both lines are in sight
    val low = !lying && window.width >= 940.dp && window.height < 640.dp
    val tight = lying || low
    /** a pair of jacks as wide as three of them leave room for */
    val wide = if (window.width >= 1100.dp) 168.dp else 112.dp
    asking?.let { to ->
        AppDialog(onDismissRequest = { asking = null }, title = { Text(stringResource(R.string.route_y_title)) }, text = { Text(stringResource(R.string.route_y_text, partingName(st))) },
            confirmButton = { TextButton(onClick = { asking = null; onPick(to) }) { Text(stringResource(R.string.route_y_do)) } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.cancel)) } })
        return
    }
    // with two lines asked for and nothing on the second, the window shows what the first block there brings
    val shown = st.wish?.let { wish -> w?.let { it.copy(b = Line(it.a.from, it.a.to)).shaped(wish) } } ?: w
    val waiting = st.wish != null
    val wait = stringResource(R.string.lines_wait)
    val texts = Blocked.entries.associateWith { stringResource(blockedText(it)) }
    fun why(to: Wiring): String? = if (route == null) null else if (waiting && !to.ownReturn) wait else if (to == w) null else route.blocked(to)?.let { texts.getValue(it) }
    fun pick(to: Wiring) { val no = why(to); said = no; if (no == null && to != w) { if (w != null && to.split != w.split) asking = to else onPick(to) } }

    @Composable
    fun Strip(small: Boolean) = Shapes(st, shown, small) { shape, no ->
        val onB = st.blocks.any { it.row == 1 }
        val parallel = st.rows == Preset.PARALLEL
        // one line leaves no block behind, however the rows run: said, not only left undone
        if (parallel && w == null || shape == Shape.ONE && onB) said = no
        else if (parallel && onB) w?.shaped(shape)?.let { pick(it) }
        else { said = null; onShape(shape) }
    }
    @Composable
    fun Picture() { if (st.rows == Preset.PARALLEL) RoutingDrawing(st, catalog, shown, route?.put?.keys ?: emptySet(), onIn = { out = false }, onOut = { out = true }) }
    @Composable
    fun Sizes() {
        // how many places a line has is told only where there are two sizes of one to tell apart
        if (Preset.SERIAL in st.rowChoices && !waiting && (st.rows == Preset.SERIAL || st.rows == Preset.PARALLEL && st.blocks.none { it.row == 1 }))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(st.rows == Preset.PARALLEL, { onLines(Lines.ONE) }, { Text(stringResource(R.string.lines_one_8)) })
                FilterChip(st.rows == Preset.SERIAL, { onLines(Lines.LONG) }, { Text(stringResource(R.string.lines_long)) })
            }
    }
    val upper = stringResource(R.string.route_line, "A"); val lower = stringResource(R.string.route_line, "B"); val both = stringResource(R.string.route_line_both)
    val one = stringResource(R.string.route_line_one)
    @Composable
    fun Ins(show: Wiring) = Column(verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else if (standing) 12.dp else 8.dp)) {
        @Composable
        fun Jacks(letter: String?, colour: Color, line: String, from: LineIn, to: (LineIn) -> Wiring) = JackRow(letter, colour, line, standing, 3, wide) { wide ->
            for (j in JackIn.entries) JackPair(when (j) { JackIn.MAIN -> "Main"; JackIn.RETURN -> "Return"; JackIn.USB -> "USB" }, if (j == JackIn.USB) listOf("5", "6") else listOf("L", "R"),
                from.side.takeIf { from.jack == j }, colour, stringResource(R.string.route_in_of, line), { s -> why(to(LineIn(j, s))) }, { said = it }, wide, tight) { s -> pick(to(LineIn(j, s))) }
        }
        val real = w ?: show; val b = show.b
        if (b == null) Jacks(null, BOTH_PATHS, one, show.a.from) { real.intoBoth(it) }
        else if (show.shape == Shape.JOINED || show.shape == Shape.TWO_OUT) Jacks("A+B", BOTH_PATHS, both, show.a.from) { real.intoBoth(it) }
        else {
            Jacks("A", PATH_A, upper, show.a.from) { real.into(false, it) }
            Jacks("B", PATH_B, lower, b.from) { if (real.b == null && it.jack == JackIn.RETURN) real.returnFor(it.side) else real.into(true, it) }
        }
    }
    @Composable
    fun Outs(show: Wiring) = Column(verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else if (standing) 12.dp else 8.dp)) {
        @Composable
        fun Jacks(letter: String?, colour: Color, line: String, end: LineOut, to: (LineOut) -> Wiring) = JackRow(letter, colour, line, standing, 2, wide) { wide ->
            for (j in JackOut.entries) JackPair(if (j == JackOut.MAIN) "Main" else "Send", listOf("L", "R"), end.side.takeIf { end.jack == j }, colour,
                stringResource(R.string.route_out_of, line), { s -> why(to(LineOut(j, s))) }, { said = it }, wide, tight,
                // a path cannot go to USB alone: a computer hears what the jacks do
                under = if (j == JackOut.MAIN) "USB 1/2" else "USB 3/4") { s -> pick(to(LineOut(j, s))) }
        }
        val real = w ?: show; val b = show.b
        if (b == null) Jacks(null, BOTH_PATHS, one, show.a.to) { real.out(false, it) }
        else if (show.shape == Shape.JOINED || show.shape == Shape.TWO_IN) Jacks("A+B", BOTH_PATHS, both, show.a.to) { real.out(false, it).out(true, it) }
        else {
            Jacks("A", PATH_A, upper, show.a.to) { real.out(false, it) }
            Jacks("B", PATH_B, lower, b.to) { real.out(true, it) }
        }
    }
    @Composable
    fun Card(title: Int, modifier: Modifier, content: @Composable () -> Unit) = Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
    @Composable
    fun Told() = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (route != null && !waiting) for ((cell, what) in route.put) Note(st, cell, what, catalog)
        // why something cannot be stands in its place, where no rolling hides it
        if (said == null) Bar { when {
            waiting -> Text(wait, fontWeight = FontWeight.Bold)
            st.rows == Preset.SERIAL -> Text(stringResource(R.string.lines_long_ends))
            w != null -> Sentence(st, w, route)
            route?.custom != null -> Text(stringResource(R.string.route_custom) + ". " + stringResource(customText(route.custom)))
        } }
    }
    @Composable
    fun No() { said?.let { Bar { Text(it, fontWeight = FontWeight.Bold) } } }
    @Composable
    fun Tabs() = Row(Modifier.fillMaxWidth()) {
        for ((o, name) in listOf(false to R.string.route_in, true to R.string.route_out)) Column(Modifier.weight(1f).heightIn(min = 48.dp).selectable(out == o, role = Role.Tab) { out = o }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            Text(stringResource(name), Modifier.padding(vertical = 8.dp).alpha(if (out == o) 1f else 0.75f), fontWeight = if (out == o) FontWeight.Bold else FontWeight.Normal)
            Box(Modifier.fillMaxWidth().height(3.dp).background(if (out == o) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest))
        }
    }
    val gap = Arrangement.spacedBy(if (window.height < 900.dp) 8.dp else 12.dp)
    val jacks = shown?.takeIf { st.rows == Preset.PARALLEL }
    @Composable
    fun Close() = DialogTitle("", onDismiss)
    // the way out is on the title, and beside the tabs lying down, where there is no room for a title
    val title: (@Composable () -> Unit)? = if (lying) null else { { DialogTitle(stringResource(R.string.routing), onDismiss) } }
    if (standing) return WholeWindow(onDismiss, narrow = window.width < 344.dp, title!!) {
        Strip(small = true); Picture()
        if (jacks != null) Tabs()
        Column(Modifier.weight(1f, fill = false).rolling(MaterialTheme.colorScheme.surface), verticalArrangement = gap) {
            Sizes()
            if (jacks != null) { if (out) Outs(jacks) else Ins(jacks) }
            Told()
        }
        No()
    }
    @Composable
    fun Both() = Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = gap) {
        Card(R.string.route_in, Modifier.weight(1.4f).fillMaxHeight()) { Ins(jacks!!) }
        Card(R.string.route_out, Modifier.weight(1f).fillMaxHeight()) { Outs(jacks!!) }
    }
    if (low && route != null) return WholeWindow(onDismiss, narrow = false, { Row(verticalAlignment = Alignment.CenterVertically) { title!!(); Box(Modifier.weight(1f)) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { Strip(small = true) } } } }) {
        Picture()
        // what is said of it stands beside the jacks: under them it would be out of sight
        Row(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (jacks != null) Row(Modifier.rolling(MaterialTheme.colorScheme.surface).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(R.string.route_in, Modifier.fillMaxHeight()) { Ins(jacks) }
                Card(R.string.route_out, Modifier.fillMaxHeight()) { Outs(jacks) }
            }
            Column(Modifier.weight(1f).rolling(MaterialTheme.colorScheme.surface), verticalArrangement = Arrangement.spacedBy(8.dp)) { Sizes(); Told(); No() }
        }
    }
    AppDialog(onDismissRequest = onDismiss, title = title, widest = 1200.dp,
        confirmButton = { if (lying && route == null) Close() },
        text = {
            when {
                route == null -> {}
                lying -> Row(horizontalArrangement = gap) {
                    Column(Modifier.weight(0.8f), verticalArrangement = Arrangement.spacedBy(8.dp)) { Column(Modifier.weight(1f, fill = false).rolling(), verticalArrangement = Arrangement.spacedBy(8.dp)) { Strip(small = true); Picture(); Sizes(); Told() }; No() }
                    if (jacks == null) Close() else Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.CenterVertically) { Close(); Box(Modifier.weight(1f)) { Tabs() } }; Column(Modifier.rolling().padding(top = 4.dp)) { if (out) Outs(jacks) else Ins(jacks) } }
                }
                window.width < 840.dp -> Column(verticalArrangement = gap) {
                    Strip(small = true); Picture()
                    if (jacks != null) Tabs()
                    Column(Modifier.weight(1f, fill = false).rolling(), verticalArrangement = gap) {
                        Sizes()
                        if (jacks != null) { if (out) Outs(jacks) else Ins(jacks) }
                        Told()
                    }
                    No()
                }
                else -> Column(verticalArrangement = gap) {
                    Strip(small = false); Picture()
                    Column(Modifier.weight(1f, fill = false).rolling(), verticalArrangement = gap) {
                        Sizes()
                        if (jacks != null) Both()
                        Told()
                    }
                    No()
                }
            }
        })
}

/** A window as large as the phone's screen, with little of it left free at the sides. */
@Composable
private fun WholeWindow(onDismiss: () -> Unit, narrow: Boolean, title: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    CoversScreen()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(horizontal = if (narrow) 8.dp else 12.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp)) { ProvideTextStyle(MaterialTheme.typography.titleLarge, title) }
                ProvideTextStyle(MaterialTheme.typography.bodyMedium) { content() }
            }
        }
    }
}

@Composable
private fun Bar(content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 14.dp, vertical = 10.dp)) { content() }

/** The five shapes, each a drawing and its name. [onTap] is given what to say of one that cannot be. */
@Composable
private fun Shapes(st: UiState, shown: Wiring?, small: Boolean, onTap: (Shape, String) -> Unit) {
    val parallel = st.rows == Preset.PARALLEL
    val now = if (st.rows == Preset.SERIAL) Shape.ONE else if (parallel) st.wish ?: shown?.shape else null
    val custom = st.route?.custom?.let { stringResource(R.string.route_custom) + ". " + stringResource(customText(it)) }.orEmpty()
    val takeB = stringResource(R.string.lines_take_b)
    val onB = st.blocks.any { it.row == 1 }
    val names = mapOf(Shape.ONE to R.string.shape_one, Shape.JOINED to R.string.shape_joined, Shape.TWO_OUT to R.string.shape_two_out, Shape.TWO_IN to R.string.shape_two_in, Shape.APART to R.string.shape_apart)
    val ink = MaterialTheme.colorScheme.onSurfaceVariant; val dot = MaterialTheme.colorScheme.primary; val plain = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 10.dp)) {
        for (shape in Shape.entries) {
            val on = shape == now
            val not = parallel && !on && (shown == null || onB && (shape == Shape.ONE || shown.shaped(shape)?.let { st.route?.blocked(it) } != null))
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                .then(if (on) Modifier.border(1.5.dp, dot, RoundedCornerShape(14.dp)) else Modifier)
                .selectable(on, role = Role.RadioButton) { if (!on) onTap(shape, if (shown == null && parallel) custom else takeB) }
                .alpha(if (not) 0.45f else 1f).padding(horizontal = 2.dp, vertical = if (small) 6.dp else 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Canvas(Modifier.size(if (small) 44.dp else 84.dp, if (small) 22.dp else 34.dp)) {
                    val r = if (small) 2.5.dp.toPx() else 4.dp.toPx(); val e = size.width - r; val up = r + 1; val low = size.height - r - 1; val mid = size.height / 2
                    val s = size.width * 0.3f; val m = size.width * 0.7f
                    fun go(p: List<Offset>) = drawPath(Path().apply { moveTo(p[0].x, p[0].y); p.drop(1).forEach { lineTo(it.x, it.y) } }, ink, style = Stroke(if (small) 1.5.dp.toPx() else 2.dp.toPx()))
                    val twoIn = shape == Shape.TWO_IN || shape == Shape.APART; val twoOut = shape == Shape.TWO_OUT || shape == Shape.APART
                    if (shape == Shape.ONE) go(listOf(Offset(r, mid), Offset(e, mid))) else for (y in listOf(up, low))
                        go((if (twoIn) listOf(Offset(r, y)) else listOf(Offset(r, mid), Offset(s, mid), Offset(s, y))) + if (twoOut) listOf(Offset(e, y)) else listOf(Offset(m, y), Offset(m, mid), Offset(e, mid)))
                    for (y in if (twoIn) listOf(up, low) else listOf(mid)) drawCircle(plain, r, Offset(r, y))
                    for (y in if (twoOut) listOf(up, low) else listOf(mid)) drawCircle(dot, r, Offset(e, y))
                }
                Text(stringResource(names.getValue(shape)), fontSize = if (small) 10.sp else 13.sp, lineHeight = if (small) 12.sp else 16.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * One path's pairs of jacks after its letter; two pairs a line where three do not fit, never smaller ones. On a phone standing the
 * letter goes above them, and [most] pairs share the whole width: what both paths of a side have is in sight at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JackRow(letter: String?, colour: Color, line: String, standing: Boolean, most: Int, width: Dp, pairs: @Composable (Dp) -> Unit) {
    if (!standing) return Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (letter != null) PathLetter(letter, colour)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { pairs(width) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (letter != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PathLetter(letter, colour); Text(line.replaceFirstChar { it.titlecase() }, fontWeight = FontWeight.Bold)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = if (maxWidth < 320.dp) 4.dp else 8.dp
            val each = (maxWidth - gap * (most - 1)) / most
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { pairs(each) }
        }
    }
}

/**
 * Two jacks of the unit under their name, the lit ones filled. A jack of the lit pair is turned on or off, the last one stays;
 * one of another pair takes the path there with that side alone; the name takes both.
 */
@Composable
private fun JackPair(name: String, sides: List<String>, lit: Side?, colour: Color, /** "input of line A" */ of: String, why: (Side) -> String?, last: (String) -> Unit, width: Dp, tight: Boolean, /** what else carries the same sound */ under: String? = null, onSide: (Side) -> Unit) {
    val rail = MaterialTheme.colorScheme.outline
    val dead = lit == null && Side.entries.all { why(it) != null }
    val one = stringResource(R.string.route_last_jack); val yes = stringResource(R.string.route_jack_on); val no = stringResource(R.string.route_jack_off); val cannot = stringResource(R.string.route_jack_not)
    val taking = stringResource(R.string.route_jack_both, "$name ${sides[0]}/${sides[1]}", of)
    Column(Modifier.width(width).clip(RoundedCornerShape(12.dp)).background(if (lit != null) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLowest)
        .border(1.5.dp, if (lit != null) colour else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).alpha(if (dead) 0.4f else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = taking; if (under != null) stateDescription = under }.clickable(role = Role.Button) { onSide(Side.BOTH) }, contentAlignment = Alignment.Center) {
            Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
                val ink = if (lit != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                Text(name, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = ink)
                if (under != null) Text(under, fontSize = 11.sp, lineHeight = 14.sp, color = ink)
            }
        }
        val jack = minOf(54.dp, width / 2)
        Row(horizontalArrangement = Arrangement.spacedBy(((width - 112.dp) / 3).coerceAtLeast(0.dp))) {
            for ((side, label) in listOf(Side.LEFT to sides[0], Side.RIGHT to sides[1])) {
                val on = lit == side || lit == Side.BOTH
                // what a tap comes to: this one off or on again in the lit pair, this one alone in another
                val to = when { lit == null -> side; lit == Side.BOTH -> if (side == Side.LEFT) Side.RIGHT else Side.LEFT; on -> null; else -> Side.BOTH }
                val not = to != null && why(to) != null
                Column(Modifier.size(jack, if (tight) 62.dp else 66.dp).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = "$name $label, $of"; stateDescription = if (on) yes else if (not) cannot else no }
                    .toggleable(on, role = Role.Checkbox) { if (to == null) last(one) else onSide(to) }.alpha(if (not && !on && !dead) 0.4f else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.padding(top = 2.dp).size(42.dp)) {
                        val ring = if (on) colour else rail
                        if (on) drawCircle(colour.copy(alpha = 0.3f), size.width * 0.43f)
                        drawCircle(ring, size.width * 0.45f, style = Stroke(3.dp.toPx()))
                        // the filled centre tells it without the colour
                        if (on) drawCircle(colour, size.width * 0.25f) else { drawCircle(Color.Black, size.width * 0.23f); drawCircle(ring, size.width * 0.23f, style = Stroke(1.5.dp.toPx())) }
                    }
                    Text(label, Modifier.clearAndSetSemantics { }, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** One block that is there for the routing: which, where, what for and what it takes. */
@Composable
private fun Note(st: UiState, cell: Int, what: For, catalog: Catalog) {
    val block = st.blocks.firstOrNull { it.cell == cell } ?: return
    val m = catalog.named(block.model) ?: return
    val text = stringResource(when (what) { For.SEND -> R.string.route_put_send; For.SIDE -> R.string.route_put_side; For.CROSS -> R.string.route_put_cross; For.RETURN -> R.string.route_put_return }, m.name, if (cell > 10) "B" else "A")
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(8.dp)).background(PUT.copy(alpha = 0.14f))) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(PUT))
        Text(text + " " + stringResource(R.string.route_put_cost, dspShare(m.cost)), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** What the split does to the sound when it is no Y, in words; a crossover's own frequency with it. */
@Composable
private fun partingText(st: UiState, parting: Parting): String {
    val v = st.split?.values ?: emptyList()
    return when (parting) {
        Parting.CROSSOVER -> stringResource(if ((v.getOrNull(1) as? Mp.Bool)?.value == true) R.string.route_part_lows else R.string.route_part_highs, "%.0f Hz".format(java.util.Locale.ROOT, (v.getOrNull(0) as? Mp.F32)?.value ?: 0f))
        Parting.AB -> stringResource(R.string.route_part_ab)
        Parting.DYNAMIC -> stringResource(R.string.route_part_dynamic)
        else -> stringResource(R.string.route_part_own)
    }
}
private fun partingName(st: UiState) = when (st.route?.wiring?.split) { Parting.CROSSOVER -> "Crossover"; Parting.AB -> "A/B"; Parting.DYNAMIC -> "Dynamic"; else -> "Y" }

/** What goes where, by the jacks' names alone: nobody here knows what is plugged in. */
@Composable
private fun Sentence(st: UiState, w: Wiring, route: RouteState) {
    val phones = (st.settings[PHONES_MONITOR] as? Mp.Int)?.value
    val said = buildList {
        val a = inName(w.a.from); val outA = outName(w.a.to); val b = w.b?.let { inName(it.from) }.orEmpty(); val outB = w.b?.let { outName(it.to) }.orEmpty()
        when (w.shape) {
            Shape.ONE -> add(stringResource(R.string.route_say_one, a, outA))
            Shape.JOINED, Shape.TWO_OUT -> {
                add(if (w.split == Parting.SIDES) stringResource(R.string.route_say_same, a) else stringResource(R.string.route_say_part, a, partingText(st, w.split)))
                add(if (w.shape == Shape.JOINED) stringResource(R.string.route_say_joined, outA) else stringResource(R.string.route_say_apart, outA, outB))
            }
            Shape.TWO_IN -> { add(stringResource(R.string.route_say_two_in, a, b)); add(stringResource(R.string.route_say_joined, outA)) }
            Shape.APART -> { add(stringResource(R.string.route_say_line, "A", a, outA)); add(stringResource(R.string.route_say_line, "B", b, outB)) }
        }
        if (route.lateSplit && w.b?.from == w.a.from && w.split == Parting.SIDES) add(stringResource(R.string.route_say_late))
        for ((i, h) in route.heard.withIndex()) if (h != null) add(stringResource(if (h == Heard.NOTHING) R.string.route_say_silent else R.string.route_say_side, if (w.b == null) stringResource(R.string.route_line_one) else stringResource(R.string.route_line, if (i == 0) "A" else "B")))
        if (phones == 1L) add(stringResource(R.string.route_phones_main))
        if (phones == 2L) add(stringResource(R.string.route_phones_send))
    }
    Column {
        Text(said.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } })
        if (eachOnOneSide(w)) Text(stringResource(R.string.route_cables), Modifier.padding(top = 4.dp).alpha(0.8f), style = MaterialTheme.typography.bodySmall)
    }
}

/** The jacks as the unit names them. */
internal fun inName(l: LineIn) = when (l.jack) {
    JackIn.USB -> when (l.side) { Side.BOTH -> "USB 5/6"; Side.LEFT -> "USB 5"; Side.RIGHT -> "USB 6" }
    else -> (if (l.jack == JackIn.MAIN) "Main " else "Return ") + sideName(l.side)
}
internal fun outName(l: LineOut) = (if (l.jack == JackOut.MAIN) "Main " else "Send ") + sideName(l.side)
private fun sideName(s: Side) = when (s) { Side.BOTH -> "L/R"; Side.LEFT -> "L"; Side.RIGHT -> "R" }

internal fun blockedText(why: Blocked) = when (why) {
    Blocked.NO_B -> R.string.route_no_block_b
    Blocked.SAME_INPUT -> R.string.route_same_input
    Blocked.AFTER_MIXER -> R.string.route_after_mixer
    Blocked.BEFORE_SPLIT -> R.string.route_before_split
    Blocked.SEND_TAKEN -> R.string.route_send_taken
    Blocked.NOT_OURS -> R.string.route_not_ours
    Blocked.NOT_MEASURED -> R.string.route_not_measured
    Blocked.JACK_USED -> R.string.route_jack_used
    Blocked.SEND_USED -> R.string.route_send_used
    Blocked.A_ON_RETURN -> R.string.route_a_on_return
    Blocked.NO_ROOM -> R.string.route_no_room
    Blocked.FULL -> R.string.route_full
    Blocked.NO_DSP -> R.string.route_no_dsp
}

private fun customText(why: Custom) = when (why) {
    Custom.ROWS -> R.string.route_custom_rows
    Custom.OUTPUT -> R.string.route_custom_output
    Custom.INPUT -> R.string.route_custom_input
    Custom.PAN -> R.string.route_custom_pan
    Custom.ASSIGNED -> R.string.route_custom_assigned
    Custom.SPLIT -> R.string.route_custom_split
    Custom.MIXER -> R.string.route_custom_mixer
    Custom.RETURN -> R.string.route_custom_return
}
