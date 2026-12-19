package com.minigram.skydive.core.agent

import com.minigram.skydive.core.llm.AgentAction
import com.minigram.skydive.core.settings.ApprovalMode
import com.minigram.skydive.core.settings.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalPolicyTest {
    @Test fun freshSettingsRunWithoutApproval() {
        val action = AgentAction("tap", confirm = true)
        assertFalse(ApprovalPolicy.requiresApproval(AppSettings().approval, action))
    }

    @Test fun alwaysRequiresEachRealAction() {
        assertTrue(ApprovalPolicy.requiresApproval(ApprovalMode.ALWAYS, AgentAction("tap", ref = 1)))
        assertTrue(ApprovalPolicy.requiresApproval(ApprovalMode.ALWAYS, AgentAction("open_app")))
        assertFalse(ApprovalPolicy.requiresApproval(ApprovalMode.ALWAYS, AgentAction("wait")))
        assertFalse(ApprovalPolicy.requiresApproval(ApprovalMode.ALWAYS, AgentAction("done")))
    }

    @Test fun riskyAndNeverRespectExplicitPreferences() {
        assertTrue(ApprovalPolicy.requiresApproval(ApprovalMode.RISKY, AgentAction("tap", confirm = true)))
        assertTrue(ApprovalPolicy.requiresApproval(ApprovalMode.RISKY, AgentAction("type_text")))
        assertFalse(ApprovalPolicy.requiresApproval(ApprovalMode.RISKY, AgentAction("tap")))
        assertFalse(ApprovalPolicy.requiresApproval(ApprovalMode.NEVER, AgentAction("tap", confirm = true)))
    }
}
