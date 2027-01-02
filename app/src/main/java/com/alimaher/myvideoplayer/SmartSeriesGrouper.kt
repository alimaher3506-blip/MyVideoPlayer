package com.alimaher.myvideoplayer

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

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
 * Coarse 8x8 luminance fingerprint of a cached thumbnail plus the framing hint read from its
 * letterbox bars. Obfuscated file names cannot be compared as text, so the fingerprint lets the
 * grouper recognise the same show or the same source framing without decoding the video again.
 */
internal class VisualSignature private constructor(
    private val grid: IntArray,
    private val aspectHint: Int,
) {

    /** Mean absolute luminance difference in the 0..255 range; lower means more similar frames. */
    fun distanceTo(other: VisualSignature): Int {
        var total = 0
        for (index in grid.indices) total += abs(grid[index] - other.grid[index])
        return total / grid.size
    }

    fun aspectCompatible(other: VisualSignature): Boolean =
        aspectHint == ASPECT_UNKNOWN || other.aspectHint == ASPECT_UNKNOWN || aspectHint == other.aspectHint

    companion object {
        private const val SIZE = 8
        private const val GRID_CELLS = SIZE * SIZE
        private const val ASPECT_UNKNOWN = 0
        private const val ASPECT_FULL_FRAME = 1
        private const val ASPECT_WIDESCREEN = 2
        private const val LETTERBOX_LUMA = 22

        fun from(bitmap: ImageBitmap): VisualSignature? = runCatching { build(bitmap) }.getOrNull()

        private fun build(bitmap: ImageBitmap): VisualSignature? {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return null
            val pixels = IntArray(width * height)
            bitmap.readPixels(buffer = pixels, startX = 0, startY = 0, width = width, height = height)
            val grid = IntArray(GRID_CELLS)
            val cellWidth = (width / SIZE).coerceAtLeast(1)
            val cellHeight = (height / SIZE).coerceAtLeast(1)
            for (row in 0 until SIZE) {
                val rowStart = row * cellHeight
                val rowEnd = (rowStart + cellHeight).coerceAtMost(height)
                for (column in 0 until SIZE) {
                    val columnStart = column * cellWidth
                    val columnEnd = (columnStart + cellWidth).coerceAtMost(width)
                    var sum = 0L
                    var count = 0
                    for (y in rowStart until rowEnd) {
                        val rowOffset = y * width
                        for (x in columnStart until columnEnd) {
                            val color = pixels[rowOffset + x]
                            sum += ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000
                            count++
                        }
                    }
                    grid[row * SIZE + column] = if (count == 0) 0 else (sum / count).toInt()
                }
            }
            return VisualSignature(grid, aspectHint(grid))
        }

        private fun aspectHint(grid: IntArray): Int {
            val topBand = grid.copyOfRange(0, SIZE).average()
            val bottomBand = grid.copyOfRange(GRID_CELLS - SIZE, GRID_CELLS).average()
            return if (topBand <= LETTERBOX_LUMA && bottomBand <= LETTERBOX_LUMA) ASPECT_WIDESCREEN else ASPECT_FULL_FRAME
        }
    }
}

/**
 * Groups library videos into real collections by combining several weak signals: cleaned release
 * names, folder, resolution tags, duration and thumbnail fingerprints.
 *
 * Videos that match no other video by name or by those signals are left out on purpose, so the
 * smart organizer only lists genuine series and related collections.
 */
object SmartSeriesGrouper {

    private const val MIN_SERIES_SIZE = 2
    private const val MIN_VISUAL_MATCHES = 2
    private const val DURATION_TOLERANCE_MS = 6 * 60 * 1000L
    private const val DURATION_TOLERANCE_PERCENT = 15
    private const val NEAR_DURATION_MS = 60 * 1000L
    private const val NEAR_DURATION_PERCENT = 3
    private const val VISUAL_DISTANCE_THRESHOLD = 26
    private const val UNKNOWN_FOLDER = "الفيديوهات"
    private const val SIGNATURE_CACHE_SIZE = 512

    private const val OBFUSCATED_DIGIT_PERCENT = 30
    private const val OBFUSCATED_MIN_LETTERS = 4
    private const val OBFUSCATED_MIN_LETTER_RUN = 2
    private const val OBFUSCATED_MIN_HASH_LETTERS = 6
    private const val OBFUSCATED_MIN_CLASS_CHANGES = 3

    private val extensionPattern = Regex("(?i)\\.(?:mp4|mkv|avi|mov|m4v|webm|ts|m2ts|flv|wmv|mpg|mpeg|3gp|ogv)$")

    private val noiseTagPattern = Regex(
        "(?i)\\b(?:480p|540p|720p|1080p|1440p|2160p|4k|8k|x264|x265|h[._ ]?264|h[._ ]?265|hevc|avc|av1|" +
            "web[-_. ]?dl|webrip|hdrip|brrip|bdrip|bluray|blu[-_. ]?ray|dvdrip|hdtv|hdts|camrip|" +
            "مترجم|مدبلج|مدبلجة)\\b"
    )

