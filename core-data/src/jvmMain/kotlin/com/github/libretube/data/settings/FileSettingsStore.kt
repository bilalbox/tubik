package com.github.libretube.data.settings

import com.github.libretube.api.JsonHelper
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
private data class StoredEntry(
    val type: String,
    val scalar: String? = null,
    val stringSet: List<String>? = null,
)

@Suppress("TooManyFunctions") // Mirrors SettingsStore contract over a JSON file on JVM
class FileSettingsStore(
    private val file: Path,
) : SettingsStore {
    private val lock = Any()
    private val values = mutableMapOf<String, Any?>()

    init {
        loadFromDisk()
    }

    override fun putString(key: String, value: String?) {
        synchronized(lock) {
            if (value == null) {
                if (key !in values) return
                values.remove(key)
            } else {
                if (values[key] == value) return
                values[key] = value
            }
            persistLocked()
        }
    }

    override fun putBoolean(key: String, value: Boolean) {
        synchronized(lock) {
            if (values[key] == value) return
            values[key] = value
            persistLocked()
        }
    }

    override fun putInt(key: String, value: Int) {
        synchronized(lock) {
            if (values[key] == value) return
            values[key] = value
            persistLocked()
        }
    }

    override fun putLong(key: String, value: Long) {
        synchronized(lock) {
            if (values[key] == value) return
            values[key] = value
            persistLocked()
        }
    }

    override fun putFloat(key: String, value: Float) {
        synchronized(lock) {
            if (values[key] == value) return
            values[key] = value
            persistLocked()
        }
    }

    override fun putStringSet(key: String, value: Set<String>) {
        synchronized(lock) {
            val next = value.toSet()
            if (values[key] == next) return
            values[key] = next
            persistLocked()
        }
    }

    override fun remove(key: String) {
        synchronized(lock) {
            if (key !in values) return
            values.remove(key)
            persistLocked()
        }
    }

    override fun clear() {
        synchronized(lock) {
            if (values.isEmpty()) return
            values.clear()
            persistLocked()
        }
    }

    override fun getString(key: String?, defValue: String): String =
        synchronized(lock) {
            (key?.let { values[it] } as? String) ?: defValue
        }

    override fun getStringOrNull(key: String?): String? =
        synchronized(lock) {
            key?.let { values[it] } as? String
        }

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        synchronized(lock) {
            (key?.let { values[it] } as? Boolean) ?: defValue
        }

    override fun getInt(key: String?, defValue: Int): Int =
        synchronized(lock) {
            when (val v = key?.let { values[it] }) {
                is Int -> v
                is Long -> v.toInt()
                else -> defValue
            }
        }

    override fun getLong(key: String?, defValue: Long): Long =
        synchronized(lock) {
            when (val v = key?.let { values[it] }) {
                is Long -> v
                is Int -> v.toLong()
                else -> defValue
            }
        }

    override fun getFloat(key: String?, defValue: Float): Float =
        synchronized(lock) {
            when (val v = key?.let { values[it] }) {
                is Float -> v
                is Double -> v.toFloat()
                else -> defValue
            }
        }

    override fun getStringSet(key: String?, defValue: Set<String>): Set<String> =
        synchronized(lock) {
            val raw = key?.let { values[it] } as? Set<*> ?: return defValue
            raw.mapNotNullTo(mutableSetOf()) { it as? String }
        }

    override fun getAll(): Map<String, Any?> = synchronized(lock) { values.toMap() }

    override fun putAll(entries: Map<String, Any?>, clearFirst: Boolean) =
        synchronized(lock) {
            if (clearFirst) values.clear()
            for ((key, value) in entries) {
                when (value) {
                    null -> values.remove(key)
                    is Set<*> -> values[key] = value.mapNotNullTo(mutableSetOf()) { it?.toString() }
                    else -> values[key] = value
                }
            }
            persistLocked()
        }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!Files.exists(file)) return
            val content = Files.readString(file)
            if (content.isBlank()) return
            val decoded = JsonHelper.json.decodeFromString<Map<String, StoredEntry>>(content)
            values.clear()
            for ((key, entry) in decoded) {
                val parsed: Any? =
                    when (entry.type) {
                        TYPE_STRING -> entry.scalar
                        TYPE_BOOLEAN -> entry.scalar?.toBooleanStrictOrNull()
                        TYPE_INT -> entry.scalar?.toIntOrNull()
                        TYPE_LONG -> entry.scalar?.toLongOrNull()
                        TYPE_FLOAT -> entry.scalar?.toFloatOrNull()
                        TYPE_STRING_SET -> entry.stringSet?.toSet()
                        else -> null
                    }
                if (parsed != null) values[key] = parsed
            }
        }
    }

    private fun persistLocked() {
        file.parent?.let { Files.createDirectories(it) }
        val encodedMap =
            values.entries
                .sortedBy { it.key }
                .mapNotNull { (key, value) ->
                    val entry =
                        when (value) {
                            is String -> StoredEntry(TYPE_STRING, scalar = value)
                            is Boolean -> StoredEntry(TYPE_BOOLEAN, scalar = value.toString())
                            is Int -> StoredEntry(TYPE_INT, scalar = value.toString())
                            is Long -> StoredEntry(TYPE_LONG, scalar = value.toString())
                            is Float -> StoredEntry(TYPE_FLOAT, scalar = value.toString())
                            is Set<*> ->
                                StoredEntry(
                                    TYPE_STRING_SET,
                                    stringSet = value.mapNotNull { it?.toString() },
                                )
                            else -> null
                        }
                    entry?.let { key to it }
                }
                .toMap()
        val json = JsonHelper.json.encodeToString(encodedMap)
        val tmp = file.resolveSibling("${file.fileName}.tmp")
        Files.writeString(tmp, json)
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        const val TYPE_STRING = "string"
        const val TYPE_BOOLEAN = "boolean"
        const val TYPE_INT = "int"
        const val TYPE_LONG = "long"
        const val TYPE_FLOAT = "float"
        const val TYPE_STRING_SET = "stringSet"
    }
}
