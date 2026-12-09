package com.clarklevis.dsh.shared.projection

object ConversationProcessExpansion {
    const val preferenceKey = "conversation.expandsProcessByDefault"

    fun expandsGroup(expandsProcessByDefault: Boolean, hasReasoning: Boolean, hasTools: Boolean): Boolean =
        expandsProcessByDefault && (hasReasoning || hasTools)
}
