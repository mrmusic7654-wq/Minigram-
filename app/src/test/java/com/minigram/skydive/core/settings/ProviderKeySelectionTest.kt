package com.minigram.skydive.core.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderKeySelectionTest {
    @Test fun newProviderNeverInheritsPreviousKey() {
        assertEquals("", ProviderKeySelection.incoming(null, false, "groq-secret"))
        assertEquals("saved", ProviderKeySelection.incoming("saved", false, ""))
    }

    @Test fun groqFallbackDoesNotOverrideExplicitlyClearedSlot() {
        assertEquals("groq-secret", ProviderKeySelection.incoming(null, true, "groq-secret"))
        assertEquals("", ProviderKeySelection.incoming("", true, "groq-secret"))
    }
}
