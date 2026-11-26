package dev.droidagent.core

import android.os.Handler
import android.os.Looper

/** A value the UI can watch. Listeners always run on the main thread. */
class Observable<T>(initial: T) {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(T) -> Unit>()

    @Volatile var value: T = initial
        private set

    /** Calls [listener] now with the current value, then on every change. Returns an unsubscribe. */
    fun observe(listener: (T) -> Unit): () -> Unit {
        listeners += listener
        listener(value)
        return { listeners -= listener }
    }

    internal fun set(newValue: T) {
        if (newValue == value) return
        value = newValue
        main.post { listeners.toList().forEach { it(value) } }
    }
}
