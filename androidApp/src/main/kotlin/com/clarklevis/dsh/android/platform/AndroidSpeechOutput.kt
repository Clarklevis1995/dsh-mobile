package com.clarklevis.dsh.android.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.clarklevis.dsh.shared.facade.SharedSpeechOutputStore
import com.clarklevis.dsh.shared.facade.SpeechOutputTransition
import com.clarklevis.dsh.shared.gateway.GatewayRequest
import com.clarklevis.dsh.shared.i18n.UiMessage

/** 官方合成服务输出单声道 24 kHz PCM16。按段播放，不在本地写入会话音频。 */
@Suppress("DEPRECATION")
class AndroidSpeechOutput(
    context: Context?,
    private val send: (GatewayRequest) -> Unit,
    private val beforePlayback: () -> Boolean,
) {
    private val store = SharedSpeechOutputStore()
    private val audio = context?.getSystemService(AudioManager::class.java)
    private val focus = AudioManager.OnAudioFocusChangeListener { if (it < 0) stop() }
    private val attributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
    @get:androidx.annotation.RequiresApi(26)
    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener(focus).build()
    }
    private var hasFocus = false
    private var track: AudioTrack? = null
    var activeId by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<UiMessage?>(null)
        private set

    fun dismissError() { error = null }
    fun connection(available: Boolean) = apply(store.connectionChanged(available))
    fun stop() = apply(store.stop())
    fun failed(id: String?) = apply(store.failed(id, null))
    fun accept(json: String) = apply(store.acceptJson(json))

    fun toggle(id: String, texts: List<String>) {
        if (activeId == id || beforePlayback()) apply(store.toggle(id, texts))
    }

    private fun apply(change: SpeechOutputTransition) {
        if (change.stopPlayer) {
            track?.release()
            track = null
            releaseFocus()
        }
        if (change.pausePlayer) {
            track?.pause()
            releaseFocus()
        }
        if (change.resumePlayer && runCatching { acquireFocus(); checkNotNull(track).play() }.isFailure) {
            apply(store.finished(false))
            return
        }
        activeId = change.activeId.takeUnless { change.paused }
        change.error?.let { error = it }
        change.requests.forEach(send)
        change.pcmBase64?.let {
            if (runCatching { play(it) }.isFailure) apply(store.finished(false))
        }
    }

    private fun acquireFocus() {
        if (hasFocus) return
        val result = if (Build.VERSION.SDK_INT >= 26) {
            audio?.requestAudioFocus(focusRequest)
        } else {
            audio?.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        check(hasFocus)
    }

    private fun releaseFocus() {
        if (!hasFocus) return
        if (Build.VERSION.SDK_INT >= 26) audio?.abandonAudioFocusRequest(focusRequest)
        else audio?.abandonAudioFocus(focus)
        hasFocus = false
    }

    private fun play(encoded: String) {
        val pcm = Base64.decode(encoded, Base64.NO_WRAP)
        check(pcm.isNotEmpty() && pcm.size % 2 == 0)
        acquireFocus()
        val player = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(24_000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track = player
        check(player.write(pcm, 0, pcm.size) == pcm.size)
        player.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(completed: AudioTrack) {
                if (completed !== track) return
                track = null
                completed.release()
                apply(store.finished(true))
            }
            override fun onPeriodicNotification(track: AudioTrack) = Unit
        })
        check(player.setNotificationMarkerPosition(pcm.size / 2) == AudioTrack.SUCCESS)
        player.play()
    }
}