    private val resolutionTags = listOf(
        2160 to Regex("(?i)\\b(?:2160p|4k|uhd)\\b"),
        1440 to Regex("(?i)\\b(?:1440p|qhd)\\b"),
        1080 to Regex("(?i)\\b(?:1080p|fhd)\\b"),
        720 to Regex("(?i)\\b(?:720p|hd)\\b"),
        576 to Regex("(?i)\\b576p\\b"),
        480 to Regex("(?i)\\b(?:480p|sd)\\b"),
        360 to Regex("(?i)\\b360p\\b")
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

    private val letterRunPattern = Regex("\\p{L}{2,}")
    private val yearPattern = Regex("(?<![0-9])(?:19|20)\\d{2}(?![0-9])")
    private val latinVowels = setOf('a', 'e', 'i', 'o', 'u', 'y')

    private val signatureCache: MutableMap<Long, VisualSignature> = Collections.synchronizedMap(
        object : LinkedHashMap<Long, VisualSignature>(SIGNATURE_CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, VisualSignature>): Boolean =
                size > SIGNATURE_CACHE_SIZE
        }
    )

    private data class VideoEntry(
        val video: Video,
        val title: String,
        val folderKey: String,
        val obfuscated: Boolean,
        val resolution: Int,
        val signature: VisualSignature?
    )

    /**
     * Buckets [videos] into series/anime collections of two or more matching titles plus visually
     * matching collections, all computed on [Dispatchers.Default].
     *
     * @param videos library videos in any order.
     * @param watchHistoryIds recently watched uris, most recent first.
     * @return collections with a last-watched cover video; standalone videos are excluded.
     */
    suspend fun groupVideos(videos: List<Video>, watchHistoryIds: List<String>): List<SmartGroup> =
        withContext(Dispatchers.Default) { organize(videos, watchHistoryIds) { video -> cachedSignature(video) } }

