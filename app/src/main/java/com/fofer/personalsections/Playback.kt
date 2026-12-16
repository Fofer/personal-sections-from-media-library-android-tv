package com.fofer.personalsections

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Where the player looks for a title's video, in the order it tries them.
 *
 * Imported .strm titles are a small text file that holds a link to a video somewhere
 * else. The server's HLS endpoint answers HTTP 500 for them, but its stream.mpg
 * endpoint answers with the link itself as plain text. So for a .strm title the
 * player reads that link and plays it directly, and only then tries HLS.
 *
 * To change the order or add an endpoint, edit STRM_ORDER and NORMAL_ORDER below.
 */
object Playback {
    enum class Source(val path: String) {
        /** Read the link inside the .strm from stream.mpg, then play that link. */
        STRM_LINK("/dvr/files/%s/stream.mpg"),
        HLS("/dvr/files/%s/hls/master.m3u8"),
        STREAM_MPG("/dvr/files/%s/stream.mpg"),
    }

    val STRM_ORDER = listOf(Source.STRM_LINK, Source.HLS)
    val NORMAL_ORDER = listOf(Source.HLS, Source.STREAM_MPG)

    private const val MAX_LINK_BYTES = 8 * 1024

    fun isStrm(item: LibraryItem): Boolean =
        item.path.trim().lowercase().endsWith(".strm")

    /**
     * A stream link title points at a commercial streaming service. Channels names these
     * files .strmlnk ([Inference] from the server's import naming); .strmlink is accepted too.
     * It plays only in that service's app with the viewer's own sign-in, so this app never
     * tries to play it and never opens the link.
     */
    val STRMLINK_EXTS = listOf(".strmlnk", ".strmlink")

    fun isStrmLink(item: LibraryItem): Boolean = isStrmLinkPath(item.path)

    fun isStrmLinkPath(path: String): Boolean {
        val p = path.trim().lowercase()
        return STRMLINK_EXTS.any { p.endsWith(it) }
    }

    const val STRMLINK_LABEL = "Stream Link"

    const val STRMLINK_MESSAGE =
        "Stream Link: this title opens a streaming service (such as Apple TV). It plays only " +
            "on a device signed in to that service, and it won't play in this app."

    fun sources(item: LibraryItem): List<Source> =
        if (isStrm(item)) STRM_ORDER else NORMAL_ORDER

    fun url(server: String, item: LibraryItem, s: Source): String =
        server.trimEnd('/') + s.path.format(ChannelsApi.enc(item.id))

    /** The mime type to give the player for a server source, or null to let it work it out. */
    fun mimeFor(s: Source): String? = when (s) {
        Source.HLS -> MimeTypes.APPLICATION_M3U8
        Source.STREAM_MPG -> MimeTypes.VIDEO_MP2T
        Source.STRM_LINK -> null
    }

    /** "archive.org" from a link, without a leading "www.", or null. */
    fun hostOf(link: String): String? = try {
        URI(link).host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }

    /** The mime type for a link read from a .strm, by its extension, or null for a plain file. */
    fun mimeForLink(link: String): String? {
        val path = try { URI(link).path.orEmpty().lowercase() } catch (e: Exception) { "" }
        return when {
            path.endsWith(".m3u8") || path.endsWith(".m3u") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    /**
     * Returns the body as a playable link when it is one http or https URL and nothing else,
     * otherwise null. Other schemes (file, content, rtsp and so on) are refused.
     */
    fun parseLink(body: String): String? {
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (lines.size != 1) return null
        val s = lines[0]
        if (s.any { it.isWhitespace() || it.code < 32 }) return null
        val uri = try { URI(s) } catch (e: Exception) { return null }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrEmpty()) return null
        return s
    }

    /**
     * Reads the link inside a .strm title from the server, with a GET. Reads at most 8 KB and
     * accepts only a reply that is one http or https link, so a real video stream is never
     * pulled into memory or mistaken for a link. Call off the main thread.
     */
    fun readStrmLink(server: String, item: LibraryItem): String? {
        @Suppress("DEPRECATION")
        val conn = URL(url(server, item, Source.STRM_LINK)).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode !in 200..299) return null
            val buf = ByteArray(MAX_LINK_BYTES + 1)
            var n = 0
            conn.inputStream.use { input ->
                while (n < buf.size) {
                    val r = input.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
            }
            if (n > MAX_LINK_BYTES) return null
            return parseLink(String(buf, 0, n, Charsets.UTF_8))
        } finally {
            conn.disconnect()
        }
    }

    /**
     * True when the error means this source couldn't be loaded (bad HTTP status,
     * network trouble, or a stream the player couldn't read), so the next source
     * is worth a try. Decoder and audio errors won't get better with another URL.
     */
    fun worthTryingNext(e: PlaybackException): Boolean =
        e.errorCode in 2000..2999 || e.errorCode in 3000..3999

    fun message(item: LibraryItem): String =
        if (isStrm(item))
            "This title's stream link can't be played on this TV right now.\n\n" +
                "It was added to Channels as a link to a video somewhere else, " +
                "and that link didn't play here."
        else
            "This one won't play right now.\n\nTry again in a bit, or pick something else."
}
