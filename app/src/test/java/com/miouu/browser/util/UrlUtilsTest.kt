package com.miouu.browser.util

import com.miouu.browser.model.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun normalizeBookmarkUrl_prependsHttpsWhenMissing() {
        assertEquals("https://www.bilibili.com", UrlUtils.normalizeBookmarkUrl("www.bilibili.com"))
        assertEquals("https://example.com/path", UrlUtils.normalizeBookmarkUrl("example.com/path"))
        assertEquals("http://localhost:8080", UrlUtils.normalizeBookmarkUrl("http://localhost:8080"))
        assertEquals("https://google.com", UrlUtils.normalizeBookmarkUrl("https://google.com"))
    }

    @Test
    fun resolveInputToUrl_handlesUrlsDomainsAndKeywords() {
        assertEquals(
            "https://www.google.com",
            UrlUtils.resolveInputToUrl("https://www.google.com", SearchEngine.BING),
        )
        assertEquals(
            "https://bilibili.com",
            UrlUtils.resolveInputToUrl("bilibili.com", SearchEngine.GOOGLE),
        )
        assertEquals(
            "http://192.168.1.1:8080",
            UrlUtils.resolveInputToUrl("192.168.1.1:8080", SearchEngine.GOOGLE),
        )
        assertTrue(
            UrlUtils.isWebUrl("https://www.google.com")
        )
    }
}
