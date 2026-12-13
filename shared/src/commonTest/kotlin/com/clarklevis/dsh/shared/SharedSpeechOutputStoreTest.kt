package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.SharedSpeechOutputStore
import com.clarklevis.dsh.shared.facade.SharedVoiceInputStore
import com.clarklevis.dsh.shared.facade.SpeechReplyGroups
import com.clarklevis.dsh.shared.gateway.GatewayRequest
import com.clarklevis.dsh.shared.protocol.wireJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.*

class SharedSpeechOutputStoreTest {
    private val store = SharedSpeechOutputStore().apply { connectionChanged(true) }

    private fun audio(request: GatewayRequest, pcm: String = "AQI=") =
        store.acceptJson("""{"kind":"speech-audio","requestId":"${request.correlationId}","pcmBase64":"$pcm"}""")

    private val GatewayRequest.text get() = wireJson.parseToJsonElement(payload).jsonObject.getValue("text").jsonPrimitive.content

    @Test fun onlyLastBlockReadsAllAssistantParagraphsOfOneTurn() {
        val groups = SpeechReplyGroups()
        groups.user()
        groups.assistant("a", "第一段")
        groups.assistant("b", "第二段")
        groups.user()
        groups.assistant("c", "下一轮")
        assertNull(groups.reply("a"))
        assertEquals(listOf("第一段", "第二段"), groups.reply("b"))
        assertEquals(listOf("下一轮"), groups.reply("c"))
    }

    @Test fun pauseKeepsPositionAndOnePrefetchedSegment() {
        val parts = listOf("第一段", "第二段", "第三段")
        val first = store.toggle("a", parts).requests.single()
        val second = audio(first).requests.single()
        assertEquals(parts[1], second.text)
        val pause = store.toggle("a", parts)
        assertTrue(pause.paused && pause.pausePlayer && !pause.stopPlayer)
        assertNull(audio(second, "AwQ=").pcmBase64)
        val resume = store.toggle("a", parts)
        assertTrue(resume.resumePlayer && !resume.paused && resume.requests.isEmpty())
        val next = store.finished(true)
        assertEquals("AwQ=", next.pcmBase64)
        val third = next.requests.single()
        assertEquals(parts[2], third.text)
        assertNull(store.finished(true).pcmBase64)
        assertNotNull(audio(third).pcmBase64)
        assertNull(store.finished(true).activeId)
    }

    @Test fun pauseBeforeAudioAndSwitchBeforeOldFrame() {
        val first = store.toggle("a", listOf("hello")).requests.single()
        assertTrue(store.toggle("a", emptyList()).paused)
        assertNull(audio(first).pcmBase64)
        assertNotNull(store.toggle("a", emptyList()).pcmBase64)
        val old = store.toggle("b", listOf("old")).requests.single()
        val next = store.toggle("c", listOf("new"))
        assertEquals(listOf("speech-stop", "speech-synthesize"), next.requests.map { it.requestType })
        assertNull(audio(old).pcmBase64)
        assertTrue(store.connectionChanged(false).stopPlayer)
        assertNull(audio(next.requests.last()).pcmBase64)
        assertEquals("voice.outputDisabled", store.toggle("c", listOf("new")).error?.key)
    }

    @Test fun onlyVisibleTextAndSafeUnicodeBoundaries() {
        val source = "## [链接](https://example.com)\n\n```dsh-ui\n{\"items\":[]}\n```\n\n**正文**"
        val first = store.toggle("1", listOf(source)).requests.single()
        assertEquals("链接正文", first.text.filterNot { it.isWhitespace() })
        val long = "中".repeat(119) + "🎉"
        val start = store.toggle("2", listOf(long)).requests.last()
        val end = audio(start).requests.single()
        assertEquals(long, start.text + end.text)
        assertEquals("voice.signInRequired", store.failed(end.correlationId, "speech/sign-in-required").error?.key)
    }

    @Test fun cloudCatalogSurfacesSignInBeforeMicrophoneAccess() {
        val voice = SharedVoiceInputStore()
        voice.open("bot", "")
        val request = voice.connectionChanged(true, true).requests.first { it.requestType == "speech-catalog" }
        voice.acceptJson("""{"kind":"speech-catalog","requestId":"${request.correlationId}","available":true,
            "selection":{"mode":"auto","providerId":"deepseek-asr","language":"auto"},
            "providers":[{"id":"deepseek-asr","preparation":{"phase":"unavailable","reason":"sign-in-required"}}]}""")
        assertFalse(voice.snapshot().canPrepare)
        voice.setVoiceMode(true)
        assertEquals("voice.signInRequired", voice.press(100).snapshot.alertMessage?.key)
        voice.dismissAlert()
        assertEquals("voice.signInRequired", voice.press(200).snapshot.alertMessage?.key)
    }
}
