package com.simpleopen.music.subsonic

import com.simpleopen.music.data.remote.subsonic.CredentialVault
import com.simpleopen.music.data.remote.subsonic.SubsonicAuth
import com.simpleopen.music.domain.model.StreamingQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicAuthTest {

    @Test
    fun md5TokenAndSaltAuthIsDeterministicAndFollowsOpenSubsonicSpec() {
        // OpenSubsonic docs canonical example: password="sesame", salt="c19b2d"
        // md5("sesamec19b2d") = 26719a1196d2a940705a59634eb18eab
        assertEquals(
            "26719a1196d2a940705a59634eb18eab",
            SubsonicAuth.md5Hex("sesame" + "c19b2d"),
        )

        val params = SubsonicAuth.buildAuthParams(
            username = "joe",
            password = "sesame",
            useLegacyAuth = false,
            salt = "c19b2d",
        ).toMap()

        assertEquals("joe", params["u"])
        assertEquals("26719a1196d2a940705a59634eb18eab", params["t"])
        assertEquals("c19b2d", params["s"])
        assertEquals("1.16.1", params["v"])
        assertEquals("SimpleMusic", params["c"])
        assertEquals("json", params["f"])
        assertNull(params["p"])
    }

    @Test
    fun legacyHexEncodingMatchesSubsonicSpecification() {
        // "sesame" in UTF-8 hex = 736573616d65
        assertEquals("enc:736573616d65", SubsonicAuth.encodeLegacyPassword("sesame"))

        val params = SubsonicAuth.buildAuthParams(
            username = "joe",
            password = "sesame",
            useLegacyAuth = true,
            salt = "ignored",
        ).toMap()

        assertEquals("joe", params["u"])
        assertEquals("enc:736573616d65", params["p"])
        assertNull(params["t"])
        assertNull(params["s"])
    }

    @Test
    fun buildStreamUrlRawVsCellularTranscode() {
        val rawUrl = SubsonicAuth.buildStreamUrl(
            baseUrl = "http://192.168.1.50:4533/",
            songId = "song-42",
            username = "max",
            password = "secret",
            quality = StreamingQuality.RAW,
            salt = "abc123",
        )
        assertTrue(rawUrl.startsWith("http://192.168.1.50:4533/rest/stream?"))
        assertTrue(rawUrl.contains("id=song-42"))
        assertTrue(rawUrl.contains("format=raw"))
        assertFalse(rawUrl.contains("maxBitRate="))

        val cellularUrl = SubsonicAuth.buildStreamUrl(
            baseUrl = "https://music.example.com/rest/",
            songId = "song-42",
            username = "max",
            password = "secret",
            quality = StreamingQuality.OPUS_192,
            salt = "abc123",
        )
        assertTrue(cellularUrl.startsWith("https://music.example.com/rest/stream?"))
        assertFalse(cellularUrl.contains("/rest/rest/"))
        assertTrue(cellularUrl.contains("id=song-42"))
        assertTrue(cellularUrl.contains("format=opus"))
        assertTrue(cellularUrl.contains("maxBitRate=192"))
    }

    @Test
    fun buildDownloadUrlAlwaysUsesRawDownloadEndpointWithoutTranscodeParams() {
        val downloadUrl = SubsonicAuth.buildDownloadUrl(
            baseUrl = "https://music.example.com/",
            songId = "flac-99",
            username = "max",
            password = "secret",
            salt = "xyz789",
        )
        assertTrue(downloadUrl.startsWith("https://music.example.com/rest/download?"))
        assertTrue(downloadUrl.contains("id=flac-99"))
        assertFalse(downloadUrl.contains("maxBitRate="))
        assertFalse(downloadUrl.contains("format="))
        assertTrue(downloadUrl.contains("v=1.16.1"))
        assertTrue(downloadUrl.contains("c=SimpleMusic"))
        assertTrue(downloadUrl.contains("f=json"))
    }

    @Test
    fun buildCoverArtUrlIncludesSizeAndAuth() {
        val coverUrl = SubsonicAuth.buildCoverArtUrl(
            baseUrl = "http://192.168.1.50:4533",
            coverArtId = "al-123",
            username = "max",
            password = "secret",
            size = 600,
            salt = "salt1",
        )
        assertTrue(coverUrl.startsWith("http://192.168.1.50:4533/rest/getCoverArt?"))
        assertTrue(coverUrl.contains("id=al-123"))
        assertTrue(coverUrl.contains("size=600"))
    }

    @Test
    fun credentialVaultEncryptsDecryptsAndStoresPerServerOnJvm() {
        val vault = CredentialVault.createInMemoryForTesting()
        val encrypted1 = vault.encrypt("super-secret-password!")
        val encrypted2 = vault.encrypt("super-secret-password!")

        assertNotEquals(encrypted1, encrypted2) // random IV per encryption
        assertTrue(encrypted1.startsWith("v1:"))
        assertEquals("super-secret-password!", vault.decrypt(encrypted1))
        assertEquals("super-secret-password!", vault.decrypt(encrypted2))

        vault.savePassword(serverId = 7L, password = "navidrome-pass")
        assertTrue(vault.hasPassword(7L))
        assertEquals("navidrome-pass", vault.getPassword(7L))

        vault.deletePassword(7L)
        assertFalse(vault.hasPassword(7L))
        assertNull(vault.getPassword(7L))
    }
}
