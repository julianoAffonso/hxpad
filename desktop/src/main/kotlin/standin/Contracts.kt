package androidx.activity.result.contract

import android.net.Uri
import java.awt.FileDialog
import java.awt.Frame

object ActivityResultContracts {
    interface Contract<I, O> { fun ask(input: I): O }
    private fun dialog(mode: Int, name: String = "", many: Boolean = false): List<Uri> {
        val d = FileDialog(null as Frame?, "HXpad", mode)
        if (name.isNotEmpty()) d.file = name
        d.isMultipleMode = many
        d.isVisible = true
        return d.files.map(Uri::fromFile)
    }
    class OpenDocument : Contract<Array<String>, Uri?> { override fun ask(input: Array<String>) = dialog(FileDialog.LOAD).firstOrNull() }
    class OpenMultipleDocuments : Contract<Array<String>, List<Uri>> { override fun ask(input: Array<String>) = dialog(FileDialog.LOAD, many = true) }
    class CreateDocument(type: String) : Contract<String, Uri?> { override fun ask(input: String) = dialog(FileDialog.SAVE, input).firstOrNull() }
    /** nothing to ask on a computer */
    class RequestPermission : Contract<String, Boolean> { override fun ask(input: String) = true }
}
