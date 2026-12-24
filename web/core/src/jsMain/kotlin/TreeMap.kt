package java.util

class TreeMap<K : Comparable<K>, V>(source: Map<K,V>) {
    private val map = source.toMutableMap()
    fun put(key: K, value: V) = map.put(key, value)
    fun firstKey() = map.keys.min()
    fun floorEntry(key: K) = map.entries.filter { it.key <= key }.maxByOrNull { it.key }
}
