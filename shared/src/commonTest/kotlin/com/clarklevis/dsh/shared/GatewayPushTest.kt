package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.protocol.GatewayPush
import kotlin.test.*
import kotlinx.serialization.json.*

class GatewayPushTest {
    @Test fun encryptedChannelRequiresOneBoundOffer() {
        val device = "ab".repeat(32)
        val challenge = "cd".repeat(16)
        val signed = "apns-jwe-v2.$device.$challenge." + "A".repeat(531) + "." + "B".repeat(43)
        val offer = signed + "." + "C".repeat(86)
        fun parse(vararg values: String) = GatewayPush.encryptionOffer(values.toList(), device)
        assertEquals(signed, parse(offer)?.signedText)
        assertEquals(challenge, parse(offer)?.challenge)
        assertNull(parse())
        assertNull(parse(offer, offer))
        assertNull(parse(offer.dropLast(1)))
        assertNull(parse(offer.replace(device, "dd".repeat(32))))
        assertNull(parse(offer.replace(challenge, "bad")))
    }

    @Test fun environmentsAreExplicitAndFailClosed() {
        val push = GatewayPush
        assertEquals("sandbox", push.apnsEnvironment("development"))
        assertEquals("production", push.apnsEnvironment("production"))
        assertNull(push.apnsEnvironment(null))
        assertNull(push.apnsEnvironment("testflight"))
        assertNull(push.relayOrigin("other"))
        assertEquals("https://push.whaleness.cc", push.relayOrigin("production"))
        assertEquals("https://push-dev.whaleness.cc", push.relayOrigin("sandbox"))
        assertFalse(push.acceptsRelay("production", emptyList()))
        assertTrue(push.acceptsRelay("production", listOf("apns-environments-v2")))
        for (env in listOf("sandbox", "production")) {
            for (msg in listOf(push.unregister(), push.acknowledge("s", "e"))) {
                val frame = Json.parseToJsonElement(push.directFrame(msg, null, env)!!).jsonObject
                assertEquals(env, frame["apnsEnvironment"]?.jsonPrimitive?.content)
            }
            val payload = push.enrollmentPayload(env, "aa".repeat(32), "bb".repeat(32),
                "key", "challenge", push.unregister(), null)!!
            assertEquals(env, Json.parseToJsonElement(payload).jsonObject["apnsEnvironment"]?.jsonPrimitive?.content)
        }
        assertNull(push.directFrame(push.unregister(), null, "unknown"))
    }

    @Test fun directRelayRequiresPinAndOnlyForwardsOpaqueSubscription() {
        val pin = "ab".repeat(32)
        val device = "cd".repeat(32)
        val cap = listOf("apns-sealed-v2.$pin.$device", "apns-all-sessions-v2")
        assertEquals(device, GatewayPush.directDevice(true, cap, pin))
        assertNull(GatewayPush.directDevice(true, cap, device))
        assertNull(GatewayPush.directDevice(false, cap, pin))
        assertNull(GatewayPush.directDevice(true, cap + cap, pin))
        val raw = GatewayPush.subscription("profile", "s", pin, "s", device, true, cap)
        val grant = "ef".repeat(32) + "." + "12".repeat(32)
        val frame = Json.parseToJsonElement(GatewayPush.directFrame(raw, grant, "sandbox")!!).jsonObject
        assertEquals(setOf("type", "scope", "profileId", "subscription", "apnsEnvironment"), frame.keys)
        assertEquals("all", frame["scope"]?.jsonPrimitive?.content)
        assertNull(GatewayPush.directFrame(raw, null, "sandbox"))
        assertNull(GatewayPush.directFrame(raw, "bad", "sandbox"))
        val test = GatewayPush.testRequest("4209acef-933a-4227-a220-0263b137e51a")!!
        assertFalse(GatewayPush.directFrame(test, grant, "production")!!.contains(pin))
    }

    @Test fun requiresValidSubscription() {
        for (token in listOf(null, "", "xx".repeat(32), "f".repeat(65))) {
            assertEquals(GatewayPush.unregister(), GatewayPush.registration("host", "s", token, null, null))
        }
    }

    @Test fun testPushIsNegotiatedAndIndependentOfSession() {
        val id = "34bae748-dc74-4f45-971a-b58c88115541"
        assertNull(GatewayPush.testRequest("bad"))
        val payload = Json.parseToJsonElement(GatewayPush.testRequest(id)!!).jsonObject
        assertEquals(setOf("type", "requestId"), payload.keys)
        assertEquals("push-test", payload["type"]?.jsonPrimitive?.content)
    }

    @Test fun allSessionsWorksBeforeSelectionAndFallsBackOnLegacyGateways() {
        val caps = listOf("apns-sealed-v2.pin.device", "apns-all-sessions-v2")
        val device = "ab".repeat(32)
        fun snapshot(session: String?, all: Boolean, capability: List<String>) = GatewayPush.subscription(
            "host", session, device, "live", "cc".repeat(48), all, capability
        )
        val all = snapshot(null, true, caps)
        assertEquals(all, snapshot("unrelated", true, caps))
        val request = Json.parseToJsonElement(all).jsonObject
        assertEquals("all", request["scope"]?.jsonPrimitive?.content)
        assertNull(request["sessionId"])
        assertEquals("live", request["activitySessionId"]?.jsonPrimitive?.content)
        assertEquals(GatewayPush.unregister(), snapshot(null, true, caps.take(1)))
        assertEquals(snapshot("a", false, caps), snapshot("a", true, caps.take(1)))
        assertEquals(GatewayPush.unregister(), snapshot(null, false, caps))
        assertEquals(GatewayPush.unregister(), GatewayPush.subscription("host", null, null, null, null, true, caps))
    }

    @Test fun neverSendsAnotherSessionsActivity() {
        val device = "ab".repeat(32)
        val activity = "cd".repeat(48)
        fun snapshot(id: String?) = Json.parseToJsonElement(
            GatewayPush.registration("host", "s", device, id, activity)
        ).jsonObject
        assertNull(snapshot("other")["activityToken"])
        assertEquals(activity, snapshot("s")["activityToken"]?.jsonPrimitive?.content)
        assertEquals("s-7", Json.parseToJsonElement(GatewayPush.acknowledge("s", "s-7")).jsonObject["eventId"]?.jsonPrimitive?.content)
    }
}
