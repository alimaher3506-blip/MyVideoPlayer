package com.alimaher.myvideoplayer

import java.util.Locale

/**
 * A series, anime or folder bucket produced by [SmartSeriesGrouper].
 *
 * @property title human readable name of the series or folder.
 * @property episodes episodes sorted by their numeric order.
 * @property coverVideo most recently watched episode, used as the row thumbnail.
 * @property key stable identifier of the group, unique across the library.
 */
data class SmartGroup(
    val title: String,
    val episodes: List<Video>,
    val coverVideo: Video,
    val key: String = title.lowercase(Locale.ROOT)
)

/**
 * Groups library videos into real series, anime and folder buckets by cleaning release
 * names before comparing them.
 */
object SmartSeriesGrouper {

    private val extensionPattern = Regex("(?i)\\.(?:mp4|mkv|avi|mov|m4v|webm|ts|m2ts|flv|wmv|mpg|mpeg|3gp|ogv)$")

    private val noiseTagPattern = Regex(
        "(?i)\\b(?:480p|540p|720p|1080p|1440p|2160p|4k|8k|x264|x265|h[._ ]?264|h[._ ]?265|hevc|avc|av1|" +
            "web[-_. ]?dl|webrip|hdrip|brrip|bdrip|bluray|blu[-_. ]?ray|dvdrip|hdtv|hdts|camrip|" +
            "مترجم|مدبلج|مدبلجة)\\b"
    )

    private val episodeMarkerPatterns = listOf(
        Regex("(?i)\\bS\\d{1,2}\\s*[._-]?\\s*E\\d{1,4}\\b"),
        Regex("(?i)\\bS\\d{1,2}\\b"),
        Regex("(?i)\\bE\\d{1,4}\\b"),
        Regex("(?i)\\bEP\\s*\\.?\\s*\\d{1,4}\\b"),
        Regex("(?i)\\bEpisode\\s*\\.?\\s*\\d{1,4}\\b"),
        Regex("الحلقة\\s*\\.?\\s*\\d{1,4}"),
        Regex("الموسم\\s*\\.?\\s*\\d{1,4}"),
        Regex("[-_.\\s]\\d{1,3}\\s*$")
    )

    private val episodeNumberPatterns = listOf(
        Regex("(?i)\\bS\\d{1,2}\\s*[._-]?\\s*E(\\d{1,4})"),
        Regex("(?i)\\bEP?\\s*\\.?\\s*(\\d{1,4})\\b"),
        Regex("(?i)\\bEpisode\\s*\\.?\\s*(\\d{1,4})"),
        Regex("الحلقة\\s*\\.?\\s*(\\d{1,4})"),
        Regex("[-_.\\s](\\d{1,3})\\s*$")
    )

    /**
     * Buckets [videos] into series/anime groups of two or more matching titles, plus folder
     * groups built from the remaining standalone videos.
     *
     * @param videos library videos in any order.
     * @param watchHistoryIds recently watched uris, most recent first.
     * @return series groups first, then folder groups, each with a last-watched cover video.
     */
    fun groupVideos(videos: List<Video>, watchHistoryIds: List<String>): List<SmartGroup> {
        if (videos.isEmpty()) return emptyList()
        val cleanedTitles = videos.map { video -> video to cleanTitle(video.name) }
        val seriesGroups = mutableListOf<SmartGroup>()
        val standalones = mutableListOf<Video>()

        cleanedTitles.groupBy { (_, title) -> title.lowercase(Locale.ROOT) }.forEach { (seriesKey, entries) ->
            if (seriesKey.isNotBlank() && entries.size >= 2) {
                val episodes = sortedEpisodes(entries.map { it.first })
                seriesGroups += SmartGroup(
                    title = entries.first().second,
                    episodes = episodes,
                    coverVideo = coverVideo(episodes, watchHistoryIds),
                    key = "series:$seriesKey"
                )
            } else {
                standalones += entries.map { it.first }
            }
        }

        val folderGroups = standalones
            .groupBy { video -> video.folder.ifBlank { "الفيديوهات" } }
            .map { (folder, folderVideos) ->
                val episodes = sortedEpisodes(folderVideos)
                SmartGroup(
                    title = folder,
                    episodes = episodes,
                    coverVideo = coverVideo(episodes, watchHistoryIds),
                    key = "folder:${folder.lowercase(Locale.ROOT)}"
                )
            }

        return seriesGroups.sortedBy { it.title.lowercase(Locale.ROOT) } +
            folderGroups.sortedBy { it.title.lowercase(Locale.ROOT) }
    }

    /**
     * Removes the file extension, resolution/codec tags and season/episode markers from [name]
     * so identical series compare as equal.
     */
    fun cleanTitle(name: String): String {
        var cleaned = name.replace(extensionPattern, " ").replace('_', ' ').replace('.', ' ')
        cleaned = noiseTagPattern.replace(cleaned, " ")
        episodeMarkerPatterns.forEach { pattern -> cleaned = pattern.replace(cleaned, " ") }
        cleaned = cleaned.replace(Regex("\\s+"), " ").trim().trim('-', '.', '_', ' ')
        return cleaned.ifBlank { name.substringBeforeLast('.', name).ifBlank { name }.trim() }
    }

    /**
     * Reads the numeric episode order from [name] using `SxxExx`, `EPxx` or a trailing number.
     */
    fun episodeNumber(name: String): Int? {
        val base = name.replace(extensionPattern, " ").replace('_', ' ').replace('.', ' ')
        return episodeNumberPatterns.firstNotNullOfOrNull { pattern ->
            pattern.find(base)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }

    private fun sortedEpisodes(videos: List<Video>): List<Video> = videos.sortedWith(
        compareBy<Video> { episodeNumber(it.name) ?: Int.MAX_VALUE }
            .thenBy { it.name.lowercase(Locale.ROOT) }
    )

    private fun coverVideo(episodes: List<Video>, watchHistoryIds: List<String>): Video {
        val episodesByUri = episodes.associateBy { it.uri.toString() }
        return watchHistoryIds.firstNotNullOfOrNull { uri -> episodesByUri[uri] } ?: episodes.first()
    }
}
