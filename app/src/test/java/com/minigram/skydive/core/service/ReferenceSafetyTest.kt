package com.minigram.skydive.core.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceSafetyTest {
    @Test fun requiresMatchingLabelAndPosition() {
        fun match(label: String?, x: Int, y: Int) =
            ReferenceSafety.matches("Send", label, 10, 20, 110, 120, x, y)
        assertTrue(match("Send", 50, 50))
        assertFalse(match("Delete", 50, 50))
        assertFalse(match(null, 50, 50))
        assertFalse(match("Send", 110, 50))
        assertFalse(match("Send", 50, 120))
    }

    @Test fun unlabeledControlsStillRequirePosition() {
        assertTrue(ReferenceSafety.matches("", "", 0, 0, 10, 10, 5, 5))
        assertFalse(ReferenceSafety.matches("", "", 0, 0, 10, 10, 15, 5))
    }

    @Test fun coordinatesMustBeFiniteAndNormalized() {
        assertTrue(ReferenceSafety.validCoordinate(0f))
        assertTrue(ReferenceSafety.validCoordinate(1f))
        assertFalse(ReferenceSafety.validCoordinate(-0.1f))
        assertFalse(ReferenceSafety.validCoordinate(1.1f))
        assertFalse(ReferenceSafety.validCoordinate(Float.NaN))
        assertFalse(ReferenceSafety.validCoordinate(Float.POSITIVE_INFINITY))
    }
}
