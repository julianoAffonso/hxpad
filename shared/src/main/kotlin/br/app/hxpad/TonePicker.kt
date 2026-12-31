package br.app.hxpad

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Session
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.painterResource
import br.app.hxpad.platform.TAKES_LINKS
import br.app.hxpad.platform.stringResource
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The window an IR's or a capture's slot opens: what the unit holds on one side, TONE3000 on the other. TONE3000's side is shown
 * as its API's rules ask (tone3000.com/api): its whole logo, unaltered, over its lists; each tone with its maker; a way to the
 * whole catalogue. It needs the internet, and says so when there is none; the unit's side does not.
 */
@Composable
internal fun TonePicker(st: UiState, model: HxViewModel, kind: String, now: Int, onPick: (Session.Ir) -> Unit, onMore: (Session.Ir) -> Unit, onFile: () -> Unit,
                        onClose: () -> Unit, onSite: () -> Unit = {}, tones: Boolean = model.tone3000.available, online: Boolean = rememberOnline().value, first: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(first) }
    val low = windowClass().compactHeight
    AppDialog(onDismissRequest = onClose,
        // lying down, a phone has no height to spare for it
        title = if (low && tones) null else ({ DialogTitle(stringResource(if (kind == "nam") R.string.captures else R.string.irs), onClose) }),
        text = {
            Column(Modifier.rolling()) {
                if (tones) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (low) DialogTitle("", onClose)
                    PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent, modifier = Modifier.weight(1f)) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.tab_unit)) })
                    Tab(tab == 1, { tab = 1 }, text = { Text("TONE3000") })
                    }
                }
                // what is happening is said on both sides
                if (st.importing.isNotEmpty()) {
                    Text(stringResource(R.string.importing, st.importing), Modifier.padding(top = 12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                if (st.irArrived.isNotEmpty()) Text(st.irArrived, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                if (st.message.isNotEmpty()) AlertCard(st.message, model::clearMessage, Modifier.padding(top = 10.dp))
                if (tab == 1 && tones) ToneSide(st, model, kind, online, onSite, if (low) 190.dp else 340.dp)
                else UnitSide(st, kind, now, onPick, onMore, onFile, if (low) 170.dp else 360.dp)
            }
        },
        confirmButton = {})
}

@Composable
private fun UnitSide(st: UiState, kind: String, now: Int, onPick: (Session.Ir) -> Unit, onMore: (Session.Ir) -> Unit, onFile: () -> Unit, height: Dp) {
    if (st.irs.isEmpty() && st.importing.isEmpty()) Text(stringResource(R.string.no_irs), Modifier.padding(vertical = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(max = height), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(st.irs, key = { it.slot }) { ir ->
            val here = ir.slot + 1 == now
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (here) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .rightClick { onMore(ir) }.combinedClickable(onClick = { onPick(ir) }, onLongClick = { onMore(ir) }).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${ir.slot + 1}", Modifier.padding(end = 14.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(ir.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val more = stringResource(R.string.ir_more, ir.slot + 1)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = more) { onMore(ir) }, contentAlignment = Alignment.Center) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
            }
        }
    }
    OutlinedButton(enabled = st.importing.isEmpty(), onClick = onFile, modifier = Modifier.padding(top = 10.dp)) { Text(stringResource(if (kind == "nam") R.string.import_nam else R.string.import_wav)) }
}

@Composable
private fun ToneSide(st: UiState, model: HxViewModel, kind: String, online: Boolean, onSite: () -> Unit, height: Dp) {
    var anyway by remember { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text("Powered by", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Image(painterResource(R.drawable.tone3000_logo), "TONE3000", Modifier.padding(top = 3.dp).height(24.dp), contentScale = ContentScale.Fit)
        }
        Spacer(Modifier.weight(1f))
        if (st.toneSigned) TextButton(onClick = { model.toneSignOut() }) { Text(stringResource(R.string.tone_sign_out)) }
    }
    if (!online && !anyway) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)) {
            Text(stringResource(R.string.no_internet), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.no_internet_how), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Android's own word on it may be wrong (a network that blocks its test)
            TextButton(onClick = { anyway = true }) { Text(stringResource(R.string.try_anyway)) }
        }
        return
    }
    LaunchedEffect(online, st.toneSigned) { if (st.toneSigned && st.toneMine.isEmpty() && st.toneFound == null) model.toneOpen(kind) }
    when {
        st.toneCode.isNotEmpty() -> Pairing(st.toneCode, st.toneAddress)
        !st.toneSigned -> {
            Text(stringResource(if (kind == "nam") R.string.tone_welcome_nam else R.string.tone_welcome_ir), Modifier.padding(top = 12.dp))
            SiteButton(st, onSite)
            // for a device with no browser at hand, or an account that is open on another
            TextButton(onClick = { model.tonePair(kind) }) { Text(stringResource(R.string.tone_pair)) }
        }
        st.tone != null && st.tone.models.size > 1 -> Models(st, st.tone, model, height)
        else -> {
            var query by rememberSaveable { mutableStateOf("") }
            val focus = LocalFocusManager.current
            // the keyboard goes as the search starts: it would cover what is found
            fun look() { focus.clearFocus(); model.toneSearch(query, kind) }
            SiteButton(st, onSite)
            OutlinedTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, shape = RoundedCornerShape(28.dp),
                placeholder = { Text(stringResource(if (kind == "nam") R.string.tone_search_nam else R.string.tone_search_ir)) },
                trailingIcon = { TextButton(enabled = !st.toneSearching, onClick = { look() }) { Text(stringResource(R.string.tone_search_go)) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { look() }))
            if (st.toneSearching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            Text(when (val f = st.toneFound) { null -> stringResource(R.string.tone_yours); "" -> stringResource(R.string.tone_trending); else -> stringResource(R.string.tone_found, f) },
                Modifier.padding(top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (st.toneMine.isEmpty() && !st.toneSearching) Text(stringResource(if (st.toneFound == null) R.string.tone_mine_none else R.string.tone_found_none), Modifier.padding(vertical = 8.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = height), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(st.toneMine, key = { it.id }) { t -> ToneCard(t, st.importing.isEmpty()) { model.tonePick(t) } }
            }
        }
    }
    // a tone that is open has its own page there
    val page = st.tone?.url.orEmpty()
    if (page.isNotEmpty()) TextButton(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), onClick = { runCatching { links.openUri(page) } }) { Text(stringResource(R.string.tone_page)) }
}

/** TONE3000's own page, over the app: it signs in, lets the user listen and choose, and hands the tone back ([Tone3000.selectUri]). */
@Composable
private fun SiteButton(st: UiState, onSite: () -> Unit) {
    if (TAKES_LINKS) Button(enabled = st.importing.isEmpty(), onClick = onSite, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.tone_site)) }
}

