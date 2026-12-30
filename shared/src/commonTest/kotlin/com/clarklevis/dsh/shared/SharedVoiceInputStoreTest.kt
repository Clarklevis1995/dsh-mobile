package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.SharedVoiceInputStore
import com.clarklevis.dsh.shared.facade.VoicePreviewPacer
import com.clarklevis.dsh.shared.facade.VoiceSendTarget
import com.clarklevis.dsh.shared.i18n.UiMessage
import com.clarklevis.dsh.shared.protocol.GatewayWireDecoder
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedVoiceInputStoreTest {
    private fun ready(draft: String = ""): SharedVoiceInputStore {
        val store = SharedVoiceInputStore()
        store.open("session-1", draft)
        val opening = store.connectionChanged(true, true)
        val request = opening.requests.first { it.requestType == "speech-catalog" }
        store.acceptJson(
            """{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,"maxAudioBytes":4194304,"maxDurationSeconds":120,"selection":{"providerId":"sensevoice-local","language":"zh"},"providers":[{"id":"sensevoice-local","languages":["auto","zh","en"],"preparation":{"phase":"ready"}}]}""",
        )
        assertTrue(store.snapshot().ready)
        store.setVoiceMode(true)
        return store
    }

    private fun capture(store: SharedVoiceInputStore): String {
        store.setVoiceMode(true)
        val token =
            store
                .press(1000)
                .effects
                .first { it.action == "permission" }
                .recordingId
        assertEquals(
            "start",
            store
                .permissionResult(token, true, 1001)
                .effects
                .single()
                .action,
        )
        store.captureStarted(token, 1002)
        return token
    }

    private fun transcribe(store: SharedVoiceInputStore): String {
        val token = capture(store)
        store.release(1400)
        val request = store.captureFinished(token, Base64.encode(ByteArray(16000)), 1401).requests.single()
        assertEquals("speech-transcribe", request.requestType)
        assertEquals(185_000, request.timeoutMilliseconds)
        assertTrue(request.payload.contains("sensevoice-local"))
        assertTrue(request.payload.contains("\"language\":\"auto\""))
        return token
    }

    @Test fun textModeNeverStartsCaptureEvenWithoutKeyboard() {
        val store = ready()
        store.setVoiceMode(false)
        assertFalse(store.snapshot().voiceMode)
        assertTrue(store.touchDown(1000, true).effects.isEmpty())
        assertTrue(store.press(1200).effects.isEmpty())
        assertFalse(store.snapshot().active)
        assertEquals(UiMessage("voice.hint"), store.snapshot().hint)
    }

    @Test fun switchingModesDoesNotRecordAndLeavingVoiceCancelsHeldCapture() {
        val store = ready()
        store.setVoiceMode(false)
        val switched = store.setVoiceMode(true)
        assertTrue(switched.snapshot.voiceMode)
        assertEquals(listOf("warmCapture"), switched.effects.map { it.action })
        assertTrue(switched.requests.isEmpty())
        val token = capture(store)
        val exited = store.setVoiceMode(false)
        assertFalse(exited.snapshot.voiceMode)
        assertFalse(exited.snapshot.active)
        assertTrue(exited.effects.any { it.action == "stop" && it.recordingId == token && it.discard })
    }

    @Test fun imageHoldOnlySubmitsRecognizedSpeechOnNormalRelease() {
        for (gesture in listOf("send", "cancel", "edit", "silent")) {
            val store = ready()
            store.setVoiceMode(false)
            val token = store.pressWithImages(1000).effects.first { it.action == "permission" }.recordingId
            store.permissionResult(token, true, 1001)
            store.captureStarted(token, 1002)
            if (gesture == "cancel") store.drag(0f, -100f)
            if (gesture == "edit") store.drag(-85f, 0f)
            store.release(1500)
            val finish = store.captureFinished(token, Base64.encode(ByteArray(16000)), 1700)
            if (gesture == "cancel") assertTrue(finish.requests.isEmpty())
            val text = if (gesture == "silent") "" else "看看这张图"
            val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"$text"}""")
            assertEquals(if (gesture == "send") "session-1" else null, result.submitContext)
            assertEquals(if (gesture == "send" || gesture == "edit") text else null, result.draftUpdate)
            assertEquals(gesture == "edit", result.effects.any { it.action == "focusEditor" })
            assertFalse(result.snapshot.active)
            assertFalse(result.snapshot.voiceMode)
        }
    }

    @Test fun imageHoldPreservesCaptionAndRejectsStaleAttachments() {
        for (changed in listOf(false, true)) {
            val store = ready("已有说明")
            store.keyboardChanged(true)
            val tap = store.shortImagePress()
            assertEquals("voice.tooShort", tap.effects.single().message?.key)
            assertTrue(tap.snapshot.keyboardVisible)
            assertFalse(tap.snapshot.active)
            val hold = store.pressWithImages(1000)
            assertFalse(hold.snapshot.voiceMode)
            assertFalse(hold.snapshot.keyboardVisible)
            val token = hold.effects.first { it.action == "permission" }.recordingId
            store.permissionResult(token, true, 1001)
            store.captureStarted(token, 1002)
            store.release(1500)
            store.captureFinished(token, Base64.encode(ByteArray(16000)), 1700)
            if (changed) store.attachmentsChanged()
            val frame = """{"kind":"speech-transcript","requestId":"$token","text":"补充"}"""
            val result = store.acceptJson(frame)
            if (changed) {
                assertNull(result.submitContext)
                assertNull(result.draftUpdate)
                assertEquals("补充", result.snapshot.pendingTranscript)
            } else {
                assertEquals("session-1", result.submitContext)
                assertEquals("已有说明\n补充", result.draftUpdate)
            }
            assertNull(store.acceptJson(frame).submitContext)
        }
    }

    @Test fun releaseSubmitsFinalTranscriptExactlyOnce() {
        val store = ready()
        val token = transcribe(store)
        val frame = """{"kind":"speech-transcript","requestId":"$token","text":"发送消息"}"""
        assertEquals("session-1", store.acceptJson(frame).submitContext)
        assertNull(store.acceptJson(frame).submitContext)
    }

    @Test fun consecutiveHoldsSendWithoutSwitchingModesOrReusingThePreviousDraft() {
        val store = ready()
        for (index in 1..2) {
            val now = index * 2000L
            val start = store.touchDown(now, true).effects.single { it.action == "start" }
            val token = start.recordingId
            store.captureStarted(token, now + 1)
            store.press(now + 100)
            store.release(now + 800)
            val plan = assertNotNull(store.transcriptionPlan(token, false))
            store.transcriptionReady(plan.prepare(ByteArray(16000)), now + 1000)
            val frame = """{"kind":"speech-transcript","requestId":"$token","text":"第${index}条"}"""
            val sent = store.acceptJson(frame)
            assertEquals("session-1", sent.submitContext)
            assertEquals("第${index}条", sent.draftUpdate)
            assertTrue(sent.snapshot.voiceMode)
            assertFalse(sent.snapshot.active)
            assertFalse(sent.snapshot.keyboardVisible)
            assertTrue(sent.effects.any { it.action == "releaseCapture" })
            assertFalse(sent.effects.any { it.action == "focusEditor" || it.action == "start" })
            assertNull(store.acceptJson(frame).submitContext)
            store.draftChanged("")
        }
        assertFalse(store.draftChanged("发送失败后保留草稿").snapshot.voiceMode)
    }

    @Test fun eitherSideEditsAndUpCancelsEvenAfterChangingDirection() {
        for (x in listOf(-85f, 85f)) {
            val store = ready()
            val token = capture(store)
            assertTrue(store.drag(x, -10f).snapshot.editArmed)
            assertTrue(store.drag(x, -100f).snapshot.cancelArmed)
            assertFalse(store.snapshot().editArmed)
            assertFalse(store.drag(12f, -10f).snapshot.cancelArmed)
            store.drag(x, 0f)
            store.release(1500)
            store.captureFinished(token, Base64.encode(ByteArray(16000)), 1700)
            val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"草稿"}""")
            assertNull(result.submitContext)
            assertEquals("草稿", result.draftUpdate)
            assertTrue(result.effects.any { it.action == "focusEditor" })
        }
    }

    @Test fun previewsStaySeparateAndReleaseWaitsForOutstandingRecognition() {
        val store = ready()
        val token = capture(store)
        val audio = Base64.encode(ByteArray(32000))
        fun preview(at: Long): String {
            store.level(token, 0.1f, at)
            assertEquals("preview", store.tick(at).effects.single().action)
            return requireNotNull(store.previewCaptured(token, audio).requests.single().correlationId)
        }
        val first = preview(2400)
        val live = store.acceptJson("""{"kind":"speech-transcript","requestId":"$first","text":"实时文字"}""")
        assertEquals("实时文字", live.snapshot.liveTranscript)
        assertNull(live.draftUpdate)
        assertNull(live.submitContext)
        val second = preview(3900)
        store.level(token, 0.1f, 5500)
        assertTrue(store.tick(5500).effects.isEmpty())
        assertEquals("speech-cancel", store.release(5600).requests.single().requestType)
        assertTrue(store.captureFinished(token, audio, 5800).requests.isEmpty())
        val final = store.requestFailed(second, UiMessage.raw("cancelled"))
        assertEquals(token, final.requests.single().correlationId)
        assertEquals("实时文字", final.snapshot.releasePreview)
        assertEquals("", final.snapshot.liveTranscript)
        assertNull(final.snapshot.alertMessage)
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"最终文字"}""")
        assertEquals("session-1", result.submitContext)
        assertEquals("最终文字", result.draftUpdate)
        assertEquals("实时文字", result.submitPreview)
        assertEquals("", result.snapshot.releasePreview)
    }

    @Test fun workspaceVoiceWaitsForANewMatchingUserMessage() {
        val target = VoiceSendTarget("send", "workspace", "终稿", listOf("old"))
        assertFalse(target.matchesUserRow("workspace", "old", "终稿"))
        assertFalse(target.matchesUserRow("elsewhere", "new", "终稿"))
        assertFalse(target.matchesUserRow("workspace", "new", "预览"))
        assertTrue(target.matchesUserRow("workspace", "new", " 终稿 "))
        assertTrue(VoiceSendTarget("send", null, "首句", emptyList()).matchesUserRow("created", "1", "首句"))
    }

    @Test fun onlyAnUninterruptedSendKeepsThePreview() {
        fun release(dx: Float = 0f, dy: Float = 0f): SharedVoiceInputStore {
            val store = ready()
            val token = capture(store)
            store.level(token, 0.1f, 2400)
            store.tick(2400)
            val id = store.previewCaptured(token, Base64.encode(ByteArray(32000))).requests.single().correlationId
            store.acceptJson("""{"kind":"speech-transcript","requestId":"$id","text":"预览"}""")
            store.drag(dx, dy)
            store.release(3000)
            return store
        }
        assertEquals("预览", release().snapshot().releasePreview)
        assertEquals("", release(dx = 100f).snapshot().releasePreview)
        assertEquals("", release(dy = -100f).snapshot().releasePreview)
        assertEquals("", release().cancel().snapshot.releasePreview)
        val slow = release().tick(6100).snapshot
        assertEquals("", slow.releasePreview)
        assertTrue(slow.active)
        assertEquals("", release().keyboardChanged(true).snapshot.releasePreview)
        assertEquals("", release().attachmentsChanged().snapshot.releasePreview)
    }

    @Test fun rapidCorrectionsCannotRestartOrAccelerateTheCurrentStep() {
        val clock = VoicePreviewPacer()
        assertEquals(1, clock.advance(0, 4, 0))
        repeat(64) { assertEquals(1, clock.advance(1, it + 2, it.toLong())) }
        assertEquals(2, clock.advance(1, 8, 64))
        assertEquals(1, clock.advance(2, 1, 65))
        assertEquals(1, clock.advance(1, 9, 90))
        assertEquals(2, clock.advance(1, 9, 128))
    }

    @Test fun stalledFramesAndLargeBurstsNeverReleaseAWholeSentence() {
        val clock = VoicePreviewPacer()
        assertEquals(1, clock.advance(0, 200, 0))
        assertEquals(1, clock.advance(1, 200, 31))
        assertEquals(2, clock.advance(1, 200, 32))
        assertEquals(3, clock.advance(2, 400, 5000))
        assertEquals(3, clock.advance(3, 400, 5000))
        assertEquals(4, clock.advance(3, 400, 5032))
        assertEquals(0, clock.advance(4, 0, 5100))
    }

    @Test fun previewsReplaceTheEntireSentenceEvenAfterSixSeconds() {
        val store = ready()
        val token = capture(store)
        fun preview(at: Long, bytes: Int, text: String): String {
            store.level(token, 0.1f, at)
            val read = store.tick(at).effects.single()
            assertTrue(bytes <= read.previewBytes)
            val pcm = ByteArray(bytes) { 12 }
            val request = store.previewCaptured(token, Base64.encode(pcm)).requests.single()
            val wav = Base64.decode(kotlinx.serialization.json.Json.parseToJsonElement(request.payload)
                .jsonObject.getValue("audioBase64").jsonPrimitive.content)
            assertEquals(44 + 6400 + bytes + 16000, wav.size)
            val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"${request.correlationId}","text":"$text"}""")
            assertNull(result.draftUpdate)
            return result.snapshot.liveTranscript
        }
        assertEquals("你可以听到。", preview(2600, 48000, "你可以听到。"))
        assertEquals("你可以听到我说话吗？", preview(7100, 192000, "你可以听到我说话吗？"))
        val corrected = "你能听见我说话吗？我想说，我真的很喜欢你。"
        assertEquals(corrected, preview(10100, 288000, corrected))
        assertEquals(corrected, preview(12000, 352000, ""))
        assertEquals("听见了吗？", preview(14000, 416000, "听见了吗？"))
        assertEquals("真的，真的。", preview(16000, 480000, "真的，真的。"))
        assertEquals("", store.release(16600).snapshot.liveTranscript)
    }

    @Test fun slowPreviewReadsTheLastWordsOnceAfterSpeechStops() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 2500)
        store.tick(2500)
        fun read(bytes: Int) = store.previewCaptured(token, Base64.encode(ByteArray(bytes) { 12 }))
            .requests.single().correlationId
        val first = read(48000)
        store.level(token, 0.1f, 2900)
        assertTrue(store.tick(4500).effects.isEmpty())
        store.acceptJson("""{"kind":"speech-transcript","requestId":"$first","text":"我想"}""")
        assertEquals("preview", store.tick(5000).effects.single().action)
        val last = read(128000)
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$last","text":"我想说。"}""")
        assertEquals("我想说。", result.snapshot.liveTranscript)
        assertTrue(store.tick(7500).effects.isEmpty())
    }

    @Test fun quietTailAndDelayedTicksCannotStrandTheFirstFewWords() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 2300)
        store.tick(2500)
        val audio = Base64.encode(ByteArray(48000) { 1 })
        val first = store.previewCaptured(token, audio).requests.single().correlationId
        store.acceptJson("""{"kind":"speech-transcript","requestId":"$first","text":"你可以听到。"}""")
        store.level(token, 0.0007f, 3000)
        store.level(token, 0f, 3200)
        assertEquals("preview", store.tick(5500).effects.single().action)
        val second = store.previewCaptured(token, Base64.encode(ByteArray(144000) { 2 })).requests.single()
        assertTrue(store.tick(6000).effects.isEmpty())
        val latest = "你可以听到我说话吗？"
        store.acceptJson("""{"kind":"speech-transcript","requestId":"${second.correlationId}","text":"$latest"}""")
        assertEquals(latest, store.acceptJson("""{"kind":"speech-transcript","requestId":"$first","text":"旧预览"}""").snapshot.liveTranscript)
        assertTrue(store.tick(9000).effects.isEmpty())
        store.drag(-90f, 0f)
        store.release(9200)
        store.captureFinished(token, Base64.encode(ByteArray(256000)), 9400)
        val finalText = "能听见吗？我喜欢你。"
        val final = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"$finalText"}""")
        assertEquals(finalText, final.draftUpdate)
        assertNull(final.submitContext)
    }

    @Test fun slowNetworkCollapsesManyUpdatesIntoOneFreshRecording() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 2400)
        store.tick(2400)
        val first = store.previewCaptured(token, Base64.encode(ByteArray(40000))).requests.single()
        repeat(60) {
            val now = 2500L + it * 100
            store.level(token, 0.01f, now)
            assertTrue(store.tick(now).effects.isEmpty())
        }
        store.requestFailed(requireNotNull(first.correlationId), UiMessage.raw("timeout"))
        assertTrue(store.tick(9000).effects.single().previewBytes >= 256000)
        assertTrue(store.tick(10500).effects.isEmpty())
        store.cancel()
        val fresh = capture(store)
        assertTrue(store.previewCaptured(token, Base64.encode(ByteArray(256000))).requests.isEmpty())
        store.level(fresh, 0.01f, 2400)
        assertEquals("preview", store.tick(2400).effects.single().action)
    }

    @Test fun cancelledPreviewCannotUpdateNextRecording() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 2400)
        store.tick(2400)
        val preview = store.previewCaptured(token, Base64.encode(ByteArray(32000))).requests.single().correlationId
        store.drag(-10f, -90f)
        assertEquals("speech-cancel", store.release(2500).requests.single().requestType)
        capture(store)
        val late = store.acceptJson("""{"kind":"speech-transcript","requestId":"$preview","text":"旧预览"}""")
        assertEquals("", late.snapshot.liveTranscript)
        assertNull(late.draftUpdate)
        assertNull(late.submitContext)
    }

    @Test fun sideSwipeFillsFinalTranscriptIntoDraftExactlyOnce() {
        val store = ready()
        val token = capture(store)
        store.drag(-80f, 0f)
        store.release(1400)
        store.captureFinished(token, Base64.encode(ByteArray(16000)), 1401)
        assertTrue(store.snapshot().voiceMode)
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"编辑后发送"}""")
        assertFalse(result.snapshot.voiceMode)
        assertEquals("编辑后发送", result.draftUpdate)
        assertEquals(null, result.submitContext)
        val repeated = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"重复"}""")
        assertEquals(null, repeated.submitContext)
        assertEquals(null, repeated.draftUpdate)
        val next = transcribe(store)
        val second = store.acceptJson("""{"kind":"speech-transcript","requestId":"$next","text":"下一条"}""")
        // 未手动发送时，下一次转写应追加到本次草稿。
        assertEquals("编辑后发送\n下一条", second.draftUpdate)
        assertEquals(null, second.submitContext)
        assertFalse(result.snapshot.keyboardVisible)
        assertTrue(result.requests.isEmpty())
    }

    @Test fun returningToTextDuringTranscriptionKeepsBackgroundResult() {
        val store = ready()
        val token = transcribe(store)
        store.setVoiceMode(false)
        assertEquals("transcribing", store.snapshot().phase)
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"后台结果"}""")
        assertEquals("后台结果", result.draftUpdate)
        assertEquals(null, result.submitContext)
        assertFalse(result.snapshot.voiceMode)
    }

    @Test fun cancellationKeepsVoiceModeAndChangingSessionResetsIt() {
        val store = ready()
        capture(store)
        store.pointerMoved(-100f)
        store.release(1500)
        assertTrue(store.snapshot().voiceMode)
        assertFalse(store.open("another", "").snapshot.voiceMode)
    }

    @Test fun keyboardControlsHintWithoutStartingMicrophone() {
        val store = ready()
        assertEquals(UiMessage("voice.hint"), store.snapshot().hint)
        store.keyboardChanged(true)
        assertEquals(UiMessage("voice.hint"), store.snapshot().hint)
        assertTrue(store.press(1000).effects.isEmpty())
        store.keyboardChanged(false)
        assertEquals(UiMessage("voice.hint"), store.snapshot().hint)
    }

    @Test fun releaseTranscribesAndFillsDraftWithoutSending() {
        val store = ready("原草稿")
        val token = transcribe(store)
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"新内容"}""")
        assertEquals("原草稿\n新内容", result.draftUpdate)
        assertEquals(null, result.submitContext)
        assertEquals("idle", result.snapshot.phase)
        assertTrue(result.requests.isEmpty())
    }

    @Test fun wavIsEncodedInCommonLayer() {
        val store = ready()
        val token = capture(store)
        store.release(1500)
        val request = store.captureFinished(token, Base64.encode(ByteArray(16000)), 1501).requests.single()
        val encoded = Regex("\"audioBase64\":\"([^\"]+)\"").find(request.payload)!!.groupValues[1]
        val wave = Base64.decode(encoded)
        assertEquals("RIFF", wave.copyOfRange(0, 4).decodeToString())
        assertEquals("WAVEfmt ", wave.copyOfRange(8, 16).decodeToString())
        assertEquals(38444, wave.size)
        assertEquals(0x80, wave[24].toInt() and 255)
        assertEquals(0x3e, wave[25].toInt() and 255)
    }

    @Test fun changedDraftNeedsExplicitInsertion() {
        val store = ready("原草稿")
        val token = transcribe(store)
        store.draftChanged("用户新输入")
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"录音文字"}""")
        assertEquals(null, result.draftUpdate)
        assertEquals(null, result.submitContext)
        assertEquals("录音文字", result.snapshot.pendingTranscript)
        assertEquals("用户新输入\n录音文字", store.insertPending().draftUpdate)
    }

    @Test fun swipeCancelDiscardsAudioAndLateCallbacks() {
        val store = ready()
        val token = capture(store)
        store.pointerMoved(-80f)
        val cancelled = store.release(1500)
        assertTrue(cancelled.effects.any { it.action == "stop" && it.discard })
        assertTrue(store.captureFinished(token, Base64.encode(ByteArray(16000)), 1501).requests.isEmpty())
        assertEquals("idle", store.snapshot().phase)
    }

    @Test fun permissionReleasedBeforeGrantCannotStartCapture() {
        val store = ready()
        val token =
            store
                .press(1000)
                .effects
                .first { it.action == "permission" }
                .recordingId
        store.release(1200)
        assertTrue(store.permissionResult(token, true, 1300).effects.isEmpty())
        assertEquals("idle", store.snapshot().phase)
    }

    @Test fun timeoutCancelsRemoteAndRejectsLateSuccess() {
        val store = ready()
        val token = transcribe(store)
        assertEquals(
            "speech-cancel",
            store
                .tick(181402)
                .requests
                .single()
                .requestType,
        )
        assertEquals(
            null,
            store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"迟到"}""").draftUpdate,
        )
    }

    @Test fun changingContextOrDisconnectingStopsOwnedRecording() {
        val store = ready()
        val token = transcribe(store)
        assertEquals(
            "speech-cancel",
            store
                .open("session-2", "")
                .requests
                .single()
                .requestType,
        )
        assertEquals(
            null,
            store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"旧会话"}""").draftUpdate,
        )
        val next = capture(store)
        val disconnected = store.connectionChanged(false, false)
        assertTrue(disconnected.effects.any { it.recordingId == next && it.discard })
        assertFalse(disconnected.snapshot.connected)
    }

    @Test fun realLevelIsSmoothedAndStaleCaptureLevelsIgnored() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 1010)
        val loud = store.snapshot().level
        assertTrue(loud in 0f..1f && loud > 0f)
        store.level("old", 1f, 1020)
        assertEquals(loud, store.snapshot().level)
        store.level(token, 0f, 1030)
        assertTrue(store.snapshot().level < loud && store.snapshot().level > 0f)
    }

    @Test fun releaseCreditsOnlyRecentContinuousQuietWindows() {
        fun delay(release: Long, lastRms: Float = 0f, gap: Boolean = false): Long {
            val store = ready()
            val token = capture(store)
            store.level(token, 0.2f, 1100)
            store.level(token, 0f, 1150)
            if (!gap) store.level(token, 0f, 1250)
            store.level(token, lastRms, 1350)
            return store.release(release).effects.single { it.action == "stop" }.delayMilliseconds
        }
        assertEquals(0L, delay(1360))
        assertEquals(200L, delay(1360, lastRms = 0.01f))
        assertEquals(200L, delay(1360, lastRms = Float.NaN))
        assertEquals(200L, delay(1700))
        assertEquals(200L, delay(1360, gap = true))
    }

    @Test fun staleBackgroundAudioCannotSubmitOrReplaceNewRecording() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.2f, 2400)
        store.tick(2400)
        val preview = assertNotNull(store.transcriptionPlan(token, true))
        store.release(2500)
        val final = assertNotNull(store.transcriptionPlan(token, false))
        val pcm = ByteArray(32000) { 20 }
        assertTrue(store.transcriptionReady(preview.prepare(pcm), 2600).requests.isEmpty())
        store.cancel()
        val next = capture(store)
        store.release(2800)
        assertTrue(store.transcriptionReady(final.prepare(pcm), 2900).requests.isEmpty())
        val current = assertNotNull(store.transcriptionPlan(next, false)).prepare(pcm)
        assertEquals(next, store.transcriptionReady(current, 3000).requests.single().correlationId)
        assertTrue(store.transcriptionReady(current, 3001).requests.isEmpty())
    }

    @Test fun emptyAudioShowsOnlyToastWithoutChangingDraft() {
        val store = ready()
        val token = capture(store)
        store.release(1500)
        val result = store.captureFinished(token, Base64.encode(ByteArray(0)), 1501)
        assertTrue(result.requests.isEmpty())
        assertEquals("idle", result.snapshot.phase)
        assertEquals(null, result.snapshot.error)
        assertEquals(null, result.snapshot.alertMessage)
        assertEquals(null, result.draftUpdate)
        assertEquals(null, result.submitContext)
        assertEquals(UiMessage("voice.noSpeech"), result.effects.single { it.action == "showToast" }.message)
        assertTrue(result.effects.any { it.action == "stopTicker" })
        assertFalse(result.effects.any { it.action == "focusEditor" })
    }

    @Test fun shortEnglishAudioIsSentWithoutDurationFilterAndDoesNotFocusEditor() {
        val store = ready()
        val token = capture(store)
        val stop = store.release(1100).effects.single { it.action == "stop" }
        assertEquals(200L, stop.delayMilliseconds)
        val result = store.captureFinished(token, Base64.encode(ByteArray(3200) { 1 }), 1300)
        assertTrue(
            result.requests
                .single()
                .payload
                .contains("\"language\":\"auto\""),
        )
        val completed = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"Hello"}""")
        assertEquals("Hello", completed.draftUpdate)
        assertFalse(completed.snapshot.keyboardVisible)
        assertFalse(completed.effects.any { it.action == "focusEditor" })
    }

    @Test fun releaseDuringHardwareStartRetainsBufferedAudioUntilTailFinishes() {
        val store = ready()
        val token =
            store
                .press(1000)
                .effects
                .first { it.action == "permission" }
                .recordingId
        store.permissionResult(token, true, 1001)
        val released = store.release(1100)
        assertEquals("stopping", released.snapshot.phase)
        assertFalse(released.snapshot.overlayVisible)
        assertEquals(null, released.snapshot.status)
        assertFalse(released.effects.any { it.action == "stop" && it.discard })
        val stop = store.captureStarted(token, 1101).effects.single { it.action == "stop" }
        assertFalse(stop.discard)
        assertEquals(200L, stop.delayMilliseconds)
        assertEquals(1, store.captureFinished(token, Base64.encode(ByteArray(3200)), 1302).requests.size)
    }

    @Test
    fun releaseHidesOverlayWhileBackgroundTranscriptionStillFillsDraft() {
        val store = ready()
        val token = capture(store)
        assertTrue(store.snapshot().overlayVisible)
        val release = store.release(1500)
        assertTrue(release.snapshot.active)
        assertFalse(release.snapshot.overlayVisible)
        assertEquals(null, release.snapshot.status)
        assertTrue(release.effects.any { it.action == "stop" && !it.discard })
        val captured = store.captureFinished(token, Base64.encode(ByteArray(16000)), 1700)
        assertEquals("transcribing", captured.snapshot.phase)
        assertTrue(captured.snapshot.active)
        assertFalse(captured.snapshot.overlayVisible)
        assertEquals(null, captured.snapshot.status)
        assertEquals("speech-transcribe", captured.requests.single().requestType)
        val completed = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"后台回填文字"}""")
        assertEquals("后台回填文字", completed.draftUpdate)
        assertFalse(completed.snapshot.overlayVisible)
        assertFalse(completed.snapshot.keyboardVisible)
        assertFalse(completed.effects.any { it.action == "focusEditor" })
    }

    @Test
    fun hardwareWarmupRequiresVoiceModeAndNeverStartsCapture() {
        val store = SharedVoiceInputStore()
        val catalog =
            store
                .connectionChanged(true, true)
                .requests
                .first { it.requestType == "speech-catalog" }
                .correlationId
        val metadata =
            store.acceptJson(
                """{"kind":"speech-catalog","requestId":"$catalog","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""",
            )
        assertTrue(metadata.effects.isEmpty())
        val opened = store.open("conversation", "")
        assertFalse(opened.effects.any { it.action == "warmCapture" })
        assertTrue(store.resumeCapture().effects.isEmpty())
        val voiceMode = store.setVoiceMode(true)
        assertEquals(listOf("warmCapture"), voiceMode.effects.map { it.action })
        assertFalse(opened.effects.any { it.action == "start" || it.action == "permission" })
        assertFalse(opened.snapshot.active)
        val suspended = store.suspendCapture()
        assertTrue(suspended.effects.any { it.action == "releaseCapture" })
        assertEquals(listOf("warmCapture"), store.resumeCapture().effects.map { it.action })
        assertTrue(store.setVoiceMode(false).effects.any { it.action == "releaseCapture" })
        assertTrue(store.resumeCapture().effects.isEmpty())
        store.setVoiceMode(true)
        assertTrue(store.keyboardChanged(true).effects.any { it.action == "releaseCapture" })
        assertFalse(store.snapshot().voiceMode)
        assertTrue(store.resumeCapture().effects.isEmpty())
        store.leave()
        assertTrue(store.resumeCapture().effects.isEmpty())
    }

    @Test
    fun textDraftReleasesVoiceWarmupWithoutCancellingBackgroundTranscript() {
        val store = ready()
        val changed = store.draftChanged("typing")
        assertFalse(changed.snapshot.voiceMode)
        assertTrue(changed.effects.any { it.action == "releaseCapture" })
        assertTrue(store.resumeCapture().effects.isEmpty())
    }

    @Test
    fun delayedCatalogInTextModeDoesNotWarmMicrophone() {
        val store = SharedVoiceInputStore()
        store.open("text", "")
        val catalog = store.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        val accepted = store.acceptJson(
            """{"kind":"speech-catalog","requestId":"${catalog.correlationId}","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}"""
        )
        assertTrue(accepted.snapshot.ready)
        assertFalse(accepted.effects.any { it.action == "warmCapture" })
        assertTrue(store.resumeCapture().effects.isEmpty())
    }

    @Test
    fun recordingOnlyShowsDurationAtLimitAndAutomaticallyTranscribesOnce() {
        val store = ready()
        val token = capture(store)
        for (now in listOf(2002L, 111002L, 121001L)) {
            val recording = store.tick(now)
            assertEquals(UiMessage("voice.status.recording"), recording.snapshot.status)
            assertTrue(recording.effects.isEmpty())
        }
        val stopped = store.tick(121002)
        assertEquals("stopping", stopped.snapshot.phase)
        assertTrue(stopped.effects.any { it.action == "stop" })
        assertEquals(UiMessage("voice.limitReached", listOf("2:00")), stopped.effects.single { it.action == "showToast" }.message)
        assertTrue(store.tick(121102).effects.isEmpty())
        val finished = store.captureFinished(token, Base64.encode(ByteArray(3_850_000)), 121202)
        assertEquals(120.0, finished.snapshot.recordingSeconds)
        assertEquals("speech-transcribe", finished.requests.single().requestType)
        assertTrue(finished.effects.any { it.action == "releaseCapture" })
        assertTrue(store.captureFinished(token, Base64.encode(ByteArray(2)), 121203).requests.isEmpty())
        val result = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"达到时长上限"}""")
        assertEquals(null, result.submitContext)
        assertEquals("达到时长上限", result.draftUpdate)
    }

    @Test
    fun reachingLimitWhileSwipingToCancelDoesNotClaimToTranscribe() {
        val store = ready()
        val token = capture(store)
        store.pointerMoved(-100f)
        val stopped = store.tick(121002)
        assertEquals("idle", stopped.snapshot.phase)
        assertTrue(stopped.effects.any { it.action == "stop" && it.recordingId == token && it.discard })
        assertFalse(stopped.effects.any { it.action == "showToast" })
        assertTrue(store.captureFinished(token, Base64.encode(ByteArray(2)), 121003).requests.isEmpty())
    }

    @Test
    fun authorizedTouchCapturesBeforeLongPressButShowsOverlayOnlyAfterConfirmation() {
        val store = ready()
        val down = store.touchDown(1000, true)
        val token = down.effects.single { it.action == "start" }.recordingId
        assertEquals("priming", down.snapshot.phase)
        assertFalse(down.snapshot.overlayVisible)
        assertFalse(down.snapshot.inputBlocked)
        assertTrue(down.requests.isEmpty())
        val firstAudio = store.captureStarted(token, 1020)
        assertFalse(firstAudio.snapshot.overlayVisible)
        assertTrue(firstAudio.effects.isEmpty())
        store.level(token, 0.1f, 1020)
        val hold = store.press(1080)
        assertTrue(hold.snapshot.overlayVisible)
        assertTrue(hold.snapshot.inputBlocked)
        assertEquals(1, hold.effects.count { it.action == "hapticStart" })
        assertFalse(hold.effects.any { it.action == "permission" || it.action == "start" })
        assertTrue(store.touchFinished().snapshot.overlayVisible)
        store.release(1100)
        val request = store.captureFinished(token, Base64.encode(ByteArray(3200)), 1300).requests.single()
        assertEquals(token, request.correlationId)
    }

    @Test
    fun coldMicrophoneShowsOverlayImmediatelyWithStartingStatusUntilFirstSamples() {
        val store = ready()
        val token =
            store
                .touchDown(1000, true)
                .effects
                .single { it.action == "start" }
                .recordingId
        val hold = store.press(1080)
        assertEquals("starting", hold.snapshot.phase)
        assertTrue(hold.snapshot.inputBlocked)
        assertTrue(hold.snapshot.overlayVisible)
        assertEquals(UiMessage("voice.status.starting"), hold.snapshot.status)
        assertEquals(1, hold.effects.count { it.action == "hapticStart" })
        store.tick(1500)
        assertTrue(store.snapshot().overlayVisible)
        assertEquals("starting", store.snapshot().phase)
        val first = store.captureStarted(token, 1600)
        assertTrue(first.snapshot.overlayVisible)
        assertEquals(UiMessage("voice.status.recording"), first.snapshot.status)
        assertFalse(first.effects.any { it.action.startsWith("haptic") })
    }

    @Test
    fun shortTapDiscardsPreCaptureAndLateSamplesCannotResumeIt() {
        val store = ready()
        val token =
            store
                .touchDown(1000, true)
                .effects
                .single { it.action == "start" }
                .recordingId
        val tap = store.touchFinished()
        assertEquals("idle", tap.snapshot.phase)
        assertTrue(tap.effects.any { it.action == "stop" && it.discard })
        assertFalse(tap.effects.any { it.action.startsWith("haptic") })
        assertTrue(tap.requests.isEmpty())
        val late = store.captureStarted(token, 1200)
        assertFalse(late.snapshot.overlayVisible)
        assertTrue(late.effects.single { it.action == "stop" }.discard)
        assertTrue(store.captureFinished(token, Base64.encode(ByteArray(3200)), 1300).requests.isEmpty())
    }

    @Test
    fun ungrantedTouchCannotStartMicrophoneOrPromptUntilLongPress() {
        val store = ready()
        assertTrue(store.touchDown(1000, false).effects.isEmpty())
        assertEquals("idle", store.snapshot().phase)
        val hold = store.press(1080)
        assertEquals("authorizing", hold.snapshot.phase)
        assertTrue(hold.snapshot.overlayVisible)
        assertEquals(UiMessage("voice.status.authorizing"), hold.snapshot.status)
        assertEquals(1, hold.effects.count { it.action == "permission" })
    }

    @Test fun speechSelectionDoesNotBreakGeneralWireDecoder() {
        assertEquals(
            "speech-state",
            GatewayWireDecoder
                .decode(
                    """{"kind":"speech-state","selection":{"providerId":"sensevoice-local","language":"zh"}}""",
                ).kind,
        )
    }

    @Test
    fun permissionDeniedStopsTickerAndNeverStartsHardware() {
        val store = ready()
        val press = store.press(1000)
        assertEquals("startTicker", press.effects.first().action)
        val token = press.effects.first { it.action == "permission" }.recordingId
        val denied = store.permissionResult(token, false, 1001)
        assertEquals("idle", denied.snapshot.phase)
        assertTrue(denied.effects.any { it.action == "stopTicker" })
        assertFalse(denied.effects.any { it.action == "start" })
    }

    @Test
    fun unrelatedUncorrelatedErrorDoesNotOverwriteIdleState() {
        val store = ready()
        store.acceptJson("""{"kind":"error","message":"unrelated"}""")
        assertEquals(null, store.snapshot().error)
        assertTrue(store.snapshot().ready)
    }

    @Test
    fun reopeningComposerKeepsConnectionSubscriptionButReleasesCapture() {
        val store = SharedVoiceInputStore()
        store.open("a", "")
        val opening = store.connectionChanged(true, true)
        val catalog = opening.requests.single { it.requestType == "speech-catalog" }
        val watch = opening.requests.single { it.requestType == "speech-subscribe" }
        val leaving = store.leave()
        assertTrue(leaving.requests.isEmpty())
        assertTrue(leaving.effects.any { it.action == "releaseCapture" })
        store.open("b", "")
        assertTrue(store.connectionChanged(true, true).requests.isEmpty())
        store.requestFailed(requireNotNull(catalog.correlationId), UiMessage.raw("timeout"))
        val ready = """{"kind":"speech-state","requestId":"${watch.correlationId}","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}"""
        assertTrue(store.acceptJson(ready).snapshot.ready)
        assertNull(store.snapshot().error)
        store.setVoiceMode(true)
        store.leave()
        assertFalse(store.snapshot().voiceMode)
        store.open("c", "")
        assertTrue(store.connectionChanged(true, true).snapshot.ready)
        store.connectionChanged(false, false)
        val reconnect = store.connectionChanged(true, true)
        assertEquals(2, reconnect.requests.size)
        assertFalse(store.acceptJson(ready).snapshot.ready)
    }

    @Test
    fun officialServiceWithdrawalDiscardsOwnedRecording() {
        val store = SharedVoiceInputStore()
        val opening = store.connectionChanged(true, true)
        val watch = opening.requests.first { it.requestType == "speech-subscribe" }.correlationId
        store.acceptJson(
            """{"kind":"speech-state","requestId":"$watch","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""",
        )
        val token = capture(store)
        val closed = store.acceptJson("""{"kind":"error","requestId":"$watch","message":"plugin closed"}""")
        assertFalse(closed.snapshot.ready)
        assertFalse(closed.snapshot.active)
        assertTrue(closed.effects.any { it.recordingId == token && it.discard })
    }

    @Test
    fun lateCatalogCannotReplaceNewerSubscribedPreparationState() {
        val store = SharedVoiceInputStore()
        val opening = store.connectionChanged(true, true)
        val catalog = opening.requests.first { it.requestType == "speech-catalog" }.correlationId
        val watch = opening.requests.first { it.requestType == "speech-subscribe" }.correlationId
        store.acceptJson(
            """{"kind":"speech-state","requestId":"$watch","available":true,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""",
        )
        store.acceptJson("""{"kind":"speech-catalog","requestId":"$catalog","available":false}""")
        assertTrue(store.snapshot().ready)
    }

    @Test
    fun audioWindowBeyondPublishedLimitIsClippedBeforeSending() {
        val store = SharedVoiceInputStore()
        val request = store.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        store.acceptJson(
            """{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,"maxDurationSeconds":1,"maxAudioBytes":32044,"selection":{"providerId":"p"},"providers":[{"id":"p","preparation":{"phase":"ready"}}]}""",
        )
        val token = capture(store)
        val stopped = store.tick(2002)
        assertEquals("stopping", store.snapshot().phase)
        assertEquals(UiMessage("voice.limitReached", listOf("0:01")), stopped.effects.single { it.action == "showToast" }.message)
        val result = store.captureFinished(token, Base64.encode(ByteArray(33600)), 2003)
        assertEquals(1.0, result.snapshot.recordingSeconds)
        val encoded = Regex("\"audioBase64\":\"([^\"]+)\"").find(result.requests.single().payload)!!.groupValues[1]
        assertEquals(32044, Base64.decode(encoded).size)
    }

    @Test
    fun pendingTranscriptCannotFollowUserIntoAnotherSession() {
        val store = ready()
        val token = transcribe(store)
        store.draftChanged("edited")
        store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"pending"}""")
        assertNotNull(store.snapshot().pendingTranscript)
        assertEquals(null, store.open("another-session", "").snapshot.pendingTranscript)
    }

    @Test
    fun unsupportedGatewayOnlyPresentsDesktopSetupAlert() {
        val store = SharedVoiceInputStore()
        store.open("session-1", "原草稿")
        store.connectionChanged(true, false)
        store.setVoiceMode(true)
        val rejected = store.press(1000)
        assertEquals("idle", rejected.snapshot.phase)
        assertEquals(null, rejected.draftUpdate)
        assertEquals(null, rejected.snapshot.error)
        assertTrue(rejected.effects.isEmpty())
        assertTrue(rejected.requests.isEmpty())
        assertEquals(UiMessage("voice.unavailable.unsupported"), rejected.snapshot.alertMessage)
        assertEquals(null, store.dismissAlert().snapshot.alertMessage)
    }

    @Test
    fun successfulTranscriptAndPendingInsertionNeverRequestEditorFocus() {
        val store = ready()
        var token = transcribe(store)
        val success = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"语音文字"}""")
        assertEquals("语音文字", success.draftUpdate)
        assertFalse(success.effects.any { it.action == "focusEditor" })
        assertFalse(success.snapshot.keyboardVisible)
        token = transcribe(store)
        store.draftChanged("修改后的草稿")
        val conflict = store.acceptJson("""{"kind":"speech-transcript","requestId":"$token","text":"另外一段"}""")
        assertFalse(conflict.effects.any { it.action == "focusEditor" })
        val insertion = store.insertPending()
        assertEquals("修改后的草稿\n另外一段", insertion.draftUpdate)
        assertFalse(insertion.effects.any { it.action == "focusEditor" })
        assertFalse(insertion.snapshot.keyboardVisible)
    }

    @Test
    fun waveformHistoryUsesRealLevelsAndStaysGatheredOnSilence() {
        val store = ready()
        val token = capture(store)
        repeat(50) { store.level(token, 0.15f, 1010L + it * 40) }
        assertEquals(45, store.snapshot().waveformLevels.size)
        assertTrue(store.snapshot().waveformLevels.all { it > 0f })
        assertEquals(1f, store.snapshot().visualActivity)
        repeat(60) { store.level(token, 0f, 3010L + it * 40) }
        store.tick(10000)
        assertEquals("recording", store.snapshot().phase)
        assertEquals(1f, store.snapshot().visualActivity)
        assertTrue(store.snapshot().waveformLevels.last() < 0.001f)
    }

    @Test
    fun briefQuietSoundCompletesGatheringWithoutFurtherSpeech() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.004f, 1010)
        assertTrue(store.snapshot().level < 0.08f)
        assertEquals(1f, store.snapshot().visualActivity)
        // 即使下一帧已经静音，目标仍保持完整波形，足够完成两端 160ms 的聚拢动画。
        store.level(token, 0f, 1050)
        store.tick(1210)
        assertEquals(1f, store.snapshot().visualActivity)
        store.tick(1609)
        assertEquals(1f, store.snapshot().visualActivity)
        store.tick(10000)
        assertEquals(1f, store.snapshot().visualActivity)
        assertEquals("recording", store.snapshot().phase)
    }

    @Test
    fun speechPausesKeepWaveformWhileRealLevelsContinueChanging() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 1010)
        val firstLevel = store.snapshot().level
        store.level(token, 0f, 1300)
        assertTrue(store.snapshot().level < firstLevel)
        assertEquals(1f, store.snapshot().visualActivity)
        store.level(token, 0.2f, 1500)
        assertTrue(store.snapshot().level > firstLevel)
        store.tick(2099)
        assertEquals(1f, store.snapshot().visualActivity)
        store.level(token, 0f, 2100)
        store.tick(10000)
        assertEquals(1f, store.snapshot().visualActivity)
        store.pointerMoved(-100f)
        assertEquals(1f, store.snapshot().visualActivity)
        store.pointerMoved(0f)
        assertEquals(1f, store.snapshot().visualActivity)
        store.release(10001)
        assertEquals(0f, store.snapshot().visualActivity)
    }

    @Test
    fun pauseDoesNotStopCaptureAndFinalPcmIsSubmittedTogether() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.1f, 1010)
        repeat(100) { index ->
            val silent = store.level(token, 0f, 1100L + index * 50)
            assertTrue(silent.effects.isEmpty())
            assertTrue(silent.requests.isEmpty())
        }
        val paused = store.tick(10000)
        assertEquals("recording", paused.snapshot.phase)
        assertTrue(paused.snapshot.waveformActive)
        // 即使计时器晚到，上一句也仍应触发一次预览，不得因此结束采集。
        assertEquals("preview", paused.effects.single().action)
        assertTrue(store.tick(10050).effects.isEmpty())
        assertTrue(paused.requests.isEmpty())
        store.level(token, 0.2f, 10100)
        val release = store.release(10200)
        assertTrue(store.previewCaptured(token, Base64.encode(ByteArray(32000))).requests.isEmpty())
        val stop = release.effects.single { it.action == "stop" }
        assertFalse(stop.discard)
        assertEquals(200L, stop.delayMilliseconds)
        val pcm = ByteArray(32000)
        pcm[0] = 11
        pcm[pcm.lastIndex - 1] = 22
        pcm[pcm.lastIndex] = 33
        val request = store.captureFinished(token, Base64.encode(pcm), 10400).requests.single()
        val encoded = Regex("\"audioBase64\":\"([^\"]+)\"").find(request.payload)!!.groupValues[1]
        val wave = Base64.decode(encoded)
        assertTrue(wave.copyOfRange(44, 6444).all { it == 0.toByte() })
        assertTrue(wave.copyOfRange(6444, 6444 + pcm.size).contentEquals(pcm))
        assertTrue(wave.copyOfRange(6444 + pcm.size, wave.size).all { it == 0.toByte() })
    }

    @Test
    fun silenceInvalidSamplesAndStaleRecordingCannotTriggerGathering() {
        val store = ready()
        val token = capture(store)
        store.level(token, 0.001f, 1010)
        store.level(token, Float.NaN, 1020)
        store.level("old", 1f, 1030)
        assertEquals(0f, store.snapshot().visualActivity)
        store.level(token, 0.1f, 1040)
        store.cancel()
        val nextToken = capture(store)
        assertEquals(0f, store.snapshot().visualActivity)
        store.level(token, 1f, 1050)
        store.tick(1060)
        assertEquals(0f, store.snapshot().visualActivity)
        store.level(nextToken, 0.1f, 1070)
        store.release(1080)
        assertEquals(0f, store.snapshot().visualActivity)
    }

    @Test
    fun emptyTranscriptShowsToastOnceWithoutAlertOrFocusChange() {
        val store = ready("保留草稿")
        val token = transcribe(store)
        val response = """{"kind":"speech-transcript","requestId":"$token","text":"  "}"""
        val result = store.acceptJson(response)
        assertEquals("idle", result.snapshot.phase)
        assertEquals(null, result.snapshot.alertMessage)
        assertEquals(null, result.snapshot.error)
        assertEquals(null, result.draftUpdate)
        assertEquals(null, result.submitContext)
        assertTrue(result.requests.isEmpty())
        assertEquals(UiMessage("voice.noSpeech"), result.effects.single { it.action == "showToast" }.message)
        assertFalse(result.effects.any { it.action == "focusEditor" })
        assertTrue(store.acceptJson(response).effects.isEmpty())
        val nextToken = transcribe(store)
        val next = store.acceptJson("""{"kind":"speech-transcript","requestId":"$nextToken","text":"新文字"}""")
        assertEquals("保留草稿\n新文字", next.draftUpdate)
    }

    @Test
    fun invalidAudioAndPermissionErrorsStillUseAlerts() {
        val store = ready()
        val token = capture(store)
        store.release(1500)
        val invalid = store.captureFinished(token, "not-base64!", 1501)
        assertNotNull(invalid.snapshot.alertMessage)
        assertFalse(invalid.effects.any { it.action == "showToast" })
        val press = store.press(2000)
        val denied = store.permissionResult(press.effects.first { it.action == "permission" }.recordingId, false, 2001)
        assertNotNull(denied.snapshot.alertMessage)
        assertFalse(denied.effects.any { it.action == "showToast" })
    }

    @Test
    fun hapticStartOccursOnLongPressWithoutWaitingForMicrophoneAndDoesNotRepeat() {
        val store = ready()
        val press = store.press(1000)
        assertTrue(press.snapshot.active)
        assertTrue(press.snapshot.overlayVisible)
        assertEquals(1, press.effects.count { it.action == "hapticStart" })
        assertFalse(store.press(1001).effects.any { it.action.startsWith("haptic") })
        val token = press.effects.first { it.action == "permission" }.recordingId
        assertFalse(store.permissionResult(token, true, 1002).effects.any { it.action.startsWith("haptic") })
        val ready = store.captureStarted(token, 1003)
        assertTrue(ready.snapshot.overlayVisible)
        assertFalse(ready.effects.any { it.action.startsWith("haptic") })
        assertTrue(store.captureStarted(token, 1004).effects.isEmpty())
        store.cancel()
        store.connectionChanged(true, false)
        assertFalse(store.press(2000).effects.any { it.action.startsWith("haptic") })
    }

    @Test
    fun cancelHapticOnlyOccursWhenCrossingIntoCancelRegion() {
        val store = ready()
        capture(store)
        assertTrue(store.pointerMoved(-64f).effects.isEmpty())
        assertEquals(
            "hapticCancel",
            store
                .pointerMoved(-65f)
                .effects
                .single()
                .action,
        )
        assertTrue(store.pointerMoved(-90f).effects.isEmpty())
        assertTrue(store.pointerMoved(0f).effects.isEmpty())
        assertEquals(
            "hapticCancel",
            store
                .pointerMoved(-80f)
                .effects
                .single()
                .action,
        )
        store.release(1500)
        assertTrue(store.pointerMoved(-90f).effects.isEmpty())
    }

    @Test
    fun releaseHapticOccursOnceForBothTranscriptionAndSwipeCancellation() {
        val store = ready()
        capture(store)
        val release = store.release(1500)
        assertEquals(1, release.effects.count { it.action == "hapticRelease" })
        assertTrue(release.effects.any { it.action == "stop" && !it.discard })
        assertTrue(store.release(1501).effects.isEmpty())
        store.cancel()
        capture(store)
        store.pointerMoved(-90f)
        val cancel = store.release(1500)
        assertEquals(1, cancel.effects.count { it.action == "hapticRelease" })
        assertTrue(cancel.effects.any { it.action == "stop" && it.discard })
        assertTrue(store.release(1501).effects.isEmpty())
    }

    @Test
    fun releaseBeforePermissionStillHasFeedbackButAutomaticStopsAreSilent() {
        val store = ready()
        store.press(1000)
        assertEquals(1, store.release(1001).effects.count { it.action == "hapticRelease" })
        assertTrue(store.release(1002).effects.isEmpty())
        capture(store)
        val automatic = store.tick(121002)
        assertEquals("stopping", automatic.snapshot.phase)
        assertFalse(automatic.effects.any { it.action.startsWith("haptic") })
        assertFalse(store.cancel().effects.any { it.action.startsWith("haptic") })
    }
}
