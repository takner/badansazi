package org.json

class JSONObject(source: dynamic) {
    private val value: dynamic = if (source is String) JSON.parse<dynamic>(source) else source
    fun put(key: String, text: String) { value[key] = text }
    fun getString(key: String): String = value[key]
    fun getBoolean(key: String): Boolean = value[key]
    fun getInt(key: String): Int = value[key]
    fun getDouble(key: String): Double = value[key]
    fun optString(key: String): String = value[key] ?: ""
    fun isNull(key: String) = value[key] == null
    fun getJSONObject(key: String) = JSONObject(value[key])
    fun optJSONObject(key: String) = if (isNull(key)) null else getJSONObject(key)
    fun getJSONArray(key: String) = JSONArray(value[key])
}

class JSONArray(source: dynamic) {
    private val value: dynamic = if (source is String) JSON.parse<dynamic>(source) else source
    fun getJSONObject(i: Int) = JSONObject(value[i])
    fun getString(i: Int): String = value[i]
    fun length(): Int = value.length
    override fun toString() = JSON.stringify(value)
}
