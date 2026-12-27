package br.app.hxpad

import br.app.hxpad.core.NetLink
import br.app.hxpad.core.Session

/**
 * The view model for a unit that is none: its sessions end each reading of what the unit says as soon as it is quiet, and do not
 * wait out what a real one needs (settleMs of [Session]). Through a bridge a word may take a little to come.
 */
internal fun HxViewModel.quick(): HxViewModel = also { it.newSession = { link -> Session(link, 3000, if (link is NetLink) 20 else 5) } }
