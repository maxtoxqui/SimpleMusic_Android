package com.simpleopen.music.ui.artist

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.data.repository.SmartMixRepository
import com.simpleopen.music.domain.model.ArtistBioSource
import com.simpleopen.music.domain.model.ArtistProfileData
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.PersonalStatsWindow
import com.simpleopen.music.domain.model.PersonalTopTrack
import com.simpleopen.music.domain.model.ResolvedCommunityTrack
import com.simpleopen.music.domain.model.ResolvedSimilarArtist
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ArtistProfileScreen(
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenMix: (String) -> Unit,
    onEditTrackTags: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ArtistDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val artist = uiState.artist
    val albums = uiState.albums
    val tracks = uiState.tracks
    val profile = uiState.profileData
    val resources = LocalContext.current.resources

    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }
    var bioExpanded by remember(artist?.id) { mutableStateOf(false) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)

    val displayedCommunityTracks = remember(uiState.communityTracks, uiState.showMissingHits) {
        if (uiState.showMissingHits) {
            uiState.communityTracks
        } else {
            uiState.communityTracks.filter { it.isInLibrary }
        }
    }
    val missingHitsCount = remember(uiState.communityTracks) {
        uiState.communityTracks.count { !it.isInLibrary }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = artist?.name?.ifBlank { stringResource(R.string.unknown_artist) } ?: "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    if (artist != null) {
                        IconButton(
                            onClick = viewModel::refreshProfile,
                            enabled = !uiState.isLoadingProfile,
                        ) {
                            if (uiState.isLoadingProfile) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.artist_refresh_profile_cd),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            // 1. Hero Artist Header
            if (artist != null) {
                item(key = "artist_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ArtworkImage(
                            artworkUri = profile?.heroImageUrl
                                ?: artist.artworkUri
                                ?: albums.firstOrNull()?.artworkUri,
                            contentDescription = artist.name,
                            shape = CircleShape,
                            fallbackType = ArtworkFallbackType.ARTIST,
                            iconSize = 56.dp,
                            modifier = Modifier.size(144.dp),
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = artist.name.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val isFiltered = uiState.sourceMode != LibrarySourceMode.BOTH
                        val albumsLabel = stringResource(
                            R.string.albums_count,
                            if (isFiltered) albums.size else albums.size.coerceAtLeast(artist.albumCount),
                        )
                        val songsLabel = stringResource(
                            R.string.tracks_count,
                            if (isFiltered) tracks.size else tracks.size.coerceAtLeast(artist.trackCount),
                        )
                        Text(
                            text = "$albumsLabel · $songsLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val presentLabel = stringResource(R.string.artist_active_present)
                        val localizedActiveYears = profile?.activeYears?.takeIf { it.isNotBlank() }?.let { raw ->
                            if (raw.endsWith("–present")) {
                                raw.removeSuffix("present") + presentLabel
                            } else {
                                raw
                            }
                        }
                        val originMeta = listOfNotNull(
                            profile?.countryOrArea?.takeIf { it.isNotBlank() },
                            localizedActiveYears,
                        ).joinToString(" · ")
                        if (originMeta.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = originMeta,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(
                                onClick = viewModel::playAll,
                                enabled = tracks.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_play_all))
                            }
                            FilledTonalButton(
                                onClick = viewModel::shuffleAll,
                                enabled = tracks.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_shuffle))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onOpenMix(SmartMixRepository.artistRadioMixId(artist.id)) },
                            enabled = tracks.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radio,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.artist_action_radio))
                        }
                    }
                }
            }

            // 2. Expandable Quick Biography Card
            if (uiState.isLoadingProfile || profile?.biography != null || profile?.offlineBlocked == true) {
                item(key = "artist_bio_card") {
                    ArtistBiographyCard(
                        profile = profile,
                        isLoading = uiState.isLoadingProfile,
                        expanded = bioExpanded,
                        onToggleExpanded = { bioExpanded = !bioExpanded },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // 3. Personal Most Popular (All Time / Monthly / Weekly)
            item(key = "artist_personal_popular_section") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.artist_personal_popular_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val windows = listOf(
                            PersonalStatsWindow.ALL_TIME to R.string.artist_window_all_time,
                            PersonalStatsWindow.MONTHLY to R.string.artist_window_monthly,
                            PersonalStatsWindow.WEEKLY to R.string.artist_window_weekly,
                        )
                        windows.forEach { (window, labelRes) ->
                            FilterChip(
                                selected = uiState.personalWindow == window,
                                onClick = { viewModel.setPersonalWindow(window) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    if (uiState.personalTopTracks.isEmpty()) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.artist_personal_top_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    } else {
                        uiState.personalTopTracks.forEachIndexed { index, item ->
                            PersonalTopTrackRow(
                                item = item,
                                isCurrentTrack = uiState.currentTrackId == item.track.id,
                                onClick = { viewModel.playPersonalTopAt(index) },
                            )
                        }
                    }
                }
            }

            // 4. Community Most Popular (with "Show missing hits" toggle)
            item(key = "artist_community_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.artist_community_popular_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (missingHitsCount > 0) {
                        FilterChip(
                            selected = uiState.showMissingHits,
                            onClick = viewModel::toggleShowMissingHits,
                            label = { Text(stringResource(R.string.artist_show_missing_hits)) },
                            leadingIcon = if (uiState.showMissingHits) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            if (displayedCommunityTracks.isEmpty()) {
                item(key = "artist_community_empty") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        val message = if (missingHitsCount > 0 && !uiState.showMissingHits) {
                            stringResource(R.string.artist_community_all_missing, missingHitsCount)
                        } else {
                            stringResource(R.string.artist_community_empty)
                        }
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(
                    items = displayedCommunityTracks,
                    key = { "community_${it.rank}_${it.communityTrack.title}" },
                ) { item ->
                    CommunityTopTrackRow(
                        item = item,
                        isCurrentTrack = item.matchedLibraryTrack?.id != null &&
                            uiState.currentTrackId == item.matchedLibraryTrack.id,
                        onPlay = {
                            item.matchedLibraryTrack?.let { viewModel.playCommunityTrack(it) }
                        },
                    )
                }
            }

            // 5. Discography
            if (albums.isNotEmpty()) {
                item(key = "artist_albums_header") {
                    Text(
                        text = stringResource(R.string.artist_discography_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
                    )
                }
                item(key = "artist_albums_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            items = albums,
                            key = { it.id },
                        ) { album ->
                            AlbumCard(
                                album = album,
                                onClick = { onOpenAlbum(album.id) },
                                modifier = Modifier.width(156.dp),
                            )
                        }
                    }
                }
            }

            // 6. Similar Artists
            if (uiState.similarArtists.isNotEmpty()) {
                item(key = "artist_similar_header") {
                    Text(
                        text = stringResource(R.string.artist_similar_artists_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
                    )
                }
                item(key = "artist_similar_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            items = uiState.similarArtists,
                            key = { "similar_${it.name}" },
                        ) { similar ->
                            SimilarArtistChipCard(
                                item = similar,
                                onClick = {
                                    similar.libraryArtistId?.let(onOpenArtist)
                                },
                            )
                        }
                    }
                }
            }

            // 7. All Songs
            if (tracks.isNotEmpty()) {
                item(key = "artist_tracks_header") {
                    Text(
                        text = stringResource(R.string.artist_all_songs_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 6.dp),
                    )
                }
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> track.id },
                ) { index, track ->
                    TrackRow(
                        track = track,
                        isCurrentTrack = uiState.currentTrackId == track.id,
                        onClick = { viewModel.playTrackAt(index) },
                        onPlayNext = {
                            viewModel.playNext(track)
                            onShowMessage(playingNextMsg)
                        },
                        onAddToQueue = {
                            viewModel.addToQueue(track)
                            onShowMessage(addedToQueueMsg)
                        },
                        onToggleFavorite = { viewModel.toggleFavorite(track.id) },
                        onGoToAlbum = { onOpenAlbum(track.albumId) },
                        onGoToArtist = null,
                        onAddToPlaylist = { playlistTargetTrack = track },
                        onDownloadTrack = {
                            viewModel.downloadTrack(track.id)
                            onShowMessage(downloadStartedMsg)
                        },
                        onRemoveDownload = {
                            viewModel.removeDownload(track.id)
                            onShowMessage(downloadDeletedMsg)
                        },
                        onEditTags = { onEditTrackTags(track.id) },
                    )
                }
            }
        }
    }

    playlistTargetTrack?.let { target ->
        AddToPlaylistSheet(
            playlists = uiState.playlists,
            onDismiss = { playlistTargetTrack = null },
            onSelectPlaylist = { playlist ->
                playlistTargetTrack = null
                viewModel.addTrackToPlaylist(playlist.id, target.id)
                onShowMessage(resources.getString(R.string.playlist_added_toast, playlist.name))
            },
            onCreateNewPlaylist = { name, description ->
                playlistTargetTrack = null
                viewModel.createPlaylistWithTrack(name, description, target.id)
                onShowMessage(resources.getString(R.string.playlist_created_toast, name))
            },
        )
    }
}

