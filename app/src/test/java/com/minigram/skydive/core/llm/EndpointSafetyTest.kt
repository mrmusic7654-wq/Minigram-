package com.minigram.skydive.core.llm

import com.minigram.skydive.core.settings.AppSettings
import com.minigram.skydive.core.settings.Provider
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class EndpointSafetyTest {
    @Test fun permitsHttpsAndKeylessCustomHttp() {
        LlmClients.validateEndpoint(AppSettings(baseUrl = "https://example.com/v1", apiKey = "secret"))
        LlmClients.validateEndpoint(AppSettings(provider = Provider.CUSTOM, baseUrl = "http://192.168.1.5:11434/v1"))
    }

    @Test fun rejectsInsecureCredentialsAndAmbiguousUrls() {
        val invalid = listOf(
            AppSettings(baseUrl = "http://example.com/v1"),
            AppSettings(provider = Provider.CUSTOM, baseUrl = "http://example.com", apiKey = "secret"),
            AppSettings(baseUrl = "https://user:pass@example.com"),
            AppSettings(baseUrl = "https://example.com/v1?key=secret"),
            AppSettings(baseUrl = "https://example.com/v1#fragment"),
            AppSettings(baseUrl = "not a url"),
        )
        invalid.forEach { settings -> assertThrows(IOException::class.java) { LlmClients.validateEndpoint(settings) } }
    }
}
