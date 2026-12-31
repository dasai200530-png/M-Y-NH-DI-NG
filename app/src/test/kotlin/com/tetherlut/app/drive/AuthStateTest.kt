package com.tetherlut.app.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthStateTest {
    @Test
    fun signedOutDoesNotRequestTokensSoSignOutStaysSignedOut() {
        val out = AuthState().afterSignIn().afterSignOut()
        assertFalse(out.mayRequestToken())
        assertEquals(out, out.afterNeedsSignIn())
    }

    @Test
    fun needsSignInFromSignedInBecomesReauthAndStopsTokens() {
        val s = AuthState().afterSignIn()
        assertTrue(s.mayRequestToken())
        val r = s.afterNeedsSignIn()
        assertEquals(AuthState(signedIn = false, needsReauth = true), r)
        assertFalse(r.mayRequestToken())
    }

    @Test
    fun signInClearsReauth() {
        assertEquals(AuthState(true, false), AuthState(false, true).afterSignIn())
    }
}
