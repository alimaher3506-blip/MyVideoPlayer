package com.alimaher.myvideoplayer

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.util.UnstableApi
import com.alimaher.myvideoplayer.player.Page9PlayerScreen
import com.alimaher.myvideoplayer.player.PlayerSettings
import com.alimaher.myvideoplayer.player.PlayerUseCases
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.TimeUnit
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import java.util.Locale
import java.io.File

data class Video(
    val id: Long,
    val name: String,
    val uri: Uri,
    val size: Long,
    val duration: Long,
    val folder: String,
    val date: Long
) {
    val durationText: String = format(duration)
    val sizeText: String = formatVideoSize(size)
    val folderMetadata: String = "$folder • \u2066$sizeText\u2069"
}

enum class Page { HOME, SETTINGS, PLAYER }
enum class HomeTab { VIDEOS, FOLDERS, HISTORY }
enum class SortOption(val label: String) { NEWEST("الأحدث"), OLDEST("الأقدم"), NAME("الاسم"), SIZE("الحجم"), DURATION("المدة") }

private data class AppThemeSpec(
    val id: Int,
    val name: String,
    val gradient: List<Color>,
    val surface: Color,
    val accent: Color,
    val isFeatured: Boolean
)

private val appThemeSpecs = listOf(
    AppThemeSpec(0, "أسود OLED", listOf(Color(0xFF000000), Color(0xFF0A0A0A)), Color(0xFF121212), Color(0xFFFF6D00), false),
    AppThemeSpec(1, "برتقالي زاهي", listOf(Color(0xFFFF8C00), Color(0xFFE65C00), Color(0xFFB83D00)), Color(0xFF5A2100), Color(0xFFFFB74D), false),
    AppThemeSpec(2, "داكن", listOf(Color(0xFF121316), Color(0xFF1C1E24)), Color(0xFF23262E), Color(0xFF64B5F6), false),
    AppThemeSpec(3, "أزرق ليلي", listOf(Color(0xFF071324), Color(0xFF0F2342)), Color(0xFF132B4F), Color(0xFF38BDF8), false),
    AppThemeSpec(4, "وردي متوهج", listOf(Color(0xFFF452C2), Color(0xFF9B4A7E), Color(0xFF4A3548)), Color(0xFF4E2646), Color(0xFFFF85D8), true),
    AppThemeSpec(5, "مرجاني دافئ", listOf(Color(0xFFE94068), Color(0xFFEB5E4B), Color(0xFFEE7B34)), Color(0xFF4A1F24), Color(0xFFFF8A65), true),
    AppThemeSpec(6, "أزرق ليموني", listOf(Color(0xFF008FD5), Color(0xFF1F8A70), Color(0xFF9AB800)), Color(0xFF16423C), Color(0xFFAEE800), true),
    AppThemeSpec(7, "أخضر زمردي", listOf(Color(0xFF32E032), Color(0xFF248F24), Color(0xFF2E4A2E)), Color(0xFF1B421B), Color(0xFF69F0AE), true),
    AppThemeSpec(9, "بنفسجي غروب", listOf(Color(0xFF9D4EDD), Color(0xFFD63384), Color(0xFFE85D4A)), Color(0xFF4A1D4E), Color(0xFFFF8FA3), true),
    AppThemeSpec(10, "سماوي محيطي", listOf(Color(0xFF38C6F4), Color(0xFF1D7A9E), Color(0xFF284B59)), Color(0xFF173E4F), Color(0xFF64DFDF), true)
)

private val folderRowShape = RoundedCornerShape(10.dp)
private val videoThumbnailShape = RoundedCornerShape(10.dp)
private val videoRowNameStyle = TextStyle(
    color = Color.White,
    fontSize = 15.sp,
    fontWeight = FontWeight.Bold,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.75f), offset = Offset(0f, 1f), blurRadius = 2f)
)
private val videoRowMetadataStyle = TextStyle(color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)

