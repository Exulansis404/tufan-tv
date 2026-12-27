package live.tufan.app.player

import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import live.tufan.app.model.Playable
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import live.tufan.app.util.Names
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcPlayer
import org.videolan.libvlc.util.VLCVideoLayout

data class TrackOpt(val id: String, val label: String, val selected: Boolean)

enum class Fit(val label: String) { FIT("Fit"), FILL("Fill"), ZOOM("Zoom") }

interface EngineListener {
    fun onState()
    fun onEnded()
    /** [codecProblem] = the format/codec isn't supported (worth retrying with VLC). */
    fun onError(message: String, codecProblem: Boolean)
}

interface PlayerEngine {
    val name: String
    var listener: EngineListener?
    fun attach(container: FrameLayout)
    fun load(p: Playable, startMs: Long)
    fun play()
    fun pause()
    val isPlaying: Boolean
    val isBuffering: Boolean
    val position: Long
    val duration: Long
    fun seekTo(ms: Long)
    fun audioTracks(): List<TrackOpt>
    fun subtitleTracks(): List<TrackOpt>
    fun selectAudio(id: String)
    fun selectSubtitle(id: String?)
    fun setSpeed(speed: Float)
    fun setFit(fit: Fit)
    /** Audio boost on/off (louder, clearer dialogue). */
    fun setBoost(on: Boolean) {}
    /** Night mode on/off (softer loud scenes). False when this engine can't do it. */
    fun setNight(on: Boolean): Boolean = false
    /** The video's frames per second, once known (0 if not). */
    val frameRate: Float get() = 0f
    /** The picture's real height in pixels, once known (what the file really is, not what its name says). */
    val videoHeight: Int get() = 0
    fun release()
}

// ------------------------------------------------------------------ ExoPlayer

@OptIn(UnstableApi::class)
class ExoEngine(private val ctx: Context, boostAtStart: Boolean = false, private val light: Boolean = false) : PlayerEngine {
    /** Built so the sound is decoded here (never sent untouched to a soundbar), because Audio boost was on. */
    val decodesItself = boostAtStart
    private val boost = BoostProcessor().apply { enabled = boostAtStart }
    override val name = "Built-in"
    override var listener: EngineListener? = null
    private var view: PlayerView? = null
    private var checkedAudio = false

    private val meter = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(ctx).build()

    /** How fast the server is sending, in bits per second (an estimate). */
    fun speedBps(): Long = meter.bitrateEstimate

