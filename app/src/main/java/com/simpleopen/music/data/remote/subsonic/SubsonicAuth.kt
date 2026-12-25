package com.simpleopen.music.data.remote.subsonic

import com.simpleopen.music.domain.model.StreamingQuality
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-Kotlin OpenSubsonic v1.16.1 authentication and URL builder.
 *
 * Supports:
 * - Standard salted MD5 token authentication (`u`, `t = md5(password + salt)`, `s = salt`)
 * - Optional legacy hex-encoded password authentication (`p = enc:<hex>`)
 * - Endpoint URL construction for `ping`, `stream`, `download`, `getCoverArt`, and REST API calls.
 */
object SubsonicAuth {
    const val API_VERSION = "1.16.1"
    const val CLIENT_NAME = "SimpleMusic"
    const val FORMAT_JSON = "json"

    private const val SALT_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val secureRandom = SecureRandom()

    fun generateSalt(length: Int = 12): String {
        val chars = CharArray(length)
        for (i in 0 until length) {
            chars[i] = SALT_ALPHABET[secureRandom.nextInt(SALT_ALPHABET.length)]
        }
        return String(chars)
    }

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            sb.append(HEX_CHARS[value ushr 4])
            sb.append(HEX_CHARS[value and 0x0F])
        }
        return sb.toString()
    }

    /**
     * Legacy Subsonic hex-encoded password format: `enc:<lowercase-hex-utf8>`.
     */
    fun encodeLegacyPassword(password: String): String {
        val bytes = password.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(4 + bytes.size * 2)
        sb.append("enc:")
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            sb.append(HEX_CHARS[value ushr 4])
            sb.append(HEX_CHARS[value and 0x0F])
        }
        return sb.toString()
    }

    fun buildAuthParams(
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
        salt: String = generateSalt(),
    ): List<Pair<String, String>> = buildList {
        add("u" to username)
        if (useLegacyAuth) {
            add("p" to encodeLegacyPassword(password))
        } else {
            add("t" to md5Hex(password + salt))
            add("s" to salt)
        }
        add("v" to API_VERSION)
        add("c" to CLIENT_NAME)
        add("f" to FORMAT_JSON)
    }

    /**
     * Normalizes a user-supplied base URL by trimming whitespace, stripping trailing slashes,
     * and removing a redundant trailing `/rest` path segment.
     */
    fun normalizeBaseUrl(rawUrl: String): String {
        var trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.endsWith("/rest", ignoreCase = true)) {
            trimmed = trimmed.dropLast(5).trimEnd('/')
        }
        return trimmed
    }

    fun buildEndpointUrl(
        baseUrl: String,
        endpoint: String,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
        extraParams: List<Pair<String, String>> = emptyList(),
        salt: String = generateSalt(),
    ): String {
        val normalizedBase = normalizeBaseUrl(baseUrl)
        val cleanEndpoint = endpoint.trimStart('/')
        val allParams = buildList {
            addAll(extraParams)
            addAll(buildAuthParams(username, password, useLegacyAuth, salt))
        }
        val query = allParams.joinToString("&") { (key, value) ->
            "${urlEncode(key)}=${urlEncode(value)}"
        }
        return "$normalizedBase/rest/$cleanEndpoint?$query"
    }

    fun buildPingUrl(
        baseUrl: String,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
        salt: String = generateSalt(),
    ): String = buildEndpointUrl(
        baseUrl = baseUrl,
        endpoint = "ping",
        username = username,
        password = password,
        useLegacyAuth = useLegacyAuth,
        salt = salt,
    )

    /**
     * Builds a `/rest/stream` URL supporting either bit-exact `format=raw` streaming
     * or transcoded streaming (e.g. `format=opus&maxBitRate=192`).
     */
    fun buildStreamUrl(
        baseUrl: String,
        songId: String,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
        format: String = "raw",
        maxBitRateKbps: Int? = null,
        salt: String = generateSalt(),
    ): String {
        val params = buildList {
            add("id" to songId)
            val normalizedFormat = format.trim().ifEmpty { "raw" }
            add("format" to normalizedFormat)
            if (!normalizedFormat.equals("raw", ignoreCase = true) && maxBitRateKbps != null && maxBitRateKbps > 0) {
                add("maxBitRate" to maxBitRateKbps.toString())
            }
        }
        return buildEndpointUrl(
            baseUrl = baseUrl,
            endpoint = "stream",
            username = username,
            password = password,
            useLegacyAuth = useLegacyAuth,
            extraParams = params,
            salt = salt,
        )
    }

    fun buildStreamUrl(
        baseUrl: String,
        songId: String,
        username: String,
        password: String,
        quality: StreamingQuality,
        useLegacyAuth: Boolean = false,
        salt: String = generateSalt(),
    ): String = buildStreamUrl(
        baseUrl = baseUrl,
        songId = songId,
        username = username,
        password = password,
        useLegacyAuth = useLegacyAuth,
        format = quality.formatParam,
        maxBitRateKbps = quality.maxBitRateKbps,
        salt = salt,
    )

    /**
     * Builds a `/rest/download` URL which ALWAYS downloads the untouched original file (never transcoded).
     */
    fun buildDownloadUrl(
        baseUrl: String,
        songId: String,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
        salt: String = generateSalt(),
    ): String = buildEndpointUrl(
        baseUrl = baseUrl,
        endpoint = "download",
        username = username,
        password = password,
        useLegacyAuth = useLegacyAuth,
        extraParams = listOf("id" to songId),
        salt = salt,
    )

    fun buildCoverArtUrl(
        baseUrl: String,
        coverArtId: String,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
        size: Int? = 600,
        salt: String = generateSalt(),
    ): String {
        val params = buildList {
            add("id" to coverArtId)
            if (size != null && size > 0) {
                add("size" to size.toString())
            }
        }
        return buildEndpointUrl(
            baseUrl = baseUrl,
            endpoint = "getCoverArt",
            username = username,
            password = password,
            useLegacyAuth = useLegacyAuth,
            extraParams = params,
            salt = salt,
        )
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )
}
