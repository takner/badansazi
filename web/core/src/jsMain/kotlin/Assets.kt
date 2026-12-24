package android.content.res

import tech.levian.body.data.*

class AssetManager {
    fun list(folder: String) = mediaFiles
    fun open(name: String) = Asset(resources.getValue(name))
}
class Asset(val text: String) : AutoCloseable {
    fun bufferedReader(charset: String = "UTF-8") = this
    fun readText() = text
    override fun close() {}
}
