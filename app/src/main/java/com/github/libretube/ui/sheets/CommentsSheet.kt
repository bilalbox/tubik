package com.github.libretube.ui.sheets

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.fragment.app.activityViewModels
import com.github.libretube.R
import com.github.libretube.databinding.BottomSheetBinding
import com.github.libretube.shared.ui.video.CommentsContent
import com.github.libretube.shared.ui.video.CommentsHost
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.models.CommonPlayerViewModel

/** The shared comments in a sheet that leaves the video usable. */
class CommentsSheet : ExpandablePlayerSheet(R.layout.bottom_sheet) {
    private var _binding: BottomSheetBinding? = null
    private val binding
        get() = _binding!!

    private val commonPlayerViewModel: CommonPlayerViewModel by activityViewModels()

    /** The player this belongs to; it has none once it was recreated by the system. */
    var host: CommentsHost? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (host == null) dismissAllowingStateLoss()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = BottomSheetBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)
        val host = host ?: return

        // Back leaves the replies first
        val leaveReplies =
            (dialog as? ComponentDialog)?.onBackPressedDispatcher?.addCallback(
                viewLifecycleOwner,
                enabled = false,
            ) {
                host.controller.closeReplies()
            }
        val content = binding.optionsRecycler.parent as ViewGroup
        content.removeView(binding.optionsRecycler)
        val comments =
            ComposeView(requireContext()).apply {
                setContent {
                    AppTheme(context) {
                        val areReplies = host.controller.repliedTo != null
                        SideEffect { leaveReplies?.isEnabled = areReplies }
                        CommentsContent(
                            host,
                            Modifier.nestedScroll(rememberNestedScrollInteropConnection())
                                .navigationBarsPadding(),
                        )
                    }
                }
            }
        content.addView(
            comments,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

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

    override fun getSheetMaxHeightPx() = commonPlayerViewModel.maxSheetHeightPx

    override fun getDragHandle() = binding.dragHandle

    override fun getBottomSheet() = binding.standardBottomSheet
}
