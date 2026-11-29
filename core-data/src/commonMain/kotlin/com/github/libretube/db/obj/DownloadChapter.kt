package com.github.libretube.db.obj

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.github.libretube.api.obj.ChapterSegment

@Entity(tableName = "downloadChapters", indices = [Index(value = ["videoId"])])
data class DownloadChapter(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoId: String,
    val name: String,
    val start: Long,
    val thumbnailUrl: String,
) {
    fun toChapterSegment(): ChapterSegment {
        return ChapterSegment(name, thumbnailUrl, start)
    }
}
