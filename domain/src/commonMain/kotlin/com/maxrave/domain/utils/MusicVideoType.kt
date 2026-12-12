package com.maxrave.domain.utils

import com.maxrave.domain.data.model.streams.YouTubeWatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import com.maxrave.domain.data.model.streams.YouTubeWatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK

/**
 * YouTube says what a track actually is in exactly one place —
 * `watchEndpoint.watchEndpointMusicSupportedConfigs.watchEndpointMusicConfig.musicVideoType` — and
 * every question about audio-vs-video is answered from that string here, so the comparison is
 * spelled once instead of at each call site.
 *
 * Lives in `core/domain` because that is the only module both `core/service/kotlinYtmusicScraper`
 * and `core/data` already depend on; putting it in either of those would invert an existing edge.
 *
 * `null` means YouTube did not say, which is not the same as "audio". It is deliberately never
 * folded into an answer: a response that simply omitted the config must not be recorded as a
 * definite type, because that invented label then outlives the response that lacked it.
 */
object MusicVideoType {
    /**
     * True only when YouTube gave the track a video type. Private uploads are audio tracks.
     *
     * Note this resolves an unknown to false, so it answers "known to be a video", not "not known to
     * be audio". ytmusicapi resolves the same unknown the other way (`.get(video_type or "",
     * "video")`); callers that care which way an unknown falls must branch on [isKnown] first
     * rather than assuming this one.
     *
     * Older database rows can carry display labels such as `"Song"` and `"video"`. Only the types
     * recognized by [normalize] can identify a video.
     */
    fun isVideoSong(musicVideoType: String?): Boolean = isKnown(musicVideoType) && !isAudio(musicVideoType)

    fun isAudio(musicVideoType: String?): Boolean = musicVideoType == MUSIC_VIDEO_TYPE_ATV || isUploadedTrack(musicVideoType)

    /** Older song rows may carry the upload album ID alone. */
    fun isUploadedTrack(
        musicVideoType: String?,
        albumId: String? = null,
    ): Boolean =
        musicVideoType == MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK ||
            albumId?.startsWith("FEmusic_library_privately_owned_release") == true

    /** Whether YouTube reported a type at all. */
    fun isKnown(musicVideoType: String?): Boolean = normalize(musicVideoType) != null

    /**
     * Keeps [musicVideoType] only if it is one of YouTube's own `MUSIC_VIDEO_TYPE_*` values,
     * otherwise null. Anything reaching the app from outside the API — an import file, or a row
     * written by an older build that stored an invented label — goes through here so the column
     * holds either a real type or nothing.
     */
    fun normalize(musicVideoType: String?): String? = musicVideoType?.takeIf { it.startsWith(PREFIX) }

    /** Podcast episodes carry their own variants, e.g. `MUSIC_VIDEO_TYPE_PODCAST_EPISODE`. */
    fun isPodcast(musicVideoType: String?): Boolean = normalize(musicVideoType)?.contains("PODCAST") == true

    private const val PREFIX = "MUSIC_VIDEO_TYPE_"
}