@Composable
private fun ArtistBiographyCard(
    profile: ArtistProfileData?,
    isLoading: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.artist_bio_header),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (profile != null && profile.biography != null) {
                    val sourceLabel = when (profile.bioSource) {
                        ArtistBioSource.WIKIPEDIA -> stringResource(R.string.artist_bio_source_wikipedia)
                        ArtistBioSource.SUBSONIC -> stringResource(R.string.artist_bio_source_subsonic)
                        ArtistBioSource.LASTFM -> stringResource(R.string.artist_bio_source_lastfm)
                        ArtistBioSource.NONE -> ""
                    }
                    if (sourceLabel.isNotEmpty()) {
                        MetaBadge(text = sourceLabel, emphasized = true)
                    }
                    if (profile.fromCache) {
                        MetaBadge(text = stringResource(R.string.artist_bio_cached), emphasized = false)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            when {
                isLoading && profile?.biography == null -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.artist_bio_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                !profile?.biography.isNullOrBlank() -> {
                    val bioText = profile!!.biography!!
                    var hasVisualOverflow by remember(bioText) { mutableStateOf(false) }
                    Text(
                        text = bioText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layoutResult ->
                            if (!expanded) {
                                hasVisualOverflow = layoutResult.hasVisualOverflow
                            }
                        },
                    )
                    if (expanded || hasVisualOverflow) {
                        TextButton(
                            onClick = onToggleExpanded,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (expanded) R.string.artist_bio_show_less else R.string.artist_bio_read_more,
                                ),
                            )
                        }
                    }
                }

                profile?.offlineBlocked == true -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.artist_bio_offline_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalTopTrackRow(
    item: PersonalTopTrack,
    isCurrentTrack: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "${item.rank}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (isCurrentTrack) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.width(24.dp),
            textAlign = TextAlign.Center,
        )
        ArtworkImage(
            artworkUri = item.track.artworkUri,
            contentDescription = item.track.title,
            shape = RoundedCornerShape(8.dp),
            fallbackType = ArtworkFallbackType.ALBUM,
            iconSize = 20.dp,
            modifier = Modifier.size(44.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.track.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrentTrack) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.track.albumTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MetaBadge(
            text = stringResource(R.string.artist_plays_count, item.playCount),
            emphasized = isCurrentTrack,
        )
    }
}

