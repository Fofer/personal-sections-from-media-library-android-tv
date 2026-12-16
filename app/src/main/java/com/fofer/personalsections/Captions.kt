package com.fofer.personalsections

import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaChunkExtractor
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.text.SubtitleParser

/**
 * Closed captions in TV recordings.
 *
 * A recording's captions (CEA-608, "CC1") ride inside the video itself, not as a track of
 * their own, and the player only looks for them where the stream says they're there. The
 * player's own HLS reader assumes CC1 when the playlist says nothing, but finds none when the
 * playlist says CLOSED-CAPTIONS=NONE or the segments are fragmented MP4. The plain stream.mpg
 * reader only looks when the stream's tables declare captions.
 * The player also lists an HLS video's tracks straight from the playlist when the playlist
 * names its codecs ("chunkless preparation"), and then shows captions only if the playlist
 * declares them. Forcing CC1 here wasn't enough on its own (still "No captions" on the TV),
 * so PlayerActivity turns chunkless preparation off and the player lists the tracks it finds
 * in the first segment. [Inference] from Media3 1.5.1's HlsMediaPeriod; not yet checked
 * against the server's playlist.
 *
 * These factories make the player look for CC1 in every video. A video with no captions
 * then shows a CC track that stays blank, so the button can no longer say ahead of time
 * that a video has none.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object Captions {
    /** Caption channel 1, the one US broadcasts carry, the same format the player assumes itself. */
    val CC1: Format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build()

    /** For stream.mpg and other plain MPEG-TS: CC1 unless the stream's tables say otherwise. */
    fun extractors(): DefaultExtractorsFactory = DefaultExtractorsFactory().setTsSubtitleFormats(listOf(CC1))

    /** For HLS: CC1 whenever the playlist declares no captions or declares none at all. */
    fun hlsExtractors(): HlsExtractorFactory = CaptionHlsExtractorFactory()
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private class CaptionHlsExtractorFactory : HlsExtractorFactory {
    private val inner = DefaultHlsExtractorFactory()

    override fun createExtractor(
        uri: Uri,
        format: Format,
        muxedCaptionFormats: List<Format>?,
        timestampAdjuster: TimestampAdjuster,
        responseHeaders: Map<String, List<String>>,
        sniffingExtractorInput: ExtractorInput,
        playerId: PlayerId,
    ): HlsMediaChunkExtractor = inner.createExtractor(
        uri,
        format,
        if (muxedCaptionFormats.isNullOrEmpty()) listOf(Captions.CC1) else muxedCaptionFormats,
        timestampAdjuster,
        responseHeaders,
        sniffingExtractorInput,
        playerId,
    )

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): HlsExtractorFactory {
        inner.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalParseSubtitlesDuringExtraction(parseSubtitlesDuringExtraction: Boolean): HlsExtractorFactory {
        inner.experimentalParseSubtitlesDuringExtraction(parseSubtitlesDuringExtraction)
        return this
    }

    override fun getOutputTextFormat(sourceFormat: Format): Format = inner.getOutputTextFormat(sourceFormat)
}
