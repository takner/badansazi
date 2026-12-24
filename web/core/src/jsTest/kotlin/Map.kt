package tech.levian.body.data
fun <K> MutableMap<K, Int>.merge(k: K, value: Int, join: (Int,Int) -> Int) {
    put(k, get(k)?.let { join(it, value) } ?: value)
}
