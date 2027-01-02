package com.clarklevis.dsh.shared.protocol

import kotlinx.serialization.json.*

data class PushEncryptionOffer(
    val signedText: String, val publicKey: String, val signature: String,
    val encryptionKey: String, val challenge: String
)

/** 仅在认证后的控制通道协商。每次用完整快照覆盖，避免 token 轮换后保留旧活动。 */
object GatewayPush {
    private val tokenPattern = Regex("(?:[0-9a-f]{2}){16,256}")

    private val digest = Regex("[a-f0-9]{64}")
    private val grant = Regex("[a-f0-9]{64}\\.[a-f0-9]{64}")

    // 只接受系统签名中的两个值。正式环境还要求网关能按环境隔离订阅。
    fun apnsEnvironment(entitlement: String?): String? = when (entitlement) {
        "development" -> "sandbox"
        "production" -> "production"
        else -> null
    }

    fun relayOrigin(environment: String): String? = when (environment) {
        "sandbox" -> "https://push-dev.whaleness.cc"
        "production" -> "https://push.whaleness.cc"
        else -> null
    }

    fun acceptsRelay(environment: String, capabilities: List<String>): Boolean =
        environment == "sandbox" || (environment == "production" && "apns-environments-v2" in capabilities)

    // App Attest 对返回字符串的 UTF-8 字节签名；WebSocket 只使用 directFrame。
    fun enrollmentPayload(environment: String, gateway: String, device: String, keyId: String,
                          challenge: String, snapshot: String, subscription: String?): String? {
        if (relayOrigin(environment) == null || !digest.matches(gateway) || !digest.matches(device) ||
            keyId.isBlank() || challenge.isBlank() || (subscription != null && !grant.matches(subscription))) return null
        val data = runCatching { Json.parseToJsonElement(snapshot).jsonObject }.getOrNull() ?: return null
        if ((data["type"] as? JsonPrimitive)?.content !in setOf("push-register", "push-unregister")) return null
        return buildJsonObject {
            put("apnsEnvironment", environment)
            put("gateway", gateway)
            put("device", device)
            put("keyId", keyId)
            put("challenge", challenge)
            put("snapshot", data)
            if (subscription != null) put("subscription", subscription)
        }.toString()
    }

    // 只信任二维码中的指纹。
    fun directDevice(authenticated: Boolean, capabilities: List<String>, pin: String?): String? {
        if (!authenticated || pin == null || !pin.matches(digest)) return null
        val item = capabilities.singleOrNull { it.startsWith("apns-sealed-v2.") } ?: return null
        val prefix = "apns-sealed-v2.$pin."
        return item.removePrefix(prefix).takeIf { item.startsWith(prefix) && it.matches(digest) }
    }

    // Ed25519 签名覆盖设备、单次连接挑战和 RSA 加密公钥。平台核验二维码指纹及签名。
    fun encryptionOffer(capabilities: List<String>, device: String): PushEncryptionOffer? {
        val value = capabilities.singleOrNull { it.startsWith("apns-jwe-v2.") } ?: return null
        if (value.length > 1024 || !digest.matches(device)) return null
        val parts = value.split('.')
        if (parts.size != 6 || parts[1] != device || !parts[2].matches(Regex("[0-9a-f]{32}")) ||
            !parts[3].matches(Regex("[A-Za-z0-9_-]{512,560}")) ||
            !parts[4].matches(Regex("[A-Za-z0-9_-]{43}")) || !parts[5].matches(Regex("[A-Za-z0-9_-]{86}"))) return null
        return PushEncryptionOffer(value.substringBeforeLast('.'), parts[4], parts[5], parts[3], parts[2])
    }

    val renewalIntervalSeconds: Int = 7 * 24 * 60 * 60