    private val player: ExoPlayer = run {
        val ds = OkHttpDataSource.Factory(Http.media).setUserAgent(Http.UA)
        val renderers = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink {
                val b = androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(boost))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                // with Audio boost on, Dolby/DTS is decoded here so the boost can work on it
                @Suppress("DEPRECATION")
                if (decodesItself) b.setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                return b.build()
            }
        }
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        // A bigger cushion: keep loading ahead (up to 2 minutes) so a short slowdown on the server
        // doesn't stop the picture, and after a stall, wait for 6 s in hand so it doesn't stop again right away.
        val load = DefaultLoadControl.Builder()
            .apply { if (light) setBufferDurationsMs(4_000, 12_000, 1_000, 2_000) else setBufferDurationsMs(50_000, 120_000, 2_000, 6_000) }
            .build()
        ExoPlayer.Builder(ctx, renderers)
            .setBandwidthMeter(meter)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(ctx, ds)))
            .setLoadControl(load)
            .build().apply {
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) listener?.onEnded()
                        listener?.onState()
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) { listener?.onState() }
                    override fun onTracksChanged(tracks: Tracks) {
                        listener?.onState()
                        if (!checkedAudio && !tracks.isEmpty) {
                            checkedAudio = true
                            val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                            if (audio.isNotEmpty() && audio.none { it.isSupported }) {
                                listener?.onError("This file's audio format needs the VLC engine", true)
                            }
                            val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                            if (video.isNotEmpty() && video.none { it.isSupported }) {
                                listener?.onError("This file's video format needs the VLC engine", true)
                            }
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        val codec = error.errorCode in setOf(
                            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                            PlaybackException.ERROR_CODE_DECODING_FAILED,
                            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
                        )
                        listener?.onError(friendly(error), codec)
                    }
                })
            }
    }

    private fun friendly(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Can't reach the server"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server refused the stream"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "File not found on the server"
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> "Stream fell behind"
        else -> e.errorCodeName.removePrefix("ERROR_CODE_").replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Silent playback, for the small live preview. */
    fun setMuted(muted: Boolean) { player.volume = if (muted) 0f else 1f }

    override fun setBoost(on: Boolean) { boost.enabled = on }
    override fun setNight(on: Boolean): Boolean { boost.night = on; return true }
    override val frameRate: Float get() = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
    override val videoHeight: Int get() = player.videoFormat?.height?.takeIf { it > 0 } ?: 0

    /** True when the sound is Dolby/DTS that may be going straight to a soundbar (the boost can't reach it). */
    fun mayPassThrough(): Boolean {
        if (decodesItself) return false
        val m = player.audioFormat?.sampleMimeType ?: return false
        return m in setOf(
            androidx.media3.common.MimeTypes.AUDIO_AC3, androidx.media3.common.MimeTypes.AUDIO_E_AC3,
            androidx.media3.common.MimeTypes.AUDIO_E_AC3_JOC, androidx.media3.common.MimeTypes.AUDIO_AC4,
            androidx.media3.common.MimeTypes.AUDIO_DTS, androidx.media3.common.MimeTypes.AUDIO_DTS_HD,
            androidx.media3.common.MimeTypes.AUDIO_TRUEHD,
        )
    }

    override fun attach(container: FrameLayout) {
        val v = PlayerView(ctx).apply {
            useController = false
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            setKeepContentOnPlayerReset(false)
            player = this@ExoEngine.player
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            subtitleView?.let { sv ->
                val size = live.tufan.app.data.Store.subtitleSize.value
                sv.setApplyEmbeddedStyles(false)
                sv.setApplyEmbeddedFontSizes(false)
                sv.setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * when (size) { 1 -> 1.35f; 2 -> 1.7f; else -> 1.05f })
                sv.setStyle(
                    androidx.media3.ui.CaptionStyleCompat(
                        android.graphics.Color.WHITE,
                        if (size == 0) android.graphics.Color.TRANSPARENT else android.graphics.Color.argb(170, 0, 0, 0),
                        android.graphics.Color.TRANSPARENT,
                        if (size == 0) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
                        android.graphics.Color.BLACK, null,
                    )
                )
            }
        }
        container.removeAllViews()
        container.addView(v)
        view = v
    }

    override fun load(p: Playable, startMs: Long) {
        checkedAudio = false
        val url = Urls.safe(p.url)
        val b = MediaItem.Builder().setUri(url)
        if (url.contains(".m3u8", true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (p.subtitles.isNotEmpty()) {
            b.setSubtitleConfigurations(p.subtitles.map { s ->
                val mime = when (Names.ext(s)) {
                    "vtt" -> MimeTypes.TEXT_VTT
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(Urls.safe(s)))
                    .setMimeType(mime).setLanguage("und").setLabel(Urls.name(s).substringBeforeLast('.').take(30))
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            })
        }
        if (p.live) b.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(8_000).build())
        player.setMediaItem(b.build(), if (startMs > 0) startMs else C.TIME_UNSET)
        player.prepare()
        player.play()
    }

    override fun play() = player.play()
    override fun pause() = player.pause()
    override val isPlaying get() = player.isPlaying
    override val isBuffering get() = player.playbackState == Player.STATE_BUFFERING
    override val position get() = player.currentPosition.coerceAtLeast(0)
    override val duration get() = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
    override fun seekTo(ms: Long) = player.seekTo(ms.coerceAtLeast(0))

    private fun opts(type: Int): List<TrackOpt> {
        val out = mutableListOf<TrackOpt>()
        player.currentTracks.groups.forEachIndexed { gi, g ->
            if (g.type != type) return@forEachIndexed
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f: Format = g.getTrackFormat(ti)
                val label = listOfNotNull(
                    f.label, f.language?.let { java.util.Locale(it).displayLanguage.takeIf { d -> d.isNotBlank() && d != it } ?: it },
                    f.channelCount.takeIf { it > 0 && type == C.TRACK_TYPE_AUDIO }?.let { if (it >= 6) "5.1" else if (it == 2) "Stereo" else "${it}ch" },
                    f.sampleMimeType?.substringAfter('/')?.uppercase()?.takeIf { type == C.TRACK_TYPE_AUDIO },
                ).distinct().joinToString(" · ").ifBlank { "Track ${out.size + 1}" }
                out += TrackOpt("$gi:$ti", label, g.isTrackSelected(ti))
            }
        }
        return out
    }

    override fun audioTracks() = opts(C.TRACK_TYPE_AUDIO)
    override fun subtitleTracks() = opts(C.TRACK_TYPE_TEXT)

    private fun select(type: Int, id: String?) {
        val params = player.trackSelectionParameters.buildUpon()
        if (id == null) {
            params.setTrackTypeDisabled(type, true)
        } else {
            val (gi, ti) = id.split(":").map { it.toInt() }
            val g = player.currentTracks.groups.getOrNull(gi) ?: return
            params.setTrackTypeDisabled(type, false)
            params.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti))
        }
        player.trackSelectionParameters = params.build()
    }

    override fun selectAudio(id: String) = select(C.TRACK_TYPE_AUDIO, id)
    override fun selectSubtitle(id: String?) = select(C.TRACK_TYPE_TEXT, id)
    override fun setSpeed(speed: Float) { player.playbackParameters = PlaybackParameters(speed) }

    override fun setFit(fit: Fit) {
        view?.resizeMode = when (fit) {
            Fit.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            Fit.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            Fit.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }
    }

    override fun release() {
        listener = null
        player.release()
        view?.player = null
    }
}

