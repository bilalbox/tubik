package com.github.libretube.db

import androidx.room.TypeConverter
import com.github.libretube.api.JsonHelper
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString

object Converters {
    @TypeConverter fun localDateToString(localDate: LocalDate?) = localDate?.toString()

    @TypeConverter fun stringToLocalDate(string: String?) = string?.let { LocalDate.parse(it) }

    @TypeConverter fun stringListToJson(value: List<String>) = JsonHelper.json.encodeToString(value)

    @TypeConverter
    fun jsonToStringList(value: String) = JsonHelper.json.decodeFromString<List<String>>(value)
}
