package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.VoiceSendTarget
import com.clarklevis.dsh.shared.facade.BotCreationRules
import com.clarklevis.dsh.shared.facade.BotChat
import com.clarklevis.dsh.shared.facade.BotChatImage
import com.clarklevis.dsh.shared.facade.BotChatMessage
import com.clarklevis.dsh.shared.facade.BotLiveWork
import com.clarklevis.dsh.shared.facade.SharedBotSnapshot
import com.clarklevis.dsh.shared.facade.SharedBotStore
import com.clarklevis.dsh.shared.facade.SharedBotTransition
import com.clarklevis.dsh.shared.projection.GenuiSegment
import com.clarklevis.dsh.shared.projection.GenuiSegmentState
import com.clarklevis.dsh.shared.projection.MarkdownSegment
import com.clarklevis.dsh.shared.protocol.GatewayWireDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedBotStoreTest {
    @Test
    fun privateChatTimesFollowConversationGaps() {
        val state = SharedBotSnapshot(messages = listOf(
            BotChatMessage("1", "user", "a", timeMs = 10L),
            BotChatMessage("2", "bot", "b", timeMs = 300009L),
            BotChatMessage("3", "event", "c", timeMs = 500000L),
            BotChatMessage("4", "user", "d", timeMs = 600009L),
            BotChatMessage("5", "bot", "e")
        ))
        assertEquals(listOf("1", "4"), state.messages.map { it.id }.filter(state::showsPrivateTime))
    }

    @Test fun voiceBubbleFollowsTheNewRowThroughAcknowledgement() {
        val old = BotChatMessage("old", "user", "你好")
        val before = SharedBotSnapshot(selectedChatId = "chief", messages = listOf(old))
        val target = VoiceSendTarget("request", before, "你好")
        fun after(message: BotChatMessage) = before.copy(messages = listOf(old, message))
        assertNull(target.messageId(before))
        assertEquals("request", target.messageId(after(old.copy(id = "request", delivery = "sending"))))
        assertNull(target.messageId(after(old.copy(id = "request", delivery = "unknown"))))
        val refreshed = after(old.copy(id = "new"))
        assertEquals("new", target.messageId(refreshed))
        assertNull(target.messageId(refreshed.copy(selectedChatId = "other")))
    }

    @Test
    fun onlyCaptionedOutgoingPhotosShareTheTextBubble() {
        val image = BotChatImage("photo", "chief")
        val sent = BotChatMessage("sent", "user", "看看这张图", images = listOf(image))
        assertTrue(sent.hasSentImageCaption)
        assertTrue(sent.copy(images = listOf(image, image.copy(attachmentId = "next"))).hasSentImageCaption)
        assertTrue(sent.copy(text = "> 引用\n\n回复").hasSentImageCaption)
        assertFalse(sent.copy(text = "  \n").hasSentImageCaption)
        assertFalse(sent.copy(images = emptyList()).hasSentImageCaption)
        assertFalse(sent.copy(kind = "bot").hasSentImageCaption)
    }

    @Test
    fun onlySentPhotoGroupsStackAndKeepOriginalSessionOrder() {
        val images = listOf("private", "room", "other", "last").map { BotChatImage("same", it) }
        val sent = BotChatMessage("sent", "user", "", images = images)
        assertTrue(sent.stacksImages)
        assertTrue(sent.copy(text = "说明").stacksImages)
        assertEquals(4, sent.images.map { it.galleryKey }.distinct().size)
        assertEquals(images, sent.images)
        assertFalse(sent.copy(images = images.take(1)).stacksImages)
        assertFalse(sent.copy(kind = "bot").stacksImages)
    }

    @Test
    fun replyActionsFollowTheLastBubbleAcrossStandaloneGenuiCards() {
        val card = "~~~dsh-ui\n{\"items\":[{\"type\":\"text\",\"content\":\"Card\"}]}\n~~~"
        val snapshot = SharedBotSnapshot(chats = listOf(BotChat("chief", "Chief", sessionId = "current")),
            selectedChatId = "chief", messages = listOf(
                BotChatMessage("first", "bot", "第一段", sessionId = "current", turn = 1),
                BotChatMessage("mixed", "bot", "第二段\n$card", sessionId = "current", turn = 1),
                BotChatMessage("trailing-card", "bot", card, sessionId = "current", turn = 1),
                BotChatMessage("card-only", "post", card, sessionId = "current", turn = 2, timeMs = 100),
                BotChatMessage("prose-after", "bot", "$card\n卡片后的文字", sessionId = "current", turn = 3, timeMs = 200),
            ))
        val footers = snapshot.replyDecorations.mapNotNull { (id, value) -> value.footer?.let { id to it } }.toMap()
        assertEquals(setOf("mixed", "prose-after"), footers.keys)
        assertEquals(0, footers["mixed"]?.bubbleSegmentIndex)
        assertEquals("第一段\n\n第二段", footers["mixed"]?.actionText)
        assertEquals(1, footers["prose-after"]?.bubbleSegmentIndex)
        assertEquals("卡片后的文字", footers["prose-after"]?.actionText)
        assertEquals(200L, footers["prose-after"]?.timeMs)
    }

    @Test
    fun rendersBotGenuiBetweenProseAndKeepsStreamingAndInvalidCardsSafe() {
        val fence = "~~~dsh-ui\n{\"items\":[{\"type\":\"text\",\"content\":\"Card\"}]}\n~~~"
        val source = "Before\n$fence\nAfter"
        val message = BotChatMessage("bot-message", "bot", source)
        val segments = message.genuiSegments
        assertEquals("Before\n", (segments[0] as MarkdownSegment).text)
        assertTrue((segments[1] as GenuiSegment).interactive)
        assertEquals("After", (segments[2] as MarkdownSegment).text)
        val stream = message.copy(id = "stream:attempt", streaming = true)
        assertFalse((stream.genuiSegments[1] as GenuiSegment).interactive)
        assertFalse((stream.copy(streaming = false).genuiSegments[1] as GenuiSegment).interactive)
        val incomplete = stream.copy(text = "~~~dsh-ui\n{")
        assertEquals(GenuiSegmentState.STREAMING, (incomplete.genuiSegments.single() as GenuiSegment).state)
        assertTrue(message.copy(kind = "user").genuiSegments.isEmpty())
        assertTrue(message.copy(text = "~~~dsh-ui\n{broken\n~~~").genuiSegments.isEmpty())
    }

    @Test
    fun dispatchesOnlyCurrentBotCardsAndSendsTextWithoutComposerAttachments() {
        val store = connected()
        val source = "~~~dsh-ui\n{\"items\":[{\"type\":\"button\",\"label\":\"Submit\",\"action\":\"verify\"}]}\n~~~"
        val message = response(store, store.selectChat("chief"), "chat",
            """{"items":[{"kind":"bot","text":${JsonPrimitive(source)}}]}""").snapshot.messages.single()
        val block = message.genuiSegments.single() as GenuiSegment
        val action = """{"version":1,"action":"verify","payload":{"fields":{"answer":"test"}}}"""
        assertNull(store.dispatchGenuiAction("researcher", message.id, block.id, block.contentVersion, action))
        assertNull(store.dispatchGenuiAction("chief", message.id, block.id, "0".repeat(64), action))
        val result = assertNotNull(store.dispatchGenuiAction("chief", message.id, block.id, block.contentVersion, action))
        val request = assertNotNull(result.transition).requests.single()
        val envelope = Json.parseToJsonElement(request.payload).jsonObject
        assertEquals("send", envelope["endpoint"]?.jsonPrimitive?.content)
        val payload = envelope.getValue("payload").jsonObject
        assertEquals(setOf("sessionId", "text", "requestId"), payload.keys)
        assertEquals(envelope.getValue("requestId"), payload.getValue("requestId"))
        assertEquals("chief", payload.getValue("sessionId").jsonPrimitive.content)
        assertEquals("""[genui-action] verify {"fields":{"answer":"test"}}""", payload.getValue("text").jsonPrimitive.content)
        val copy = """{"version":1,"action":"copy","payload":{"text":"copied"}}"""
        assertEquals("copied", store.dispatchGenuiAction("chief", message.id, block.id, block.contentVersion, copy)?.action?.text)
        store.selectChat("researcher")
        assertNull(store.dispatchGenuiAction("chief", message.id, block.id, block.contentVersion, action))
    }

    @Test
    fun readOnlyErrorViewKeepsItsHeadingBodyAndCodeAfterRestore() {
        val store = connected()
        val loaded = response(store, store.selectChat("chief"), "chat", """
            {"items":[
              {"kind":"view","title":"报错示例","view":{"type":"callout","tone":"bad",
                "text":"**审批提交失败**\n\n网络连接异常，请检查网络后重试。\n\n错误代码：DEMO_NETWORK_ERROR（演示）"}},
              {"kind":"view","title":"普通提示","view":{"type":"callout","tone":"info","text":"说明"}},
              {"kind":"view","title":"组合提示","view":{"type":"stack","children":[
                {"type":"text","text":"背景说明"},
                {"type":"row","children":[{"type":"callout","tone":"bad","text":"另一个错误"}]}
              ]}}
            ]}
        """.trimIndent()).snapshot.messages
        assertEquals("view", loaded[0].kind)
        assertEquals("报错示例", loaded[0].text)
        val error = loaded[0].errorCallouts.single()
        assertEquals("审批提交失败", error.heading)
        assertEquals("网络连接异常，请检查网络后重试。\n\n错误代码：DEMO_NETWORK_ERROR（演示）", error.text)
        assertNull(loaded[0].confirmation)
        assertTrue(loaded[1].errorCallouts.isEmpty())
        assertEquals("", loaded[2].errorCallouts.single().heading)
        assertEquals("另一个错误", loaded[2].errorCallouts.single().text)
        val reopened = SharedBotStore()
        reopened.restoreCacheJson(store.exportCacheJson())
        assertEquals(error, reopened.selectChat("chief").snapshot.messages[0].errorCallouts.single())
    }

    @Test
    fun replyFooterSitsBelowTheLastBubbleOfEachTurnAndCopiesAllItsText() {
        val store = connected()
        val result = response(store, store.selectChat("chief"), "chat", """
            {"items":[
              {"kind":"bot","id":"older","sessionId":"archived","turn":5,"text":"较早会话","time":100},
              {"kind":"bot","id":"first","sessionId":"active","turn":5,"text":"第一段","time":200},
              {"kind":"event","id":"event","sessionId":"active","turn":5,"text":"协作动态"},
              {"kind":"bot","id":"second","sessionId":"active","turn":5,"text":"第二段","time":300},
              {"kind":"view","id":"card","sessionId":"active","turn":5,"title":"审批","time":400},
              {"kind":"bot","id":"next","sessionId":"active","turn":6,"text":"下一轮","time":500},
              {"kind":"view","id":"error","sessionId":"active","turn":6,"title":"报错示例","time":600,
                "view":{"type":"callout","tone":"bad","text":"审批提交失败"}},
              {"kind":"bot","id":"legacy","sessionId":"active","text":"旧历史"}
            ]}
        """.trimIndent()).snapshot
        val decorations = result.replyDecorations
        assertNull(decorations[result.messages[1].id])
        assertNull(decorations[result.messages[3].id]?.footer)
        assertEquals(true, decorations[result.messages[3].id]?.joinsNext)
        val card = assertNotNull(decorations[result.messages[4].id])
        assertTrue(card.joinsPrevious)
        assertFalse(card.joinsNext)
        assertNull(card.footer?.timeMs)
        assertEquals("第一段\n\n第二段", card.footer?.actionText)
        assertEquals("较早会话", decorations[result.messages[0].id]?.footer?.actionText)
        assertEquals(100L, decorations[result.messages[0].id]?.footer?.timeMs)
        assertEquals("下一轮", decorations[result.messages[5].id]?.footer?.actionText)
        assertEquals(500L, decorations[result.messages[5].id]?.footer?.timeMs)
        assertFalse(assertNotNull(decorations[result.messages[5].id]).joinsNext)
        assertNull(decorations[result.messages[6].id])
        assertEquals("旧历史", decorations[result.messages[7].id]?.footer?.actionText)
    }

    @Test
    fun replyFootersSeparateRoomAuthorsAndWaitForTheLiveTurnToFinish() {
        val snapshot = SharedBotSnapshot(chats = listOf(BotChat("room", "群聊", room = true, sessionId = "current")),
            selectedChatId = "room", messages = listOf(
                BotChatMessage("first", "post", "开头", botId = "a", turn = 1, sessionId = "current", timeMs = 100),
                BotChatMessage("own-reply", "post", "另一人发言", botId = "b", turn = 1, sessionId = "current", timeMs = 300),
                BotChatMessage("last", "post", "结尾", botId = "a", turn = 1, sessionId = "current", timeMs = 400),
                BotChatMessage("stream:attempt", "bot", "等待同步"),
            ), liveWork = mapOf("room" to BotLiveWork("working", "a", startedAtMs = 500, turnStartedAtMs = 200)))
        assertEquals(setOf("own-reply"), snapshot.replyDecorations.keys)
        val finished = snapshot.copy(liveWork = emptyMap()).replyDecorations
        assertEquals(setOf("own-reply", "last"), finished.keys)
        assertEquals("开头\n\n结尾", finished["last"]?.footer?.actionText)
        assertFalse(assertNotNull(finished["last"]).joinsPrevious)
    }

    @Test
    fun confirmationReceiptJoinsTheFollowingReplyOnlyWhenItIsInTheSameTurn() {
        val session = "chief-session"
        val receipt = BotChatMessage("receipt", "answer", "", sessionId = session, turn = 3, timeMs = 100,
            confirmation = com.clarklevis.dsh.shared.facade.BotConfirmation("approval", "confirm", "审批", "", status = "accepted"))
        val snapshot = SharedBotSnapshot(chats = listOf(BotChat("chief", "Chief", sessionId = session)),
            selectedChatId = "chief", messages = listOf(
                receipt,
                BotChatMessage("middle", "bot", "已收到", sessionId = session, turn = 3, timeMs = 200),
                BotChatMessage("tail", "bot", "继续处理", sessionId = session, turn = 3, timeMs = 300),
                BotChatMessage("new-turn", "bot", "另一个请求", sessionId = session, turn = 4, timeMs = 400),
            ))
        val rows = snapshot.replyDecorations
        assertFalse(assertNotNull(rows["receipt"]).joinsPrevious)
        assertTrue(assertNotNull(rows["receipt"]).joinsNext)
        assertTrue(assertNotNull(rows["middle"]).joinsPrevious)
        assertTrue(assertNotNull(rows["middle"]).joinsNext)
        assertTrue(assertNotNull(rows["tail"]).joinsPrevious)
        assertNull(rows["tail"]?.footer?.timeMs)
        assertEquals("已收到\n\n继续处理", rows["tail"]?.footer?.actionText)
        assertFalse(assertNotNull(rows["new-turn"]).joinsPrevious)
        assertEquals(400L, rows["new-turn"]?.footer?.timeMs)
    }

    @Test
    fun confirmationUsesExactSessionAndActionAndKeepsOneCardAfterReply() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val card = """{"id":"demo","title":"审批演示","view":{"type":"stack","children":[
            {"type":"text","text":"请审批这项演示申请。"},
            {"type":"confirm","id":"accept-demo","confirmLabel":"同意","cancelLabel":"拒绝"}]}}"""
        response(store, start, "state", """{"revision":1,"bots":[{"id":"chief","name":"Chief","sessionId":"session"}],
           "views":{"session":$card,"hidden-session":$card}}""")
        val opening = store.selectChat("chief")
        val provisional = opening.snapshot.messages.single()
        assertEquals("pending", provisional.confirmation?.status)
        assertEquals("请审批这项演示申请。", provisional.confirmation?.detail)
        assertTrue(store.answerConfirmation("hidden-session", "demo", true).requests.isEmpty())
        val opened = response(store, opening, "chat", """{"sessionId":"session","items":[
           {"kind":"bot","text":"已创建演示卡片。"},
           {"kind":"view","pending":true,${card.drop(1)}]}""")
        assertEquals(provisional.id, opened.snapshot.messages.last().id)
        val submitting = store.answerConfirmation("session", "demo", false)
        val payload = Json.parseToJsonElement(submitting.requests.single().payload).jsonObject["payload"]!!.jsonObject
        assertEquals("session", payload["sessionId"]!!.jsonPrimitive.content)
        assertEquals("demo", payload["viewId"]!!.jsonPrimitive.content)
        assertEquals("accept-demo", payload["action"]!!.jsonPrimitive.content)
        assertEquals("false", payload["values"]!!.jsonObject["confirmed"]!!.jsonPrimitive.content)
        assertEquals("sending", submitting.snapshot.messages.last().confirmation?.status)
        assertTrue(store.answerConfirmation("session", "demo", true).requests.isEmpty())
        val acknowledged = response(store, submitting, "view-reply", "true")
        assertEquals("rejected", acknowledged.snapshot.messages.last().confirmation?.status)
        val synced = response(store, acknowledged, "chat", """{"sessionId":"session","items":[
           {"kind":"answer","text":"[Answer to view card] 审批演示\nAnswer: cancelled","views":[$card],
            "answers":[{"id":"demo","action":"accept-demo","values":{"confirmed":false}}]}]}""")
        val receipt = synced.snapshot.messages.single { it.confirmation != null }
        assertEquals(provisional.id, receipt.id)
        assertEquals("rejected", receipt.confirmation?.status)
        assertEquals("", receipt.text)
    }

    @Test
    fun confirmationCannotBeAnsweredFromCachedHistoryOrWhenItsViewCannotBeFullyShown() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        response(store, start, "state", """{"revision":1,"bots":[{"id":"chief","name":"Chief","sessionId":"session"}],
            "views":{"session":{"id":"form","title":"需填表","view":{"type":"stack","children":[
              {"type":"form","id":"fields","fields":[]},{"type":"confirm","id":"commit"}]}}}}""")
        val opening = store.selectChat("chief")
        val snapshot = response(store, opening, "chat", """{"sessionId":"session","items":[
           {"kind":"view","id":"old","title":"旧审批","pending":true,"view":{"type":"confirm","id":"ok"}},
           {"kind":"view","id":"form","title":"需填表","pending":true,"view":{"type":"form","id":"fields"}}]}""").snapshot
        assertEquals("unavailable", snapshot.messages.first().confirmation?.status)
        assertEquals("需填表", snapshot.messages.last().text)
        assertTrue(store.answerConfirmation("session", "old", true).requests.isEmpty())
        assertTrue(store.answerConfirmation("session", "form", true).requests.isEmpty())
    }

    @Test
    fun liveBotPreviewAndTimeUpdateWithoutRosterRevision() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val sub = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        response(store, start, "state", """
            {"revision":4,"mainBotId":"chief","bots":[{"id":"chief","name":"Chief"},
              {"id":"worker","name":"测试"},{"id":"other","name":"旧聊天","preview":"已有内容","lastAt":1000}],
             "rooms":[{"id":"room","name":"项目组","preview":"群消息","lastAt":2000}]}
        """.trimIndent())
        val update = store.acceptJson("""
            {"kind":"bot-event","subscriptionId":"$sub","botEvent":"message","botData":{"botId":"worker","item":{"seq":9}}}
        """.trimIndent())
        assertEquals("4", Json.parseToJsonElement(update.requests.single().payload)
            .jsonObject["payload"]!!.jsonObject["since"]!!.jsonPrimitive.content)
        val snapshot = response(store, update, "state", """
            {"revision":4,"unchanged":true,"botTails":{
               "worker":{"preview":"刚收到的回复","lastAt":3000},
               "room":{"preview":"同名私聊摘要","lastAt":4000}},
             "work":{"bots":{"worker":{"since":3000}}}}
        """.trimIndent()).snapshot
        val worker = snapshot.chats.first()
        assertEquals("worker", worker.id)
        assertEquals("刚收到的回复", worker.preview)
        assertEquals(3000.0, worker.lastAt)
        assertTrue(worker.running)
        assertEquals("群消息", snapshot.chats.first { it.id == "room" }.preview)
        assertEquals("已有内容", snapshot.chats.first { it.id == "other" }.preview)
        assertEquals("worker", store.searchChats("刚收到").single().id)

        val olderHost = response(store, store.refresh(), "state",
            """{"revision":4,"unchanged":true,"work":{}}""").snapshot
        assertEquals("刚收到的回复", olderHost.chats.first().preview)
        assertFalse(olderHost.chats.first().running)
    }

    @Test
    fun dissolveOnlyAfterMatchingAcknowledgementAndKeepAllChats() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val sub = start.requests.first { "bot-subscribe" in it.payload }.correlationId
        response(store, start, "state", """{"revision":1,"mainBotId":"a",
            "sections":[{"id":"s","name":"Study"},{"id":"keep","name":"Other"}],
            "bots":[{"id":"a","name":"Chief"},{"id":"b","name":"Bob","sectionId":"s","sessionId":"private"},
                {"id":"h","name":"Hidden","hidden":true,"sectionId":"s"},{"id":"c","name":"C","sectionId":"keep"}],
            "rooms":[{"id":"r","name":"Group","sectionId":"s","sessionId":"group"}]}""")
        val ready = store.acceptJson("""{"kind":"bot-subscribed","requestId":"$sub","hello":{"capabilities":["bot-sections","bot-section-delete"]}}""").snapshot
        assertTrue(ready.canDeleteSections)
        assertFalse(ready.copy(writable = false).canDeleteSections)
        assertTrue(store.deleteSection("missing").requests.isEmpty())
        val attempt = store.deleteSection("s")
        assertEquals(ready.chats, attempt.snapshot.chats)
        assertTrue(attempt.snapshot.sectionSaving)
        assertTrue(store.deleteSection("s").requests.isEmpty())
        assertTrue(store.moveToSection("b", "keep").requests.isEmpty())
        val failed = store.requestFailed(attempt.requests.single().correlationId!!, "timeout")
        assertTrue(failed.snapshot.sectionFailed)
        assertTrue(failed.requests.none { "section-delete" in it.payload })
        val wrong = response(store, store.deleteSection("s"), "section-delete", """{"id":"keep"}""").snapshot
        assertTrue(wrong.sectionFailed)
        assertEquals(ready.sections, wrong.sections)
        val done = response(store, store.deleteSection("s"), "section-delete", """{"id":"s"}""").snapshot
        assertEquals("s", done.deletedSectionId)
        assertEquals(listOf("keep"), done.sections.map { it.id })
        assertEquals(ready.chats.map { if (it.sectionId == "s") it.copy(sectionId = null) else it }, done.chats)
        assertFalse(done.sectionFailed || done.sectionSaving)
        assertEquals(done.chats, done.teamChats(done.chats, "s"))
        val cached = SharedBotStore().restoreCacheJson(store.exportCacheJson()).snapshot
        assertEquals(done.sections, cached.sections)
        assertNull(cached.deletedSectionId)
        assertFalse(cached.canDeleteSections)
    }

    @Test
    fun sidebarSectionsKeepEmptyAndOrphanChatsAndSearchCollapsedMembers() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val sub = start.requests.first { "bot-subscribe" in it.payload }.correlationId
        val grouped = response(store, start, "state", """{"revision":1,"mainBotId":"a",
            "sections":[{"id":"empty","name":"Empty"},{"id":"s","name":"Study","collapsed":true}],
            "bots":[{"id":"a","name":"Chief"},{"id":"b","name":"Bob","sectionId":"s"},
                {"id":"c","name":"Lost","sectionId":"gone"},{"id":"d","name":"Hidden","sectionId":"s","hidden":true}],
            "rooms":[{"id":"r","name":"QA","sectionId":"s"}]}""").snapshot
        assertFalse(grouped.canEditSections)
        assertEquals(listOf("empty", "s"), grouped.teams.map { it.section.id })
        assertTrue(grouped.teams.first().members.isEmpty())
        assertEquals(listOf("b", "d"), grouped.teamCover.map { it.id })
        assertEquals(listOf("b", "d"), grouped.teams.last().members.map { it.id })
        assertEquals("r", grouped.teams.last().rooms.single().id)
        assertEquals("s", grouped.teamForChat("b")?.id)
        assertNull(grouped.teamForChat("r"))
        assertNull(grouped.teamForChat("gone"))
        val visible = store.searchChats("")
        assertEquals(visible, grouped.teamChats(visible, "gone"))
        assertEquals(listOf("b", "r"), grouped.teamChats(visible, "s").map { it.id })
        assertEquals("b", grouped.teamChats(store.searchChats("bob"), "s").single().id)
        val state = store.acceptJson("""{"kind":"bot-subscribed","requestId":"$sub","hello":{"capabilities":["bot-sections","bot-conversations"]}}""").snapshot
        assertTrue(state.canEditSections)
        assertFalse(state.sectionUpdateRequired)
        assertFalse(state.canDeleteSections)
        assertTrue(store.deleteSection("s").requests.isEmpty())
        val legacy = state.copy(sectionsSupported = false)
        assertFalse(legacy.canEditSections)
        assertTrue(legacy.sectionUpdateRequired)
        assertFalse(legacy.copy(writable = false).sectionUpdateRequired)
        assertFalse(legacy.copy(connected = false).sectionUpdateRequired)
        assertEquals("c", state.teamCandidates("s", "los").single().id)
        assertEquals(listOf("b", "d"), store.beginTeamConversation("s").snapshot.conversation.memberIds)
        store.toggleConversationMember("d")
        assertEquals(listOf("b"), store.beginTeamConversation("empty").snapshot.conversation.memberIds)
        assertFalse(state.copy(writable = false).canEditSections)
        assertFalse(state.copy(hasSectionList = false).canEditSections)
        assertFalse(state.canMoveChat("a"))
        assertFalse(state.validSectionName(" study ", null))
        assertFalse(state.validSectionName("x".repeat(33), null))
        assertTrue(store.moveToSection("a", "s").requests.isEmpty())
        assertTrue(store.moveToSection("b", "gone").requests.isEmpty())
        val create = store.saveSectionName("  New  team ", null, "b")
        assertTrue(create.requests.single().payload.contains("New team"))
        assertTrue(store.moveToSection("b", "empty").requests.isEmpty())
        val saved = response(store, create, "section-save", """{"id":"n","name":"New team"}""").snapshot
        assertEquals("n", saved.chats.single { it.id == "b" }.sectionId)
        assertNull(saved.conversation.openedId)
        assertFalse(saved.sectionSaving)
        assertEquals("n", saved.savedSectionId)
        val move = store.moveToSection("b", "empty")
        assertTrue("add" in move.requests.single().payload)
        response(store, move, "section-save", """{"id":"empty","name":"Empty"}""")
        val remove = store.moveToSection("b", null)
        assertTrue("remove" in remove.requests.single().payload)
        assertNull(response(store, remove, "section-save", """{"id":"empty","name":"Empty"}""").snapshot.chats.single { it.id == "b" }.sectionId)
        val rename = store.saveSectionName("Renamed", "empty", null)
        response(store, rename, "section-save", """{"id":"empty","name":"Renamed"}""")
        val restored = SharedBotStore().restoreCacheJson(store.exportCacheJson()).snapshot
        assertEquals("Renamed", restored.sections.first().name)
        assertFalse(restored.canEditSections)
        val toggle = store.saveSectionName("Updated", "s", null)
        val failure = store.requestFailed(toggle.requests.single().correlationId!!, "timeout")
        assertTrue(failure.snapshot.sectionFailed)
        assertTrue(failure.snapshot.sections.single { it.id == "s" }.collapsed)
        assertFalse(failure.snapshot.sectionSaving)
        assertTrue(failure.requests.none { "section-save" in it.payload })
    }

    @Test
    fun roomRenameUsesTheCurrentGatewayAfterRestart() {
        val store = SharedBotStore()
        val initial = store.activate(true, true)
        val old = initial.requests.first { it.payload.contains("bot-subscribe") }.correlationId
        val team = """{"revision":1,"bots":[],"rooms":[{"id":"r","name":"You, Chief, 测试"}]}"""
        response(store, initial, "state", team)
        store.selectChat("r")
        assertFalse(store.snapshot().roomRenameNeedsUpdate)
        val legacy = store.acceptJson("""{"kind":"bot-subscribed","requestId":"$old","hello":{"capabilities":["write-state","bot-conversations","room-avatars"]}}""").snapshot
        assertTrue(legacy.roomRenameNeedsUpdate)
        assertFalse(legacy.copy(writable = false).roomRenameNeedsUpdate)
        assertTrue(store.renameRoom("r", "项目讨论").requests.isEmpty())
        assertFalse(store.connectionChanged(true, false).snapshot.roomRenameNeedsUpdate)
        val restart = store.connectionChanged(true, true)
        val current = restart.requests.first { it.payload.contains("bot-subscribe") }.correlationId
        response(store, restart, "state", team)
        val updated = store.acceptJson("""{"kind":"bot-subscribed","requestId":"$current","hello":{"capabilities":["bot-room-rename"]}}""").snapshot
        assertTrue(updated.canRenameRoom)
        assertFalse(updated.roomRenameNeedsUpdate)
        val renamed = response(store, store.renameRoom("r", "项目讨论"), "update-room", """{"id":"r","name":"项目讨论"}""")
        assertEquals("r", renamed.snapshot.selectedChatId)
        assertEquals("项目讨论", renamed.snapshot.chats.single().name)
        assertEquals("项目讨论", store.searchChats("项目讨论").single().name)
    }

    @Test
    fun roomProfileWritesOneFieldAndReconcilesAvatarRefs() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val sub = start.requests.first { it.payload.contains("bot-subscribe") }.correlationId
        val team = """{"revision":1,"bots":[{"id":"a","name":"A"}],"rooms":[{"id":"r","name":"R","avatar":{"imageRef":"old"}}]}"""
        val before = response(store, start, "state", team)
        assertTrue(before.requests.any { it.payload.contains("\"roomId\":\"r\"") })
        assertTrue(store.renameRoom("r", "Room").requests.isEmpty())
        store.acceptJson("""{"kind":"bot-subscribed","requestId":"$sub","hello":{"capabilities":["bot-room-rename","bot-room-avatar"]}}""")
        assertTrue(store.renameRoom("a", "Bot").requests.isEmpty())
        for (invalid in listOf(" ", "a\nb", "a".repeat(61))) assertTrue(store.renameRoom("r", invalid).requests.isEmpty())
        assertTrue(store.setRoomAvatar("r", "bad").requests.isEmpty())
        val rename = store.renameRoom("r", "  New  ")
        assertFalse(rename.snapshot.roomAvatarSaving)
        assertTrue(rename.requests.single().payload.contains("""{"id":"r","name":"New"}"""))
        assertTrue(store.setRoomAvatar("r", null).requests.isEmpty())
        val renamed = response(store, rename, "update-room", """{"id":"r","name":"New"}""")
        assertEquals("New", renamed.snapshot.chats.last().name)
        val photo = "data:image/png;base64,QQ=="
        val upload = store.setRoomAvatar("r", photo)
        assertTrue(upload.snapshot.roomAvatarSaving)
        assertTrue(store.setRoomAvatar("r", null).requests.isEmpty())
        assertFalse(upload.requests.single().payload.contains("\"name\""))
        assertTrue(upload.requests.single().payload.contains(""""avatar":{"image":"$photo"}"""))
        val saved = response(store, upload, "update-room", """{"id":"r","name":"New"}""")
        assertFalse(saved.snapshot.roomAvatarSaving)
        assertEquals("New", saved.snapshot.chats.last().name)
        assertEquals(photo, saved.snapshot.chats.last().image)
        response(store, saved, "state", team.replace("old", "new"))
        val newer = response(store, before, "avatar", """{"roomId":"r","ref":"old","image":"$photo"}""")
        assertNull(store.snapshot().chats.last().image)
        response(store, newer, "avatar", """{"roomId":"r","ref":"new","image":"$photo"}""")
        assertEquals(photo, store.snapshot().chats.last().image)
        val reset = store.setRoomAvatar("r", null)
        assertTrue(reset.snapshot.roomAvatarSaving)
        assertTrue(reset.requests.single().payload.contains("\"avatar\":null"))
        val cleared = response(store, reset, "update-room", """{"id":"r"}""")
        assertFalse(cleared.snapshot.roomAvatarSaving)
        assertNull(cleared.snapshot.chats.last().image)
        val bad = store.renameRoom("r", "Retry").requests.single()
        val failure = store.requestFailed(bad.correlationId!!, "bot/stale")
        assertEquals("r", failure.snapshot.roomErrorId)
        assertNull(failure.snapshot.roomSavingId)
        response(store, failure, "state", team.replace("\"revision\"", "\"readOnly\":true,\"revision\""))
        assertTrue(store.renameRoom("r", "No").requests.isEmpty())
        assertTrue(store.setRoomAvatar("r", photo).requests.isEmpty())
    }

    private fun conversationStore(readOnly: Boolean = false): SharedBotStore {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val subscription = start.requests.first { it.payload.contains("bot-subscribe") }.correlationId
        store.acceptJson("""{"kind":"bot-subscribed","requestId":"$subscription","hello":{"capabilities":["bot-conversations"]}}""")
        response(store, start, "state", """{"revision":1,"readOnly":$readOnly,"bots":[
            {"id":"a","name":"Chief","role":"主管"},{"id":"b","name":"研究员","hidden":true},
            {"id":"c","name":"Studio"}],"rooms":[]}""")
        return store
    }

    @Test
    fun groupSelectionPreservesOrderPromotesAdminAndIncludesHiddenBots() {
        val store = conversationStore()
        assertEquals("b", store.searchConversationBots("研究").single().id)
        assertEquals("a", store.searchConversationBots("主管").single().id)
        listOf("b", "a", "c", "b", "b").forEach { store.toggleConversationMember(it) }
        assertEquals(listOf("a", "c", "b"), store.snapshot().conversation.memberIds)
        assertEquals("a", store.snapshot().conversation.adminId)
        val submit = store.createConversationRoom()
        val payload = Json.parseToJsonElement(submit.requests.single().payload).jsonObject["payload"]!!.jsonObject
        assertEquals("a", payload["admin"]!!.jsonPrimitive.content)
        assertEquals("""["a","c","b"]""", payload["members"].toString())
        assertEquals("true", payload["greet"].toString())
        assertTrue(store.createConversationRoom().requests.isEmpty())
        store.toggleConversationMember("a")
        assertEquals("a", store.snapshot().conversation.adminId)
        response(store, submit, "create-room", """{"id":"new","name":"主机命名","members":["a","c","b"]}""")
        assertEquals("new", store.snapshot().conversation.openedId)
    }

    @Test
    fun acceptedConversationNavigationIsConsumedOnceAndNewGroupStartsClean() {
        val store = conversationStore()
        store.toggleConversationMember("a")
        store.toggleConversationMember("b")
        response(store, store.createConversationRoom(), "create-room",
            """{"id":"new","members":["a","b"]}""")
        store.consumeConversationNavigation("stale")
        assertEquals("new", store.snapshot().conversation.openedId)
        store.consumeConversationNavigation("new")
        assertNull(store.snapshot().conversation.openedId)
        assertTrue(store.snapshot().conversation.supported)
        assertTrue(store.snapshot().chats.any { it.id == "new" })
        store.beginConversation()
        assertTrue(store.snapshot().conversation.memberIds.isEmpty())
        assertNull(store.snapshot().conversation.createdId)
        store.openConversationBot("a")
        assertEquals("a", store.snapshot().conversation.openedId)
        store.consumeConversationNavigation("a")
        assertNull(store.snapshot().conversation.openedId)
        store.openConversationBot("a")
        assertEquals("a", store.snapshot().conversation.openedId)
    }

    @Test
    fun groupFirstMessageWaitsForRoomAndNeverCreatesTwiceOnFailure() {
        val store = conversationStore()
        store.toggleConversationMember("a"); store.toggleConversationMember("b")
        store.updateConversationMessage("  请汇总  ")
        val submit = store.createConversationRoom()
        assertFalse(submit.requests.single().payload.contains("greet"))
        val created = response(store, submit, "create-room", """{"id":"new","name":"主机命名","members":["a","b"]}""")
        assertNull(store.snapshot().conversation.openedId)
        val send = created.requests.single { it.payload.contains("\"endpoint\":\"send\"") }
        assertTrue(send.payload.contains("请汇总"))
        store.acceptJson("""{"kind":"error","requestId":"${send.correlationId}","code":"bot/denied","message":"主机错误"}""")
        assertEquals("主机错误", store.snapshot().conversation.errorDetail)
        assertEquals("  请汇总  ", store.snapshot().conversation.message)
        assertEquals("new", store.snapshot().conversation.createdId)
        assertTrue(store.createConversationRoom().requests.isEmpty())
        val retry = store.retryConversationMessage()
        assertTrue(retry.requests.single().payload.contains("\"endpoint\":\"send\""))
        response(store, retry, "send", "true")
        assertEquals("new", store.snapshot().conversation.openedId)
    }

    @Test
    fun preCreateStateReplyCannotRemoveNewRoomDuringNavigation() {
        val store = conversationStore()
        val earlier = store.refresh()
        store.toggleConversationMember("a"); store.toggleConversationMember("b")
        val created = response(store, store.createConversationRoom(), "create-room",
            """{"id":"new","name":"自动群名","members":["a","b"]}""")
        response(store, earlier, "state", """{"revision":2,"bots":[],"rooms":[]}""")
        assertTrue(store.snapshot().chats.any { it.id == "new" })
        assertEquals("new", store.snapshot().conversation.openedId)
        assertTrue(created.requests.any { it.payload.contains("\"endpoint\":\"state\"") })
    }

    @Test
    fun groupTimeoutRetainsDraftAndBlocksDuplicateCreateAcrossReconnect() {
        val store = conversationStore()
        store.toggleConversationMember("a"); store.toggleConversationMember("b")
        store.updateConversationMessage("草稿")
        val request = store.createConversationRoom().requests.single()
        store.requestFailed(requireNotNull(request.correlationId), "bot-timeout")
        assertTrue(store.snapshot().conversation.uncertain)
        assertEquals("草稿", store.snapshot().conversation.message)
        assertTrue(store.createConversationRoom().requests.isEmpty())
        store.connectionChanged(true, false)
        store.connectionChanged(true, true)
        assertTrue(store.snapshot().conversation.uncertain)
        store.confirmConversationNotCreated()
        assertFalse(store.snapshot().conversation.uncertain)
        assertEquals("草稿", store.snapshot().conversation.message)
        assertEquals(listOf("a", "b"), store.snapshot().conversation.memberIds)
    }

    @Test
    fun openingHiddenBotRestoresOnlyItsVisibilityAndUsesExistingHistory() {
        val store = conversationStore()
        val restored = store.openConversationBot("b")
        assertTrue(store.snapshot().conversation.saving)
        val request = restored.requests.single()
        assertTrue(request.payload.contains("set-flags"))
        assertFalse(request.payload.contains("session-create"))
        response(store, restored, "set-flags", """{"id":"b"}""")
        assertEquals("b", store.snapshot().conversation.openedId)
        assertFalse(store.snapshot().chats.single { it.id == "b" }.hidden)
        assertTrue(store.selectChat("b").requests.any { it.payload.contains("chat") })
    }

    @Test
    fun groupCreationRequiresWritableHostCapabilityAndTwoLiveBots() {
        val store = conversationStore()
        store.toggleConversationMember("a")
        assertTrue(store.createConversationRoom().requests.isEmpty())
        val readOnly = conversationStore(true)
        readOnly.toggleConversationMember("a"); readOnly.toggleConversationMember("b")
        assertTrue(readOnly.createConversationRoom().requests.isEmpty())
        assertTrue(readOnly.openConversationBot("b").requests.isEmpty())
        store.connectionChanged(true, false)
        assertTrue(store.createConversationRoom().requests.isEmpty())
    }

    @Test
    fun sidebarHidingPreservesGroupMembersAvatarsAndSelectedGroup() {
        val store = SharedBotStore()
        fun team(revision: Int, hidden: Boolean) = """{"revision":$revision,"mainBotId":"chief",
            "bots":[{"id":"chief","name":"Chief"},
                {"id":"researcher","name":"研究员","hidden":$hidden,"avatar":{"imageRef":"research-avatar"}}],
            "rooms":[{"id":"room","name":"项目组","members":["chief","researcher"]}]}"""
        response(store, store.activate(true, true), "state", team(1, false))
        response(store, store.selectChat("room"), "room-chat",
            """{"items":[{"id":"post","kind":"bot","botId":"researcher","name":"研究员","text":"研究结论"}]}""")
        response(store, store.refresh(), "state", team(2, true))

        val snapshot = store.snapshot()
        assertEquals("room", snapshot.selectedChatId)
        assertEquals("researcher", snapshot.messages.single().botId)
        assertEquals(listOf("chief", "researcher"), snapshot.roster.map { it.id })
        assertEquals(listOf("chief", "researcher"), snapshot.chats.single { it.room }.memberIds)
        assertTrue(snapshot.chats.single { it.id == "researcher" }.hidden)
        assertEquals(listOf("room"), store.searchChats("").map { it.id })
        assertEquals("room", store.searchChats("项目组").single().id)
        assertTrue(store.searchChats("研究员").isEmpty())

        val restored = SharedBotStore()
        restored.restoreCacheJson(store.exportCacheJson())
        assertEquals(listOf("chief", "researcher"), restored.snapshot().roster.map { it.id })
        assertEquals(listOf("room"), restored.searchChats("").map { it.id })

        response(store, store.refresh(), "state", team(3, false))
        assertEquals(setOf("researcher", "room"), store.searchChats("").map { it.id }.toSet())
    }

    @Test
    fun initiallyHiddenMemberStillLoadsItsGroupAvatar() {
        val store = SharedBotStore()
        val loaded = response(store, store.activate(true, true), "state", """{"revision":1,
            "bots":[{"id":"researcher","name":"研究员","hidden":true,"avatar":{"imageRef":"avatar-v1"}}],
            "rooms":[{"id":"room","name":"项目组","members":["researcher"]}]}""")
        val image = "data:image/png;base64,aGVsbG8="
        response(store, loaded, "avatar",
            """{"botId":"researcher","ref":"avatar-v1","image":"$image"}""")
        val room = store.searchChats("").single()
        assertEquals("room", room.id)
        val member = store.snapshot().chats.single { it.id == room.memberIds.single() }
        assertEquals("研究员", member.name)
        assertEquals(image, member.image)
        assertTrue(member.hidden)
    }

    @Test
    fun hiddenGroupHasItsOwnVisibilityAndMainBotRemainsAvailable() {
        val store = SharedBotStore()
        response(store, store.activate(true, true), "state", """{"revision":1,"mainBotId":"chief",
            "mainBotIds":["chief","deputy"],
            "bots":[{"id":"chief","name":"Chief","hidden":true},
                {"id":"deputy","name":"Deputy","hidden":true},{"id":"worker","name":"Worker"}],
            "rooms":[{"id":"hidden-group","name":"Hidden","hidden":true,"members":["worker"]},
                {"id":"visible-group","name":"Visible","members":["worker"]}]}""")
        assertEquals(setOf("deputy", "worker", "visible-group"), store.searchChats("").map { it.id }.toSet())
        assertTrue(store.searchChats("Hidden").isEmpty())
        assertEquals("chief", store.searchChats("Chief").single().id)
        assertEquals(5, store.snapshot().chats.size)
        assertTrue(store.selectChat("hidden-group").requests.any { it.payload.contains("room-chat") })
    }

    @Test
    fun homeSearchMatchesNamesAndCachedMessagesWithoutSelectingAChat() {
        val store = SharedBotStore()
        store.restoreCacheJson("""
            {"version":1,"snapshot":{"mainBotId":"chief",
              "chats":[{"id":"chief","name":"Chief"},
                       {"id":"room","name":"Project","room":true,"preview":"季度汇总"},
                       {"id":"worker","name":"研究员"}],
              "unreadCounts":{"room":2}},
             "histories":{"chief":[{"id":"old","kind":"bot","text":"验证消息同步"}],
                          "room":[{"id":"raw","kind":"event","text":"内部事件"}]},
             "optimistic":{}}
        """.trimIndent())

        assertEquals(listOf("room", "worker"), store.searchChats("  ").map { it.id })
        assertEquals("room", store.searchChats(" PROJECT ").single().id)
        assertEquals("room", store.searchChats("季度汇总").single().id)
        assertEquals("chief", store.searchChats("消息同步").single().id)
        assertTrue(store.searchChats("内部事件").isEmpty())
        assertNull(store.snapshot().selectedChatId)
        assertEquals(2, store.snapshot().unreadCount("room"))
    }

    @Test
    fun botNotificationsFollowPendingStateAndIgnoreHistoricalNotices() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        assertTrue(response(store, start, "notices", """{"boot":"a","seq":1,"notices":[
            {"seq":1,"kind":"message","botId":"c","text":"old"}]}""").notifications.isEmpty())
        val state = response(store, start, "state", """{
            "revision":1,"bots":[{"id":"c","name":"Chief","sessionId":"s"}],"rooms":[{"id":"r","name":"Team"}],
            "questions":{"s":{"id":"q","question":"Which?"}},
            "views":{"r":{"id":"v","title":"Confirm","view":{"type":"confirm","id":"submit"}}},
            "work":{"approvals":[{"id":"a","roomId":"r","botId":"c","reason":"Check"},
                {"id":"ignored","botId":"c","answerable":false}]}
        }""")
        assertEquals(listOf("question", "approval", "view"), state.notifications.map { it.kind })
        assertEquals(listOf("c", "r", "r"), state.notifications.map { it.chatId })
        assertTrue(state.notifications.all { it.requiresResponse })
        assertEquals(state.notifications, store.pendingNotifications())
        val reply = store.answerQuestion("q", "[]", "OK")
        assertEquals(2, store.pendingNotifications().size)
        val refresh = response(store, reply, "answer-question", "true")
        assertEquals(2, store.pendingNotifications().size)
        response(store, refresh, "state", """{"revision":2,"bots":[{"id":"c","name":"Chief"}]}""")
        assertTrue(store.pendingNotifications().isEmpty())
    }

    @Test
    fun sendingPreservesBackgroundAllowanceUntilFirstWorkSnapshot() {
        val store = connected()
        store.selectChat("chief")
        val sending = store.sendMessage("Hello")
        assertTrue(sending.hasActiveWork)
        val accepted = response(store, sending, "send", "true")
        assertTrue(accepted.hasActiveWork)
        val idle = response(store, accepted, "state", """{"revision":1,"unchanged":true,"work":{}}""")
        assertFalse(idle.hasActiveWork)
    }

    @Test
    fun notificationOpensAfterCatalogAndActiveWorkEndsWithBotWork() {
        val store = SharedBotStore()
        assertNull(store.openNotification("r").snapshot.notificationChatId)
        val start = store.activate(true, true)
        val catalog = response(store, start, "state", """{"revision":1,"rooms":[{"id":"r","name":"Team"}],
            "work":{"rooms":{"r":[{"botId":"c","since":1}]}}}""")
        assertTrue(catalog.hasActiveWork)
        assertEquals("r", catalog.snapshot.notificationChatId)
        assertNull(store.selectChat("r").snapshot.notificationChatId)
        assertFalse(store.connectionChanged(true, false).hasActiveWork)
        assertNull(store.openNotification("deleted").snapshot.notificationChatId)
        assertNull(store.restoreCacheJson(store.exportCacheJson()).snapshot.notificationChatId)
    }

    @Test
    fun unreadCountsOnlyNewMessagesAndDeduplicatesLiveAndReplay() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val subscription = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        fun emit(kind: String, data: String) =
            store.acceptJson("""{"kind":"bot-event","subscriptionId":"$subscription","botEvent":"$kind","botData":$data}""")

        emit("hello", """{"boot":"first","seq":10}""")
        emit("notice", """{"seq":12,"kind":"group","roomId":"room","botId":"chief","text":"组员消息"}""")
        assertEquals(0, store.snapshot().unreadCount("room"), "实时流先到时等待缺失的通知")
        val replay = """{"boot":"first","seq":12,"notices":[
          {"seq":10,"kind":"message","botId":"chief","text":"首次同步前的旧消息"},
          {"seq":11,"kind":"message","botId":"worker","text":"新私聊"},
          {"seq":12,"kind":"group","roomId":"room","botId":"chief","text":"组员消息"}
        ]}"""
        val alerts = response(store, start, "notices", replay).notifications
        assertEquals(listOf("first:11", "first:12"), alerts.map { it.id })
        assertEquals(listOf("worker", "room"), alerts.map { it.chatId })
        assertTrue(emit("notice", """{"seq":12,"kind":"group","roomId":"room","botId":"chief"}""").notifications.isEmpty())
        val done = emit("notice", """{"seq":13,"kind":"done","roomId":"room","botId":"chief"}""")
        assertEquals("done", done.notifications.single().kind)
        emit("notice", """{"seq":14,"kind":"approval","botId":"worker"}""")
        emit("notice", """{"seq":15,"kind":"group","roomId":"room","botId":"worker"}""")
        assertEquals(mapOf("room" to 2, "worker" to 1), store.snapshot().unreadCounts)

        store.selectChat("room")
        emit("notice", """{"seq":16,"kind":"group","roomId":"room","botId":"chief"}""")
        assertEquals(0, store.snapshot().unreadCount("room"))
        store.setForeground(false)
        emit("notice", """{"seq":17,"kind":"group","roomId":"room","botId":"chief"}""")
        assertEquals(1, store.snapshot().unreadCount("room"))
        store.setForeground(true)
        assertEquals(0, store.snapshot().unreadCount("room"))
        store.selectChat(null)
        emit("notice", """{"seq":18,"kind":"group","roomId":"room","botId":"chief"}""")
        assertEquals(1, store.snapshot().unreadCount("room"))
    }

    @Test
    fun runningIndicatorTakesPriorityAndRevealsUnreadAfterCompletion() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val subscription = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        fun emit(kind: String, data: String) =
            store.acceptJson("""{"kind":"bot-event","subscriptionId":"$subscription","botEvent":"$kind","botData":$data}""")

        response(store, start, "state", """
            {"revision":1,"bots":[{"id":"chief","name":"Chief"},{"id":"worker","name":"Worker"}],
             "rooms":[{"id":"room","sessionId":"group-session","name":"Team","members":["worker"]}]}
        """.trimIndent())
        val refresh = emit("hello", """{"boot":"run","seq":0}""")
        val working = response(store, refresh, "state", """
            {"revision":1,"unchanged":true,"work":{
               "bots":{"worker":{"roomId":"room","since":1000,"tool":"web_search"}},
               "rooms":{"room":[{"botId":"worker","since":1000,"tool":"web_search"}]},
               "turns":{"chief":1000}}}
        """.trimIndent()).snapshot
        assertTrue(working.chatIndicator("room")?.running == true)
        assertTrue(working.chatIndicator("chief")?.running == true)
        assertNull(working.chatIndicator("worker"), "群聊中的工作不应标记为同一成员的私聊")

        var afterNotice = emit("notice", """{"seq":1,"kind":"group","roomId":"room","botId":"worker"}""")
        val refreshAfterNotice = afterNotice
        for (seq in 2..99) {
            afterNotice = emit("notice", """{"seq":$seq,"kind":"group","roomId":"room","botId":"worker"}""")
        }
        assertTrue(afterNotice.snapshot.chatIndicator("room")?.running == true)
        assertEquals(99, afterNotice.snapshot.unreadCount("room"))
        val finished = response(store, refreshAfterNotice, "state", """{"revision":1,"unchanged":true,"work":{}}""").snapshot
        assertEquals(false, finished.chatIndicator("room")?.running)
        assertEquals("99", finished.chatIndicator("room")?.unreadText)
        assertNull(finished.chatIndicator("chief"), "运行结束且无未读时隐藏角标")

        val overflow = emit("notice", """{"seq":100,"kind":"group","roomId":"room","botId":"worker"}""").snapshot
        assertEquals("99+", overflow.chatIndicator("room")?.unreadText)
        assertEquals(100, overflow.chatIndicator("room")?.unreadCount)
        assertNull(store.selectChat("room").snapshot.chatIndicator("room"))
    }

    @Test
    fun unreadCountsAndReplayCursorSurviveLocalCacheAndHostRestart() {
        val first = SharedBotStore()
        val start = first.activate(true, true)
        val sub = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        first.acceptJson("""{"kind":"bot-event","subscriptionId":"$sub","botEvent":"hello","botData":{"boot":"old","seq":4}}""")
        first.acceptJson("""{"kind":"bot-event","subscriptionId":"$sub","botEvent":"notice","botData":{"seq":5,"kind":"message","botId":"chief"}}""")
        val restored = SharedBotStore()
        restored.restoreCacheJson(first.exportCacheJson())
        assertEquals(1, restored.snapshot().unreadCount("chief"))
        val connect = restored.activate(true, true)
        val requestBodies = connect.requests.map { Json.parseToJsonElement(it.payload).jsonObject }
        val request = requestBodies.first { it["endpoint"]?.jsonPrimitive?.content == "notices" }
        val cursor = request.getValue("payload").jsonObject
        assertEquals("old", cursor.getValue("boot").jsonPrimitive.content)
        assertEquals("5", cursor.getValue("since").jsonPrimitive.content)
        val newSub = connect.requests.first { it.requestType == "bot-subscribe" }.correlationId
        restored.acceptJson("""{"kind":"bot-event","subscriptionId":"$newSub","botEvent":"hello","botData":{"boot":"new","seq":2}}""")
        restored.selectChat("room")
        restored.selectChat(null)
        response(restored, connect, "notices", """
            {"boot":"new","seq":3,"reset":true,"notices":[
              {"seq":1,"kind":"group","roomId":"room","botId":"chief"},
              {"seq":2,"kind":"message","botId":"worker"},
              {"seq":3,"kind":"group","roomId":"room","botId":"chief"}
            ]}
        """.trimIndent())
        assertEquals(mapOf("chief" to 1, "worker" to 1, "room" to 1), restored.snapshot().unreadCounts)
    }

    @Test
    fun liveWorkIsScopedToTheChatAndClearsWhenTheTurnEnds() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val running = response(store, start, "state", """
            {"revision":2,"bots":[{"id":"chief","name":"Chief","sessionId":"current"},{"id":"worker","name":"Worker"}],
             "rooms":[{"id":"room","name":"Team","members":["worker"]}],
             "work":{"bots":{"chief":{"since":1000,"tool":"web_search"},
                             "worker":{"roomId":"room","since":2000,"tool":"web_fetch"}},
                     "rooms":{"room":[{"botId":"worker","since":2000,"tool":"web_fetch"}]},
                     "turns":{"current":1000},"steered":{"current":1500}}}
        """.trimIndent()).snapshot
        assertEquals("web-search", running.visibleLiveWork("chief")?.kind)
        assertEquals(1500L, running.visibleLiveWork("chief")?.startedAtMs)
        assertEquals("worker", running.visibleLiveWork("room")?.botId)
        assertEquals("web-read", running.visibleLiveWork("room")?.kind)
        assertNull(running.visibleLiveWork("worker"))

        val unchanged = response(store, store.refresh(), "state", """{"revision":2,"unchanged":true}""")
        assertEquals(running.liveWork, unchanged.snapshot.liveWork)
        val thinking = response(store, store.refresh(), "state",
            """{"revision":2,"unchanged":true,"work":{"turns":{"current":1000}}}""")
        assertEquals("thinking", thinking.snapshot.visibleLiveWork("chief")?.kind)
        assertNull(thinking.snapshot.visibleLiveWork("room"))

        val restored = SharedBotStore().restoreCacheJson(store.exportCacheJson())
        assertTrue(restored.snapshot.liveWork.isEmpty())
        val stopped = response(store, store.refresh(), "state", """{"revision":2,"unchanged":true,"work":{}}""")
        assertTrue(stopped.snapshot.liveWork.isEmpty())
        response(store, store.refresh(), "state", """{"revision":2,"unchanged":true,"work":{"turns":{"current":3000}}}""")
        assertTrue(store.connectionChanged(supported = true, connected = false).snapshot.liveWork.isEmpty())
    }

    @Test
    fun messageQuoteUsesExistingSendAndRestoresFromPrivateAndGroupHistory() {
        val quote = "接下来需要核对这份报告。"
        val text = "> $quote\n\n请继续"
        for ((chat, endpoint) in listOf("chief" to "chat", "room" to "room-chat")) {
            val store = connected()
            val history = store.selectChat(chat)
            val sent = store.sendMessage(text)
            val request = Json.parseToJsonElement(sent.requests.single().payload).jsonObject
            assertEquals("send", request.getValue("endpoint").jsonPrimitive.content)
            val body = request.getValue("payload").jsonObject
            assertEquals(chat, body.getValue("sessionId").jsonPrimitive.content)
            assertEquals(text, body.getValue("text").jsonPrimitive.content)
            val optimistic = sent.snapshot.messages.last()
            assertEquals(quote, optimistic.quoteParts.first().text)
            response(store, sent, "send", "true")
            response(store, history, endpoint, """
                {"items":[{"kind":"user","seq":1,"requestId":${body.getValue("requestId")},"text":"> $quote\n\n请继续"}]}
            """.trimIndent())
            val restored = SharedBotStore()
            restored.restoreCacheJson(store.exportCacheJson())
            val message = restored.selectChat(chat).snapshot.messages.single()
            assertEquals(optimistic.quoteParts, message.quoteParts)
        }
    }

    @Test
    fun presentFileReplyUsesStandardMetadataAndKeepsItsSourceSessionInCache() {
        val store = connected()
        val result = response(store, store.selectChat("chief"), "chat", """
            {"sessionId":"current","items":[
                {"kind":"file","seq":3,"sessionId":"archived-part","files":[{"path":"/work/report.md","description":"调研报告"},{"path":"/work/report.md"}]},
                {"kind":"file","seq":4,"files":[{"name":"unknown.md"},{"path":"/work/folder/"}]}
            ]}
        """.trimIndent())
        val reply = result.snapshot.messages.single()
        assertEquals("archived-part", reply.sessionId)
        assertEquals("/work/report.md", reply.files.single().path)
        assertEquals("调研报告", reply.files.single().description)
        val reopened = SharedBotStore()
        reopened.restoreCacheJson(store.exportCacheJson())
        assertEquals(reply, reopened.selectChat("chief").snapshot.messages.single())
    }

    @Test
    fun deliveryFromAnOlderPageAppearsAfterTheLastReplyInItsOwnSessionAndTurn() {
        val store = connected()
        val newest = """{"items":[
          {"kind":"bot","seq":5,"turn":4,"sessionId":"archived-part","text":"本轮最后一段"},
          {"kind":"user","seq":6,"turn":5,"sessionId":"archived-part","text":"继续"},
          {"kind":"bot","seq":7,"turn":4,"sessionId":"current-part","text":"另一会话同编号轮次"}
        ],"cursor":{"part":0,"beforeSeq":5}}"""
        response(store, store.selectChat("chief"), "chat", newest)
        assertTrue(store.snapshot().messages.all { it.files.isEmpty() })

        val older = """{"items":[
          {"kind":"bot","seq":2,"turn":4,"sessionId":"archived-part","text":"前一段"},
          {"kind":"file","seq":3,"turn":4,"sessionId":"archived-part","files":[{"path":"reports/report.md","description":"调研报告"},{"path":"app.apk"}]},
          {"kind":"file","seq":4,"turn":4,"sessionId":"archived-part","files":[{"path":"reports/report.md"}]}
        ],"cursor":null}"""
        val result = response(store, store.loadEarlier(), "chat", older).snapshot.messages
        assertEquals(listOf("前一段", "本轮最后一段", "继续", "另一会话同编号轮次"), result.map { it.text })
        assertEquals(listOf("reports/report.md", "app.apk"), result[1].files.map { it.path })
        assertEquals("调研报告", result[1].files.first().description)
        assertTrue(result.filterIndexed { index, _ -> index != 1 }.all { it.files.isEmpty() })
        assertEquals(result, response(store, store.selectChat("chief"), "chat", newest).snapshot.messages)
        val reopened = SharedBotStore()
        reopened.restoreCacheJson(store.exportCacheJson())
        assertEquals(result, reopened.selectChat("chief").snapshot.messages)
    }

    @Test
    fun botHistoryRetainsTimestampsMemberUpdatesAndOriginalQuestionLetters() {
        val store = connected()
        val select = store.selectChat("chief")
        assertTrue(select.requests.any { it.payload.contains("\"historyDetails\":true") })
        val result = response(store, select, "chat", """
            {"items":[
              {"kind":"bot","seq":1,"text":"先确认一下","time":1794794580000},
              {"kind":"event","seq":2,"event":"bot-created","botId":"researcher","name":"研究员"},
              {"kind":"answer","seq":3,"questions":[
                  {"id":"topic","question":"你最关心哪一面？","options":["定位",{"label":"架构和技术实现"},"风险","跟别的方案比"]},
                  {"id":"other","question":"还有什么？","options":["没有"]}
                ],"answers":[{"id":"other","custom":"关注交付"},{"id":"topic","selected":["架构和技术实现","跟别的方案比"]}]},
              {"kind":"event","seq":4,"event":"bot-messaged","botId":"researcher","name":"研究员"},
              {"kind":"bot","seq":5,"text":"收到","time":{}}
            ]}
        """.trimIndent())
        val messages = result.snapshot.messages
        assertEquals(1794794580000L, messages[0].timeMs)
        assertEquals("bot-created", messages[1].activity)
        assertEquals("researcher", messages[1].botId)
        val answers = messages[2].questionAnswers
        assertEquals("你最关心哪一面？", answers.first().question)
        assertEquals(listOf("B", "D"), answers.first().choices.map { it.letter })
        assertEquals(listOf("架构和技术实现", "跟别的方案比"), answers.first().choices.map { it.label })
        assertEquals("B", answers[1].choices.single().letter)
        assertEquals("关注交付", answers[1].choices.single().label)
        assertEquals("bot-messaged", messages[3].activity)
        assertNull(messages[4].timeMs)
        val reopened = SharedBotStore()
        reopened.restoreCacheJson(store.exportCacheJson())
        assertEquals(messages, reopened.selectChat("chief").snapshot.messages)
    }

    @Test
    fun agentImagesRetainOriginAndSurviveCacheAndRepeatedHistory() {
        val store = connected()
        val page = """{"sessionId":"old-part","items":[{"kind":"bot","seq":8,"text":"","imageRefs":[{"attachmentId":"sha256:plot","mime":"image/png","name":"plot.png","width":640,"height":360}]}],"cursor":null}"""
        response(store, store.selectChat("chief"), "chat", page)
        response(store, store.selectChat("chief"), "chat", page)
        val message = store.snapshot().messages.single()
        assertEquals("old-part", message.sessionId)
        assertEquals("sha256:plot", message.images.single().attachmentId)
        assertEquals("old-part", message.images.single().sessionId)
        val restored = SharedBotStore()
        restored.restoreCacheJson(store.exportCacheJson())
        assertEquals(message.images, restored.selectChat("chief").snapshot.messages.single().images)
    }

    @Test
    fun groupImagesKeepTheirAuthorAndInvalidReferencesDoNotCrashHistory() {
        val store = connected()
        response(store, store.selectChat("room"), "room-chat", """{"sessionId":"room-part","items":[{"id":"post","kind":"bot","botId":"researcher","name":"研究员","imageRefs":[{"attachmentId":"photo","sessionId":"member-part","mime":"image/jpeg","width":{}},{"attachmentId":"blocked","mime":"text/html"},{"attachmentId":"photo","sessionId":"member-part","mime":"image/jpeg"}]}]}""")
        val message = store.snapshot().messages.single()
        assertEquals("researcher", message.botId)
        assertEquals(1, message.images.size)
        assertEquals("member-part", message.images.single().sessionId)
        assertEquals(0, message.images.single().width)
    }

    @Test
    fun runtimeUpdatesDoNotBypassBoundedFeedRecovery() {
        val store = SharedBotStore()
        store.connectionChanged(true, true)
        val activated = store.activate(true, true)
        val subscription = activated.requests.first { it.requestType == "bot-subscribe" }.correlationId
        store.acceptJson("""{"kind":"bot-stream-reset","subscriptionId":"$subscription"}""")
        repeat(5) { assertTrue(store.connectionChanged(true, true).requests.isEmpty()) }
        assertTrue(store.refresh().requests.any { it.requestType == "bot-subscribe" })
    }

    @Test
    fun changedAvatarReferenceRefreshesTheCachedImage() {
        val store = SharedBotStore()
        val initial = response(store, store.activate(true, true), "state",
            """{"revision":1,"bots":[{"id":"chief","name":"Chief","avatar":{"imageRef":"a"}}]}""")
        response(store, initial, "avatar", """{"botId":"chief","ref":"a","image":"data:image/png;base64,YQ=="}""")
        val refreshed = response(store, store.refresh(), "state",
            """{"revision":2,"bots":[{"id":"chief","name":"Chief","avatar":{"imageRef":"b"}}]}""")
        response(store, refreshed, "avatar", """{"botId":"chief","ref":"b","image":"data:image/png;base64,Yg=="}""")
        assertEquals("data:image/png;base64,Yg==", store.snapshot().chats.first().image)
        val reopened = SharedBotStore()
        reopened.restoreCacheJson(store.exportCacheJson())
        val restored = response(reopened, reopened.activate(true, true), "state",
            """{"revision":2,"bots":[{"id":"chief","name":"Chief","avatar":{"imageRef":"b"}}]}""")
        assertEquals("data:image/png;base64,Yg==", restored.snapshot.chats.first().image)
        assertFalse(restored.requests.any { it.payload.contains("\"endpoint\":\"avatar\"") })
    }

    @Test
    fun attachmentDraftIsAcknowledgedOnlyByItsOwnSuccessfulResult() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val subscription = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        store.acceptJson("""{"kind":"bot-subscribed","requestId":"$subscription","hello":{"capabilities":["bot-attachments"]}}""")
        response(store, start, "state", """{"revision":1,"bots":[{"id":"chief","name":"Chief","sessionId":"current"}]}""")
        store.selectChat("chief")
        val sent = store.sendMessageWithAttachments("请看附件", "[]", """["receipt"]""")
        val request = sent.requests.single()
        assertTrue(sent.snapshot.attachmentSending)
        assertEquals("current", Json.parseToJsonElement(request.payload).jsonObject["payload"]
            ?.jsonObject?.get("sessionId")?.jsonPrimitive?.content)
        val rejected = store.requestFailed(assertNotNull(request.correlationId), "bot-timeout")
        assertFalse(rejected.snapshot.attachmentSending)
        assertNull(rejected.snapshot.lastAttachmentAck)
        val retry = store.sendMessageWithAttachments("请看附件", "[]", """["fresh-receipt"]""")
        val confirmed = response(store, retry, "send-attachments", "true")
        assertFalse(confirmed.snapshot.attachmentSending)
        assertEquals(retry.requests.single().correlationId, confirmed.snapshot.lastAttachmentAck)
    }

    @Test
    fun newerReferenceQueryReplacesAnInFlightResult() {
        val store = SharedBotStore()
        val activation = store.activate(supported = true, connected = true)
        val subscription = activation.requests.first { it.requestType == "bot-subscribe" }.correlationId
        store.acceptJson("""{"kind":"bot-subscribed","requestId":"$subscription","hello":{"capabilities":["reference-candidates"]}}""")
        response(store, activation, "state", """{"revision":1,"bots":[{"id":"chief","name":"Chief","sessionId":"current"}]}""")
        store.selectChat("chief")
        val first = store.searchReferences("dr", false)
        val queued = store.searchReferences("draft/", true)
        assertTrue(queued.requests.isEmpty())
        assertEquals("draft/", queued.snapshot.referenceSearch?.query)
        val second = response(store, first, "reference-candidates",
            """{"items":[{"id":"dir","label":"draft/","kind":"directory","path":"draft/","wire":"@draft/"}]}""")
        assertTrue(second.snapshot.referenceSearch?.items.orEmpty().isEmpty())
        assertTrue(second.requests.single().payload.contains("draft/"))
        val result = response(store, second, "reference-candidates",
            """{"items":[{"id":"guide","label":"guide.md","kind":"file","wire":"@draft/guide.md"}]}""")
        val search = assertNotNull(result.snapshot.referenceSearch)
        assertFalse(search.loading)
        assertEquals("@draft/guide.md", search.items.single().wire)
    }

    @Test
    fun createBotUsesTheTeamModelAndRefreshesTheRosterWithoutRepeatingTheWrite() {
        val store = creationStore()
        assertEquals("provider/team", store.snapshot().defaultCreationModel)
        assertEquals(listOf("provider/host", "provider/team"), store.snapshot().creationModels.map { it.id })
        val roster = store.snapshot().roster
        assertEquals(listOf("chief", "second"), roster.map { it.id })
        assertEquals("New Bot 2", BotCreationRules.freshName("New Bot", roster))
        assertEquals("duplicate", BotCreationRules.nameProblem("new bot", roster))
        assertEquals("reserved", BotCreationRules.nameProblem("everyone", roster))
        assertEquals("characters", BotCreationRules.nameProblem("two@names", roster))
        assertTrue(store.createBot("New Bot", "star", "violet", null, null, null, false).requests.isEmpty())

        val first = store.createBot("New Bot 2", "star", "violet", null, "provider/team", null, false)
        assertTrue(first.snapshot.creation.saving)
        assertTrue(store.createBot("New Bot 2", "star", "violet", null, null, null, false).requests.isEmpty())
        val saved = response(store, first, "create-bot", """{"id":"new-role"}""")
        assertEquals("new-role", saved.snapshot.creation.createdId)
        assertFalse(saved.snapshot.creation.saving)
        assertEquals(listOf("state"), saved.requests.map {
            Json.parseToJsonElement(it.payload).jsonObject["endpoint"]?.jsonPrimitive?.content
        })
        val after = response(store, saved, "state",
            """{"revision":2,"mainBotId":"chief","bots":[{"id":"chief","name":"Chief"},{"id":"second","name":"New Bot"},{"id":"new-role","name":"New Bot 2","lastAt":100}]}""")
        assertEquals(listOf("chief", "second", "new-role"), after.snapshot.roster.map { it.id })
    }

    @Test
    fun localCreationKeepsTheAgentRouteAndDoesNotRetryAnUncertainWrite() {
        val store = creationStore()
        val listing = store.loadCreationAgents()
        response(store, listing, "local-agents", """{"items":[
            {"id":"local-codex-cli","title":"Codex CLI","available":true},
            {"id":"local-claude-code","title":"Claude Code","available":false}
        ]}""")
        assertTrue(store.createBot("Local demo", "star", "violet", null, "local-claude-code/default", null, true).requests.isEmpty())
        val modelRead = store.loadCreationAgentModels("local-codex-cli")
        response(store, modelRead, "local-agent-models", """{"items":[{"id":"local-codex-cli/verified","title":"Verified"}]}""")
        val write = store.createBot("Local demo", "star", "violet", null, "local-codex-cli/verified", "high", true)
        val request = write.requests.single()
        val payload = Json.parseToJsonElement(request.payload).jsonObject.getValue("payload").jsonObject
        assertEquals("local-codex-cli/verified", payload.getValue("model").jsonPrimitive.content)
        assertEquals("true", payload.getValue("agentAppearance").jsonPrimitive.content)
        assertNull(payload["effort"])
        val lost = store.requestFailed(requireNotNull(request.correlationId), "bot-timeout")
        assertEquals("uncertain", lost.snapshot.creation.error)
        assertFalse(lost.snapshot.creation.saving)
        assertTrue(store.createBot("Local demo", "star", "violet", null, "local-codex-cli/default", null, true).requests.isEmpty())
        val restored = SharedBotStore().restoreCacheJson(store.exportCacheJson()).snapshot
        assertNull(restored.creation.appearance)
        assertFalse(restored.canCreateBot)
    }

    @Test
    fun optionalRoleTravelsWithCreationAndIsNotSilentlyDroppedByAnOldGateway() {
        val store = creationStore(roleSupported = true)
        fun create(role: String, target: SharedBotStore = store) =
            target.createBot("Labelled", "star", "violet", null, null, null, false, role)
        val old = creationStore()
        assertTrue(create("QA", old).requests.isEmpty())
        val blank = create("  ", old).requests.single()
        assertNull(Json.parseToJsonElement(blank.payload).jsonObject.getValue("payload").jsonObject["role"])
        assertTrue(create("a".repeat(25)).requests.isEmpty())
        assertTrue(create("a\nb").requests.isEmpty())
        val label = "研".repeat(24)
        val request = create("  $label  ")
        val body = Json.parseToJsonElement(request.requests.single().payload).jsonObject.getValue("payload").jsonObject
        assertEquals(label, body.getValue("role").jsonPrimitive.content)
        val refresh = response(store, request, "create-bot", """{"id":"qa"}""")
        val after = response(store, refresh, "state",
            """{"revision":2,"bots":[{"id":"qa","name":"Labelled","role":"$label"},{"id":"blank","name":"Blank","role":"  "}]}""")
        assertEquals(label, after.snapshot.roster.first { it.id == "qa" }.role)
        assertEquals("", after.snapshot.roster.first { it.id == "blank" }.role)
    }

    private fun creationStore(roleSupported: Boolean = false): SharedBotStore {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val subscription = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        response(store, start, "state", """{
          "revision":1,"mainBotId":"chief","bots":[{"id":"chief","name":"Chief"},{"id":"second","name":"New Bot"}],
          "models":[{"ref":"provider/host"},{"ref":"provider/team"},{"ref":"provider/unavailable","needsKey":true},{"ref":"local-codex-cli/default"}],
          "defaultModel":"provider/host","prefs":{"defaultBotModel":"provider/team"}
        }""")
        val capabilities = if (roleSupported) """["bot-creation","bot-creation-role"]""" else """["bot-creation"]"""
        store.acceptJson("""{"kind":"bot-subscribed","requestId":"$subscription","hello":{"capabilities":$capabilities}}""")
        response(store, store.openCreation(), "creation-appearance", """{
          "shapes":[{"id":"star","images":{"violet":"data:image/svg+xml;base64,AA=="}}],
          "colors":[{"id":"violet","stops":["#8766FF"]}]
        }""")
        return store
    }

    private fun response(store: SharedBotStore, transition: SharedBotTransition, endpoint: String, value: String): SharedBotTransition {
        val request = transition.requests.first { Json.parseToJsonElement(it.payload).jsonObject["endpoint"]?.jsonPrimitive?.content == endpoint }
        return store.acceptJson("""{"kind":"bot-result","requestId":"${request.correlationId}","endpoint":"$endpoint","value":$value}""")
    }

    private fun connected(): SharedBotStore {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        response(store, start, "state", """{"revision":1,"mainBotId":"chief","bots":[{"id":"chief","name":"Chief"},{"id":"researcher","name":"研究员"}],"rooms":[{"id":"room","name":"项目组"}]}""")
        return store
    }

    @Test
    fun distinctTextBlocksAndRepeatedHistoryDoNotLoseMessages() {
        val store = connected()
        val selected = store.selectChat("chief")
        val page = """{"sessionId":"part-a","items":[{"kind":"bot","seq":7,"text":"第一块"},{"kind":"bot","seq":7,"text":"第二块"}],"cursor":null}"""
        response(store, selected, "chat", page)
        assertEquals(listOf("第一块", "第二块"), store.snapshot().messages.map { it.text })
        response(store, store.selectChat("chief"), "chat", page)
        assertEquals(2, store.snapshot().messages.size)
    }

    @Test
    fun terminalFailureRefreshesOpenBotChatAndSurvivesHistoryReload() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val sub = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        response(store, start, "state", """{"revision":1,"bots":[{"id":"chief","name":"Chief"}]}""")
        val initial = """{"items":[{"kind":"user","seq":5,"text":"开始"}]}"""
        response(store, store.selectChat("chief"), "chat", initial)
        val refresh = store.acceptJson("""
            {"kind":"bot-event","subscriptionId":"$sub","botEvent":"message","botData":{"botId":"chief"}}
        """.trimIndent())
        val page = """{"items":[{"kind":"user","seq":5,"text":"开始"},{"kind":"error","seq":8,
            "failure":{"message":"模型拒绝请求","code":"INVALID_REQUEST","status":400}}]}"""
        val failure = response(store, refresh, "chat", page).snapshot.messages.last()
        assertEquals("error", failure.kind)
        assertEquals("模型拒绝请求 (INVALID_REQUEST · HTTP 400)", failure.text)
        val reloaded = response(store, store.selectChat("chief"), "chat", page).snapshot.messages
        assertEquals(listOf("user", "error"), reloaded.map { it.kind })
        assertEquals(failure.id, reloaded.last().id)
    }

    @Test
    fun messageArrivingDuringSnapshotCausesAnotherRead() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val sub = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        response(store, start, "state", """{"revision":1,"bots":[{"id":"chief","name":"Chief"}]}""")
        val read = store.selectChat("chief")
        store.acceptJson("""{"kind":"bot-event","subscriptionId":"$sub","botEvent":"message","botData":{"botId":"chief","item":{"seq":9}}}""")
        val next = response(store, read, "chat", """{"items":[{"kind":"bot","seq":7,"text":"旧回复"}],"cursor":null}""")
        assertTrue(next.requests.any { it.payload.contains("\"endpoint\":\"chat\"") })
        response(store, next, "chat", """{"items":[{"kind":"bot","seq":7,"text":"旧回复"},{"kind":"bot","seq":9,"text":"新回复"}],"cursor":null}""")
        assertEquals(listOf("旧回复", "新回复"), store.snapshot().messages.map { it.text })
    }

    @Test
    fun deletingRoleRequiresCapabilityAndProtectsEveryMainBot() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val roster = """{"revision":1,"mainBotId":"chief","mainBotIds":["chief","deputy"],
            "bots":[{"id":"chief","name":"Chief"},{"id":"deputy","name":"Deputy"},{"id":"worker","name":"Worker"}],
            "rooms":[{"id":"group","name":"Group","members":["worker","chief"]}]}"""
        response(store, start, "state", roster)
        assertTrue(store.deleteRole("worker").requests.isEmpty())
        val subscription = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        store.acceptJson("""{"kind":"bot-subscribed","requestId":"$subscription","hello":{"capabilities":["role-settings","bot-deletion"]}}""")
        for (id in listOf("chief", "deputy", "missing", "group")) {
            assertTrue(store.deleteRole(id).requests.isEmpty(), id)
        }

        val history = store.selectChat("worker")
        response(store, history, "chat", """{"items":[{"kind":"bot","seq":1,"text":"hello"}]}""")
        val staleRead = store.refresh()
        val deletion = store.deleteRole("worker")
        assertTrue(deletion.snapshot.roleSaving)
        assertTrue(deletion.snapshot.roster.any { it.id == "worker" })
        assertTrue(store.deleteRole("worker").requests.isEmpty())
        val rejected = store.requestFailed(deletion.requests.single().correlationId!!, "bot-timeout")
        assertEquals("bot-delete-unconfirmed", rejected.snapshot.roleError)
        assertTrue(rejected.snapshot.roster.any { it.id == "worker" })
        assertFalse(rejected.snapshot.roleSaving)

        val retry = store.deleteRole("worker")
        val confirmed = response(store, retry, "delete-bot", """{"id":"worker"}""")
        assertEquals(listOf("chief", "deputy"), confirmed.snapshot.roster.map { it.id })
        assertNull(confirmed.snapshot.selectedChatId)
        assertTrue(confirmed.snapshot.messages.isEmpty())
        assertFalse(confirmed.snapshot.roleSaving)
        assertNull(confirmed.snapshot.roleError)
        assertTrue(confirmed.requests.any { it.payload.contains("\"endpoint\":\"state\"") })
        assertTrue(response(store, staleRead, "state", roster).snapshot.roster.none { it.id == "worker" })
    }

    @Test
    fun lostSendReceiptReconcilesWithHistoryWithoutMovingUnknownAfterNewReplies() {
        for ((chat, endpoint) in listOf("chief" to "chat", "room" to "room-chat")) {
            val store = connected()
            response(store, store.selectChat(chat), endpoint, """{"items":[{"kind":"bot","seq":1,"text":"之前"}]}""")
            val sent = store.sendMessage("继续")
            val id = sent.requests.single().correlationId!!
            store.connectionChanged(true, false)
            val next = response(store, store.connectionChanged(true, true), endpoint,
                """{"items":[{"kind":"bot","seq":1,"text":"之前"},{"kind":"user","seq":2,"text":"继续","requestId":"other"},{"kind":"bot","seq":3,"text":"新回复"}]}""")
            assertEquals(listOf("之前", "继续", "继续", "新回复"), next.snapshot.messages.map { it.text })
            assertEquals("unknown", next.snapshot.messages[1].delivery)
            val synced = response(store, store.selectChat(chat), endpoint,
                """{"items":[{"kind":"user","seq":2,"text":"继续","requestId":"other"},{"kind":"user","seq":4,"text":"继续","requestId":"$id"},{"kind":"bot","seq":5,"text":"已完成"}]}""")
            assertTrue(synced.snapshot.messages.none { it.delivery != null })
            assertEquals(2, synced.snapshot.messages.count { it.text == "继续" })
            assertTrue(synced.requests.none { it.payload.contains("\"endpoint\":\"send\"") })
        }
    }

    @Test
    fun historyBeforeTimeoutDoesNotResurrectLocalCopyAfterRestart() {
        val store = connected()
        val read = store.selectChat("chief")
        val sent = store.sendMessage("同一句")
        val id = sent.requests.single().correlationId!!
        response(store, read, "chat", """{"items":[{"kind":"user","seq":1,"text":"同一句","requestId":"$id"}]}""")
        store.requestFailed(id, "bot-timeout")
        val restored = SharedBotStore()
        restored.restoreCacheJson(store.exportCacheJson())
        assertNull(restored.selectChat("chief").snapshot.messages.single().delivery)
    }

    @Test
    fun cachedUnknownIsRemovableOfflineWithoutDeletingHistoryOrOtherSends() {
        val store = SharedBotStore()
        val row = """{"id":"bot-5","kind":"user","text":"同一句","delivery":"unknown"}"""
        store.restoreCacheJson("""{"snapshot":{},"histories":{"chief":[{"id":"real","kind":"user","text":"同一句"}]},
            "optimistic":{"chief":[$row,$row]}}""")
        val messages = store.selectChat("chief").snapshot.messages
        assertEquals(3, messages.map { it.id }.distinct().size)
        assertEquals(messages, store.dismissUnconfirmedMessage("other", "bot-5").snapshot.messages)
        assertEquals(messages, store.dismissUnconfirmedMessage("chief", "real").snapshot.messages)
        val removed = store.dismissUnconfirmedMessage("chief", "bot-5")
        assertTrue(removed.requests.isEmpty())
        assertEquals(listOf(messages.first(), messages.last()), removed.snapshot.messages)
        val restored = SharedBotStore()
        restored.restoreCacheJson(store.exportCacheJson())
        assertEquals(removed.snapshot.messages, restored.selectChat("chief").snapshot.messages)
    }

    @Test
    fun timeoutRefreshesWithoutResubmittingAndSurvivesRestartUntilExactReceipt() {
        val store = connected()
        response(store, store.selectChat("chief"), "chat", """{"items":[]}""")
        val sent = store.sendMessage("继续")
        val id = sent.requests.single().correlationId!!
        assertEquals("sending", store.dismissUnconfirmedMessage("chief", id).snapshot.messages.single().delivery)
        val read = store.requestFailed(id, "bot-timeout")
        assertTrue(read.requests.single().payload.contains("\"endpoint\":\"chat\""))
        val restored = SharedBotStore()
        restored.restoreCacheJson(store.exportCacheJson())
        restored.selectChat("chief")
        val active = restored.activate(true, true)
        val next = restored.sendMessage("继续")
        val other = next.requests.single().correlationId!!
        assertTrue(id != other)
        val history = response(restored, active, "chat",
            """{"items":[{"kind":"user","seq":1,"text":"继续","requestId":"$id"}]}""")
        assertEquals(listOf(null, "sending"), history.snapshot.messages.map { it.delivery })
        assertEquals(other, history.snapshot.messages.last().id)
    }

    @Test
    fun disconnectPreservesUncertainBubbleAndNeverResends() {
        val store = connected()
        store.selectChat("chief")
        val send = store.sendMessage("你好")
        assertEquals("sending", send.snapshot.messages.last().delivery)
        store.connectionChanged(true, false)
        assertEquals("unknown", store.snapshot().messages.last().delivery)
        val reconnect = store.connectionChanged(true, true)
        assertFalse(reconnect.requests.any { it.payload.contains("\"endpoint\":\"send\"") })
    }

    @Test
    fun switchingChatRejectsOldSelectionAndOldSubscriptionEvents() {
        val store = connected()
        val chief = store.selectChat("chief")
        val researcher = store.selectChat("researcher")
        response(store, chief, "chat", """{"items":[{"kind":"bot","seq":1,"text":"Chief"}]}""")
        assertTrue(store.snapshot().messages.isEmpty())
        response(store, researcher, "chat", """{"items":[{"kind":"bot","seq":1,"text":"研究员"}]}""")
        store.acceptJson("""{"kind":"bot-event","subscriptionId":"old","botEvent":"stream","botData":{"botId":"researcher","attemptId":"a","phase":"start"}}""")
        assertEquals(listOf("研究员"), store.snapshot().messages.map { it.text })
    }

    @Test
    fun botEnvelopeDoesNotConflictWithSessionOrAttachmentDecoder() {
        val frame = GatewayWireDecoder.decode("""{"kind":"bot-event","subscriptionId":"s","botEvent":"message","botData":{"item":{"kind":"bot","text":"你好"}}}""")
        assertEquals("message", frame.botEvent)
        assertNotNull(frame.botData)
        assertNull(frame.event)
        assertNull(frame.data)
    }

    @Test
    fun cachedUnknownSendSurvivesRestartWithoutSubmittingAgain() {
        val source = connected()
        source.selectChat("chief")
        source.sendMessage("需要核对的消息")
        val restored = SharedBotStore()
        restored.restoreCacheJson(source.exportCacheJson())
        val opened = restored.selectChat("chief")
        assertEquals("unknown", opened.snapshot.messages.single().delivery)
        assertEquals("需要核对的消息", opened.snapshot.messages.single().text)
        assertTrue(opened.requests.isEmpty())
        val reconnect = restored.activate(true, true)
        assertFalse(reconnect.requests.any { it.payload.contains("\"endpoint\":\"send\"") })
    }

    @Test
    fun stateChangeDuringReadGetsAnotherSnapshot() {
        val store = SharedBotStore()
        val start = store.activate(true, true)
        val subscription = start.requests.first { it.requestType == "bot-subscribe" }.correlationId
        store.acceptJson("""{"kind":"bot-event","subscriptionId":"$subscription","botEvent":"revision","botData":{"revision":2}}""")
        val next = response(store, start, "state", """{"revision":1,"bots":[]}""")
        assertTrue(next.requests.any { it.payload.contains("\"endpoint\":\"state\"") })
        response(store, next, "state", """{"revision":2,"bots":[{"id":"new","name":"新助理"}]}""")
        assertEquals("new", store.snapshot().chats.single().id)
    }
}
