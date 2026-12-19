package com.minigram.skydive.core.settings

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the real encrypted-preferences repository, not just its selection helper. */
@RunWith(AndroidJUnit4::class)
class SettingsRepositoryInstrumentedTest {
    @Test
    fun providerSwitchDoesNotLeakKeysAndRestoresSavedSlots() {
        val repo = SettingsRepository.get(ApplicationProvider.getApplicationContext<Context>())
        val original = repo.current()
        fun select(provider: Provider) = repo.update {
            it.copy(provider = provider, baseUrl = provider.defaultBaseUrl, model = provider.defaultModel)
        }
        select(Provider.OPENAI)
        val oldOpenAi = repo.current().apiKey
        select(Provider.CUSTOM)
        val oldCustom = repo.current().apiKey
        try {
            repo.update { it.copy(apiKey = "") }
            select(Provider.OPENAI)
            repo.update { it.copy(apiKey = "openai-test-key") }
            select(Provider.CUSTOM)
            assertTrue("A cleared provider slot must not inherit another provider's key", repo.current().apiKey.isEmpty())
            repo.update { it.copy(apiKey = "custom-test-key") }
            select(Provider.OPENAI)
            assertEquals("openai-test-key", repo.current().apiKey)
            select(Provider.CUSTOM)
            assertEquals("custom-test-key", repo.current().apiKey)
        } finally {
            select(Provider.OPENAI)
            repo.update { it.copy(apiKey = oldOpenAi) }
            select(Provider.CUSTOM)
            repo.update { it.copy(apiKey = oldCustom) }
            // Restore the original provider and other settings after touching both slots.
            select(original.provider)
            repo.update { original }
        }
    }
}
