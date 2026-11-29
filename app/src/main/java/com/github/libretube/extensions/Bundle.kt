package com.github.libretube.extensions

import android.os.Bundle
import android.os.Parcelable
import androidx.core.os.BundleCompat
import androidx.lifecycle.SavedStateHandle
import com.github.libretube.api.JsonHelper
import java.io.Serializable
import kotlinx.serialization.encodeToString

inline fun <reified T : Parcelable> Bundle.parcelable(key: String?): T? {
    return BundleCompat.getParcelable(this, key, T::class.java)
}

inline fun <reified T : Parcelable> Bundle.parcelableList(key: String?): ArrayList<T>? {
    return BundleCompat.getParcelableArrayList(this, key, T::class.java)
}

inline fun <reified T : Parcelable> Bundle.parcelableArrayList(key: String?): ArrayList<T>? {
    return BundleCompat.getParcelableArrayList(this, key, T::class.java)
}

inline fun <reified T : Serializable> Bundle.serializable(key: String?): T? {
    return BundleCompat.getSerializable(this, key, T::class.java)
}

inline fun <reified T> Bundle.getJson(key: String): T? =
    getString(key)?.let { JsonHelper.json.decodeFromString<T>(it) }

inline fun <reified T> Bundle.putJson(key: String, value: T?) {
    if (value == null) {
        remove(key)
    } else {
        putString(key, JsonHelper.json.encodeToString(value))
    }
}

inline fun <reified T> jsonArg(key: String, value: T?): Pair<String, String?> =
    key to value?.let { JsonHelper.json.encodeToString(it) }

inline fun <reified T> SavedStateHandle.getJson(key: String): T? =
    get<String>(key)?.let { JsonHelper.json.decodeFromString<T>(it) }

inline fun <reified T> SavedStateHandle.setJson(key: String, value: T?) {
    set(key, value?.let { JsonHelper.json.encodeToString(it) })
}
