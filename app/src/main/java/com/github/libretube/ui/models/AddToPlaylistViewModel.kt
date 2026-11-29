package com.github.libretube.ui.models

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.github.libretube.R
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.getJson
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class AddToPlaylistViewModel(
    val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UiState())
    val uiState = _uiState.asLiveData()

    fun fetchPlaylists() {
        viewModelScope.launch {
            kotlin
                .runCatching {
                    PlaylistsHelper.getPlaylists()
                }
                .onSuccess { playlists ->
                    _uiState.value =
                        _uiState.value.copy(
                            playlists = playlists.filterNot { list -> list.name.isNullOrEmpty() },
                        )
                }
                .onFailure {
                    _uiState.value =
                        _uiState.value.copy(
                            message = UiState.Message(R.string.unknown_error),
                        )
                }
        }
    }

    fun onAddToPlaylist(playlistIndex: Int) {
        val playlist =
            _uiState.value.playlists.getOrElse(playlistIndex) {
                return
            }
        _uiState.value = _uiState.value.copy(lastSelectedPlaylistId = playlist.id)

        val videoInfo = savedStateHandle.getJson<StreamItem>(IntentData.videoInfo)
        val streams = videoInfo?.let { listOf(it) } ?: PlayingQueue.getStreams()

        viewModelScope.launch {
            runCatching {
                if (streams.isEmpty()) {
                    throw IllegalArgumentException()
                }
                PlaylistsHelper.addToPlaylist(playlist.id!!, *streams.toTypedArray())
            }
                .onSuccess {
                    _uiState.value =
                        _uiState.value.copy(
                            message =
                                UiState.Message(
                                    R.string.added_to_playlist,
                                    listOf(playlist.name!!),
                                ),
                            saved = Unit,
                        )
                }
                .onFailure {
                    _uiState.value =
                        _uiState.value.copy(
                            message = UiState.Message(R.string.unknown_error),
                        )
                }
        }
    }

    fun onMessageShown() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    fun onDismissed() {
        _uiState.value = _uiState.value.copy(saved = null)
    }

    fun setLastSelectedPlaylistId(lastSelectedPlaylistId: String?) {
        _uiState.value = _uiState.value.copy(lastSelectedPlaylistId = lastSelectedPlaylistId)
    }

    data class UiState(
        val lastSelectedPlaylistId: String? = null,
        val playlists: List<Playlists> = emptyList(),
        val message: Message? = null,
        val saved: Unit? = null,
    ) {
        data class Message(
            @StringRes val resId: Int,
            val formatArgs: List<Any>? = null,
        )
    }

    companion object {

        val Factory = viewModelFactory {
            initializer {
                AddToPlaylistViewModel(
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}