    /**
     * Blocking variant of [groupVideos]; [signatureOf] supplies thumbnail fingerprints so the
     * caller decides when cached bitmaps may be read.
     */
    internal fun organize(
        videos: List<Video>,
        watchHistoryIds: List<String>,
        signatureOf: (Video) -> VisualSignature?
    ): List<SmartGroup> {
        if (videos.isEmpty()) return emptyList()
        val entries = videos.map { video ->
            VideoEntry(
                video = video,
                title = cleanTitle(video.name),
                folderKey = folderKey(video),
                obfuscated = isObfuscated(video.name),
                resolution = resolutionBucket(video.name),
                signature = signatureOf(video)
            )
        }

        val namedBuckets = entries.filterNot { it.obfuscated }.groupBy { it.title.lowercase(Locale.ROOT) }
        val seriesCandidates = namedBuckets
            .filter { (key, bucket) -> key.isNotBlank() && bucket.size >= MIN_SERIES_SIZE }
            .values
            .map { bucket -> bucket.toMutableList() }
            .toMutableList()
        val leftovers = mutableListOf<VideoEntry>()
        namedBuckets.forEach { (key, bucket) ->
            if (key.isBlank() || bucket.size < MIN_SERIES_SIZE) leftovers += bucket
        }

        entries.filter { it.obfuscated }.forEach { entry ->
            val target = seriesCandidates
                .filter { candidate -> candidate.any { member -> member.folderKey == entry.folderKey } }
                .map { candidate -> candidate to candidate.sumOf { member -> matchScore(entry, member) } }
                .filter { (_, score) -> score > 0 }
                .maxByOrNull { (_, score) -> score }
                ?.first
            if (target != null) target += entry else leftovers += entry
        }

        val groups = mutableListOf<SmartGroup>()
        seriesCandidates.forEach { members ->
            val episodes = sortedEpisodes(members.map { it.video })
            groups += SmartGroup(
                title = members.first().title,
                episodes = episodes,
                coverVideo = coverVideo(episodes, watchHistoryIds),
                key = "series:${members.first().title.lowercase(Locale.ROOT)}"
            )
        }
        visualClusters(leftovers).forEach { cluster ->
            val episodes = sortedEpisodes(cluster.map { it.video })
            val title = cluster.map { it.title }.distinct().singleOrNull()
                ?: cluster.first().video.folder.ifBlank { UNKNOWN_FOLDER }
            groups += SmartGroup(
                title = title,
                episodes = episodes,
                coverVideo = coverVideo(episodes, watchHistoryIds),
                key = "visual:${cluster.first().folderKey}:${cluster.minOf { it.video.id }}"
            )
        }

        return groups.sortedBy { it.title.lowercase(Locale.ROOT) }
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

    /**
     * True when [name] carries no usable title, for example a download hash such as
     * `47famers2r5j_n.mp4` or a camera stamp, so it can only be grouped by the other signals.
     */
    fun isObfuscated(name: String): Boolean {
        val cleaned = cleanTitle(name).replace(yearPattern, " ")
        val normalized = cleaned.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        if (normalized.isEmpty()) return true
        val digits = normalized.count { it.isDigit() }
        if (digits * 100 >= normalized.length * OBFUSCATED_DIGIT_PERCENT) return true
        val letters = normalized.filter { it.isLetter() }
        if (letters.length < OBFUSCATED_MIN_LETTERS) return true
        val longestRun = letterRunPattern.findAll(cleaned).maxOfOrNull { it.value.length } ?: 0
        if (longestRun < OBFUSCATED_MIN_LETTER_RUN) return true
        if (!cleaned.contains(' ') && classChanges(normalized) >= OBFUSCATED_MIN_CLASS_CHANGES) return true
        val latinOnly = letters.all { it.code < 128 }
        if (!latinOnly) return false
        val hasVowel = letters.any { it in latinVowels }
        return !hasVowel && letters.length >= OBFUSCATED_MIN_HASH_LETTERS
    }

    /** Number of letter to digit switches, high values mark names such as `aXk9Lm2QpR`. */
    private fun classChanges(value: String): Int {
        var changes = 0
        for (index in 1 until value.length) {
            if (value[index].isDigit() != value[index - 1].isDigit()) changes++
        }
        return changes
    }

    /** Resolution bucket from a `1080p`/`720p`/`4k` style tag, or `0` when the name has none. */
    fun resolutionBucket(name: String): Int =
        resolutionTags.firstOrNull { (_, pattern) -> pattern.containsMatchIn(name) }?.first ?: 0

    /**
     * Fingerprint of the cached thumbnail of [video], memoised per video id so repeated grouping
     * runs stay cheap. Videos whose thumbnail is not cached yet have no signature.
     */
    internal fun cachedSignature(video: Video): VisualSignature? {
        signatureCache[video.id]?.let { return it }
        val bitmap = runCatching { VideoThumbnailCache.get(video.id) }.getOrNull() ?: return null
        val signature = VisualSignature.from(bitmap) ?: return null
        signatureCache[video.id] = signature
        return signature
    }

    private fun folderKey(video: Video): String =
        video.folder.trim().ifBlank { UNKNOWN_FOLDER }.lowercase(Locale.ROOT)

    private fun resolutionCompatible(first: VideoEntry, second: VideoEntry): Boolean =
        first.resolution == 0 || second.resolution == 0 || first.resolution == second.resolution

    private fun durationComparable(first: Video, second: Video): Boolean {
        if (first.duration <= 0L || second.duration <= 0L) return true
        val difference = abs(first.duration - second.duration)
        return difference <= DURATION_TOLERANCE_MS ||
            difference * 100 <= max(first.duration, second.duration) * DURATION_TOLERANCE_PERCENT
    }

    private fun durationNearlyEqual(first: Video, second: Video): Boolean {
        if (first.duration <= 0L || second.duration <= 0L) return false
        val difference = abs(first.duration - second.duration)
        return difference <= NEAR_DURATION_MS ||
            difference * 100 <= max(first.duration, second.duration) * NEAR_DURATION_PERCENT
    }

    /**
     * Weighted agreement between two videos; `0` means they cannot belong together. The same
     * folder, a compatible resolution and a duration inside the tolerance are required, while a
     * near identical duration and a matching thumbnail fingerprint raise the score.
     */
    private fun matchScore(first: VideoEntry, second: VideoEntry): Int {
        if (first.folderKey != second.folderKey) return 0
        if (!resolutionCompatible(first, second)) return 0
        if (!durationComparable(first.video, second.video)) return 0
        var score = 1
        if (durationNearlyEqual(first.video, second.video)) score += 2
        val left = first.signature
        val right = second.signature
        if (left != null && right != null &&
            left.aspectCompatible(right) &&
            left.distanceTo(right) <= VISUAL_DISTANCE_THRESHOLD
        ) {
            score += 3
        }
        return score
    }

    private fun visualClusters(leftovers: List<VideoEntry>): List<List<VideoEntry>> {
        val clusters = mutableListOf<List<VideoEntry>>()
        leftovers.groupBy { it.folderKey }.forEach { (_, folderEntries) ->
            if (folderEntries.size < MIN_VISUAL_MATCHES) return@forEach
            val parents = IntArray(folderEntries.size) { it }
            fun root(index: Int): Int {
                var current = index
                while (parents[current] != current) {
                    parents[current] = parents[parents[current]]
                    current = parents[current]
                }
                return current
            }
            for (left in folderEntries.indices) {
                for (right in left + 1 until folderEntries.size) {
                    if (matchScore(folderEntries[left], folderEntries[right]) == 0) continue
                    val leftRoot = root(left)
                    val rightRoot = root(right)
                    if (leftRoot != rightRoot) parents[rightRoot] = leftRoot
                }
            }
            folderEntries.indices
                .groupBy { root(it) }
                .values
                .map { indices -> indices.map { folderEntries[it] } }
                .filter { it.size >= MIN_VISUAL_MATCHES }
                .forEach { cluster -> clusters += cluster }
        }
        return clusters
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
