package com.simpleopen.music.ui.navigation

object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val SEARCH = "search"
    const val SETTINGS = "settings"

    const val ARG_ALBUM_ID = "albumId"
    const val ALBUM_DETAIL = "album/{$ARG_ALBUM_ID}"
    fun albumDetail(albumId: Long): String = "album/$albumId"

    const val ARG_ARTIST_ID = "artistId"
    const val ARTIST_DETAIL = "artist/{$ARG_ARTIST_ID}"
    fun artistDetail(artistId: Long): String = "artist/$artistId"

    const val ARG_PLAYLIST_ID = "playlistId"
    const val PLAYLIST_DETAIL = "playlist/{$ARG_PLAYLIST_ID}"
    fun playlistDetail(playlistId: Long): String = "playlist/$playlistId"

    const val SERVERS = "settings/servers"
    const val STORAGE = "settings/storage"
    const val FAVORITES = "favorites"
    const val STATS = "stats"

    const val ARG_MIX_ID = "mixId"
    const val SMART_MIX_DETAIL = "mix/{$ARG_MIX_ID}"
    fun smartMixDetail(mixId: String): String = "mix/$mixId"
}