// ------------------------------------------------------------------ VLC

class VlcEngine(private val ctx: Context) : PlayerEngine {
    override val name = "VLC"
    override var listener: EngineListener? = null
    private val libVlc = LibVLC(
        ctx, ArrayList(listOf(
            "--network-caching=2000", "--live-caching=2000", "--file-caching=1500",
            "--http-reconnect", "--audio-time-stretch", "--avcodec-skiploopfilter=1",
            "--subsdec-encoding=UTF-8", "--android-display-chroma=RV32", "-v",
        ) + subtitleOptions())
    )

    private fun subtitleOptions(): List<String> = when (live.tufan.app.data.Store.subtitleSize.value) {
        1 -> listOf("--sub-text-scale=135", "--freetype-background-opacity=170", "--freetype-background-color=0", "--freetype-outline-thickness=0")
        2 -> listOf("--sub-text-scale=170", "--freetype-background-opacity=170", "--freetype-background-color=0", "--freetype-outline-thickness=0")
        else -> listOf("--sub-text-scale=105")
    }
    private val mp = VlcPlayer(libVlc)

    /** VLC decodes everything itself, so Audio boost is simply more volume (VLC goes up to 200%). */
    override fun setBoost(on: Boolean) { runCatching { mp.volume = if (on) 160 else 100 } }
    private var layout: VLCVideoLayout? = null
    private var buffering = false
    private var lengthMs = 0L

    init {
        mp.setEventListener { e ->
            when (e.type) {
                VlcPlayer.Event.Buffering -> { buffering = e.buffering < 100f; listener?.onState() }
                VlcPlayer.Event.Playing, VlcPlayer.Event.Paused, VlcPlayer.Event.Vout,
                VlcPlayer.Event.ESAdded, VlcPlayer.Event.ESSelected -> { buffering = false; listener?.onState() }
                VlcPlayer.Event.LengthChanged -> { lengthMs = e.lengthChanged; listener?.onState() }
                VlcPlayer.Event.EndReached -> listener?.onEnded()
                VlcPlayer.Event.EncounteredError -> listener?.onError("The stream couldn't be played", false)
                else -> {}
            }
        }
    }

    override fun attach(container: FrameLayout) {
        val l = VLCVideoLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        container.removeAllViews()
        container.addView(l)
        layout = l
        mp.attachViews(l, null, true, false)
    }

    override fun load(p: Playable, startMs: Long) {
        val media = Media(libVlc, Uri.parse(Urls.safe(p.url)))
        media.setHWDecoderEnabled(true, false)
        media.addOption(":http-user-agent=${Http.UA}")
        // files (not live): read further ahead, so a slow moment on the server doesn't stop the picture
        if (!p.live) { media.addOption(":network-caching=8000"); media.addOption(":file-caching=5000") }
        if (startMs > 0) media.addOption(":start-time=${startMs / 1000.0}")
        mp.media = media
        media.release()
        p.subtitles.forEachIndexed { i, s ->
            mp.addSlave(org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, Uri.parse(Urls.safe(s)), i == 0)
        }
        mp.play()
    }

    override fun play() { mp.play() }
    override fun pause() { mp.pause() }
    override val isPlaying get() = mp.isPlaying
    override val isBuffering get() = buffering
    override val position get() = mp.time.coerceAtLeast(0)
    override val duration get() = (if (lengthMs > 0) lengthMs else mp.length).coerceAtLeast(0)
    override fun seekTo(ms: Long) { mp.time = ms.coerceAtLeast(0) }

    override fun audioTracks(): List<TrackOpt> {
        val cur = mp.audioTrack
        return (mp.audioTracks ?: emptyArray()).filter { it.id >= 0 }.map { TrackOpt(it.id.toString(), it.name ?: "Track ${it.id}", it.id == cur) }
    }

    override fun subtitleTracks(): List<TrackOpt> {
        val cur = mp.spuTrack
        return (mp.spuTracks ?: emptyArray()).filter { it.id >= 0 }.map { TrackOpt(it.id.toString(), it.name ?: "Subtitle ${it.id}", it.id == cur) }
    }

    override fun selectAudio(id: String) { id.toIntOrNull()?.let { mp.setAudioTrack(it) } }
    override fun selectSubtitle(id: String?) { mp.setSpuTrack(id?.toIntOrNull() ?: -1) }
    override fun setSpeed(speed: Float) { mp.rate = speed }

    override fun setFit(fit: Fit) {
        mp.videoScale = when (fit) {
            Fit.FIT -> VlcPlayer.ScaleType.SURFACE_BEST_FIT
            Fit.FILL -> VlcPlayer.ScaleType.SURFACE_FILL
            Fit.ZOOM -> VlcPlayer.ScaleType.SURFACE_FIT_SCREEN
        }
    }

    override fun release() {
        listener = null
        runCatching { mp.setEventListener(null) }
        runCatching { mp.stop() }
        runCatching { mp.detachViews() }
        runCatching { mp.release() }
        runCatching { libVlc.release() }
    }
}
