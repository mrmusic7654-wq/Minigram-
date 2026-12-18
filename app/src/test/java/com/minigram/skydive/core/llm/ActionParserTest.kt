package com.minigram.skydive.core.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for the reply/actions contract — the model's only output format. */
class ActionParserTest {

    @Test
    fun replyOnly_hasNoActions() {
        val p = ActionParser.parse("Sure — it's 3 pm.")
        assertEquals("Sure — it's 3 pm.", p.reply)
        assertTrue(p.actions.isEmpty())
    }

    @Test
    fun replyPlusFencedActions() {
        val raw = "Opening settings now.\n\n```actions\n[{\"type\":\"tap\",\"ref\":12}]\n```"
        val p = ActionParser.parse(raw)
        assertEquals("Opening settings now.", p.reply)
        assertEquals(1, p.actions.size)
        assertEquals("tap", p.actions[0].type)
        assertEquals(12, p.actions[0].ref)
    }

    @Test
    fun multipleActionsInOneBlock() {
        val raw = "Done.\n```actions\n[{" +
            "\"type\":\"tap\",\"ref\":3},{\"type\":\"wait\",\"ms\":500},{\"type\":\"done\"}]```"
        val p = ActionParser.parse(raw)
        assertEquals(3, p.actions.size)
        assertEquals(500L, p.actions[1].ms)
    }

    @Test
    fun cleanReply_stripsEverythingAfterFence() {
        val raw = "Hi there.\n```actions\n[]\n```"
        assertEquals("Hi there.", ActionParser.cleanReply(raw))
        assertEquals("No fence here.", ActionParser.cleanReply("No fence here."))
    }

    @Test
    fun malformedFence_neverThrows() {
        val p = ActionParser.parse("Look:\n```actions\n[oops, not json")
        assertTrue(p.actions.isEmpty())
        assertEquals("Look:", p.reply)
    }

    @Test
    fun riskyAndConfirmFlags() {
        val p = ActionParser.parse(
            "x\n```actions\n[{\"type\":\"tap\",\"ref\":1}," +
                "{\"type\":\"type_text\",\"text\":\"hi\"}," +
                "{\"type\":\"tap\",\"ref\":2,\"confirm\":true}]```"
        )
        assertFalse(p.actions[0].isRisky)
        assertTrue(p.actions[1].isRisky)   // type_text always asks
        assertTrue(p.actions[2].isRisky)   // model flagged confirm
    }

    @Test
    fun labelsAreHumanReadable() {
        val tap = AgentAction(type = "tap", ref = 7)
        assertEquals("tap @7", tap.label())
        val wait = AgentAction(type = "wait", ms = 600)
        assertEquals("wait 600 ms", wait.label())
    }

    @Test
    fun stripForSpeech_removesMarkdown() {
        val md = "# Title\nOpen **Settings** and go to [Wi-Fi](https://example.com).\n- tap done"
        val plain = ActionParser.stripForSpeech(md)
        assertFalse(plain.contains("#"))
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("http"))
        assertTrue(plain.contains("Settings"))
        assertTrue(plain.contains("Wi-Fi"))
    }

    @Test
    fun stripForSpeech_keepsPlainPunctuation() {
        val s = "It's 3:45 pm — batteries at 82%, ok?"
        assertEquals(s, ActionParser.stripForSpeech(s))
    }

    @Test
    fun multipleFences_chainAllActions() {
        val raw = "Opening Wi-Fi.\n```actions\n[{\"type\":\"open_app\",\"package\":\"com.android.settings\"}]\n```\n" +
            "Then toggling.\n```actions\n[{\"type\":\"tap\",\"ref\":4},{\"type\":\"scroll\",\"direction\":\"down\"}]\n```"
        val p = ActionParser.parse(raw)
        assertEquals(3, p.actions.size)
        assertEquals("open_app", p.actions[0].type)
        assertEquals("tap", p.actions[1].type)
        assertEquals("scroll", p.actions[2].type)
        assertEquals("Opening Wi-Fi.", p.reply)
    }

    @Test
    fun bareJsonArray_withoutFenceStillParses() {
        val raw = "Opening settings now. [{\"type\":\"open_app\",\"package\":\"com.android.settings\"}]"
        val p = ActionParser.parse(raw)
        assertEquals(1, p.actions.size)
        assertEquals("open_app", p.actions[0].type)
        assertEquals("Opening settings now.", p.reply)
    }

    @Test
    fun cleanReply_stripsBareArrayFromSpokenText() {
        val raw = "Done. [{\"type\":\"wait\",\"ms\":300}]"
        assertEquals("Done.", ActionParser.cleanReply(raw))
    }
}
