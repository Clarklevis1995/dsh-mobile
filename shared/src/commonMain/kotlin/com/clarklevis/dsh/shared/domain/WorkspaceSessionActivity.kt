package com.clarklevis.dsh.shared.domain

data class WorkspaceSessionActivity(
    val id: String,
    val lastActivityEpochSeconds: Double,
    val isRunning: Boolean
)

object WorkspaceSessionActivityOrder {
    fun sortedIds(sessions: List<WorkspaceSessionActivity>): List<String> = sessions
        .sortedWith(
            compareByDescending<WorkspaceSessionActivity> { it.isRunning }
                .thenByDescending { it.lastActivityEpochSeconds }
                .thenBy { it.id }
        )
        .map { it.id }
}
