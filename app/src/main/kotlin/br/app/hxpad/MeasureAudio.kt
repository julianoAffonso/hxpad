package br.app.hxpad

import android.content.Context
import br.app.hxpad.core.Reamp

/** Measuring the sound is offered on a computer only: playing into the unit's USB 5/6 has not been done with Android's audio. */
internal fun noReamp(context: Context): Int? = R.string.measure_no_android
internal fun reampOf(context: Context): Reamp? = null
/** Not on Android: the model takes more memory than an app is given. */
internal fun separatorOf(context: Context): Separator? = null