suspend fun extractAudioToNovaMusic(context: android.content.Context, source: Uri, sourceName: String): Result<Uri> = withContext(Dispatchers.IO) {
    try {
        val resolver = context.contentResolver
        val displayName = sourceName.substringBeforeLast('.', sourceName) + ".mp3"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/NovaPlayer")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }
        val outputUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: error("Unable to create output audio file")
        try {
            resolver.openFileDescriptor(source, "r")?.use { input ->
                resolver.openFileDescriptor(outputUri, "w")?.use { output ->
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(input.fileDescriptor)
                        val audioTrack = (0 until extractor.trackCount).firstOrNull {
                            extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                        } ?: error("No audio track found")
                        extractor.selectTrack(audioTrack)
                        transcodeAudioTrackToAac(extractor, audioTrack, output.fileDescriptor)
                    } finally {
                        extractor.release()
                    }
                } ?: error("Unable to open output audio file")
            } ?: error("Unable to open source video")
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(outputUri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            }
            Result.success(outputUri)
        } catch (error: Throwable) {
            resolver.delete(outputUri, null, null)
            throw error
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}

private fun transcodeAudioTrackToAac(extractor: MediaExtractor, trackIndex: Int, outputDescriptor: java.io.FileDescriptor) {
    val sourceFormat = extractor.getTrackFormat(trackIndex)
    val sourceMime = sourceFormat.getString(MediaFormat.KEY_MIME) ?: error("Unknown audio format")
    val sampleRate = sourceFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    val channelCount = sourceFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    require(sampleRate > 0) { "Invalid audio sample rate" }
    require(channelCount > 0) { "Invalid audio channel count" }
    val encoderMime = MediaFormat.MIMETYPE_AUDIO_AAC
    val encoderFormat = MediaFormat.createAudioFormat(encoderMime, sampleRate, channelCount).apply {
        setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
    }
    val decoder = MediaCodec.createDecoderByType(sourceMime)
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var decoderStarted = false
    var encoderStarted = false
    var muxerStarted = false
    try {
        val hardwareEncoder = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { codec ->
            codec.isEncoder &&
                codec.supportedTypes.any { it.equals(encoderMime, ignoreCase = true) } &&
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) codec.isHardwareAccelerated
                else !codec.name.startsWith("OMX.google.") && !codec.name.startsWith("c2.android."))
        } ?: error("No hardware AAC encoder available")
        val aacEncoder = MediaCodec.createByCodecName(hardwareEncoder.name)
        encoder = aacEncoder
        val outputMuxer = MediaMuxer(outputDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = outputMuxer
        decoder.configure(sourceFormat, null, null, 0)
        aacEncoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        decoder.start()
        decoderStarted = true
        aacEncoder.start()
        encoderStarted = true
        val decoderInfo = MediaCodec.BufferInfo()
        val encoderInfo = MediaCodec.BufferInfo()
        val muxerInfo = MediaCodec.BufferInfo()
        var extractorEos = false
        var decoderEos = false
        var encoderInputEos = false
        var encoderEos = false
        var muxerTrackIndex = -1
        var pendingPcm = ByteArray(0)
        var pendingOffset = 0
        var nextPresentationTimeUs = 0L
        val bytesPerFrame = channelCount * 2
        while (!encoderEos) {
            if (!extractorEos) {
                val inputIndex = decoder.dequeueInputBuffer(10_000)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex) ?: error("Decoder input buffer unavailable")
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        extractorEos = true
                    } else {
                        decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            if (pendingOffset >= pendingPcm.size && !decoderEos) {
                val outputIndex = decoder.dequeueOutputBuffer(decoderInfo, 10_000)
                if (outputIndex >= 0) {
                    val outputBuffer = decoder.getOutputBuffer(outputIndex)
                    if (decoderInfo.size > 0 && outputBuffer != null) {
                        val pcm = outputBuffer.duplicate().apply {
                            position(decoderInfo.offset)
                            limit(decoderInfo.offset + decoderInfo.size)
                        }
                        pendingPcm = ByteArray(pcm.remaining()).also { pcm.get(it) }
                        pendingOffset = 0
                        nextPresentationTimeUs = decoderInfo.presentationTimeUs
                    }
                    if (decoderInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoderEos = true
                    decoder.releaseOutputBuffer(outputIndex, false)
                }
            }

            if (pendingOffset < pendingPcm.size) {
                val inputIndex = aacEncoder.dequeueInputBuffer(0)
                if (inputIndex >= 0) {
                    val inputBuffer = aacEncoder.getInputBuffer(inputIndex) ?: error("Encoder input buffer unavailable")
                    inputBuffer.clear()
                    val availableBytes = minOf(pendingPcm.size - pendingOffset, inputBuffer.remaining())
                    val chunkSize = availableBytes - availableBytes % bytesPerFrame
                    if (chunkSize <= 0) error("AAC encoder input buffer is too small")
                    inputBuffer.put(pendingPcm, pendingOffset, chunkSize)
                    aacEncoder.queueInputBuffer(inputIndex, 0, chunkSize, nextPresentationTimeUs, 0)
                    nextPresentationTimeUs += chunkSize.toLong() * 1_000_000L / bytesPerFrame / sampleRate
                    pendingOffset += chunkSize
                }
            }

            if (decoderEos && pendingOffset >= pendingPcm.size && !encoderInputEos) {
                val inputIndex = aacEncoder.dequeueInputBuffer(10_000)
                if (inputIndex >= 0) {
                    aacEncoder.queueInputBuffer(inputIndex, 0, 0, nextPresentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    encoderInputEos = true
                }
            }

            var outputIndex = aacEncoder.dequeueOutputBuffer(encoderInfo, 0)
            while (outputIndex != MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    check(!muxerStarted) { "AAC encoder output format changed more than once" }
                    muxerTrackIndex = outputMuxer.addTrack(aacEncoder.outputFormat)
                    outputMuxer.start()
                    muxerStarted = true
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    Unit
                } else if (outputIndex >= 0) {
                    val outputBuffer = aacEncoder.getOutputBuffer(outputIndex)
                    if (encoderInfo.size > 0 && outputBuffer != null && encoderInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        check(muxerStarted) { "AAC encoder produced samples before its output format was available" }
                        val encoded = outputBuffer.duplicate().apply {
                            position(encoderInfo.offset)
                            limit(encoderInfo.offset + encoderInfo.size)
                        }.slice()
                        muxerInfo.set(0, encoderInfo.size, encoderInfo.presentationTimeUs, encoderInfo.flags)
                        outputMuxer.writeSampleData(muxerTrackIndex, encoded, muxerInfo)
                    }
                    if (encoderInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encoderEos = true
                    aacEncoder.releaseOutputBuffer(outputIndex, false)
                } else {
                    error("AAC encoder failed with code $outputIndex")
                }
                outputIndex = aacEncoder.dequeueOutputBuffer(encoderInfo, 0)
            }
            if (encoderEos) break
        }
        check(muxerStarted) { "AAC encoder did not produce an output format" }
    } finally {
        if (decoderStarted) runCatching { decoder.stop() }
        decoder.release()
        encoder?.let { codec ->
            if (encoderStarted) runCatching { codec.stop() }
            codec.release()
        }
        muxer?.let { outputMuxer ->
            if (muxerStarted) runCatching { outputMuxer.stop() }
            outputMuxer.release()
        }
    }
}

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { false }
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val display = windowManager.defaultDisplay
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = display.supportedModes.maxByOrNull { it.refreshRate }?.modeId ?: preferredDisplayModeId
            }
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContent { NovaPlayerApp() }
    }

    private fun queryVideos(): List<Video> = runCatching {
        val out = mutableListOf<Video>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED)
        contentResolver.query(collection, projection, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val folder = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val date = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            while (c.moveToNext()) {
                runCatching {
                    val idValue = c.getLong(id)
                    Video(
                        idValue,
                        c.getString(name).orEmpty().ifBlank { "Video" },
                        ContentUris.withAppendedId(collection, idValue),
                        c.getLong(size).coerceAtLeast(0L),
                        c.getLong(duration).coerceAtLeast(0L),
                        c.getString(folder).orEmpty().ifBlank { "الفيديوهات" },
                        c.getLong(date)
                    )
                }.onSuccess { video -> out.add(video) }.onFailure { error ->
                    Log.w("MainActivity", "Skipping malformed video row", error)
                }
            }
        }
        out
    }.getOrElse { error ->
        Log.e("MainActivity", "Unable to query videos safely", error)
        emptyList()
    }

    @Composable
    private fun NovaPlayerApp() {
        var videos by remember { mutableStateOf(emptyList<Video>()) }
        var page by rememberSaveable { mutableStateOf(Page.HOME) }
        var selectedUri by rememberSaveable { mutableStateOf<String?>(null) }
        var splashVisible by rememberSaveable { mutableStateOf(true) }
        var previewThemeId by remember { mutableStateOf<Int?>(null) }
        val selected = videos.firstOrNull { it.uri.toString() == selectedUri }
        val context = LocalContext.current
        val activity = context as? ComponentActivity
        val useCases = remember(context) { PlayerUseCases(context) }
        val scope = rememberCoroutineScope()
        val settings by useCases.observeSettings().collectAsState(initial = PlayerSettings())
        val theme by useCases.observeTheme().collectAsState(initial = 1)
        val themeSpec = appThemeSpecs.firstOrNull { it.id == theme } ?: appThemeSpecs[1]
        val watchedUris by useCases.observeRecentlyWatched().collectAsState(initial = emptyList())
        LaunchedEffect(Unit) {
            delay(1350)
            splashVisible = false
        }
        LaunchedEffect(page, activity) {
            if (page != Page.PLAYER) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        val updateSetting: ((PlayerSettings) -> PlayerSettings) -> Unit = { transform ->
            scope.launch { useCases.updateSettings(transform, settings) }
        }
        val setTheme: (Int) -> Unit = { next -> scope.launch { useCases.saveTheme(next) } }

        val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) videos = queryVideos() }
        LaunchedEffect(Unit) {
            if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) videos = queryVideos()
            else launcher.launch(permission)
        }

        val bgColor = themeSpec.gradient.first()
        val surfaceColor = themeSpec.surface
        val accentColor = themeSpec.accent

        MaterialTheme(colorScheme = darkColorScheme(primary = accentColor, secondary = accentColor, background = bgColor, surface = surfaceColor, onPrimary = Color.White, onSecondary = Color.White, onSurface = Color.White, outline = if (theme == 0) Color(0xFF2C2C2C) else accentColor.copy(alpha = 0.35f))) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(themeSpec.gradient))) {
                    when (page) {
                        Page.HOME -> Home(
                            videos = videos,
                            watchedUris = watchedUris,
                            useCases = useCases,
                            smartGroupingEnabled = settings.smartGroupingEnabled,
                            toggleSmartGrouping = { updateSetting { it.copy(smartGroupingEnabled = !settings.smartGroupingEnabled) } },
                            refresh = { videos = queryVideos() },
                            open = { v ->
                                selectedUri = v.uri.toString()
                                scope.launch { useCases.recordRecentlyWatched(v.uri.toString()) }
                                page = Page.PLAYER
                            },
                            onClearHistory = { scope.launch { useCases.clearRecentlyWatched() } },
                            settings = { page = Page.SETTINGS },
                            accent = accentColor,
                            surface = surfaceColor,
                            gradient = themeSpec.gradient
                        )
                        Page.SETTINGS -> Settings(
                            settings, updateSetting, theme, setTheme, accentColor, themeSpec.gradient,
                            previewThemeId, { previewThemeId = it }
                        ) { page = Page.HOME }
                        Page.PLAYER -> {
                            val playerVideo = selected ?: selectedUri?.let { raw -> Uri.parse(raw).let { uri -> Video(-1L, uri.lastPathSegment ?: "Video", uri, 0L, 0L, "", 0L) } }
                            playerVideo?.let {
                                Page9PlayerScreen(
                                    video = it,
                                    queue = videos,
                                    onBack = { page = Page.HOME },
                                    onDeleteSuccess = { videos = queryVideos() }
                                )
                            }
                        }
                    }
                    if (page == Page.SETTINGS) {
                        previewThemeId?.let { previewId ->
                            val previewSpec = appThemeSpecs.firstOrNull { it.id == previewId } ?: appThemeSpecs[1]
                            MaterialTheme(
                                colorScheme = darkColorScheme(
                                    primary = previewSpec.accent,
                                    secondary = previewSpec.accent,
                                    background = previewSpec.gradient.first(),
                                    surface = previewSpec.surface,
                                    onPrimary = Color.White,
                                    onSecondary = Color.White,
                                    onSurface = Color.White
                                )
                            ) {
                                Home(
                                    videos = videos,
                                    watchedUris = watchedUris,
                                    useCases = useCases,
                                    smartGroupingEnabled = settings.smartGroupingEnabled,
                                    toggleSmartGrouping = { updateSetting { it.copy(smartGroupingEnabled = !settings.smartGroupingEnabled) } },
                                    refresh = { videos = queryVideos() },
                                    open = { v ->
                                        selectedUri = v.uri.toString()
                                        scope.launch { useCases.recordRecentlyWatched(v.uri.toString()) }
                                        page = Page.PLAYER
                                    },
                                    onClearHistory = { scope.launch { useCases.clearRecentlyWatched() } },
                                    settings = { page = Page.SETTINGS },
                                    accent = previewSpec.accent,
                                    surface = previewSpec.surface,
                                    gradient = previewSpec.gradient
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = splashVisible,
                        exit = fadeOut(tween(300)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(themeSpec.gradient)), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(
                                    Modifier
                                        .size(84.dp)
                                        .clip(RoundedCornerShape(26.dp))
                                        .background(Brush.linearGradient(listOf(Color(0xFFFF9800), Color(0xFFEF6C00))))
                                        .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)), RoundedCornerShape(26.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.PlayArrow, "Nova Player", tint = Color.White, modifier = Modifier.size(64.dp))
                                }
                                Text("Nova Player", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun Home(
    videos: List<Video>,
    watchedUris: List<String>,
    useCases: PlayerUseCases,
    smartGroupingEnabled: Boolean,
    toggleSmartGrouping: () -> Unit,
    refresh: () -> Unit,
    open: (Video) -> Unit,
    onClearHistory: () -> Unit,
    settings: () -> Unit,
    accent: Color,
    surface: Color,
    gradient: List<Color>
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val persistedPlaylist by useCases.observeHomePreferences().collectAsState(initial = "")
    var tab by remember { mutableStateOf(HomeTab.VIDEOS) }
    var searchExpanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var folderFilter by remember { mutableStateOf("كل المجلدات") }
    var openedFolder by remember { mutableStateOf<String?>(null) }
    var sortBy by remember { mutableStateOf(SortOption.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var propertyVideos by remember { mutableStateOf<List<Video>?>(null) }
    var confirmDeleteSelection by remember { mutableStateOf(false) }
    var smartGroupingNotice by remember { mutableStateOf<Boolean?>(null) }
    var openedGroupKey by remember { mutableStateOf<String?>(null) }
    var showSelectionMenu by remember { mutableStateOf(false) }
    var renameVideo by remember { mutableStateOf<Video?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteVideo by remember { mutableStateOf<Video?>(null) }
    val scope = rememberCoroutineScope()
    val deleteResults = remember { Channel<Boolean>(Channel.BUFFERED) }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val approved = result.resultCode == android.app.Activity.RESULT_OK
        if (approved) {
            refresh()
            android.widget.Toast.makeText(context, "تم حذف الفيديو من الهاتف والتطبيق", android.widget.Toast.LENGTH_LONG).show()
        }
        deleteResults.trySend(approved)
    }
    val requestDeleteConfirmation: suspend (IntentSender) -> Boolean = { sender ->
        deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        deleteResults.receive()
    }

    val selectionMode = selectedIds.isNotEmpty()
    BackHandler(enabled = selectionMode || openedFolder != null || searchExpanded || openedGroupKey != null) {
        when {
            selectionMode -> selectedIds = emptySet()
            openedGroupKey != null -> openedGroupKey = null
            openedFolder != null -> openedFolder = null
            searchExpanded -> { searchExpanded = false; query = "" }
        }
    }

    val sortedVideos = remember(videos, sortBy) {
        when (sortBy) {
            SortOption.NEWEST -> videos.sortedByDescending { it.date }
            SortOption.OLDEST -> videos.sortedBy { it.date }
            SortOption.NAME -> videos.sortedBy { it.name.lowercase() }
            SortOption.SIZE -> videos.sortedByDescending { it.size }
            SortOption.DURATION -> videos.sortedByDescending { it.duration }
        }
    }

    val visible = remember(sortedVideos, query, folderFilter, openedFolder) {
        sortedVideos.filter {
            it.name.contains(query, true) &&
            (openedFolder == null || it.folder == openedFolder) &&
            (openedFolder != null || folderFilter == "كل المجلدات" || it.folder == folderFilter)
        }
    }

    val smartGroups by produceState(initialValue = emptyList<SmartGroup>(), visible, watchedUris) {
        value = runCatching { SmartSeriesGrouper.groupVideos(visible, watchedUris) }.getOrElse { error ->
            Log.w("MainActivity", "Smart grouping failed; showing flat videos", error)
            emptyList()
        }
    }
    val openedGroup = remember(smartGroups, openedGroupKey) {
        openedGroupKey?.let { key -> smartGroups.firstOrNull { it.key == key } }
    }
    val libraryVideos = openedGroup?.episodes ?: visible
    LaunchedEffect(smartGroupingNotice) {
        if (smartGroupingNotice != null) {
            delay(2200)
            smartGroupingNotice = null
        }
    }
    val historyVideos = remember(videos, watchedUris) {
        watchedUris.mapNotNull { uriStr -> videos.firstOrNull { it.uri.toString() == uriStr } }
    }
    val resumePositions by useCases.observeAllResumePositions().collectAsState(initial = emptyMap())
    val availableFolders = remember(videos) {
        videos.map { it.folder }.distinct().take(6)
    }
    val folders = remember(videos) {
        videos.groupBy { it.folder }.toList()
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(gradient))) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    modifier = Modifier.padding(vertical = 4.dp),
                    expandedHeight = 46.dp,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.28f)),
                    title = {
                        Box(
                            Modifier.size(28.dp).background(accent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(selectedIds.size.toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    },
                    navigationIcon = { IconButton({ selectedIds = emptySet() }) { Icon(Icons.Default.Close, "إلغاء", tint = Color.White) } },
                    actions = {
                        IconButton({
                            selectedIds = if (selectedIds.size == visible.size) emptySet() else visible.map { it.id }.toSet()
                        }) { Icon(Icons.Default.SelectAll, "تحديد الكل", tint = Color.White) }
                        IconButton({
                            val uris = ArrayList(videos.filter { it.id in selectedIds }.map { it.uri })
                            if (uris.isNotEmpty()) {
                                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply { type = "video/*"; putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) }
                                context.startActivity(Intent.createChooser(intent, "مشاركة"))
                            }
                            selectedIds = emptySet()
                        }) { Icon(Icons.Default.Share, "مشاركة", tint = Color.White) }
                        IconButton({ confirmDeleteSelection = true }) { Icon(Icons.Default.Delete, "حذف", tint = Color.White) }
                        Box {
                            IconButton({ showSelectionMenu = true }) { Icon(Icons.Default.MoreVert, "المزيد", tint = Color.White) }
                            DropdownMenu(expanded = showSelectionMenu, onDismissRequest = { showSelectionMenu = false }, containerColor = Color(0xF51A1B20)) {
                                DropdownMenuItem(text = { Text("تحويل إلى MP3", color = Color.White) }, onClick = {
                                    showSelectionMenu = false
                                    val selected = videos.filter { it.id in selectedIds }
                                    scope.launch {
                                        val failed = selected.count { video -> extractAudioToNovaMusic(context, video.uri, video.name).isFailure }
                                        val message = if (failed == 0) "تم حفظ ملفات MP3 في Music/NovaPlayer" else "تعذر تحويل $failed من الملفات إلى MP3"
                                        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                                    }
                                })
                                DropdownMenuItem(text = { Text("إضافة إلى قائمة التشغيل", color = Color.White) }, onClick = {
                                    showSelectionMenu = false
                                    val selected = videos.filter { it.id in selectedIds }
                                    scope.launch {
                                        val entries = (persistedPlaylist.split('\n').filter { it.isNotBlank() } + selected.map { it.uri.toString() }).distinct()
                                        useCases.saveHomePreferences(entries.joinToString("\n"))
                                    }
                                    android.widget.Toast.makeText(context, "تمت إضافة العناصر إلى قائمة التشغيل", android.widget.Toast.LENGTH_SHORT).show()
                                    selectedIds = emptySet()
                                })
                                DropdownMenuItem(text = { Text("الخصائص", color = Color.White) }, onClick = {
                                    showSelectionMenu = false
                                    propertyVideos = runCatching { videos.filter { it.id in selectedIds } }.getOrNull()?.takeIf { it.isNotEmpty() }
                                    selectedIds = emptySet()
                                })
                            }
                        }
                    }
                )
            } else {
                TopAppBar(
                    modifier = Modifier.padding(vertical = 4.dp),
                    expandedHeight = 46.dp,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.28f)),
                    title = {
                        val group = openedGroup
                        if (group != null) {
                            Row(
                                Modifier.fillMaxWidth().clip(CircleShape).clickable { openedGroupKey = null }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "← ${group.title}",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (openedFolder != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton({ openedFolder = null }) { Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White) }
                                Text(openedFolder!!, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else if (searchExpanded) {
                            Row(
                                Modifier.fillMaxWidth().height(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .border(BorderStroke(1.dp, Color.White), CircleShape)
                                    .padding(start = 16.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                    cursorBrush = SolidColor(Color.White),
                                    decorationBox = { innerTextField ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (query.isEmpty()) Text("ابحث عن فيديو...", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                                            innerTextField()
                                        }
                                    }
                                )
                                IconButton(
                                    onClick = {
                                        query = ""
                                        searchExpanded = false
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Close, "إغلاق البحث", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        } else {
                            Text(stringResource(R.string.app_name), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        }
                    },
                    actions = {
                        IconButton({
                            if (searchExpanded) {
                                query = ""
                                searchExpanded = false
                            } else {
                                searchExpanded = true
                            }
                        }) { Icon(Icons.Default.Search, "بحث", tint = Color.White) }
                        Box {
                            IconButton({ showSortMenu = true }) { Icon(Icons.Default.Sort, "ترتيب", tint = Color.White) }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }, containerColor = Color(0xF51A1B20)) {
                                SortOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.label, color = if (sortBy == opt) accent else Color.White) },
                                        onClick = { sortBy = opt; showSortMenu = false }
                                    )
                                }
                            }
                        }
                        IconButton({
                            val enableSmartGrouping = !smartGroupingEnabled
                            toggleSmartGrouping()
                            smartGroupingNotice = enableSmartGrouping
                            if (enableSmartGrouping) {
                                scope.launch {
                                    val orderedUris = runCatching {
                                        SmartSeriesGrouper.groupVideos(videos, watchedUris)
                                            .flatMap { it.episodes }
                                            .map { it.uri.toString() }
                                            .distinct()
                                    }.getOrDefault(emptyList())
                                    if (orderedUris.isNotEmpty()) {
                                        useCases.saveHomePreferences(orderedUris.joinToString("\n"))
                                    }
                                }
                            }
                        }) {
                            BrickPyramidIcon(
                                tint = if (smartGroupingEnabled) MaterialTheme.colorScheme.primary else Color.White,
                                label = "التنظيم الذكي"
                            )
                        }
                        IconButton(settings) { Icon(Icons.Default.Settings, "الإعدادات", tint = Color.White) }
                    }
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.Black.copy(alpha = 0.28f), contentColor = Color.White, tonalElevation = 0.dp, modifier = Modifier.height(54.dp)) {
                NavigationBarItem(tab == HomeTab.VIDEOS, { tab = HomeTab.VIDEOS; openedFolder = null }, modifier = Modifier.padding(vertical = 4.dp), icon = { Icon(Icons.Default.VideoLibrary, null, Modifier.size(21.dp)) }, label = { Text("الفيديوهات", fontSize = 11.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = surface.copy(alpha = 0.85f), unselectedIconColor = Color.White.copy(alpha = 0.7f), unselectedTextColor = Color.White.copy(alpha = 0.7f)))
                NavigationBarItem(tab == HomeTab.FOLDERS, { tab = HomeTab.FOLDERS; openedFolder = null }, modifier = Modifier.padding(vertical = 4.dp), icon = { Icon(Icons.Default.Folder, null, Modifier.size(21.dp)) }, label = { Text("المجلدات", fontSize = 11.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = surface.copy(alpha = 0.85f), unselectedIconColor = Color.White.copy(alpha = 0.7f), unselectedTextColor = Color.White.copy(alpha = 0.7f)))
                NavigationBarItem(tab == HomeTab.HISTORY, { tab = HomeTab.HISTORY; openedFolder = null }, modifier = Modifier.padding(vertical = 4.dp), icon = { Icon(Icons.Default.History, null, Modifier.size(21.dp)) }, label = { Text("السجل", fontSize = 11.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = surface.copy(alpha = 0.85f), unselectedIconColor = Color.White.copy(alpha = 0.7f), unselectedTextColor = Color.White.copy(alpha = 0.7f)))
            }
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (tab == HomeTab.VIDEOS && openedFolder == null) {
                item(key = "home_folder_filters", contentType = "folder_filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item(key = "all_folders", contentType = "folder_filter") {
                            FilterChip(
                                selected = folderFilter == "كل المجلدات",
                                onClick = { folderFilter = "كل المجلدات" },
                                label = { Text("الكل", fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = surface.copy(alpha = 0.85f),
                                    selectedContainerColor = accent,
                                    labelColor = Color.White,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                        availableFolders.forEach { folder ->
                            item(key = "folder_$folder", contentType = "folder_filter") {
                                FilterChip(
                                    selected = folderFilter == folder,
                                    onClick = { folderFilter = folder },
                                    label = { Text(folder, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = surface.copy(alpha = 0.85f),
                                        selectedContainerColor = accent,
                                        labelColor = Color.White,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }
                    }
                }
                if (historyVideos.isNotEmpty() && query.isEmpty()) {
                    item(key = "recently_watched_heading", contentType = "section_heading") {
                        Text("شاهدتها مؤخرًا", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    item(key = "recently_watched_list", contentType = "recently_watched_list") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(historyVideos.take(8), key = { "hist_${it.uri}" }, contentType = { "compact_video_card" }) { vid ->
                                CompactVideoCard(vid, resumePositions, accent, open)
                            }
                        }
                    }
                }
            }

            if (tab == HomeTab.HISTORY) {
                item(key = "history_heading", contentType = "section_heading") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("سجل المشاهدة (${historyVideos.size})", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (historyVideos.isNotEmpty()) {
                            TextButton(onClearHistory) { Text("مسح السجل", color = accent, fontSize = 12.sp) }
                        }
                    }
                }
                if (historyVideos.isEmpty()) {
                    item(key = "empty_history", contentType = "empty_state") { Text("لا توجد فيديوهات في السجل بعد", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(vertical = 24.dp)) }
                } else {
                    items(historyVideos, key = { it.id }, contentType = { "video_row" }) { vid ->
                        VideoRow(vid, resumePositions, accent, selectedIds.contains(vid.id),
                            onClick = { if (selectionMode) selectedIds = if (vid.id in selectedIds) selectedIds - vid.id else selectedIds + vid.id else open(vid) },
                            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); selectedIds = selectedIds + vid.id },
                            onInfo = { propertyVideos = listOf(vid) },
                            onExtract = {
                                scope.launch {
                                    extractAudioToNovaMusic(context, vid.uri, vid.name)
                                        .onSuccess { android.widget.Toast.makeText(context, "تم حفظ الصوت في Music/NovaPlayer", android.widget.Toast.LENGTH_LONG).show() }
                                        .onFailure { android.widget.Toast.makeText(context, "تعذر استخراج الصوت: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
                                }
                            },
                            onAddToPlaylist = {
                                scope.launch {
                                    val entries = (persistedPlaylist.split('\n').filter { it.isNotBlank() } + vid.uri.toString()).distinct()
                                    useCases.saveHomePreferences(entries.joinToString("\n"))
                                }
                                android.widget.Toast.makeText(context, "تمت إضافة الفيديو إلى قائمة التشغيل", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            onRename = { renameVideo = vid; renameText = vid.name },
                            onDelete = { deleteVideo = vid }
                        )
                    }
                }
            } else if (tab == HomeTab.FOLDERS && openedFolder == null) {
                items(folders, key = { "folder_${it.first}" }, contentType = { "folder_row" }) { (folder, items) ->
                    FolderRow(folder, items.size, accent) { openedFolder = folder }
                }
            } else if (smartGroupingEnabled && tab == HomeTab.VIDEOS && openedFolder == null && openedGroup == null) {
                if (smartGroups.isEmpty()) {
                    item(key = "empty_smart_groups", contentType = "empty_state") {
                        Text(
                            "لا توجد مجموعات مرتبطة بعد",
                            color = Color.Gray,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }
                items(smartGroups, key = { "smart_group_${it.key}" }, contentType = { "smart_group" }) { group ->
                    SmartGroupRow(group, resumePositions, accent, surface) { openedGroupKey = group.key }
                }
            } else {
                items(libraryVideos, key = { it.id }, contentType = { "video_row" }) { vid ->
                    VideoRow(vid, resumePositions, accent, selectedIds.contains(vid.id),
                        onClick = { if (selectionMode) selectedIds = if (vid.id in selectedIds) selectedIds - vid.id else selectedIds + vid.id else open(vid) },
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); selectedIds = selectedIds + vid.id },
                        onInfo = { propertyVideos = listOf(vid) },
                        onExtract = {
                            scope.launch {
                                extractAudioToNovaMusic(context, vid.uri, vid.name)
                                    .onSuccess { android.widget.Toast.makeText(context, "تم حفظ الصوت في Music/NovaPlayer", android.widget.Toast.LENGTH_LONG).show() }
                                    .onFailure { android.widget.Toast.makeText(context, "تعذر استخراج الصوت: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
                            }
                        },
                        onAddToPlaylist = {
                            scope.launch {
                                val entries = (persistedPlaylist.split('\n').filter { it.isNotBlank() } + vid.uri.toString()).distinct()
                                useCases.saveHomePreferences(entries.joinToString("\n"))
                            }
                            android.widget.Toast.makeText(context, "تمت إضافة الفيديو إلى قائمة التشغيل", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        onRename = { renameVideo = vid; renameText = vid.name },
                        onDelete = { deleteVideo = vid }
                    )
                }
            }
            item(key = "home_bottom_space", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }

    smartGroupingNotice?.let { enabled ->
        Box(
            Modifier
                .align(Alignment.BottomCenter).padding(bottom = 84.dp)
                .clip(CircleShape)
                .background(Color(0xEB323336))
                .padding(horizontal = 18.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (enabled) "تم تشغيل التنظيم الذكي" else "تم إيقاف التنظيم الذكي",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
        }
    }
    propertyVideos?.let { selectedVideos ->
        val details = runCatching {
            if (selectedVideos.size == 1) {
                val video = selectedVideos.single()
                "الاسم: ${video.name}\nالمجلد: ${video.folder}\nالحجم: ${video.sizeText}\nالمدة: ${video.durationText}"
            } else {
                val totalBytes = selectedVideos.fold(0L) { total, video ->
                    val size = video.size.coerceAtLeast(0L)
                    if (Long.MAX_VALUE - total < size) Long.MAX_VALUE else total + size
                }
                "عدد الفيديوهات: ${selectedVideos.size}\nالحجم الإجمالي: ${String.format(Locale.US, "%.1f MB", totalBytes / (1024.0 * 1024.0))}"
            }
        }.getOrElse { "تعذر قراءة خصائص الفيديو" }
        AlertDialog(
            onDismissRequest = { propertyVideos = null },
            containerColor = surface,
            title = { Text("خصائص الفيديو", color = Color.White, fontSize = 16.sp) },
            text = { Text(details, color = Color.White, fontSize = 13.sp) },
            confirmButton = { TextButton({ propertyVideos = null }) { Text("إغلاق", color = accent) } }
        )
    }
    if (confirmDeleteSelection) {
        val selectedVideos = videos.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { confirmDeleteSelection = false },
            containerColor = surface,
            title = { Text("حذف الفيديوهات المحددة؟", color = Color.White) },
            text = { Text("سيتم حذف ${selectedVideos.size} فيديو نهائيًا.", color = Color.White) },
            confirmButton = {
                TextButton({
                    confirmDeleteSelection = false
                    selectedIds = emptySet()
                    scope.launch {
                        val outcome = deleteVideosFromDevice(context, selectedVideos.map { it.uri }, requestDeleteConfirmation)
                        if (outcome.deleted > 0 && !outcome.confirmationRequested) {
                            refresh()
                            android.widget.Toast.makeText(context, "تم حذف الفيديوهات من الهاتف والتطبيق", android.widget.Toast.LENGTH_LONG).show()
                        }
                        if (outcome.failed > 0) {
                            android.widget.Toast.makeText(context, "تعذر حذف ${outcome.failed} من الفيديوهات", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("حذف", color = Color.Red) }
            },
            dismissButton = { TextButton({ confirmDeleteSelection = false }) { Text("إلغاء", color = accent) } }
        )
    }
    renameVideo?.let { video ->
        AlertDialog(
            onDismissRequest = { renameVideo = null },
            containerColor = surface,
            title = { Text("إعادة تسمية الملف", color = Color.White) },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true, label = { Text("الاسم") }) },
            confirmButton = {
                TextButton({
                    val name = renameText.trim()
                    if (name.isNotEmpty()) {
                        context.contentResolver.update(video.uri, ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, name) }, null, null)
                        refresh()
                    }
                    renameVideo = null
                }) { Text("حفظ", color = accent) }
            },
            dismissButton = { TextButton({ renameVideo = null }) { Text("إلغاء", color = accent) } }
        )
    }
    deleteVideo?.let { video ->
        AlertDialog(
            onDismissRequest = { deleteVideo = null },
            containerColor = surface,
            title = { Text("حذف الفيديو؟", color = Color.White) },
            text = { Text(video.name, color = Color.White) },
            confirmButton = {
                TextButton({
                    deleteVideo = null
                    scope.launch {
                        val outcome = deleteVideosFromDevice(context, listOf(video.uri), requestDeleteConfirmation)
                        if (outcome.deleted > 0 && !outcome.confirmationRequested) {
                            refresh()
                            android.widget.Toast.makeText(context, "تم حذف الفيديو من الهاتف والتطبيق", android.widget.Toast.LENGTH_LONG).show()
                        }
                        if (outcome.failed > 0) {
                            android.widget.Toast.makeText(context, "تعذر حذف الفيديو؛ تحقق من صلاحية الوصول للملف", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("حذف", color = Color.Red) }
            },
            dismissButton = { TextButton({ deleteVideo = null }) { Text("إلغاء", color = accent) } }
        )
    }
    }
}

@Composable
private fun Thumbnail(
    video: Video,
    progress: Float,
    modifier: Modifier = Modifier,
    accent: Color,
    shape: Shape = RectangleShape
) {
    val context = LocalContext.current
    val cachedThumbnail = remember(video.id) { runCatching { VideoThumbnailCache.get(video.id) }.getOrNull() }
    val thumbnail by if (cachedThumbnail != null) {
        rememberUpdatedState(cachedThumbnail)
    } else {
        produceState<ImageBitmap?>(initialValue = null, key1 = video.id) {
            value = runCatching { VideoThumbnailCache.load(context, video.id, video.uri) }
                .getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    Log.w("MainActivity", "Thumbnail failed for ${video.id}", error)
                    null
                }
        }
    }

    Box(modifier.clip(shape).background(Color(0xFF1A1A1A))) {
        thumbnail?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        if (progress > 0.02f) {
            Box(Modifier.fillMaxWidth().height(3.dp).align(Alignment.BottomStart).background(Color.White.copy(0.25f))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(accent))
            }
        }
        Box(
            modifier = Modifier.align(Alignment.BottomStart)
                .padding(3.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 3.dp, vertical = 1.dp)
        ) {
            Text(
                text = video.durationText,
                style = TextStyle(color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompactVideoCard(video: Video, resumePositions: Map<String, Long>, accent: Color, open: (Video) -> Unit) {
    val progress = remember(video.id, video.duration, resumePositions) {
        if (video.duration > 0) ((resumePositions[video.uri.toString()] ?: 0L).toFloat() / video.duration).coerceIn(0f, 1f) else 0f
    }
    Column(
        Modifier.width(96.dp).clickable { open(video) },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Thumbnail(video, progress, Modifier.width(96.dp).height(124.dp), accent, videoThumbnailShape)
        Text(
            video.name.substringBeforeLast('.'),
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun BrickPyramidIcon(tint: Color, label: String) {
    Canvas(Modifier.size(24.dp).semantics { this.contentDescription = label }) {
        val mortar = 1.5.dp.toPx()
        val brickWidth = 4.dp.toPx()
        val brickHeight = 3.75.dp.toPx()
        val rows = 4
        val totalHeight = rows * brickHeight + (rows - 1) * mortar
        for (row in 0 until rows) {
            val count = row + 1
            val rowWidth = count * brickWidth + (count - 1) * mortar
            val left = (size.width - rowWidth) / 2f
            val top = (size.height - totalHeight) / 2f + row * (brickHeight + mortar)
            repeat(count) { column ->
                drawRect(
                    color = tint,
                    topLeft = Offset(left + column * (brickWidth + mortar), top),
                    size = Size(brickWidth, brickHeight)
                )
            }
        }
    }
}

@Composable
private fun SmartGroupRow(
    group: SmartGroup,
    resumePositions: Map<String, Long>,
    accent: Color,
    surface: Color,
    onClick: () -> Unit
) {
    val cover = group.coverVideo
    val progress = remember(cover.id, cover.duration, resumePositions) {
        if (cover.duration > 0) ((resumePositions[cover.uri.toString()] ?: 0L).toFloat() / cover.duration).coerceIn(0f, 1f) else 0f
    }
    Row(
        Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(10.dp))
            .background(surface.copy(alpha = 0.9f)).clickable(onClick = onClick).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Thumbnail(cover, progress, Modifier.width(116.dp).height(76.dp), accent, videoThumbnailShape)
            Box(
                Modifier.align(Alignment.BottomEnd).padding(3.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "${group.episodes.size} حلقات",
                    style = TextStyle(color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
        }
        Text(
            group.title,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp).weight(1f)
        )
        Icon(Icons.Default.KeyboardArrowLeft, "فتح المجموعة", tint = Color.White, modifier = Modifier.padding(end = 6.dp).size(24.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoRow(
    video: Video,
    resumePositions: Map<String, Long>,
    accent: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onInfo: () -> Unit,
    onExtract: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val progress = remember(video.id, video.duration, resumePositions) {
        if (video.duration > 0) ((resumePositions[video.uri.toString()] ?: 0L).toFloat() / video.duration).coerceIn(0f, 1f) else 0f
    }
    var showMenu by remember { mutableStateOf(false) }
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val rowOnClick = remember(video.id) { { currentOnClick() } }
    val rowOnLongClick = remember(video.id) { { currentOnLongClick() } }
    val selectionGreen = Color(0xFF00C853)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(80.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) selectionGreen.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(onClick = rowOnClick, onLongClick = rowOnLongClick)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Thumbnail(video, progress, Modifier.width(116.dp).height(76.dp), accent, videoThumbnailShape)
            if (isSelected) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(4.dp).size(24.dp)
                        .clip(CircleShape).background(selectionGreen),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Check, "تم التحديد", tint = Color.White, modifier = Modifier.size(17.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal = 10.dp).weight(1f), verticalArrangement = Arrangement.Center) {
            Text(video.name, style = videoRowNameStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(video.folderMetadata, style = videoRowMetadataStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        Box {
            IconButton({ showMenu = true }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.MoreVert, null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = Color(0xF51A1B20)) {
                DropdownMenuItem(text = { Text("مشاركة", color = Color.White, fontSize = 13.sp) }, onClick = {
                    showMenu = false
                    val intent = Intent(Intent.ACTION_SEND).apply { type = "video/*"; putExtra(Intent.EXTRA_STREAM, video.uri) }
                    context.startActivity(Intent.createChooser(intent, "مشاركة"))
                })
                DropdownMenuItem(text = { Text("تحويل إلى MP3 / استخراج الصوت", color = Color.White, fontSize = 13.sp) }, onClick = {
                    showMenu = false
                    onExtract()
                })
                DropdownMenuItem(text = { Text("إضافة إلى قائمة التشغيل", color = Color.White, fontSize = 13.sp) }, onClick = {
                    showMenu = false
                    onAddToPlaylist()
                })
                DropdownMenuItem(text = { Text("إعادة التسمية", color = Color.White, fontSize = 13.sp) }, onClick = {
                    showMenu = false
                    onRename()
                })
                DropdownMenuItem(text = { Text("حذف", color = Color.White, fontSize = 13.sp) }, onClick = {
                    showMenu = false
                    onDelete()
                })
                DropdownMenuItem(text = { Text("الخصائص", color = Color.White, fontSize = 13.sp) }, onClick = { showMenu = false; onInfo() })
            }
        }
    }
}

@Composable
private fun FolderRow(folder: String, count: Int, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).clip(folderRowShape).clickable(onClick = onClick).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Folder, null, tint = accent, modifier = Modifier.size(36.dp))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(folder, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count فيديو", color = Color.Gray, fontSize = 11.sp)
        }
        Icon(Icons.Default.ChevronLeft, null, tint = Color.Gray)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun Settings(
    settings: PlayerSettings,
    update: ((PlayerSettings) -> PlayerSettings) -> Unit,
    theme: Int,
    setTheme: (Int) -> Unit,
    accent: Color,
    gradient: List<Color>,
    previewThemeId: Int?,
    setPreviewTheme: (Int?) -> Unit,
    back: () -> Unit
) {
    BackHandler(enabled = true, onBack = back)
    val haptics = LocalHapticFeedback.current
    val capsuleShape = RoundedCornerShape(26.dp)
    val capsuleFill = Color.White.copy(alpha = 0.09f)
    val capsuleBorder = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    val toolbarTools = listOf(
        "speed" to "السرعة",
        "sleep" to "مؤقت النوم",
        "screenshot" to "لقطة الشاشة",
        "background" to "التشغيل في الخلفية",
        "mute" to "كتم الصوت",
        "orientation" to "تدوير الشاشة"
    )
    val defaultToolbarOrder = toolbarTools.map { it.first }
    fun normalizeToolbarOrder(raw: String): List<String> {
        val configured = raw.split(',')
            .map { it.trim() }
            .filter { it in defaultToolbarOrder }
            .distinct()
        return configured + defaultToolbarOrder.filterNot(configured::contains)
    }
    // Held stable so the drag gesture handler never writes into a detached state object.
    val toolbarOrderState = remember { mutableStateOf(normalizeToolbarOrder(settings.toolbarOrder)) }
    val toolbarOrder = toolbarOrderState.value
    LaunchedEffect(settings.toolbarOrder) {
        val normalized = normalizeToolbarOrder(settings.toolbarOrder)
        if (normalized != toolbarOrderState.value) toolbarOrderState.value = normalized
    }
    val persistToolbarOrder = rememberUpdatedState<() -> Unit>({
        update { s -> s.copy(toolbarOrder = toolbarOrderState.value.joinToString(",")) }
    })
    val dragItemHeight = 52.dp
    val itemHeightPx = with(LocalDensity.current) { dragItemHeight.toPx() }
    var draggingTool by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(gradient))) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .height(46.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(back, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Default.ArrowBack, "رجوع", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "الإعدادات والمظهر",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        ) { pad ->
            LazyColumn(
                Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "theme_settings", contentType = "theme_settings") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(capsuleFill, capsuleShape)
                            .border(capsuleBorder, capsuleShape)
                            .padding(horizontal = 14.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SettingsSectionHeader(Icons.Default.Palette, "المظهر والثيمات", accent)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(appThemeSpecs.filterNot { it.isFeatured }, key = { it.id }) { spec ->
                                ThemeSwatch(spec, theme == spec.id || previewThemeId == spec.id, setTheme, setPreviewTheme)
                            }
                        }
                        Text("مميز", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(appThemeSpecs.filter { it.isFeatured }, key = { it.id }) { spec ->
                                ThemeSwatch(spec, theme == spec.id || previewThemeId == spec.id, setTheme, setPreviewTheme)
                            }
                        }
                    }
                }
                item(key = "toolbar_settings", contentType = "toolbar_settings") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(capsuleFill, capsuleShape)
                            .border(capsuleBorder, capsuleShape)
                            .padding(horizontal = 14.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SettingsSectionHeader(Icons.Default.Tune, "شريط أدوات المشغل", accent)
                        Text("موضع شريط الأدوات", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(true to "يمين الشاشة", false to "يسار الشاشة").forEach { (alignRight, label) ->
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                                        .background(if (settings.toolbarAlignRight == alignRight) accent else Color.White.copy(alpha = 0.08f))
                                        .clickable { update { s -> s.copy(toolbarAlignRight = alignRight) } }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, color = Color.White, fontSize = 13.sp)
                                }
                            }
                        }
                        SettingsSectionHeader(Icons.Default.DragHandle, "ترتيب شريط أدوات المشغل", accent)
                        Column(Modifier.fillMaxWidth()) {
                            toolbarOrder.forEachIndexed { index, tool ->
                                key(tool) {
                                    val label = toolbarTools.first { it.first == tool }.second
                                    val isDragging = draggingTool == tool
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(dragItemHeight)
                                            .zIndex(if (isDragging) 1f else 0f)
                                            .graphicsLayer {
                                                translationY = if (isDragging) dragOffsetY else 0f
                                                scaleX = if (isDragging) 1.02f else 1f
                                                scaleY = if (isDragging) 1.02f else 1f
                                                shadowElevation = if (isDragging) 8f else 0f
                                            }
                                            .background(
                                                Color.White.copy(alpha = if (isDragging) 0.14f else 0.04f),
                                                RoundedCornerShape(18.dp)
                                            )
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier.size(26.dp).clip(CircleShape)
                                                .background(accent.copy(alpha = if (isDragging) 0.5f else 0.22f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                (index + 1).toString(),
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                        Box(
                                            Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isDragging) accent.copy(alpha = 0.35f)
                                                    else Color.White.copy(alpha = 0.06f)
                                                )
                                                .pointerInput(Unit) {
                                                    detectDragGestures(
                                                        onDragStart = {
                                                            draggingTool = tool
                                                            dragOffsetY = 0f
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            change.consume()
                                                            dragOffsetY += dragAmount.y
                                                            val threshold = itemHeightPx * 0.5f
                                                            var order = toolbarOrderState.value
                                                            var movingIndex = order.indexOf(tool)
                                                            while (dragOffsetY > threshold && movingIndex in 0 until order.lastIndex) {
                                                                val reordered = order.toMutableList()
                                                                reordered.add(movingIndex + 1, reordered.removeAt(movingIndex))
                                                                order = reordered
                                                                movingIndex += 1
                                                                toolbarOrderState.value = order
                                                                dragOffsetY -= itemHeightPx
                                                            }
                                                            while (movingIndex > 0 && dragOffsetY < -threshold) {
                                                                val reordered = order.toMutableList()
                                                                reordered.add(movingIndex - 1, reordered.removeAt(movingIndex))
                                                                order = reordered
                                                                movingIndex -= 1
                                                                toolbarOrderState.value = order
                                                                dragOffsetY += itemHeightPx
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            draggingTool = null
                                                            dragOffsetY = 0f
                                                            persistToolbarOrder.value()
                                                        },
                                                        onDragCancel = {
                                                            draggingTool = null
                                                            dragOffsetY = 0f
                                                            persistToolbarOrder.value()
                                                        }
                                                    )
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.DragHandle,
                                                contentDescription = "إعادة ترتيب $label",
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "playback_settings", contentType = "playback_settings") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(capsuleFill, capsuleShape)
                            .border(capsuleBorder, capsuleShape)
                            .padding(horizontal = 14.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SettingsSectionHeader(Icons.Default.PlayCircleFilled, "التشغيل", accent)
                        Spacer(Modifier.height(2.dp))
                        Text("تصميم واجهة المشغل", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PlayerStyleCard(
                                selected = settings.playerUiStyle == 1,
                                icon = Icons.Default.AutoAwesome,
                                title = "المشغل الزجاجي",
                                subtitle = "واجهة عصرية متوهجة",
                                accent = accent,
                                modifier = Modifier.weight(1f)
                            ) { update { s -> s.copy(playerUiStyle = 1, hasChosenPlayerStyle = true) } }
                            PlayerStyleCard(
                                selected = settings.playerUiStyle == 0,
                                icon = Icons.Default.PlayCircleOutline,
                                title = "المشغل الكلاسيكي",
                                subtitle = "الواجهة الأصلية المعتادة",
                                accent = accent,
                                modifier = Modifier.weight(1f)
                            ) { update { s -> s.copy(playerUiStyle = 0, hasChosenPlayerStyle = true) } }
                        }
                        Spacer(Modifier.height(4.dp))
                        SettingSwitch("استكمال التشغيل تلقائياً", settings.rememberPosition) { update { s -> s.copy(rememberPosition = it) } }
                        SettingSwitch("تذكر سرعة التشغيل", settings.rememberSpeed) { update { s -> s.copy(rememberSpeed = it) } }
                        SettingSwitch("تذكر مستوى السطوع", settings.rememberBrightness) { update { s -> s.copy(rememberBrightness = it) } }
                        SettingSwitch("إخفاء الأزرار تلقائياً", settings.autoHideControls) { update { s -> s.copy(autoHideControls = it) } }
                        SettingSwitch("إظهار الساعة الحالية HH:mm", settings.showLiveClock) { update { s -> s.copy(showLiveClock = it) } }
                        SettingSwitch("إظهار الوقت المتبقي -MM:SS", settings.showRemainingTime) { update { s -> s.copy(showRemainingTime = it) } }
                    }
                }
                item(key = "gesture_settings", contentType = "gesture_settings") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(capsuleFill, capsuleShape)
                            .border(capsuleBorder, capsuleShape)
                            .padding(horizontal = 14.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SettingsSectionHeader(Icons.Default.TouchApp, "الإيماءات", accent)
                        SettingSwitch("سحب اليمين للصوت", settings.edgeVolumeGesture) { update { s -> s.copy(edgeVolumeGesture = it) } }
                        SettingSwitch("سحب اليسار للسطوع", settings.edgeBrightnessGesture) { update { s -> s.copy(edgeBrightnessGesture = it) } }
                        SettingSwitch("إيماءة لقطة الشاشة (ضمّ إصبعين)", settings.pinchScreenshotGesture) { update { s -> s.copy(pinchScreenshotGesture = it) } }
                        SettingSwitch("النقر المزدوج للتقديم/الإيقاف", settings.doubleTapSeek) { update { s -> s.copy(doubleTapSeek = it) } }
                        SettingSwitch("الضغط المطول للتسريع (2x)", settings.longPressSpeed) { update { s -> s.copy(longPressSpeed = it) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatch(
    spec: AppThemeSpec,
    selected: Boolean,
    setTheme: (Int) -> Unit,
    setPreviewTheme: (Int?) -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .size(96.dp, 64.dp)
            .clip(shape)
            .background(Brush.verticalGradient(spec.gradient))
            .border(
                if (selected) BorderStroke(2.5.dp, Color.White)
                else BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                shape
            )
            .pointerInput(spec.id) {
                detectTapGestures(
                    onTap = { setTheme(spec.id) },
                    onPress = {
                        val job = scope.launch {
                            delay(220)
                            setPreviewTheme(spec.id)
                        }
                        tryAwaitRelease()
                        job.cancel()
                        setPreviewTheme(null)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            spec.name,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 2f), 3f)),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsSectionHeader(icon: ImageVector, title: String, accent: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        Text(title, color = accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlayerStyleCard(
    selected: Boolean,
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
            .border(
                BorderStroke(
                    if (selected) 1.5.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.18f)
                ),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(26.dp)
        )
        Text(
            title,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

fun format(ms: Long): String = String.format(Locale.US, "%d:%02d", TimeUnit.MILLISECONDS.toMinutes(ms), TimeUnit.MILLISECONDS.toSeconds(ms) % 60)

private fun formatVideoSize(bytes: Long): String =
    if (bytes >= 1024L * 1024L * 1024L) {
        String.format(Locale.US, "%.1f GB", bytes / (1024f * 1024f * 1024f))
    } else {
        String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    }

internal data class VideoDeletionSummary(
    val deleted: Int,
    val failed: Int,
    val confirmationRequested: Boolean
)

internal suspend fun deleteVideosFromDevice(
    context: android.content.Context,
    uris: List<Uri>,
    requestConfirmation: suspend (IntentSender) -> Boolean
): VideoDeletionSummary {
    if (uris.isEmpty()) return VideoDeletionSummary(0, 0, false)
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return try {
            val sender = MediaStore.createDeleteRequest(resolver, uris).intentSender
            if (requestConfirmation(sender)) VideoDeletionSummary(uris.size, 0, true)
            else VideoDeletionSummary(0, uris.size, true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("MainActivity", "Unable to request video deletion", error)
            VideoDeletionSummary(0, uris.size, false)
        }
    }

    var deleted = 0
    var failed = 0
    var confirmationRequested = false
    for (uri in uris) {
        try {
            val removed = resolver.delete(uri, null, null)
            if (removed > 0) {
                deleted++
                continue
            }
        } catch (recoverable: RecoverableSecurityException) {
            confirmationRequested = true
            if (requestConfirmation(recoverable.userAction.actionIntent.intentSender)) deleted++ else failed++
            continue
        } catch (error: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Log.e("MainActivity", "Unable to delete video $uri", error)
                failed++
                continue
            }
            Log.w("MainActivity", "Provider deletion failed; trying legacy file deletion for $uri", error)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            failed++
            continue
        }
        val path = legacyVideoPath(context, uri)
        val fileDeleted = try {
            path?.let(::File)?.delete() == true
        } catch (error: Exception) {
            Log.e("MainActivity", "Unable to delete legacy video file $uri", error)
            false
        }
        if (fileDeleted) deleted++ else failed++
    }
    return VideoDeletionSummary(deleted, failed, confirmationRequested)
}

@Suppress("DEPRECATION")
private fun legacyVideoPath(context: android.content.Context, uri: Uri): String? {
    if (uri.scheme == "file") return uri.path
    return try {
        context.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.DATA), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)) else null
        }
    } catch (error: Exception) {
        Log.w("MainActivity", "Unable to resolve legacy video path for $uri", error)
        null
    }
}
