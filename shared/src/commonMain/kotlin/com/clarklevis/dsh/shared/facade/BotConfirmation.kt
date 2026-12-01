package com.clarklevis.dsh.shared.facade

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class BotConfirmation(
    val id: String,
    val action: String,
    val title: String,
    val detail: String,
    val confirmLabel: String? = null,
    val cancelLabel: String? = null,
    val status: String = "pending",
)

/** show_view 支持多种表单。只有能完整展示的单个确认操作可以在移动端提交。 */
internal fun decodeBotConfirmation(row: JsonObject): BotConfirmation? {
    val id = row.string("id")?.takeIf { it.isNotBlank() && it.length <= 512 } ?: return null
    val view = row["view"] as? JsonObject ?: return null
    val lines = mutableListOf<String>()
    var action: JsonObject? = null
    var count = 0
    fun collect(node: JsonObject, depth: Int): Boolean {
        if (++count > 40 || depth > 8 || "let" in node) return false
        return when (node.string("type")) {
            "stack", "row" -> (node["children"] as? JsonArray)?.all {
                it is JsonObject && collect(it, depth + 1)
            } == true
            "text", "callout" -> {
                val text = node.string("text") ?: return false
                lines.add(text)
            }
            "confirm" -> {
                if (action != null) return false
                action = node
                true
            }
            else -> false
        }
    }
    if (!collect(view, 0)) return null
    val button = action ?: return null
    val actionId = button.string("id")?.takeIf { it.isNotBlank() && it.length <= 512 } ?: return null
    val title = row.string("title").orEmpty()
    val detail = lines.joinToString("\n\n")
    val confirm = button.string("confirmLabel")?.takeIf { it.isNotBlank() }
    val cancel = button.string("cancelLabel")?.takeIf { it.isNotBlank() }
    if (title.length + detail.length + confirm.orEmpty().length + cancel.orEmpty().length > 8192) return null
    return BotConfirmation(id, actionId, title, detail, confirm, cancel)
}

internal fun decodeBotConfirmationHistory(row: JsonObject, kind: String): BotConfirmation? {
    if (kind == "view" && row["pending"] == JsonPrimitive(true)) return decodeBotConfirmation(row)
    if (kind != "answer") return null
    val view = (row["views"] as? JsonArray)?.singleOrNull() as? JsonObject ?: return null
    val card = decodeBotConfirmation(view) ?: return null
    val answer = (row["answers"] as? JsonArray)?.singleOrNull() as? JsonObject ?: return null
    if (answer.string("id") != card.id || answer.string("action") != card.action) return null
    val status = when ((answer["values"] as? JsonObject)?.get("confirmed")) {
        JsonPrimitive(true) -> "accepted"
        JsonPrimitive(false) -> "rejected"
        else -> return null
    }
    return card.copy(status = status)
}

private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
