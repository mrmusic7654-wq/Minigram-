package com.minigram.skydive.core.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopWordsTest {
    @Test
    fun killPhrasesMatch() {
        assertTrue(StopWords.matches("stop"))
        assertTrue(StopWords.matches("Stop!"))
        assertTrue(StopWords.matches("  never mind. "))
        assertTrue(StopWords.matches("cancel"))
        assertTrue(StopWords.matches("That's enough."))
    }

    @Test
    fun ordinaryCommandsAreNotStops() {
        assertFalse(StopWords.matches("stop the music player"))
        assertFalse(StopWords.matches("stopwatch"))
        assertFalse(StopWords.matches("cancel my meeting tomorrow"))
        assertFalse(StopWords.matches(""))
        assertFalse(StopWords.matches("please stop by the store"))
    }
}
