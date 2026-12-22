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
}
