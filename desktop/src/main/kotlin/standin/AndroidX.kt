@file:Suppress("unused")

package androidx.lifecycle

open class AndroidViewModel(private val app: android.app.Application) : ViewModel() { @Suppress("UNCHECKED_CAST") fun <T : android.app.Application> getApplication(): T = app as T }
