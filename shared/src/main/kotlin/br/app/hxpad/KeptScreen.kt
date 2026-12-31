package br.app.hxpad

import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.stringResource
import java.text.DateFormat
import java.util.Date

/** One line of the list: a copy, or what a restore of a whole backup wrote over, told as one until it is opened. */
private sealed class Line(val key: String) {
    class One(val copy: Kept.Copy, val inGroup: Boolean) : Line(copy.file.name)
    class Group(val id: String, val copies: List<Kept.Copy>) : Line("group $id")
}

private fun lines(all: List<Kept.Copy>, open: Set<String>): List<Line> {
    val out = ArrayList<Line>()
    val told = HashSet<String>()
    for (c in all) {
        val id = c.group
        if (id == null) out += Line.One(c, false)
        else if (told.add(id)) {
            val of = all.filter { it.group == id }.sortedWith(compareBy({ it.ir }, { it.at }))
            out += Line.Group(id, of)
            if (id in open) out += of.map { Line.One(it, true) }
        }
    }
    return out
}

private fun whenIs(time: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))

@Composable
private fun what(c: Kept.Copy) = when (c.kind) {
    Kept.IR -> stringResource(R.string.kept_ir, c.at)
    Kept.EDITS -> stringResource(R.string.kept_edits, "%03d".format(c.at))
    else -> stringResource(R.string.kept_preset, "%03d".format(c.at))
}

/**
 * What HXpad kept of what was replaced or erased from this device ([Kept]): listed newest first, put back into the unit, or
 * deleted by the person's own word. The same on a phone, a tablet and a computer.
 */
@Composable
internal fun KeptScreen(st: UiState, model: HxViewModel, onClose: () -> Unit) {
    // the folder is read off the screen's thread; null until it was
    val read by produceState<List<Kept.Copy>?>(null, st.keptChanged, st.puttingBack, st.demo) { value = withContext(Dispatchers.IO) { model.keptCopies() } }
    val all = read.orEmpty()
    var open by remember { mutableStateOf(emptySet<String>()) }
    var picked by remember { mutableStateOf<Kept.Copy?>(null) }
    var deleting by remember { mutableStateOf<List<Kept.Copy>?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(stringResource(R.string.kept_title), onClose) {
            TextButton(onClick = { deleting = all }, enabled = all.isNotEmpty() && !st.puttingBack, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.kept_delete_all)) }
        }
        HorizontalDivider()
        if (st.puttingBack) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(R.string.kept_only_here), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.kept_about, Kept.MOST), Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (read == null) Unit
        else if (all.isEmpty()) Text(stringResource(R.string.kept_none), Modifier.padding(16.dp))
        else LazyColumn(Modifier.weight(1f)) {
            items(lines(all, open), key = { it.key }) { line ->
                when (line) {
                    is Line.Group -> Entry(stringResource(if (line.id.startsWith(Equalizer.VOLUMES)) R.string.kept_group_volumes else R.string.kept_group), stringResource(R.string.kept_group_holds, line.copies.size, whenIs(line.copies.maxOf { it.time })) +
                        (if (line.id in open) "  ▴" else "  ▾"), false, onClick = { open = if (line.id in open) open - line.id else open + line.id }, onPutBack = null, still = !st.puttingBack, onDelete = { deleting = line.copies })
                    is Line.One -> Entry(line.copy.name, what(line.copy) + " · " + whenIs(line.copy.time), line.inGroup,
                        onClick = { if (!st.puttingBack) picked = line.copy }, onPutBack = { if (!st.puttingBack) picked = line.copy }, still = !st.puttingBack, onDelete = { deleting = listOf(line.copy) })
                }
                HorizontalDivider()
            }
        }
    }
    picked?.let { copy -> PutBack(st, model, copy, onClose = { picked = null }) }
    deleting?.let { copies ->
        AppDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.kept_delete_title)) },
            text = { Text(if (copies.size == 1) stringResource(R.string.kept_delete_one, copies[0].name) else stringResource(R.string.kept_delete_many, copies.size)) },
            confirmButton = { TextButton(onClick = { model.deleteKept(copies); deleting = null }) { Text(stringResource(R.string.kept_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** A copy, with the way back for it. Deleting it has no way back: it is in red and stands away from that, at the other end of its line on a phone. */
@Composable
private fun Entry(name: String, about: String, indented: Boolean, onClick: () -> Unit, onPutBack: (() -> Unit)?, /** no copy is on its way back */ still: Boolean, onDelete: () -> Unit) {
    val narrow = windowClass().compactWidth
    @Composable
    fun Told(modifier: Modifier) = Column(modifier) {
        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    @Composable
    fun Back() { onPutBack?.let { TextButton(onClick = it) { Text(stringResource(R.string.kept_put_back)) } } }
    @Composable
    fun Delete() = TextButton(onClick = onDelete, enabled = still, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.kept_delete)) }
    val line = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = if (indented) 32.dp else 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
    if (narrow) Column(line) {
        Told(Modifier.fillMaxWidth())
        // the button's own margin is let out, so its word stands under the name
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.offset(x = (-12).dp)) { Back() }; Spacer(Modifier.weight(1f)); Delete() }
    } else Row(line, verticalAlignment = Alignment.CenterVertically) { Told(Modifier.weight(1f)); Back(); Spacer(Modifier.width(40.dp)); Delete() }
}

/** Where a copy goes: its own place suggested, what is there now said, and that it is kept in turn. */
@Composable
private fun PutBack(st: UiState, model: HxViewModel, copy: Kept.Copy, onClose: () -> Unit) {
    var to by remember(copy) { mutableStateOf(copy.at.toString()) }
    LaunchedEffect(copy) { if (copy.ir) model.loadIrs() }
    val n = to.toIntOrNull()
    val connected = st.link == Link.Connected
    val valid = connected && n != null && if (copy.ir) n in 1..HxViewModel.IR_SLOTS else n in st.names.indices
    val there = n?.let { if (copy.ir) st.irs.firstOrNull { ir -> ir.slot == it - 1 }?.name else st.names.getOrNull(it)?.takeIf { name -> name.isNotBlank() && name.trim() != br.app.hxpad.core.HxbRestore.NEW } }
    AppDialog(onDismissRequest = onClose,
        title = { Text(copy.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(what(copy) + " · " + whenIs(copy.time), style = MaterialTheme.typography.bodySmall)
                if (!connected) Text(stringResource(R.string.kept_connect))
                else {
                    OutlinedTextField(to, { to = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(), label = { Text(stringResource(if (copy.ir) R.string.kept_to_slot else R.string.slot_short)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    if (valid) Text(if (there == null) stringResource(R.string.kept_there_nothing) else stringResource(R.string.kept_there, there),
                        color = if (there == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    if (!copy.ir && st.modified) Text(stringResource(R.string.kept_unsaved))
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { model.putBack(copy, n!!); onClose() }) { Text(stringResource(R.string.kept_put_back)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } })
}
