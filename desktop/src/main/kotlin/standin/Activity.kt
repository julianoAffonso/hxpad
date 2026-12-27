package androidx.activity.compose

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** What Escape does: the last screen that asked for it has it, as Android's back. */
object Back {
    private val stack = ArrayList<() -> Unit>()
    fun put(a: () -> Unit) { stack += a }
    fun drop(a: () -> Unit) { stack -= a }
    fun go(): Boolean = stack.lastOrNull()?.also { it() } != null
}

@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val now = rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val a = { now.value() }
        if (enabled) Back.put(a)
        onDispose { Back.drop(a) }
    }
}

class Launcher<I, O>(private val contract: ActivityResultContracts.Contract<I, O>, private val result: (O) -> Unit) { fun launch(input: I) = result(contract.ask(input)) }

@Composable fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContracts.Contract<I, O>, onResult: (O) -> Unit): Launcher<I, O> {
    val now = rememberUpdatedState(onResult)
    return remember { Launcher(contract) { now.value(it) } }
}
