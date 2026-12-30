package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Surface
import androidx.core.net.toUri
import io.github.daisukikaffuchino.han1meviewer.BuildConfig
import io.github.daisukikaffuchino.han1meviewer.USER_AGENT
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.network.HProxySelector
import io.github.daisukikaffuchino.han1meviewer.util.AnimeShaders
import io.github.daisukikaffuchino.han1meviewer.util.AnimeShaders.getCert
import io.github.daisukikaffuchino.utils.LogUtil
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds

class MpvPlaybackEngine(
    private val context: Context,
) : PlaybackEngine {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(PlaybackEngineState())
    private val mutableProgress = MutableStateFlow(PlaybackProgress())

    private var myGeneration = 0L
    private var hasIssuedLoad = false

    @Volatile
    private var superseded = false

    @Volatile
    private var released = false

    private var initialized = false
    private var observerRegistered = false
    private var currentSurface: Surface? = null
    private var currentPfd: ParcelFileDescriptor? = null
    private var detachedFd: Int? = null
    private var lastLoadedRequest: PlaybackRequest? = null
    private var pendingPath: String? = null
    private var pendingRequest: PlaybackRequest? = null
    @Volatile
    private var sourceIsLocal = false
    private var prepareFailureReason: PlayerErrorReason? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var isLooping = false
    private var requestSpeed = PlayerDefaults.DEFAULT_SPEED
    private var requestedSuperResolutionIndex = 0

    // 事件线程直写、主线程只读的快照字段，避免在主线程轮询同步 JNI getProperty 导致 ANR
    @Volatile
    private var mpvTimePosSec = 0.0

    @Volatile
    private var mpvDurationSec = 0.0

    @Volatile
    private var mpvCacheDurationSec = 0.0

    @Volatile
    private var corePaused = true

    @Volatile
    private var pausedForCache = false

    @Volatile
    private var hasReachedEndOfFile = false

    @Volatile
    private var observedVideoWidth = 0

    @Volatile
    private var observedVideoHeight = 0

    @Volatile
    private var awaitingStartFile = false

    @Volatile
    private var pendingLoad = false

    @Volatile
    private var fileActive = false

    private var stalledByWatchdog = false
    private val stallWatchdog = MpvStallWatchdog()
    private var progressJob: Job? = null
    private var watchdogJob: Job? = null
    private var prepareTimeoutJob: Job? = null

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) = Unit

        override fun eventProperty(property: String, value: Double) {
            if (released || superseded) return
            when (property) {
                "time-pos" -> {
                    mpvTimePosSec = value.coerceAtLeast(0.0)
                    stallWatchdog.onPositionEvent(SystemClock.elapsedRealtime(), mpvTimePosSec)
                }
                "duration" -> mpvDurationSec = value.coerceAtLeast(0.0)
                "demuxer-cache-duration" -> mpvCacheDurationSec = value.coerceAtLeast(0.0)
            }
        }

        override fun eventProperty(property: String, value: Long) {
            if (released || superseded) return
            when (property) {
                "video-params/w" -> observedVideoWidth = value.toInt().coerceAtLeast(0)
                "video-params/h" -> observedVideoHeight = value.toInt().coerceAtLeast(0)
                else -> return
            }
            val w = observedVideoWidth
            val h = observedVideoHeight
            if (w > 0 && h > 0) {
                mainHandler.post {
                    if (released || superseded) return@post
                    val current = mutableState.value
                    if (current.videoWidth != w || current.videoHeight != h || !current.hasRenderedFirstFrame) {
                        mutableState.value = current.copy(
                            videoWidth = w,
                            videoHeight = h,
                            hasRenderedFirstFrame = true,
                        )
                    }
                }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            if (released || superseded) return
            when (property) {
                "pause" -> {
                    corePaused = value
                    mainHandler.post {
                        if (released || superseded) return@post
                        publishLowFreqState()
                    }
                }
                "paused-for-cache" -> {
                    pausedForCache = value
                    mainHandler.post {
                        if (released || superseded) return@post
                        publishLowFreqState()
                    }
                }
                "eof-reached" -> {
                    hasReachedEndOfFile = value
                }
            }
        }

        override fun eventProperty(property: String, value: String) = Unit

        override fun event(eventId: Int) {
            if (released || superseded) return
            mainHandler.post {
                if (released || superseded) return@post
                handleMpvEventOnMain(eventId)
            }
        }
    }

    init {
        synchronized(liveEngines) {
            liveEngines.add(this)
        }
    }

    override val state: StateFlow<PlaybackEngineState> = mutableState.asStateFlow()
    override val progress: StateFlow<PlaybackProgress> = mutableProgress.asStateFlow()

    private val isCurrentOwner: Boolean
        get() = !released && !superseded && myGeneration > 0L && myGeneration == mpvGeneration.get()

    private val shouldTearDownGlobalMpv: Boolean
        get() = hasIssuedLoad && myGeneration > 0L && myGeneration == mpvGeneration.get()

    override fun load(request: PlaybackRequest) {
        check(!released) { "Playback engine has already been released" }
        lastLoadedRequest = request
        claimMpvOwnership()
        initializeIfNeeded()

        stopStallWatchdog()
        cancelPrepareTimeout()
        awaitingStartFile = false
        pendingLoad = false
        fileActive = false
        hasReachedEndOfFile = false
        pausedForCache = false
        stalledByWatchdog = false
        mpvTimePosSec = request.startPositionMs.coerceAtLeast(0L) / 1000.0
        mpvDurationSec = 0.0
        mpvCacheDurationSec = 0.0
        observedVideoWidth = 0
        observedVideoHeight = 0
        isLooping = request.looping
        corePaused = !request.playWhenReady

        if (request.uri.isBlank()) {
            mutableState.value = mutableState.value.copy(
                phase = PlaybackPhase.Error,
                isPlaying = false,
                isBuffering = false,
                errorMessage = "Empty media URI",
                errorReason = PlayerErrorReason.SOURCE_UNAVAILABLE,
            )
            return
        }

        val uri = request.uri.toUri()
        sourceIsLocal = request.uri.isLocalMediaSource()
        val path = prepareUri(uri)
        if (path == null) {
            val reason = prepareFailureReason ?: PlayerErrorReason.SOURCE_UNAVAILABLE
            mutableState.value = mutableState.value.copy(
                phase = PlaybackPhase.Error,
                isPlaying = false,
                isBuffering = false,
                errorMessage = "Unable to open media URI ($reason)",
                errorReason = reason,
            )
            return
        }

        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Preparing,
            isPlaying = false,
            isBuffering = true,
            playbackSpeed = requestSpeed,
            errorMessage = null,
            errorReason = null,
            videoWidth = 0,
            videoHeight = 0,
            hasRenderedFirstFrame = false,
        )
        mutableProgress.value = PlaybackProgress(positionMs = request.startPositionMs.coerceAtLeast(0L))

        val surface = currentSurface
        if (surface != null) {
            pendingPath = null
            pendingRequest = null
            MPVLib.attachSurface(surface)
            MPVLib.setOptionString("force-window", "yes")
            MPVLib.setPropertyString("vo", videoOutput)
            applySurfaceSizeAsync()
            loadFile(path, request)
        } else {
            // Surface 未就绪时延迟 loadfile，避免 vo 因 WinID 无效触发原生崩溃
            pendingPath = path
            pendingRequest = request
        }
        startProgressUpdates()
    }

    override fun play() {
        if (released) return
        if (superseded) {
            // 从新视频页返回旧视频页后，重新夺回全局 MPV 所有权并从原进度恢复播放
            val request = lastLoadedRequest ?: return
            val resumeMs = (mpvTimePosSec * 1000.0).toLong().coerceAtLeast(0L)
            load(
                request.copy(
                    startPositionMs = resumeMs,
                    playWhenReady = true,
                    looping = isLooping,
                )
            )
            return
        }
        if (!isCurrentOwner) return
        corePaused = false
        MPVLib.setPropertyBoolean("pause", false)
        publishLowFreqState()
    }

    override fun pause() {
        if (!isCurrentOwner) return
        corePaused = true
        MPVLib.setPropertyBoolean("pause", true)
        publishLowFreqState()
    }

    override fun setLooping(looping: Boolean) {
        isLooping = looping
        if (!isCurrentOwner) return
        MPVLib.setPropertyString("loop-file", if (looping) "inf" else "no")
    }

    override fun seekTo(positionMs: Long) {
        if (!isCurrentOwner) return
        val safeMs = positionMs.coerceAtLeast(0L)
        val targetSec = safeMs / 1000.0
        mpvTimePosSec = targetSec
        stallWatchdog.reset(SystemClock.elapsedRealtime(), targetSec)
        MPVLib.command(arrayOf("seek", targetSec.toString(), "absolute", "exact"))
        mutableProgress.value = mutableProgress.value.copy(positionMs = safeMs)
    }

    override fun setPlaybackSpeed(speed: Float) {
        requestSpeed = speed.coerceIn(0.25f, 5f)
        if (isCurrentOwner) {
            MPVLib.setPropertyDouble("speed", requestSpeed.toDouble())
        }
        mutableState.value = mutableState.value.copy(playbackSpeed = requestSpeed)
    }

    override fun setVolume(volume: Float) {
        if (!isCurrentOwner) return
        MPVLib.setPropertyDouble("volume", (volume.coerceIn(0f, 1f) * 100f).toDouble())
    }

    override fun attachSurface(surface: Surface) {
        if (released) return
        currentSurface = surface
        if (initialized && isCurrentOwner) {
            MPVLib.attachSurface(surface)
            MPVLib.setOptionString("force-window", "yes")
            MPVLib.setPropertyString("vo", videoOutput)
            applySurfaceSizeAsync()

            val path = pendingPath
            val request = pendingRequest
            if (path != null && request != null) {
                pendingPath = null
                pendingRequest = null
                loadFile(path, request)
            }
        }
    }

    override fun detachSurface(surface: Surface) {
        if (released) return
        if (currentSurface == surface) {
            currentSurface = null
            // 仅当前全局持有者允许摘除全局 Surface，避免旧视频页退出时毒化新视频页
            if (initialized && isCurrentOwner) {
                MPVLib.setPropertyString("vo", "null")
                MPVLib.setOptionString("force-window", "no")
                MPVLib.detachSurface()
            }
        }
    }

    override fun updateSurfaceSize(width: Int, height: Int) {
        if (released || width <= 0 || height <= 0) return
        surfaceWidth = width
        surfaceHeight = height
        if (isCurrentOwner) {
            applySurfaceSizeAsync()
        }
    }

    override fun setSuperResolution(index: Int) {
        requestedSuperResolutionIndex = index
        if (!isCurrentOwner) return
        val gen = myGeneration
        mpvControlExecutor.execute {
            if (released || superseded || gen != mpvGeneration.get()) return@execute
            if (index == 0) {
                clearSuperResolution()
            } else {
                val shader = AnimeShaders.getShader(appContext, index)
                MPVLib.command(arrayOf("change-list", "glsl-shaders", "set", shader))
            }
        }
    }

    override fun release() {
        if (released) return
        released = true
        stopStallWatchdog()
        cancelPrepareTimeout()
        progressJob?.cancel()
        progressJob = null
        awaitingStartFile = false
        pendingLoad = false
        fileActive = false
        pendingPath = null
        pendingRequest = null

        val tearDownGlobal = shouldTearDownGlobalMpv
        if (initialized && tearDownGlobal) {
            clearSuperResolution()
            MPVLib.setPropertyBoolean("pause", true)
            MPVLib.command(arrayOf("loadfile", "", "replace"))
            MPVLib.setPropertyString("vo", "null")
            MPVLib.setOptionString("force-window", "no")
            MPVLib.detachSurface()
        } else if (initialized) {
            LogUtil.i(TAG, "release: skip global teardown (gen=$myGeneration, loaded=$hasIssuedLoad)")
        }
        currentSurface = null
        synchronized(liveEngines) {
            liveEngines.remove(this)
        }
        if (observerRegistered) {
            observerRegistered = false
            MPVLib.removeObserver(observer)
        }
        mainHandler.postDelayed({ closeCurrentFile() }, PFD_CLOSE_DELAY_MS)
        scope.cancel()
        mutableState.value = PlaybackEngineState()
        mutableProgress.value = PlaybackProgress()
    }

    private fun claimMpvOwnership() {
        superseded = false
        val newGen = mpvGeneration.incrementAndGet()
        myGeneration = newGen
        val others = synchronized(liveEngines) {
            liveEngines.filter { it !== this && it.myGeneration < newGen }
        }
        others.forEach(MpvPlaybackEngine::onSuperseded)
    }

    private fun onSuperseded() {
        if (superseded) return
        superseded = true
        corePaused = true
        stopStallWatchdog()
        cancelPrepareTimeout()
        progressJob?.cancel()
        progressJob = null
        awaitingStartFile = false
        pendingLoad = false
        fileActive = false
        pendingPath = null
        pendingRequest = null
        if (observerRegistered) {
            observerRegistered = false
            MPVLib.removeObserver(observer)
        }
        mainHandler.post {
            if (!released) {
                mutableState.value = mutableState.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                )
            }
        }
    }

    private fun initializeIfNeeded() {
        if (!initialized) {
            mpvOptions().forEach { (key, value) -> MPVLib.setOptionString(key, value) }
            parseCustomMpvParams().forEach { (key, value) -> MPVLib.setOptionString(key, value) }
            OBSERVED_PROPERTIES.forEach { (name, format) ->
                MPVLib.observeProperty(name, format)
            }
            initialized = true
        }
        if (!observerRegistered) {
            MPVLib.addObserver(observer)
            observerRegistered = true
        }
    }

    private fun loadFile(path: String, request: PlaybackRequest) {
        hasIssuedLoad = true
        awaitingStartFile = true
        pendingLoad = false
        fileActive = false
        // pause / start / loop-file / http-header-fields 会跨 loadfile 残留，每次加载都显式复位
        corePaused = !request.playWhenReady
        MPVLib.setPropertyBoolean("pause", corePaused)
        if (request.startPositionMs > 0L) {
            MPVLib.setOptionString("start", (request.startPositionMs / 1000.0).toString())
        } else {
            MPVLib.setOptionString("start", "none")
        }
        MPVLib.setPropertyDouble("speed", requestSpeed.toDouble())
        MPVLib.setPropertyString("loop-file", if (request.looping) "inf" else "no")
        applyHttpHeaders(request.headers)
        if (requestedSuperResolutionIndex > 0) {
            setSuperResolution(requestedSuperResolutionIndex)
        }
        schedulePrepareTimeout()
        MPVLib.command(arrayOf("loadfile", path, "replace"))
    }

    /**
     * 把 [PlaybackRequest.headers] 映射为 mpv 的 `http-header-fields`（`Field: value`，逗号分隔）。
     *
     * 镜像站影片 CDN 校验 Referer 防盗链，缺失时返回占位影片的 HLS 清单而非真正的 MP4；
     * 与 ExoPlayer / System 内核共用同一份 headers，各内核行为一致。
     * `User-Agent` 已由专用的 `user-agent` 选项设置，这里跳过以免重复；
     * 始终显式写入（无其他头时传空串清空），避免上一段影片的请求头跨 `loadfile` 残留。
     */
    private fun applyHttpHeaders(headers: Map<String, String>) {
        MPVLib.setOptionString("http-header-fields", formatMpvHttpHeaderFields(headers))
    }

    private fun handleMpvEventOnMain(eventId: Int) {
        when (eventId) {
            MPVLib.mpvEventId.MPV_EVENT_START_FILE -> {
                awaitingStartFile = false
                pendingLoad = true
                fileActive = false
                hasReachedEndOfFile = false
                stalledByWatchdog = false
                mpvTimePosSec = (lastLoadedRequest?.startPositionMs ?: 0L).coerceAtLeast(0L) / 1000.0
                mpvDurationSec = 0.0
                mpvCacheDurationSec = 0.0
                stopStallWatchdog()
                mutableState.value = mutableState.value.copy(
                    phase = PlaybackPhase.Preparing,
                    isPlaying = false,
                    isBuffering = true,
                    errorMessage = null,
                    errorReason = null,
                )
            }

            MPVLib.mpvEventId.MPV_EVENT_FILE_LOADED -> {
                awaitingStartFile = false
                pendingLoad = false
                fileActive = true
                stalledByWatchdog = false
                cancelPrepareTimeout()
                stallWatchdog.reset(SystemClock.elapsedRealtime(), mpvTimePosSec)
                startStallWatchdog()
                mutableState.value = mutableState.value.copy(
                    phase = PlaybackPhase.Ready,
                    isPlaying = !corePaused,
                    isBuffering = pausedForCache,
                    errorMessage = null,
                    errorReason = null,
                )
                publishProgressSnapshot()
            }

            MPVLib.mpvEventId.MPV_EVENT_PLAYBACK_RESTART -> {
                if (fileActive) {
                    stalledByWatchdog = false
                    stallWatchdog.reset(SystemClock.elapsedRealtime(), mpvTimePosSec)
                    publishLowFreqState()
                }
            }

            MPVLib.mpvEventId.MPV_EVENT_END_FILE -> {
                stopStallWatchdog()
                cancelPrepareTimeout()
                when {
                    pendingLoad -> {
                        awaitingStartFile = false
                        pendingLoad = false
                        closeCurrentFile()
                        mutableState.value = mutableState.value.copy(
                            phase = PlaybackPhase.Error,
                            isPlaying = false,
                            isBuffering = false,
                            errorMessage = "Failed to load media stream",
                            errorReason = if (sourceIsLocal) PlayerErrorReason.FILE_CORRUPTED else PlayerErrorReason.NETWORK,
                        )
                    }

                    fileActive -> {
                        fileActive = false
                        val durationMs = (mpvDurationSec * 1000.0).toLong().coerceAtLeast(0L)
                        val positionMs = (mpvTimePosSec * 1000.0).toLong().coerceAtLeast(0L)
                        val reachedEnd = hasReachedEndOfFile ||
                                durationMs <= 0L ||
                                positionMs >= (durationMs - NORMAL_END_TOLERANCE_MS).coerceAtLeast(0L)
                        if (isLooping && reachedEnd) return
                        closeCurrentFile()
                        mutableState.value = mutableState.value.copy(
                            phase = if (reachedEnd) PlaybackPhase.Ended else PlaybackPhase.Error,
                            isPlaying = false,
                            isBuffering = false,
                            errorMessage = if (reachedEnd) null else "Playback failed before reaching end of file",
                            errorReason = if (reachedEnd) {
                                null
                            } else if (sourceIsLocal) {
                                PlayerErrorReason.FILE_CORRUPTED
                            } else {
                                PlayerErrorReason.NETWORK
                            },
                        )
                    }

                    else -> {
                        // 忽略旧内核或换源替换残留的迟到 END_FILE
                        LogUtil.d(TAG, "Ignore stale MPV_EVENT_END_FILE (no active load)")
                    }
                }
            }

            MPVLib.mpvEventId.MPV_EVENT_SHUTDOWN -> {
                stopStallWatchdog()
                cancelPrepareTimeout()
                mutableState.value = PlaybackEngineState()
                mutableProgress.value = PlaybackProgress()
            }
        }
    }

    private fun startProgressUpdates() {
        if (released || superseded || progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                if (!released && !superseded) {
                    publishProgressSnapshot()
                }
                delay(PROGRESS_UPDATE_INTERVAL_MS.milliseconds)
            }
        }
    }

    private fun publishProgressSnapshot() {
        val posMs = (mpvTimePosSec * 1000.0).toLong().coerceAtLeast(0L)
        val durMs = (mpvDurationSec * 1000.0).toLong().coerceAtLeast(0L)
        val rawBufferedMs = ((mpvTimePosSec + mpvCacheDurationSec) * 1000.0).toLong().coerceAtLeast(0L)
        val bufferedMs = if (durMs > 0L) rawBufferedMs.coerceAtMost(durMs) else rawBufferedMs
        mutableProgress.value = PlaybackProgress(
            positionMs = posMs,
            durationMs = durMs,
            bufferedPositionMs = bufferedMs,
        )
    }

    private fun publishLowFreqState() {
        if (released || superseded) return
        val current = mutableState.value
        val phase = when {
            current.phase == PlaybackPhase.Error || current.phase == PlaybackPhase.Ended -> current.phase
            fileActive -> PlaybackPhase.Ready
            awaitingStartFile || pendingLoad -> PlaybackPhase.Preparing
            else -> current.phase
        }
        val buffering = phase == PlaybackPhase.Preparing || pausedForCache || stalledByWatchdog
        val playing = fileActive && !corePaused && phase == PlaybackPhase.Ready
        mutableState.value = current.copy(
            phase = phase,
            isPlaying = playing,
            isBuffering = buffering,
            playbackSpeed = requestSpeed,
        )
    }

    private fun startStallWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive && fileActive && !released && !superseded) {
                delay(WATCHDOG_INTERVAL_MS.milliseconds)
                if (!fileActive || released || superseded) break
                when (
                    stallWatchdog.evaluate(
                        nowMs = SystemClock.elapsedRealtime(),
                        positionSec = mpvTimePosSec,
                        cacheDurationSec = mpvCacheDurationSec,
                        isPaused = corePaused,
                    )
                ) {
                    MpvStallAction.None -> Unit
                    MpvStallAction.Buffering -> {
                        LogUtil.w(TAG, "MPV playback stalled (cache=${mpvCacheDurationSec}s), reporting buffering")
                        stalledByWatchdog = true
                        publishLowFreqState()
                    }
                    MpvStallAction.Recovered -> {
                        stalledByWatchdog = false
                        publishLowFreqState()
                    }
                    MpvStallAction.StalledError -> {
                        LogUtil.e(TAG, "MPV playback dead after stall window, reporting error")
                        fileActive = false
                        stalledByWatchdog = false
                        mutableState.value = mutableState.value.copy(
                            phase = PlaybackPhase.Error,
                            isPlaying = false,
                            isBuffering = false,
                            errorMessage = "Playback stalled",
                            errorReason = if (sourceIsLocal) PlayerErrorReason.FILE_CORRUPTED else PlayerErrorReason.NETWORK,
                        )
                        break
                    }
                }
            }
        }
    }

    private fun stopStallWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = null
    }

    private fun schedulePrepareTimeout() {
        cancelPrepareTimeout()
        val timeoutMs = SettingsRepository.mpvNetworkTimeout.coerceAtLeast(10) * 1000L + PREPARE_TIMEOUT_GRACE_MS
        prepareTimeoutJob = scope.launch {
            delay(timeoutMs.milliseconds)
            if (!released && !superseded && (awaitingStartFile || pendingLoad)) {
                LogUtil.e(TAG, "MPV prepare timeout after ${timeoutMs}ms")
                awaitingStartFile = false
                pendingLoad = false
                mutableState.value = mutableState.value.copy(
                    phase = PlaybackPhase.Error,
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Prepare timeout",
                    errorReason = PlayerErrorReason.TIMEOUT,
                )
            }
        }
    }

    private fun cancelPrepareTimeout() {
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
    }

    private fun applySurfaceSizeAsync() {
        if (!initialized || !isCurrentOwner || currentSurface == null) return
        val w = surfaceWidth
        val h = surfaceHeight
        if (w <= 0 || h <= 0) return
        val gen = myGeneration
        mpvControlExecutor.execute {
            if (released || superseded || gen != mpvGeneration.get()) return@execute
            MPVLib.setPropertyString("android-surface-size", "${w}x${h}")
            if (corePaused && fileActive) {
                MPVLib.command(arrayOf("seek", "0", "relative", "exact"))
            }
        }
    }

    private fun clearSuperResolution() {
        MPVLib.command(arrayOf("change-list", "glsl-shaders", "clr", ""))
    }

    private fun prepareUri(uri: Uri): String? {
        prepareFailureReason = null
        return when (uri.scheme) {
            "http", "https" -> uri.toString()
            "file", "content" -> {
                closeCurrentFile()
                try {
                    currentPfd = appContext.contentResolver.openFileDescriptor(uri, "r")
                    if (currentPfd == null) {
                        prepareFailureReason = PlayerErrorReason.FILE_NOT_FOUND
                        return null
                    }
                    detachedFd = currentPfd?.detachFd()
                    detachedFd?.let { "fd://$it" } ?: run {
                        prepareFailureReason = PlayerErrorReason.FILE_NOT_FOUND
                        null
                    }
                } catch (e: SecurityException) {
                    LogUtil.e(TAG, "No permission to open local file: $uri", e)
                    prepareFailureReason = PlayerErrorReason.PERMISSION_DENIED
                    null
                } catch (e: Exception) {
                    LogUtil.e(TAG, "Failed to open local file: $uri", e)
                    prepareFailureReason = PlayerErrorReason.FILE_NOT_FOUND
                    null
                }
            }
            else -> {
                LogUtil.e(TAG, "Unsupported URI scheme: ${uri.scheme}")
                prepareFailureReason = PlayerErrorReason.SOURCE_UNAVAILABLE
                null
            }
        }
    }

    private fun closeCurrentFile() {
        try {
            currentPfd?.close()
        } catch (_: Throwable) {
        }
        detachedFd?.let { fd ->
            try {
                ParcelFileDescriptor.adoptFd(fd).close()
            } catch (_: Throwable) {
            }
        }
        currentPfd = null
        detachedFd = null
    }

    private fun mpvOptions(): Map<String, String> = buildMap {
        put("vo", videoOutput)
        put("profile", SettingsRepository.mpvProfile.takeIf { it == "gpu-hq" || it == "fast" } ?: "default")
        put("hwdec", when (SettingsRepository.mpvHwdec) {
            "HW" -> "mediacodec-copy"
            "HW+" -> "mediacodec"
            "Vulkan" -> "vulkan-copy"
            "vulkan+" -> "vulkan"
            "SW" -> "no"
            else -> "auto"
        })
        put("msg-level", "all=" + if (BuildConfig.DEBUG) "debug" else "warn")
        put("cache", "yes")
        put("cache-secs", SettingsRepository.mpvCacheSecs.toString())
        put("vd-lavc-threads", Runtime.getRuntime().availableProcessors().toString())
        put("framedrop", if (SettingsRepository.mpvFramedrop) "vo" else "no")
        put("deband", if (SettingsRepository.mpvDeband) "yes" else "no")
        put("cache-pause", "no")
        put("network-timeout", SettingsRepository.mpvNetworkTimeout.toString())
        put("tls-ca-file", getCert(appContext))
        put("tls-verify", if (SettingsRepository.mpvTlsVerify) "no" else "yes")
        put("user-agent", USER_AGENT)
        SettingsRepository.proxyIp.takeIf { it.isNotBlank() && SettingsRepository.proxyPort != -1 }?.let { ip ->
            if (SettingsRepository.proxyType == HProxySelector.TYPE_HTTP) {
                put("http-proxy", "http://$ip:${SettingsRepository.proxyPort}")
            }
        }
        if (SettingsRepository.mpvInterpolation) {
            put("interpolation", "yes")
            put("tscale", "oversample")
            put("video-sync", "display-resample")
        }
    }

    private fun parseCustomMpvParams(): Map<String, String> = buildMap {
        SettingsRepository.customMpvParams.split(';').forEach { entry ->
            val trimmed = entry.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split(',', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                put(parts[0].trim(), parts[1].trim())
            }
        }
    }

    private val videoOutput: String
        get() = if (SettingsRepository.enableGPUNextRenderer) "gpu-next" else "gpu"

    private companion object {
        const val TAG = "MpvPlaybackEngine"
        const val NORMAL_END_TOLERANCE_MS = 3_000L
        const val PROGRESS_UPDATE_INTERVAL_MS = 200L
        const val WATCHDOG_INTERVAL_MS = 1_000L
        const val PREPARE_TIMEOUT_GRACE_MS = 15_000L
        const val PFD_CLOSE_DELAY_MS = 200L

        val OBSERVED_PROPERTIES = listOf(
            "time-pos" to MPVLib.mpvFormat.MPV_FORMAT_DOUBLE,
            "duration" to MPVLib.mpvFormat.MPV_FORMAT_DOUBLE,
            "pause" to MPVLib.mpvFormat.MPV_FORMAT_FLAG,
            "paused-for-cache" to MPVLib.mpvFormat.MPV_FORMAT_FLAG,
            "eof-reached" to MPVLib.mpvFormat.MPV_FORMAT_FLAG,
            "video-params/w" to MPVLib.mpvFormat.MPV_FORMAT_INT64,
            "video-params/h" to MPVLib.mpvFormat.MPV_FORMAT_INT64,
            "demuxer-cache-duration" to MPVLib.mpvFormat.MPV_FORMAT_DOUBLE,
        )

        /** 进程级 MPVLib 全局代次，多视频页共存时仅最新持有者可执行全局破坏命令。 */
        val mpvGeneration = AtomicLong(0L)

        /** 尚未释放的 MpvPlaybackEngine 实例列表，供新持有者通知旧实例退位。 */
        val liveEngines: MutableList<MpvPlaybackEngine> =
            Collections.synchronizedList(ArrayList())

        /** MPV 异步控制线程：移出主线程避免 vo 重配期间同步写属性造成 ANR。 */
        val mpvControlExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "mpv-control").apply { priority = Thread.NORM_PRIORITY + 1 }
        }
    }
}

internal fun formatMpvHttpHeaderFields(headers: Map<String, String>): String =
    headers.entries
        .filterNot { it.key.equals("User-Agent", ignoreCase = true) }
        .joinToString(",") { "${it.key}: ${it.value}" }
