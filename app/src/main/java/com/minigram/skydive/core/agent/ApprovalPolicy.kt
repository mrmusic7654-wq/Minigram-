package com.minigram.skydive.core.agent

import com.minigram.skydive.core.llm.AgentAction
import com.minigram.skydive.core.settings.ApprovalMode

/** Decide per action, immediately before execution; denial stops the remaining plan. */
internal object ApprovalPolicy {
    fun requiresApproval(mode: ApprovalMode, action: AgentAction): Boolean =
        action.type !in setOf("wait", "done") && when (mode) {
            ApprovalMode.ALWAYS -> true
            ApprovalMode.RISKY -> action.isRisky
            ApprovalMode.NEVER -> false
        }
}
