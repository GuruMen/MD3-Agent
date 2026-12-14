package dev.huecoder.md3agent.llm.auth

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class BrowserLoginTest {
    @Test fun singleUseStateAndPkce() {
        val a = BrowserLogin()
        val u = a.url()
        assertEquals("auth.openai.com", u.host)
        assertTrue(u.isHttps)
        assertEquals(a.redirect, u.queryParameter("redirect_uri"))
        val hash = MessageDigest.getInstance("SHA-256").digest(a.verifier.toByteArray())
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(hash), u.queryParameter("code_challenge"))
        assertFalse(u.toString().contains(a.verifier))
        val target = "/auth/callback?state=${u.queryParameter("state")}&code=demo"
        assertEquals("demo", a.parse(target))
        assertNull(BrowserLogin().parse(target))
        assertNull(a.parse("$target&code=other"))
        assertNull(a.parse("$target&state=other"))
        assertNull(a.parse("/wrong?state=bad&code=demo"))
        assertNull(a.parse("/auth/callback?code=demo"))
    }
}