    // 原始令牌只进 HTTPS 请求。网关帧按白名单重建，不能透传原始载荷。
    fun directFrame(snapshot: String, subscription: String?, environment: String): String? {
        if (relayOrigin(environment) == null) return null
        val data = runCatching { Json.parseToJsonElement(snapshot).jsonObject }.getOrNull() ?: return null
        fun field(key: String) = (data[key] as? JsonPrimitive)?.contentOrNull
        return when (field("type")) {
            "push-unregister", "push-ack" -> buildJsonObject {
                put("type", field("type"))
                put("apnsEnvironment", environment)
                if (field("type") == "push-ack") {
                    put("sessionId", field("sessionId") ?: return null)
                    put("eventId", field("eventId") ?: return null)
                }
            }.toString()
            "push-test", "push-register" -> {
                if (subscription == null || !subscription.matches(grant)) return null
                buildJsonObject {
                    put("type", field("type"))
                    put("apnsEnvironment", environment)
                    put("subscription", subscription)
                    if (field("type") == "push-test") {
                        put("requestId", field("requestId") ?: return null)
                    } else {
                        put("profileId", field("profileId") ?: return null)
                        if (field("scope") == "all") put("scope", "all")
                        else put("sessionId", field("sessionId") ?: return null)
                    }
                }.toString()
            }
            else -> null
        }
    }

    fun protectedHeader(keyId: String, challenge: String, sequence: Long): String = buildJsonObject {
        put("alg", "RSA-OAEP-256")
        put("enc", "A256GCM")
        put("kid", keyId)
        put("nonce", challenge)
        put("seq", sequence)
    }.toString()

    fun encryptedRequest(jwe: String): String = buildJsonObject {
        put("type", "push-jwe")
        put("jwe", jwe)
    }.toString()

    fun testRequest(requestId: String): String? {
        if (!requestId.matches(Regex("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-4[a-fA-F0-9]{3}-[89aAbB][a-fA-F0-9]{3}-[a-fA-F0-9]{12}"))) return null
        return buildJsonObject {
            put("type", "push-test")
            put("requestId", requestId)
        }.toString()
    }

    fun supportsAllSessions(capabilities: List<String>): Boolean =
        capabilities.any { it.startsWith("apns-sealed-v2.") } && "apns-all-sessions-v2" in capabilities

    // 全会话不需要前台选中任何会话。活动令牌始终绑定一个明确的会话。
    fun subscription(
        profileId: String,
        sessionId: String?,
        deviceToken: String?,
        activitySessionId: String?,
        activityToken: String?,
        allSessions: Boolean,
        capabilities: List<String>
    ): String {
        if (!allSessions || !supportsAllSessions(capabilities)) {
            return registration(profileId, sessionId, deviceToken, activitySessionId, activityToken)
        }
        if (profileId.isBlank() || profileId.length > 128 || deviceToken?.matches(tokenPattern) != true) return unregister()
        return buildJsonObject {
            put("type", "push-register")
            put("profileId", profileId)
            put("scope", "all")
            put("deviceToken", deviceToken)
            if (!activitySessionId.isNullOrBlank() && activitySessionId.length <= 256 &&
                activityToken?.matches(tokenPattern) == true
            ) {
                put("activitySessionId", activitySessionId)
                put("activityToken", activityToken)
            }
        }.toString()
    }

    fun registration(
        profileId: String,
        sessionId: String?,
        deviceToken: String?,
        activitySessionId: String?,
        activityToken: String?
    ): String {
        if (profileId.isBlank() || profileId.length > 128 ||
            sessionId.isNullOrBlank() || sessionId.length > 256 ||
            deviceToken == null || !deviceToken.matches(tokenPattern)
        ) return unregister()
        return buildJsonObject {
            put("type", "push-register")
            put("profileId", profileId)
            put("sessionId", sessionId)
            put("deviceToken", deviceToken)
            if (activitySessionId == sessionId && activityToken?.matches(tokenPattern) == true) {
                put("activityToken", activityToken)
            }
        }.toString()
    }

    fun unregister(): String = """{"type":"push-unregister"}"""

    fun acknowledge(sessionId: String, eventId: String): String = buildJsonObject {
        put("type", "push-ack")
        put("sessionId", sessionId)
        put("eventId", eventId)
    }.toString()
}
