package com.minigram.skydive

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emulator smoke suite — the app's "does it even work" pass that runs on every push.
 * Deliberately UI-level: no mic, no network keys, no accessibility service required,
 * so the run is deterministic on a headless CI emulator.
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /**
     * Settings is a LazyColumn and the transcript scrolls too — a row can be composed but
     * still clipped at the fold, which fails assertIsDisplayed. Two-step fix: scroll until
     * the node exists, then scroll ITSELF fully into view.
     */
    private fun assertVisible(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    /**
     * Type into the composer and submit, with staged waits so a failure names the stage:
     * (1) text committed to the field, (2) Send accepted the click (field empties).
     */
    private fun typeAndSend(msg: String) {
        compose.onNode(hasSetTextAction()).performTextInput(msg)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(msg).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().none { node ->
                node.config.toString().contains(msg)
            }
        }
    }

    /** The Talk screen is the app's front door: brand, input and mic control present. */
    @Test
    fun talkScreenLoads() {
        compose.onNodeWithText("SkyDive").assertIsDisplayed()
        compose.onNodeWithText("Ask anything — or just speak…").assertExists()
        compose.onNodeWithContentDescription("Start listening").assertExists()
        compose.onNodeWithContentDescription("Send").assertExists()
    }

    /** Every bottom-nav destination opens and renders its marker. */
    @Test
    fun bottomNavWalksAllTabs() {
        compose.onNodeWithText("Log").performClick()
        compose.onNodeWithText("Activity Log").assertIsDisplayed()

        compose.onNodeWithText("Themes").performClick()
        compose.onNodeWithText("Cyberpunk Neon").assertIsDisplayed()

        compose.onNodeWithText("Settings").performClick()
        assertVisible("Hands-free listening")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Result box"))
        compose.onNodeWithText("Result box").assertExists()

        compose.onNodeWithText("Talk").performClick()
        compose.onNodeWithText("SkyDive").assertIsDisplayed()
    }

    /** Typed input becomes a user message in the transcript (the engine's front door). */
    @Test
    fun submitTextShowsUserMessage() {
        typeAndSend("hello skydive smoke")
        assertVisible("hello skydive smoke")
    }

    /** The same submission must land in the activity log. */
    @Test
    fun submissionAppearsInLog() {
        typeAndSend("ping-smoke-42")
        assertVisible("ping-smoke-42")

        compose.onNodeWithText("Log").performClick()
        compose.onNodeWithText("ping-smoke-42", substring = true).assertExists()
    }

    /** Settings switches must render on a fresh install (no crash on missing keys). */
    @Test
    fun freshInstallShowsSettingsRows() {
        compose.onNodeWithText("Settings").performClick()
        assertVisible("Speak replies")
        assertVisible("Start after reboot")
    }
}
