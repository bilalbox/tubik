package com.github.libretube.helpers

import android.graphics.drawable.Drawable
import com.github.libretube.api.obj.ChapterSegment
import java.util.WeakHashMap

object ChapterHighlightDrawables {
    private val drawables = WeakHashMap<ChapterSegment, Drawable>()

    operator fun get(chapter: ChapterSegment): Drawable? = drawables[chapter]

    operator fun set(chapter: ChapterSegment, drawable: Drawable?) {
        if (drawable == null) {
            drawables.remove(chapter)
        } else {
            drawables[chapter] = drawable
        }
    }
}
