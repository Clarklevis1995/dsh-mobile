package com.clarklevis.dsh.shared.facade

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class BotErrorCallout(val heading: String, val text: String)

/** show_view 的红色提示是 Bot 发来的展示内容，与网关和模型运行错误独立。 */
internal fun decodeBotErrorCallouts(row: JsonObject, kind: String): List<BotErrorCallout> {
    if (kind != "view" || row["pending"] == JsonPrimitive(true)) return emptyList()
    val root = row["view"] as? JsonObject ?: return emptyList()
    if (root.toString().length > 8192) return emptyList()
    return buildList {
        fun collect(node: JsonObject, depth: Int) {
            if (depth > 8) return
            when (node["type"]) {
                JsonPrimitive("stack"), JsonPrimitive("row") ->
                    (node["children"] as? JsonArray)?.filterIsInstance<JsonObject>()?.forEach { collect(it, depth + 1) }
                JsonPrimitive("callout") -> {
                    if (node["tone"] != JsonPrimitive("bad")) return
                    val content = (node["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: return
                    val firstLine = content.substringBefore('\n').trim()
                    val heading = firstLine.takeIf { it.startsWith("**") && it.endsWith("**") }
                        ?.removeSurrounding("**")?.takeIf { it.isNotBlank() && '*' !in it }
                    add(if (heading == null) BotErrorCallout("", content)
                        else BotErrorCallout(heading, content.substringAfter('\n', "").trim()))
                }
                else -> Unit
            }
        }
        collect(root, 0)
    }
}
