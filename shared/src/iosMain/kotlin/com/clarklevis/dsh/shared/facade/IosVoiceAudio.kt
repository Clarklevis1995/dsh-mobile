package com.clarklevis.dsh.shared.facade

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create
import platform.posix.memcpy

/** 按块传入原始 PCM，避免 Swift/Kotlin 之间逐字节调用或先编码再解码。 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
object IosVoiceAudio {
    fun prepare(plan: VoiceTranscriptionPlan, pcm: NSData): PreparedVoiceTranscription {
        if (pcm.length > VoiceAudioFormat.MAX_CAPTURE_BYTES.toULong()) return plan.invalid()
        val bytes = ByteArray(pcm.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), pcm.bytes, pcm.length) }
        return plan.prepareWith(bytes) { wav ->
            wav.usePinned {
                NSData.create(bytesNoCopy = it.addressOf(0), length = wav.size.toULong(), freeWhenDone = false)
                    .base64EncodedStringWithOptions(0uL)
            }
        }
    }
}
