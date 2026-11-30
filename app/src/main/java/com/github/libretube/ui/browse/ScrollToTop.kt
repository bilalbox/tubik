package com.github.libretube.ui.browse

import android.widget.ScrollView
import androidx.core.view.allViews
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView

/** Scrolls the screen back to its top, e.g. when its tab is selected again. */
fun Fragment.scrollToTop() {
    if (this is ComposeBrowseFragment) return scrollGridToTop()

    val scroll =
        view?.allViews?.firstOrNull {
            it is ScrollView || it is NestedScrollView || it is RecyclerView
        }
    when (scroll) {
        is RecyclerView -> scroll.smoothScrollToPosition(0)
        is ScrollView -> scroll.smoothScrollTo(0, 0)
        is NestedScrollView -> scroll.smoothScrollTo(0, 0)
    }
}
