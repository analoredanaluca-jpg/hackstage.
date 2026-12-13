package com.example.questsapp

import com.example.questsapp.bracelet.ContentSanitizer
import com.example.questsapp.bracelet.SanitizationResult
import com.example.questsapp.bracelet.SocialPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialLinkSanitizerTest {

    private fun accepted(input: String, platform: SocialPlatform? = null): String {
        val r = ContentSanitizer.sanitizeSocialLink(input, platform)
        assertTrue("Rejected '$input': $r", r is SanitizationResult.Accepted)
        return (r as SanitizationResult.Accepted).httpsUrl
    }

    private fun rejected(input: String, platform: SocialPlatform? = null) {
        val r = ContentSanitizer.sanitizeSocialLink(input, platform)
        assertTrue("Accepted '$input': $r", r is SanitizationResult.Rejected)
    }

    @Test fun instagramShareLinkWithParams() {
        assertEquals("https://www.instagram.com/casmin7_", accepted("https://www.instagram.com/casmin7_?avpt=MWZtMHJ4aXM0dW1qeA=="))
        assertEquals("https://www.instagram.com/casmin7_", accepted("https://instagram.com/casmin7_/?igsh=abc123&utm_source=qr"))
        assertEquals("https://www.instagram.com/casmin7_", accepted("instagram.com/casmin7_"))
        assertEquals("https://www.instagram.com/casmin7_", accepted("http://m.instagram.com/casmin7_#top"))
    }

    @Test fun usernames() {
        assertEquals("https://www.instagram.com/casmin7_", accepted("@casmin7_", SocialPlatform.INSTAGRAM))
        assertEquals("https://www.tiktok.com/@casmin", accepted("https://www.tiktok.com/@casmin?_t=8x&_r=1"))
        assertEquals("https://linktr.ee/casmin", accepted("https://linktr.ee/casmin"))
    }

    @Test fun rejectsOtherSitesAndBadInput() {
        rejected("https://evil.com/casmin7_")
        rejected("https://instagram.com.evil.com/x")
        rejected("https://www.instagram.com/")
        rejected("https://www.instagram.com/a%2Fb")
        rejected("https://www.instagram.com/reel/123")
        rejected("https://www.instagram.com/..")
        rejected("@a..b", SocialPlatform.INSTAGRAM)
        rejected("a".repeat(31), SocialPlatform.INSTAGRAM)
        rejected("javascript:alert(1)")
        rejected("casmin", null)
    }
}
