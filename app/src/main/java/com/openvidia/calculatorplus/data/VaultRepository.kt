package com.openvidia.calculatorplus.data

import android.content.Context
import android.net.Uri
import com.openvidia.calculatorplus.security.VaultCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class VaultItem(
    val id: String,
    val name: String,
    val type: String,
    val folder: String,
    val mime: String,
    val created: Long
)

class VaultRepository(context: Context) {
    private val app = context.applicationContext
    private val crypto = VaultCrypto(app)
    private val root = File(app.filesDir, "private_vault")
    private val blobs = File(root, "objects")
    private val indexFile = File(root, "index.cpv")

    init {
        blobs.mkdirs()
    }

    @Synchronized
    private fun readIndex(): MutableList<VaultItem> {
        if (!indexFile.exists()) return mutableListOf()
        val json = JSONObject(String(crypto.decryptBytes(indexFile), Charsets.UTF_8))
        val array = json.getJSONArray("items")
        return MutableList(array.length()) { i ->
            val o = array.getJSONObject(i)
            VaultItem(
                o.getString("id"), o.getString("name"), o.getString("type"),
                o.optString("folder", ""), o.optString("mime", "application/octet-stream"),
                o.getLong("created")
            )
        }
    }

    @Synchronized
    private fun writeIndex(items: List<VaultItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id); put("name", item.name); put("type", item.type)
                put("folder", item.folder); put("mime", item.mime); put("created", item.created)
            })
        }
        val temp = File(root, "index.new")
        crypto.encryptBytes(JSONObject().put("items", array).toString().toByteArray(), temp)
        if (indexFile.exists() && !indexFile.delete()) throw IOException("Cannot replace vault index")
        if (!temp.renameTo(indexFile)) throw IOException("Cannot commit vault index")
    }

    @Synchronized
    fun list(): List<VaultItem> = readIndex().sortedByDescending { it.created }

    @Synchronized
    fun importUri(uri: Uri, displayName: String, mime: String, folder: String = "", type: String = "file"): VaultItem {
        val id = UUID.randomUUID().toString()
        val target = File(blobs, "$id.cpv")
        val input = app.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot read selected document")
        crypto.encrypt(input, target)
        val item = VaultItem(id, displayName, type, folder, mime, System.currentTimeMillis())
        try {
            writeIndex(readIndex().apply { add(item) })
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
        return item
    }

    @Synchronized
    fun saveNote(title: String, body: String, folder: String = ""): VaultItem {
        val id = UUID.randomUUID().toString()
        val item = VaultItem(id, title.ifBlank { "Untitled note" }, "note", folder,
            "text/plain", System.currentTimeMillis())
        val content = JSONObject().put("title", item.name).put("body", body)
            .toString().toByteArray(Charsets.UTF_8)
        crypto.encryptBytes(content, File(blobs, "$id.cpv"))
        try {
            writeIndex(readIndex().apply { add(item) })
        } catch (t: Throwable) {
            File(blobs, "$id.cpv").delete()
            throw t
        }
        return item
    }

    fun readNote(item: VaultItem): Pair<String, String> {
        require(item.type == "note")
        val o = JSONObject(String(crypto.decryptBytes(blob(item)), Charsets.UTF_8))
        return o.getString("title") to o.getString("body")
    }

    @Synchronized
    fun delete(item: VaultItem) {
        val items = readIndex()
        if (items.removeAll { it.id == item.id }) {
            writeIndex(items)
            blob(item).delete()
        }
    }

    fun decryptTo(item: VaultItem, destination: File) =
        crypto.decryptToFile(blob(item), destination)

    private fun blob(item: VaultItem) = File(blobs, "${item.id}.cpv")

    @Synchronized
    fun folders(): List<String> = readIndex().map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()

    @Synchronized
    fun createFolder(name: String) {
        require(name.isNotBlank() && name.length <= 64 && !name.contains('/') && !name.contains('\\'))
        // Folder names are represented in encrypted metadata; an empty folder is not persisted.
        // Add an encrypted marker so it survives restart.
        val id = UUID.randomUUID().toString()
        val item = VaultItem(id, name, "folder", name, "application/x-folder", System.currentTimeMillis())
        crypto.encryptBytes(byteArrayOf(), File(blobs, "$id.cpv"))
        writeIndex(readIndex().apply { add(item) })
    }
}
