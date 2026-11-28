package com.scrobblestats.app

import android.content.Context
import com.scrobblestats.app.data.remote.LastFmException
import java.io.IOException

/** Turns exceptions into short, localized messages for the user. */
class ErrorMessages(private val context: Context) {
    fun of(t: Throwable): String = when (t) {
        is LastFmException -> when (t.code) {
            4 -> context.getString(R.string.err_auth, t.message.orEmpty())
            6 -> context.getString(R.string.err_user_not_found)
            10 -> context.getString(R.string.err_invalid_key)
            13 -> context.getString(R.string.err_signature)
            14 -> context.getString(R.string.err_token_not_authorized)
            26 -> context.getString(R.string.err_key_suspended)
            29 -> context.getString(R.string.err_rate_limit)
            -1 -> context.getString(R.string.err_invalid_response)
            else -> t.message ?: context.getString(R.string.err_generic)
        }
        is IOException -> context.getString(R.string.err_network)
        else -> t.message ?: context.getString(R.string.err_generic)
    }
}
