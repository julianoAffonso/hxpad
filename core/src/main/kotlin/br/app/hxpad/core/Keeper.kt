package br.app.hxpad.core

/**
 * Asked by the [Session] before anything stored in the unit is written over or erased, whoever asked for the write: it keeps a
 * copy, or throws, and then nothing is written. What it reads it reads whole before the write's first message. A session with
 * none writes as it always did.
 */
interface Keeper {
    /** What a position holds as the caller has just read it; [document] null: the unit gave none. */
    class Was(val document: ByteArray?, val name: String)

    /**
     * [slot] is about to be saved over under [name]: with [coming], or with the edit buffer when that is null. [stay] says which
     * editing visit a save of the edit buffer belongs to (null: it is no such save); [was] what is there, when it was just read.
     */
    fun preset(s: Session, setlist: Int, slot: Int, name: String, coming: ByteArray?, stay: Any?, was: Was?)

    /** The IR [there] is about to be replaced by [coming], or removed when that is null. */
    fun ir(s: Session, there: Session.Ir, coming: ByteArray?)
}
