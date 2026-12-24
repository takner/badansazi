package java.util.concurrent.atomic

class AtomicReference<T>(private var value: T) {
    fun get() = value
    fun set(updated: T) { value = updated }
}