/** The sign-in, step by step: the site asks for its own sign-in first, and only then for the code shown here. */
@Composable
private fun Pairing(code: String, address: String) {
    for ((i, step) in listOf(R.string.tone_step_open, R.string.tone_step_sign, R.string.tone_step_code).withIndex()) Row(Modifier.padding(top = 12.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(stringResource(step))
            if (step == R.string.tone_step_open) ToneOpen(address)
        }
    }
    ToneCode(code, Modifier.padding(top = 16.dp))
    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
}

/** Opens the page where the code is typed, in the browser of this device. */
@Composable
internal fun ToneOpen(address: String) {
    val links = LocalUriHandler.current
    TextButton(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), onClick = { runCatching { links.openUri(Tone3000.page(address)) } }) { Text(stringResource(R.string.tone_open_page)) }
}

/** The code to be typed there: large, selectable, and copied by its button. */
@Composable
internal fun ToneCode(code: String, modifier: Modifier = Modifier) {
    @Suppress("DEPRECATION") val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.text.selection.SelectionContainer { Text(code, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }
        TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(code)); copied = true }) {
            Text(if (copied) stringResource(R.string.copied, code) else stringResource(R.string.tone_copy_code))
        }
    }
}

/** One tone, as TONE3000 shows it: its picture, its name, who made it, of what gear, its licence, how many took it. */
@Composable
private fun ToneCard(t: Tone3000.Tone, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)).clickable(enabled = enabled, onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        WebPicture(t.image, 56.dp, RoundedCornerShape(10.dp), if (t.format == "nam") "NAM" else "IR")
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                WebPicture(t.avatar, 18.dp, CircleShape, t.creator.take(1).uppercase())
                Text(t.creator, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(listOf(t.gear, licence(t.license), if (t.downloads > 0) "↓ ${short(t.downloads)}" else "").filter { it.isNotEmpty() }.joinToString("  ·  "),
                Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Models(st: UiState, tone: Tone3000.Tone, model: HxViewModel, height: Dp) {
    TextButton(onClick = { model.toneBack() }) { Text("‹  " + stringResource(R.string.tone_back)) }
    ToneCard(tone, false) {}
    Text(stringResource(R.string.tone_which), Modifier.padding(top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = height * 0.75f)) {
        items(tone.models, key = { it.id }) { m ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = st.importing.isEmpty()) { model.toneModel(m) }.heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (m.size.isNotEmpty()) Text(m.size, Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** A licence's name as people write it ("cc-by-nc" is CC BY-NC). */
internal fun licence(id: String) = when { id == "t3k" -> "T3K"; id == "cco" || id == "cc0" -> "CC0"; id.startsWith("cc-") -> "CC " + id.drop(3).uppercase(); else -> id }
internal fun short(n: Int) = if (n < 1000) "$n" else if (n < 10_000) "%.1fk".format(java.util.Locale.ROOT, n / 1000f) else "${n / 1000}k"

/** A picture from an address, or [instead] until it comes and when it does not. */
@Composable
private fun WebPicture(url: String, size: Dp, shape: Shape, instead: String) {
    val picture by produceState(Pictured.held(url), url) { if (value == null) value = withContext(Dispatchers.IO) { Pictured.get(url) } }
    Box(Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        picture?.let { Image(it, null, Modifier.size(size), contentScale = ContentScale.Crop) }
            ?: Text(instead, style = if (size < 30.dp) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** The pictures of the tones on the screen, small, in memory only: nothing of TONE3000's catalogue is kept on the device. */
internal object Pictured {
    private const val MOST = 4 * 1024 * 1024
    private const val SIDE = 168
    private val held = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, ImageBitmap>) = size > 60 }
    private val few = Semaphore(4)

    fun held(url: String): ImageBitmap? = if (url.isEmpty()) null else synchronized(held) { held[url] }

    suspend fun get(url: String): ImageBitmap? = if (!url.startsWith("https://")) null else held(url) ?: few.withPermit {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            val bytes = try { c.connectTimeout = 10_000; c.readTimeout = 15_000; c.inputStream.use { it.readUpTo(MOST) } } finally { c.disconnect() }
            pictureOf(bytes, SIDE)?.also { synchronized(held) { held[url] = it } }
        }.getOrNull()
    }
}
