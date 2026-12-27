package androidx.compose.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<android.content.Context> { error("no context given") }
val LocalResources = staticCompositionLocalOf { android.content.res.Resources }
val LocalConfiguration = staticCompositionLocalOf { android.content.res.Configuration() }
