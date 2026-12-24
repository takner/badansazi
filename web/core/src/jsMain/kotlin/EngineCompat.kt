package tech.levian.body.engine

internal object Math {
    fun floorMod(a: Int, b: Int) = a.mod(b)
    fun floorMod(a: Long, b: Long) = a.mod(b)
}
internal fun <K> Map<K, Int>.getOrDefault(key: K, default: Int) = get(key) ?: default
