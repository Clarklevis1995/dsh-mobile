package com.clarklevis.dsh.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.*
import com.clarklevis.dsh.android.AndroidSharedStateHolder
import com.clarklevis.dsh.shared.facade.ComputerVideoSession
import com.clarklevis.dsh.shared.facade.ComputerVideoState
import com.clarklevis.dsh.shared.gateway.GatewayConnectionState
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@Composable
internal fun rememberComputerVideo(holder: AndroidSharedStateHolder, session: String?): ComputerVideoController {
    val gateway = holder.gatewayState
    val endpoint = gateway.endpoint
    val preview = holder.deviceConnectors?.allowsComputerPreview ?: ("computer-video-v1" in gateway.capabilities)
    val enabled = gateway.connection == GatewayConnectionState.CONNECTED && preview && !holder.isViewingTeamMember
    val video = remember(holder, session, preview) { ComputerVideoController(session.orEmpty()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(video, owner, enabled, endpoint, video.retry) {
        if (!enabled || session == null || endpoint == null) {
            video.disconnect()
            return@LaunchedEffect
        }
        combine(owner.lifecycle.currentStateFlow, snapshotFlow { video.pip }) { lifecycle, pip ->
            lifecycle.isAtLeast(Lifecycle.State.STARTED) || pip
        }.distinctUntilChanged().collectLatest { visible ->
            if (visible) video.observe { holder.computerVideoRoute(endpoint) }
        }
    }
    DisposableEffect(video) { onDispose { video.disconnect() } }
    ComputerVideoSheet(video)
    return video
}

internal class ComputerVideoController(private val session: String) {
    private val main = Handler(Looper.getMainLooper())
    private var wire = ComputerVideoSession(session)
    private var socket: WebSocket? = null
    private var decoder: WindowDecoder? = null
    private var surface: Surface? = null
    var status by mutableStateOf(ComputerVideoState())
        private set
    var snapshot by mutableStateOf<Bitmap?>(null)
        private set
    var timestamp by mutableLongStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var page by mutableStateOf("")
    var pip by mutableStateOf(false)
    var pipError by mutableStateOf(false)
    var retry by mutableIntStateOf(0)

    suspend fun observe(route: suspend () -> Pair<OkHttpClient, Request>) {
        while (currentCoroutineContext().isActive) {
            val ended = CompletableDeferred<Unit>()
            try {
                val (client, request) = route()
                currentCoroutineContext().ensureActive()
                wire = ComputerVideoSession(session)
                val subscribe = wire.subscribe()
                val queued = AtomicInteger()
                val listener = object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(subscribe) }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { ended.complete(Unit) }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                        ended.complete(Unit)
                    }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        main.post {
                            if (webSocket !== socket) return@post
                            val next = wire.accept(text)
                            if (next.revision != status.revision) clear()
                            if (!next.live || next.width != status.width || next.height != status.height) stopDecoder()
                            status = next
                            if (!next.visible || next.phase in setOf("ended", "offline", "pausing", "paused")) page = ""
                        }
                    }
                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        if (bytes.size > 4 * 1024 * 1024 || queued.incrementAndGet() > 8) {
                            webSocket.cancel()
                            return
                        }
                        val data = bytes.toByteArray()
                        val image = if (data.size > 2 && data[0] == 0xff.toByte() && data[1] == 0xd8.toByte()) {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                            if (bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384) {
                                bounds.inJustDecodeBounds = false
                                while (maxOf(bounds.outWidth, bounds.outHeight) / bounds.inSampleSize.coerceAtLeast(1) > 1600)
                                    bounds.inSampleSize = bounds.inSampleSize.coerceAtLeast(1) * 2
                                BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                            } else null
                        } else null
                        main.post {
                            queued.decrementAndGet()
                            if (webSocket !== socket) return@post
                            if (status.acceptsImage && image != null) {
                                snapshot = image
                                timestamp = System.currentTimeMillis()
                            } else if (status.acceptsVideo && image == null) {
                                val output = surface ?: return@post
                                if (decoder == null) decoder = WindowDecoder(output, status.width, status.height) { source, ok ->
                                    main.post {
                                        if (decoder === source) {
                                            playing = ok
                                            if (!ok) {
                                                stopDecoder()
                                                status = status.copy(phase = "unavailable", live = false)
                                                socket?.send(wire.command("snapshot") ?: return@post)
                                            }
                                        }
                                    }
                                }
                                decoder?.push(data)
                            }
                        }
                    }
                }
                socket = client.newBuilder().pingInterval(10, TimeUnit.SECONDS).build().newWebSocket(request, listener)
                ended.await()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the conversation transport independent of video failures.
            } finally { disconnect() }
            delay(4000)
        }
    }

    fun detach(old: Surface?) {
        if (surface === old) output(null)
    }

    fun output(value: Surface?) {
        stopDecoder()
        surface = value
    }

    private fun stopDecoder() {
        decoder?.close()
        decoder = null
        playing = false
    }

    private fun clear() {
        stopDecoder()
        snapshot = null
        pip = false
    }

    fun disconnect() {
        socket?.cancel()
        socket = null
        clear()
        page = ""
        if (wire.state.visible) status = wire.disconnected()
    }

    fun command(type: String) {
        val action = wire.command(type) ?: return
        if (type == "pause" || type == "resume") {
            clear()
            status = wire.state
        }
        if (socket?.send(action) == false) socket?.cancel()
    }

    fun preview() {
        page = "preview"
        pipError = false
        if (!pip) command("live")
    }

    fun dismiss() {
        page = ""
        if (!pip) command("snapshot")
    }
}

// Each message is one Annex B access unit. After an output change wait for in-band SPS/PPS.
private class WindowDecoder(
    private val output: Surface, private val width: Int, private val height: Int,
    private val result: (WindowDecoder, Boolean) -> Unit
) {
    private val worker = HandlerThread("DSH-window-decoder").apply { start() }
    private val handler = Handler(worker.looper)
    private val queued = AtomicInteger()
    private var codec: MediaCodec? = null
    private var rendered = false
    @Volatile private var closed = false

    fun push(frame: ByteArray) {
        if (closed) return
        if (queued.incrementAndGet() > 6) { queued.decrementAndGet(); return }
        handler.post {
            queued.decrementAndGet()
            if (closed || !output.isValid) return@post
            try {
                if (codec == null) {
                    if ((3 until minOf(frame.size, 128)).none { i ->
                        frame[i - 3].toInt() == 0 && frame[i - 2].toInt() == 0 &&
                            frame[i - 1].toInt() == 1 && frame[i].toInt() and 31 == 7
                    }) return@post
                    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
                    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024)
                    codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    codec!!.configure(format, output, null, 0)
                    codec!!.start()
                }
                val active = codec ?: return@post
                val index = active.dequeueInputBuffer(5000)
                if (index >= 0) {
                    active.getInputBuffer(index)!!.apply { clear(); put(frame) }
                    active.queueInputBuffer(index, 0, frame.size, System.nanoTime() / 1000, 0)
                }
                val info = MediaCodec.BufferInfo()
                while (true) {
                    val out = active.dequeueOutputBuffer(info, 1000)
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
                    if (out < 0) break
                    active.releaseOutputBuffer(out, true)
                    if (!rendered) { rendered = true; result(this, true) }
                }
            } catch (_: Exception) { if (!closed) result(this, false) }
        }
    }

    fun close() {
        closed = true
        handler.post { runCatching { codec?.release() }; worker.quitSafely() }
    }
}
