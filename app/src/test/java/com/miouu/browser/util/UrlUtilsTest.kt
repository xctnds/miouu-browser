package com.miouu.browser.util

import com.miouu.browser.model.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun documentAndOriginHelpers_workOnPureJvm() {
        assertTrue(UrlUtils.isHttpOrHttpsUrl("https://www.nodeseek.com/post-1-1"))
        assertTrue(UrlUtils.isHttpOrHttpsUrl("HTTP://example.com"))
        assertFalse(UrlUtils.isHttpOrHttpsUrl("about:blank"))
        assertFalse(UrlUtils.isHttpOrHttpsUrl("javascript:void(0)"))

        assertEquals(
            "https://www.nodeseek.com/post-1-1",
            UrlUtils.stripFragment("https://www.nodeseek.com/post-1-1#reply-5"),
        )
        assertTrue(
            UrlUtils.isSameDocumentIgnoringFragment(
                "https://www.nodeseek.com/post-1-1#top",
                "https://www.nodeseek.com/post-1-1#reply-2",
            )
        )
        assertFalse(
            UrlUtils.isSameDocumentIgnoringFragment(
                "https://www.nodeseek.com/page?p=1",
                "https://www.nodeseek.com/page?p=2",
            )
        )
        assertFalse(
            UrlUtils.isSameDocumentIgnoringFragment(
                "https://www.nodeseek.com/",
                "https://www.nodeseek.com/post-1-1",
            )
        )

        assertTrue(
            UrlUtils.isSameOrigin(
                "https://www.nodeseek.com/",
                "https://WWW.NODESEEK.COM:443/post-123-1",
            )
        )
        assertFalse(
            UrlUtils.isSameOrigin(
                "http://www.nodeseek.com/",
                "https://www.nodeseek.com/",
            )
        )
        assertFalse(
            UrlUtils.isSameOrigin(
                "https://www.nodeseek.com/",
                "https://www.bilibili.com/",
            )
        )
    }
}