@Composable
private fun CommunityTopTrackRow(
    item: ResolvedCommunityTrack,
    isCurrentTrack: Boolean,
    onPlay: () -> Unit,
) {
    val inLibrary = item.isInLibrary
    val rowAlpha = if (inLibrary) 1f else 0.55f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(rowAlpha)
            .then(if (inLibrary) Modifier.clickable(onClick = onPlay) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "${item.rank}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (isCurrentTrack) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.width(24.dp),
            textAlign = TextAlign.Center,
        )
        ArtworkImage(
            artworkUri = item.matchedLibraryTrack?.artworkUri,
            contentDescription = item.communityTrack.title,
            shape = RoundedCornerShape(8.dp),
            fallbackType = ArtworkFallbackType.ALBUM,
            iconSize = 20.dp,
            modifier = Modifier.size(44.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.matchedLibraryTrack?.title ?: item.communityTrack.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrentTrack) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitleParts = buildList {
                item.matchedLibraryTrack?.albumTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
                    ?: item.communityTrack.albumName?.takeIf { it.isNotBlank() }?.let { add(it) }
                item.communityTrack.playCount?.takeIf { it > 0L }?.let { count ->
                    add(stringResource(R.string.artist_listens_count, formatCompactCount(count)))
                }
            }
            if (subtitleParts.isNotEmpty()) {
                Text(
                    text = subtitleParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!inLibrary) {
            MetaBadge(
                text = stringResource(R.string.artist_missing_hit_badge),
                emphasized = false,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.player_play_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SimilarArtistChipCard(
    item: ResolvedSimilarArtist,
    onClick: () -> Unit,
) {
    val inLibrary = item.libraryArtistId != null
    Column(
        modifier = Modifier
            .width(104.dp)
            .alpha(if (inLibrary) 1f else 0.72f)
            .then(if (inLibrary) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            ArtworkImage(
                artworkUri = item.imageUrl,
                contentDescription = item.name,
                shape = CircleShape,
                fallbackType = ArtworkFallbackType.ARTIST,
                iconSize = 32.dp,
                modifier = Modifier.size(76.dp),
            )
            if (inLibrary) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = stringResource(R.string.artist_in_library_badge),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MetaBadge(
    text: String,
    emphasized: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (emphasized) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (emphasized) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

private fun formatCompactCount(count: Long): String = when {
    count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
    else -> count.toString()
}
