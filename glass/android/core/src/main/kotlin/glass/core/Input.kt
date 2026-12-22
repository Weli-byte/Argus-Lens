package glass.core

/**
 * Girdi kaynağı (SPEC 6.10, Sprint 7): bileklik (DAT Inputs), ses tuşu, simülatör ya da test.
 * Kaynak ne olursa olsun hareket aynı `InputMsg` yoluna düşer; onay kararı yalnızca ConsentManager'dadır.
 */
interface InputSource {
    fun start(onGesture: (Gesture) -> Unit)
    fun stop()
}

/** Testler için: `emit` yalnızca start ile stop arasında iletilir. */
class FakeInputSource : InputSource {
    private var sink: ((Gesture) -> Unit)? = null
    override fun start(onGesture: (Gesture) -> Unit) { sink = onGesture }
    override fun stop() { sink = null }
    fun emit(g: Gesture) { sink?.invoke(g) }
}
