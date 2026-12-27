package com.simpleopen.music.folder

import com.simpleopen.music.domain.folder.FolderTreeBuilder
import com.simpleopen.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeBuilderTest {

    private fun track(
        id: Long,
        title: String = "Track $id",
        localPath: String? = null,
        localUri: String? = null,
    ) = Track(
        id = id,
        title = title,
        normalizedTitle = title.lowercase(),
        artistId = 1L,
        artistName = "Artist",
        albumId = 1L,
        albumTitle = "Album",
        localPath = localPath,
        localUri = localUri,
    )

    @Test
    fun buildsNestedFoldersStrippingPrimaryPrefixAndSkipsOnlineOnlyTracks() {
        val tracks = listOf(
            track(1L, localPath = "/storage/emulated/0/Music/Rock/AlbumA/01.flac"),
            track(2L, localPath = "/storage/emulated/0/Music/Rock/AlbumA/02.flac"),
            track(3L, localPath = "/storage/emulated/0/Music/Rock/Single.mp3"),
            track(4L, localPath = "/sdcard/Music/Jazz/KindOfBlue.flac"),
            track(5L, localPath = "/storage/1234-5678/Audio/Live.opus"),
            track(6L, localPath = null, localUri = null), // online-only
        )

        val root = FolderTreeBuilder.build(tracks, currentPath = null)
        assertNull(root.currentPath)
        assertTrue(root.breadcrumbs.single().isRoot)
        assertEquals(listOf("Music", "SD (1234-5678)"), root.subfolders.map { it.name })
        assertTrue(root.directTracks.isEmpty())
        assertEquals(5, root.recursiveTracks.size)

        val musicEntry = root.subfolders.first { it.name == "Music" }
        assertEquals(2, musicEntry.subfolderCount)
        assertEquals(4, musicEntry.recursiveTrackCount)

        val rock = FolderTreeBuilder.build(tracks, currentPath = "Music/Rock")
        assertEquals("Music/Rock", rock.currentPath)
        assertEquals(listOf("Music", "Rock"), rock.breadcrumbs.drop(1).map { it.label })
        assertEquals(listOf("AlbumA"), rock.subfolders.map { it.name })
        assertEquals(listOf(3L), rock.directTracks.map { it.id })
        assertEquals(setOf(1L, 2L, 3L), rock.recursiveTracks.map { it.id }.toSet())
    }

    @Test
    fun fallsBackToRootWhenCurrentPathDoesNotExist() {
        val tracks = listOf(
            track(1L, localPath = "/storage/emulated/0/Music/Track.flac"),
        )
        val view = FolderTreeBuilder.build(tracks, currentPath = "NonExistent/Folder")
        assertNull(view.currentPath)
        assertEquals(listOf("Music"), view.subfolders.map { it.name })
    }

    @Test
    fun parentPathOfHandlesRootAndNestedPaths() {
        assertNull(FolderTreeBuilder.parentPathOf(null))
        assertNull(FolderTreeBuilder.parentPathOf("Music"))
        assertEquals("Music", FolderTreeBuilder.parentPathOf("Music/Rock"))
        assertEquals("Music/Rock", FolderTreeBuilder.parentPathOf("Music/Rock/Album"))
    }
}
