package com.manikantlab.openweb.data

/** Pure validation/normalization for the user-configured OpenAI-compatible endpoint. */
object AiEndpoint {

    /**
     * Returns the HTTPS `chat/completions` URL for a user-supplied base endpoint, or null when the
     * endpoint is malformed, cleartext, carries credentials/query/fragment, or targets a local,
     * private or metadata host. Never follows redirects implicitly.
     */
    fun chatCompletionsUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '?' || it == '#' }) return null
        val base = trimmed.trimEnd('/')
        if (base.isEmpty()) return null
        val endpoint = when {
            base.contains("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
        return if (Security.isPublicHttpsUrl(endpoint)) endpoint else null
    }
}
