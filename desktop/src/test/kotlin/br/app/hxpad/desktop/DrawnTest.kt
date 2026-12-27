package br.app.hxpad.desktop

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import kotlin.concurrent.thread

class DrawnTest {
    /**
     * A list that goes to a place when the model speaks is measured again there and then, on the thread it was told on. With a plain ImageComposeScene in Drawn's place this fails, as
     * GitHub's did: "performMeasureAndLayout called during measure layout", or "Detected multithreaded access".
     */
    @Test fun `a model that speaks from its own thread does not break the drawing`() {
        val said = MutableStateFlow(0)
        val scene = Drawn(400, 400, Density(1f)) {
            val list = rememberLazyListState()
            LaunchedEffect(Unit) { said.collect { list.scrollToItem(it % 50) } }
            LazyRow(state = list) { items(60) { Text("$it at ${list.firstVisibleItemIndex}", Modifier.width(40.dp)) } }
        }
        val speaks = thread { runCatching { while (true) { said.value++; Thread.sleep(0, 200_000) } } }      // a breath between words, or the window's thread would do nothing but listen
        try { repeat(300) { scene.render(it * 16_000_000L) } } finally { speaks.interrupt(); speaks.join(); scene.close() }
    }
}
