package com.scrobblestats.app

import com.scrobblestats.app.domain.Credentials
import org.junit.Assume.assumeTrue

/**
 * Live tests need a Last.fm account. Provide it via `lastfm.properties` in the project root
 * (user=… / apiKey=…, git-ignored) or the env vars LASTFM_USER / LASTFM_API_KEY.
 * Without credentials the live tests are skipped.
 */
object TestCreds {
    private val creds: Credentials? by lazy {
        val user = System.getProperty("lastfm.user") ?: System.getenv("LASTFM_USER")
        val key = System.getProperty("lastfm.apiKey") ?: System.getenv("LASTFM_API_KEY")
        if (user.isNullOrBlank() || key.isNullOrBlank()) null else Credentials(user, key)
    }

    fun require(): Credentials {
        assumeTrue("Keine Last.fm-Testzugangsdaten (lastfm.properties) – Live-Test übersprungen", creds != null)
        return creds!!
    }
}
