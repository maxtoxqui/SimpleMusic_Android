package com.simpleopen.music.ui.tageditor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.local.tageditor.AudioTagEditor
import com.simpleopen.music.data.local.tageditor.CoverArtUpdate
import com.simpleopen.music.data.local.tageditor.EmbeddedCoverArt
import com.simpleopen.music.data.local.tageditor.FieldUpdate
import com.simpleopen.music.data.local.tageditor.TagPatch
import com.simpleopen.music.data.local.tageditor.TagWriteOutcome
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TagEditorUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isBatchMode: Boolean = false,
    val targetTracks: List<Track> = emptyList(),
    val hasSubsonicDownloads: Boolean = false,
    val initialArtworkUri: String? = null,
    val pendingCoverArt: EmbeddedCoverArt? = null,
    val pendingRemoveCover: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val year: String = "",
    val genre: String = "",
    val artistMixed: Boolean = false,
    val albumMixed: Boolean = false,
    val albumArtistMixed: Boolean = false,
    val yearMixed: Boolean = false,
    val genreMixed: Boolean = false,
    val titleEdited: Boolean = false,
    val artistEdited: Boolean = false,
    val albumEdited: Boolean = false,
    val albumArtistEdited: Boolean = false,
    val trackNumberEdited: Boolean = false,
    val discNumberEdited: Boolean = false,
    val yearEdited: Boolean = false,
    val genreEdited: Boolean = false,
    val pendingOutcome: TagWriteOutcome? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class TagEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val trackDao: TrackDao,
    private val audioTagEditor: AudioTagEditor,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val singleTrackId: Long? = savedStateHandle.get<Long>(Routes.ARG_TAG_TRACK_ID)
        ?.takeIf { it > 0L }
    private val batchAlbumId: Long? = savedStateHandle.get<Long>(Routes.ARG_TAG_ALBUM_ID)
        ?.takeIf { it > 0L }

    private val _uiState = MutableStateFlow(TagEditorUiState())
    val uiState: StateFlow<TagEditorUiState> = _uiState.asStateFlow()

    init {
        loadTargets()
    }

    private fun loadTargets() {
        viewModelScope.launch {
            val entities = when {
                singleTrackId != null -> listOfNotNull(trackDao.getById(singleTrackId))
                batchAlbumId != null -> trackDao.getByAlbum(batchAlbumId)
                else -> emptyList()
            }
            val localTracks = entities
                .filter { !it.localUri.isNullOrBlank() || !it.localPath.isNullOrBlank() }
                .map { it.toDomain() }

            if (localTracks.isEmpty()) {
                _uiState.update { it.copy(isLoading = false, targetTracks = emptyList()) }
                return@launch
            }

            val isBatch = batchAlbumId != null && localTracks.size > 1
            val first = localTracks.first()
            val hasDownloads = localTracks.any { it.subsonicSongId != null }

            val artists = localTracks.map { it.artistName }.distinct()
            val albums = localTracks.map { it.albumTitle }.distinct()
            val albumArtists = localTracks.map { it.albumArtist.orEmpty() }.distinct()
            val years = localTracks.map { it.year?.toString().orEmpty() }.distinct()
            val genres = localTracks.map { it.genre.orEmpty() }.distinct()

            _uiState.update {
                TagEditorUiState(
                    isLoading = false,
                    isBatchMode = isBatch,
                    targetTracks = localTracks,
                    hasSubsonicDownloads = hasDownloads,
                    initialArtworkUri = localTracks.firstNotNullOfOrNull { t ->
                        t.artworkUri?.takeIf(String::isNotBlank)
                    },
                    title = if (isBatch) "" else first.title,
                    artist = if (artists.size == 1) artists.first() else "",
                    album = if (albums.size == 1) albums.first() else "",
                    albumArtist = if (albumArtists.size == 1) albumArtists.first() else "",
                    trackNumber = if (isBatch) "" else first.trackNumber?.toString().orEmpty(),
                    discNumber = if (isBatch) "" else first.discNumber?.toString().orEmpty(),
                    year = if (years.size == 1) years.first() else "",
                    genre = if (genres.size == 1) genres.first() else "",
                    artistMixed = isBatch && artists.size > 1,
                    albumMixed = isBatch && albums.size > 1,
                    albumArtistMixed = isBatch && albumArtists.size > 1,
                    yearMixed = isBatch && years.size > 1,
                    genreMixed = isBatch && genres.size > 1,
                )
            }
        }
    }

    fun onTitleChange(value: String) {
        _uiState.update { it.copy(title = value, titleEdited = true) }
    }

    fun onArtistChange(value: String) {
        _uiState.update { it.copy(artist = value, artistEdited = true, artistMixed = false) }
    }

    fun onAlbumChange(value: String) {
        _uiState.update { it.copy(album = value, albumEdited = true, albumMixed = false) }
    }

    fun onAlbumArtistChange(value: String) {
        _uiState.update {
            it.copy(albumArtist = value, albumArtistEdited = true, albumArtistMixed = false)
        }
    }

    fun onTrackNumberChange(value: String) {
        _uiState.update { it.copy(trackNumber = value.filter(Char::isDigit), trackNumberEdited = true) }
    }

    fun onDiscNumberChange(value: String) {
        _uiState.update { it.copy(discNumber = value.filter(Char::isDigit), discNumberEdited = true) }
    }

    fun onYearChange(value: String) {
        _uiState.update {
            it.copy(year = value.filter(Char::isDigit).take(4), yearEdited = true, yearMixed = false)
        }
    }

    fun onGenreChange(value: String) {
        _uiState.update { it.copy(genre = value, genreEdited = true, genreMixed = false) }
    }

    fun onCoverArtSelected(uri: Uri) {
        viewModelScope.launch {
            val loaded = audioTagEditor.loadCoverArtFromUri(uri)
            if (loaded != null) {
                _uiState.update {
                    it.copy(pendingCoverArt = loaded, pendingRemoveCover = false)
                }
            }
        }
    }

    fun onRemoveCoverArt() {
        _uiState.update {
            it.copy(pendingCoverArt = null, pendingRemoveCover = true)
        }
    }

    fun saveSafFolderAndRetry(treeUri: Uri) {
        viewModelScope.launch {
            preferencesRepository.setTagEditorRootUri(treeUri.toString())
            save(allowDbOnlyFallback = false)
        }
    }

    fun consumePendingOutcome() {
        _uiState.update { it.copy(pendingOutcome = null, errorMessage = null) }
    }

    fun save(allowDbOnlyFallback: Boolean = false) {
        val state = _uiState.value
        if (state.isSaving || state.targetTracks.isEmpty()) return
        val patch = buildPatch(state)
        if (!patch.hasAnyChange()) {
            _uiState.update {
                it.copy(
                    pendingOutcome = TagWriteOutcome.Success(
                        updatedTracks = 0,
                        fileWrittenCount = 0,
                        dbOnlyCount = 0,
                    ),
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, pendingOutcome = null, errorMessage = null) }
            val outcome = audioTagEditor.applyTagPatch(
                trackIds = state.targetTracks.map { it.id },
                patch = patch,
                allowDbOnlyFallback = allowDbOnlyFallback,
            )
            _uiState.update {
                it.copy(
                    isSaving = false,
                    pendingOutcome = outcome,
                    errorMessage = (outcome as? TagWriteOutcome.Error)?.message,
                )
            }
        }
    }

    private fun buildPatch(state: TagEditorUiState): TagPatch {
        val coverUpdate = when {
            state.pendingCoverArt != null -> CoverArtUpdate.Replace(state.pendingCoverArt)
            state.pendingRemoveCover -> CoverArtUpdate.Remove
            else -> CoverArtUpdate.Unchanged
        }

        return TagPatch(
            title = if (!state.isBatchMode && state.titleEdited) {
                FieldUpdate.Set(state.title.trim().takeIf { it.isNotEmpty() })
            } else {
                FieldUpdate.Unchanged
            },
            artist = if (state.artistEdited) {
                FieldUpdate.Set(state.artist.trim().takeIf { it.isNotEmpty() })
            } else {
                FieldUpdate.Unchanged
            },
            album = if (state.albumEdited) {
                FieldUpdate.Set(state.album.trim().takeIf { it.isNotEmpty() })
            } else {
                FieldUpdate.Unchanged
            },
            albumArtist = if (state.albumArtistEdited) {
                FieldUpdate.Set(state.albumArtist.trim().takeIf { it.isNotEmpty() })
            } else {
                FieldUpdate.Unchanged
            },
            trackNumber = if (!state.isBatchMode && state.trackNumberEdited) {
                FieldUpdate.Set(state.trackNumber.toIntOrNull()?.takeIf { it > 0 })
            } else {
                FieldUpdate.Unchanged
            },
            discNumber = if (!state.isBatchMode && state.discNumberEdited) {
                FieldUpdate.Set(state.discNumber.toIntOrNull()?.takeIf { it > 0 })
            } else {
                FieldUpdate.Unchanged
            },
            year = if (state.yearEdited) {
                FieldUpdate.Set(state.year.toIntOrNull()?.takeIf { it in 1000..2999 })
            } else {
                FieldUpdate.Unchanged
            },
            genre = if (state.genreEdited) {
                FieldUpdate.Set(state.genre.trim().takeIf { it.isNotEmpty() })
            } else {
                FieldUpdate.Unchanged
            },
            coverArt = coverUpdate,
        )
    }
}
