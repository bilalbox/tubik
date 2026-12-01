package com.github.libretube.ui.sheets

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.activityViewModels
import com.github.libretube.R
import com.github.libretube.databinding.BottomSheetBinding
import com.github.libretube.helpers.ChapterHighlightDrawables
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.player.ChapterList
import com.github.libretube.shared.ui.player.ChaptersContent
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.util.DataSaverMode

/** The shared chapter list in a sheet that leaves the video usable. */
class ChaptersBottomSheet : ExpandablePlayerSheet(R.layout.bottom_sheet) {
    private var _binding: BottomSheetBinding? = null
    private val binding
        get() = _binding!!

    private val chaptersViewModel: ChaptersViewModel by activityViewModels()
    private var list by mutableStateOf(ChapterList())

    /** The player this belongs to; it has none once it was recreated by the system. */
    var seekTo: ((positionMillis: Long) -> Unit)? = null
    var videoSeconds = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (seekTo == null) dismissAllowingStateLoss()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = BottomSheetBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        list = ChapterList(chaptersViewModel.chapters, currentIndex(), videoSeconds)
        chaptersViewModel.currentChapterIndex.observe(viewLifecycleOwner) {
            list = list.copy(current = it ?: -1)
        }
        chaptersViewModel.chaptersLiveData.observe(viewLifecycleOwner) {
            list = list.copy(chapters = it.orEmpty())
        }

        val content = binding.optionsRecycler.parent as ViewGroup
        content.removeView(binding.optionsRecycler)
        content.addView(
            chaptersView(),
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun currentIndex() = chaptersViewModel.currentChapterIndex.value ?: -1

    private fun chaptersView(): ComposeView {
        val context = requireContext()
        val images =
            MediaImages(ImageHelper.imageLoader) {
                !DataSaverMode.isEnabled(context)
            }
        return ComposeView(context).apply {
            setContent {
                AppTheme(context) {
                    ChaptersContent(
                        list,
                        images,
                        { seekTo?.invoke(it) },
                        Modifier.nestedScroll(rememberNestedScrollInteropConnection())
                            .navigationBarsPadding(),
                    ) { chapter, modifier ->
                        ChapterHighlightDrawables[chapter]?.let {
                            Image(
                                it.toBitmap().asImageBitmap(),
                                contentDescription = null,
                                modifier,
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun getSheetMaxHeightPx() = chaptersViewModel.maxSheetHeightPx

    override fun getDragHandle() = binding.dragHandle

    override fun getBottomSheet() = binding.standardBottomSheet

    override fun onStart() {
        super.onStart()
        // remove internal padding from the bottomsheet
        // https://github.com/material-components/material-components-android/issues/3389#issuecomment-2049028605
        dialog?.window?.apply {
            setFlags(
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            )
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
