package com.minigram.skydive

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.minigram.skydive.core.agent.AgentEngine
import org.junit.Assert.assertTrue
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
        val field = compose.onNode(hasSetTextAction())
        // Focus explicitly first — racing the IME's focus grab swallows injections.
        field.performClick()
        field.performTextInput(msg)
        val landed = runCatching {
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText(msg).fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess
        if (!landed) {
            // IME race retry: inject once more into the now-focused field.
            field.performTextInput(msg)
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText(msg).fetchSemanticsNodes().isNotEmpty()
            }
        }
        val send = compose.onNodeWithContentDescription("Send")
        // Direct semantics OnClick — immune to touch-dispatch/IME window quirks.
        val enabledState = runCatching { send.assertIsEnabled(); "enabled" }
            .getOrElse { "DISABLED: ${it.message?.take(120)}" }
        val fireSend = { send.performSemanticsAction(SemanticsActions.OnClick) }
        fireSend()
        val sendClicked = runCatching {
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().none { node ->
                    node.config.toString().contains(msg)
                }
            }
        }.isSuccess
        if (!sendClicked) {
            fireSend()
            val retried = runCatching {
                compose.waitUntil(5_000) {
                    compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().none { node ->
                        node.config.toString().contains(msg)
                    }
                }
            }.isSuccess
            if (!retried) {
                val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().config.toString().take(300)
                throw AssertionError(
                    "send never emptied the composer ($enabledState; field=$field, " +
                        "engine=${AgentEngine.state.value.messages.map { it.text.take(30) }}, " +
                        "phase=${AgentEngine.state.value.phase})",
                )
            }
        }
        // Engine checkpoint: the singleton must have the utterance before we blame the UI.
        val deadline = System.currentTimeMillis() + 4_000
        while (System.currentTimeMillis() < deadline &&
            AgentEngine.state.value.messages.none { it.text == msg }
        ) {
            Thread.sleep(100)
        }
        val have = AgentEngine.state.value.messages.map { it.text.take(60) }
        assertTrue(
            "engine never received '$msg' (phase=${AgentEngine.state.value.phase}, msgs=$have)",
            AgentEngine.state.value.messages.any { it.text == msg },
        )
    }

    /**
     * The message must be COMPOSED and VISIBLE. Found tree-wide (not scoped to a scroll
     * container) so the transcript's auto-scroll animation can't race the search, then
     * scrolled into view on the node itself.
     */
    private fun assertInTranscript(text: String) {
        val composed = runCatching {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess
        if (!composed) {
            val root = try {
                compose.onRoot().fetchSemanticsNode().config.toString().take(700)
            } catch (e: Throwable) {
                "root unavailable: $e"
            }
            throw AssertionError(
                "'$text' never composed in the UI though the engine has it " +
                    "(phase=${AgentEngine.state.value.phase}, root=$root)",
            )
        }
        // Visibility via bounds: performScrollTo on LazyList items races the transcript's
        // auto-scroll animation (ScrollTo action intermittently unavailable) — poll the
        // node's rect against the root until the animation settles instead.
        val deadline = System.currentTimeMillis() + 3_000
        var last = ""
        while (System.currentTimeMillis() < deadline) {
            val node = compose.onAllNodesWithText(text).onFirst().fetchSemanticsNode()
            val msgBounds = node.boundsInRoot
            val rootBounds = compose.onRoot().fetchSemanticsNode().boundsInRoot
            last = "msg=$msgBounds root=$rootBounds"
            val fullyOnScreen =
                msgBounds.left >= rootBounds.left && msgBounds.top >= rootBounds.top &&
                    msgBounds.right <= rootBounds.right && msgBounds.bottom <= rootBounds.bottom
            if (fullyOnScreen) return
            Thread.sleep(150)
        }
        throw AssertionError("'$text' composed but never fully on screen ($last)")
    }

    /** The Talk screen is the app's front door: brand, input and mic control present. */
    /**
     * Kill-switch (DeskDive/OpenDive "stop"): typed "stop" with nothing running must be
     * acknowledged locally — never an LLM round-trip — and must not add a chat message.
     */
    @Test
    fun stopWordWhenIdleAcksLocally() {
        AgentEngine.stopAll() // clear any turn a previous test left mid-flight
        compose.waitUntil(4_000) {
            val ph = AgentEngine.state.value.phase
            ph == AgentEngine.Phase.IDLE || ph == AgentEngine.Phase.LISTENING
        }
        val before = AgentEngine.state.value.messages.size
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        field.performTextInput("stop")
        compose.waitUntil(3_000) {
            compose.onAllNodesWithText("stop").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Send")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Nothing is running.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithText("Nothing is running.").onFirst().assertIsDisplayed()
        assertTrue(
            "kill-switch must not create a chat message",
            AgentEngine.state.value.messages.size == before,
        )
        AgentEngine.clearNotice()
    }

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
        assertInTranscript("hello skydive smoke")
    }

    /** The same submission must land in the activity log. */
    @Test
    fun submissionAppearsInLog() {
        typeAndSend("ping-smoke-42")
        assertInTranscript("ping-smoke-42")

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
