package com.minigram.skydive.core.settings

/** An explicitly saved empty slot stays empty; never inherit a different provider's key. */
internal object ProviderKeySelection {
    fun incoming(saved: String?, isGroq: Boolean, groqKey: String): String =
        saved ?: if (isGroq) groqKey else ""
}
