package android.content

import android.content.res.AssetManager
import tech.levian.body.data.*

class Context {
    val assets = AssetManager()
    val resources get() = this
    fun getStringArray(id: Int) = if (id == R.array.machine_names) machineNames else equipmentNames
    fun deleteDatabase(name: String) { databases.remove(name)?.close() }
    internal val databases = mutableMapOf<String, dynamic>()
}
