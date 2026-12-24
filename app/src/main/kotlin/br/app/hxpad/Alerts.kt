package br.app.hxpad

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What a message is about, which its mark and its colour tell before it is read. */
enum class Tone(val colour: Color) { PROBLEM(Color(0xFFFFB74D)), DONE(Color(0xFF7BD88F)), INFO(Color(0xFF9ECBFF)) }

/**
 * A message of the app, taken apart to be laid out. The texts carry their own shape, so that a translation is still one text:
 * a blank line parts the sections; the first section, when others follow or when it opens with a mark, is the title; "! " before
 * it says something did not happen and "✓ " that it did; a line opening with "• " is an item of a list and one with "→ " is
 * what the reader can do about it. Further down, "! " opens a line that must not be missed.
 */
class Said(val tone: Tone, val title: String, val lines: List<Line>) {
    enum class Kind { TEXT, HEAD, ITEM, TODO }
    /** [first]: it opens a section, and stands a little apart from what is above it. */
    data class Line(val kind: Kind, val text: String, val first: Boolean)

    /**
     * Something that went well and is told in a line or two: there is nothing to decide about it, so it passes by itself. A problem,
     * a list or an account of what was done stays until it is read. Null for those.
     */
    val passing: String? get() = if (tone != Tone.DONE || lines.size > 1 || lines.any { it.kind == Kind.ITEM || it.kind == Kind.HEAD }) null
        else (listOf(title) + lines.map { it.text }).joinToString(". ") { it.removeSuffix(".") } + if (lines.isEmpty()) "" else "."

    companion object {
        fun of(text: String): Said {
            val sections = text.trim().split("\n\n").map { it.trim() }.filter { it.isNotEmpty() }
            val head = sections.firstOrNull().orEmpty()
            val tone = when { head.startsWith("! ") -> Tone.PROBLEM; head.startsWith("✓ ") -> Tone.DONE; else -> Tone.INFO }
            val titled = tone != Tone.INFO
            return Said(tone, if (titled) plain(head) else "", lines(if (titled) sections.drop(1) else sections))
        }

        private fun plain(s: String) = s.removePrefix("! ").removePrefix("✓ ")

        private fun lines(sections: List<String>) = sections.flatMap { section ->
            val all = section.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            all.mapIndexed { i, l ->
                when {
                    l.startsWith("• ") -> Line(Kind.ITEM, l.drop(2), i == 0)
                    l.startsWith("→ ") -> Line(Kind.TODO, l.drop(2), i == 0)
                    // a message told inside another ("It did not work": the reason, a whole message itself) keeps its title as a heading
                    l.startsWith("! ") || l.startsWith("✓ ") || (l.endsWith(":") && all.getOrNull(i + 1)?.startsWith("• ") == true) -> Line(Kind.HEAD, plain(l), i == 0)
                    else -> Line(Kind.TEXT, l.replaceFirstChar { it.uppercase() }, i == 0)
                }
            }
        }
    }
}

/** The sections of a message under its title. */
@Composable
fun SaidBody(said: Said, modifier: Modifier = Modifier) = Column(modifier) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val body = MaterialTheme.typography.bodyMedium
    said.lines.forEachIndexed { i, l ->
        val gap = Modifier.padding(top = if (i == 0) 0.dp else if (l.first) 12.dp else 4.dp)
        when (l.kind) {
            Said.Kind.TEXT -> Text(l.text, gap, color = soft, style = body)
            Said.Kind.HEAD -> Text(l.text, gap, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
            Said.Kind.ITEM -> Row(gap) {
                Text("•", Modifier.padding(end = 10.dp), color = soft, style = body)
                Text(l.text, Modifier.weight(1f), color = soft, style = body)
            }
            Said.Kind.TODO -> Column(gap.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(stringResource(R.string.alert_todo), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(l.text, Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.onSurface, style = body)
            }
        }
    }
}

/** The mark of a message: "!", a tick or an "i" in a circle of its colour. */
@Composable
fun ToneMark(tone: Tone, modifier: Modifier = Modifier) = Box(modifier.size(36.dp).clip(CircleShape).background(tone.colour.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
    Canvas(Modifier.size(18.dp)) {
        val u = size.minDimension
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) = drawLine(tone.colour, Offset(x0 * u, y0 * u), Offset(x1 * u, y1 * u), strokeWidth = u * 0.14f, cap = StrokeCap.Round)
        when (tone) {
            Tone.PROBLEM -> { line(0.5f, 0.1f, 0.5f, 0.6f); drawCircle(tone.colour, u * 0.09f, Offset(0.5f * u, 0.88f * u)) }
            Tone.DONE -> { line(0.12f, 0.52f, 0.4f, 0.8f); line(0.4f, 0.8f, 0.9f, 0.22f) }
            Tone.INFO -> { drawCircle(tone.colour, u * 0.09f, Offset(0.5f * u, 0.12f * u)); line(0.5f, 0.4f, 0.5f, 0.9f) }
        }
    }
}

/** A warning that is part of a screen: read before going on, and not closed. */
@Composable
fun StandingAlert(text: String, modifier: Modifier = Modifier) {
    val said = Said.of(text)
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(said.tone.colour.copy(alpha = 0.08f)).border(1.dp, said.tone.colour.copy(alpha = 0.35f), shape).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ToneMark(said.tone)
            Text(said.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
        SaidBody(said, Modifier.padding(top = 10.dp))
    }
}

/** What went wrong with the last thing asked, as a card: what happened, why, and what to do. */
@Composable
fun AlertCard(text: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    // a bare reason ("it did not answer in time") goes under a title of its own
    val said = Said.of(text).let { if (it.title.isNotEmpty()) it else Said(Tone.PROBLEM, stringResource(R.string.alert_failed), it.lines) }
    val shape = RoundedCornerShape(20.dp)
    Surface(modifier.fillMaxWidth().border(1.dp, said.tone.colour.copy(alpha = 0.35f), shape).semantics { liveRegion = LiveRegionMode.Polite }, shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
        Column(Modifier.padding(start = 18.dp, top = 10.dp, end = 18.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ToneMark(said.tone)
                Text(said.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                val close = stringResource(R.string.alert_close)
                val cross = MaterialTheme.colorScheme.onSurfaceVariant
                Box(Modifier.offset(x = 12.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = close }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(14.dp)) {
                        drawLine(cross, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                        drawLine(cross, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
            // under the mark as well, not beside it: on a phone the lines need the whole card
            if (said.lines.isNotEmpty()) SaidBody(said, Modifier.padding(top = 8.dp).weight(1f, fill = false).rolling(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
    }
}

/** The card over the foot of whatever screen is up: nothing under the player's fingers moves when it comes or goes. */
@Composable
fun MessageOver(message: String, onClose: () -> Unit) {
    var last by remember { mutableStateOf(message) }       // what it says while it leaves
    if (message.isNotEmpty()) last = message
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(message.isNotEmpty(), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
            AlertCard(last, onClose, Modifier.widthIn(max = 560.dp).heightIn(max = 420.dp))
        }
    }
}

/** What the app has to say, to be read and closed; it rolls when it is long (a restore's list of what did not come). */
@Composable
internal fun NoticeDialog(text: String, onClose: () -> Unit) {
    val said = Said.of(text)
    AppDialog(onDismissRequest = onClose,
        title = if (said.title.isEmpty()) null else ({
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ToneMark(said.tone)
                Text(said.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge)
            }
        }),
        text = if (said.lines.isEmpty()) null else ({ SaidBody(said, Modifier.rolling()) }),
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(stringResource(R.string.ok)) } })
}
