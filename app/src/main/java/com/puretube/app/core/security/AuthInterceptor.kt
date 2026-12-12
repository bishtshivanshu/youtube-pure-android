package com.puretube.app.core.security

import okhttp3.Interceptor
import okhttp3.Response
import java.security.MessageDigest

/**
 * Hardened network interceptor:
 * 1. Automatically attaches Google session cookies and SAPISIDHASH Authorization for InnerTube requests.
 * 2. Injects custom YouTube API key if configured.
 * 3. Strips privacy-invasive tracking headers.
 */
class AuthInterceptor(
    private val secureStorage: SecureStorageManager
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val requestBuilder = originalRequest.newBuilder()

        // Strip non-essential tracking headers
        requestBuilder.removeHeader("X-Client-Data")
        requestBuilder.removeHeader("X-Device-Id")

        // Add standard secure user-agent
        requestBuilder.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")

        // 1. Google Session Cookies & SAPISIDHASH Authorization for InnerTube
        val authCookies = secureStorage.getAuthCookies()
        if (!authCookies.isNullOrBlank() && originalRequest.url.host.contains("youtube.com")) {
            requestBuilder.header("Cookie", authCookies)
            requestBuilder.header("Origin", "https://www.youtube.com")
            requestBuilder.header("Referer", "https://www.youtube.com/")

            val sapisid = extractCookieValue(authCookies, "SAPISID")
                ?: extractCookieValue(authCookies, "__Secure-3PAPISID")
                ?: extractCookieValue(authCookies, "__Secure-1PAPISID")

            if (sapisid != null && originalRequest.header("Authorization") == null) {
                val timestamp = System.currentTimeMillis() / 1000
                val hash = sha1("${timestamp} ${sapisid} https://www.youtube.com")
                requestBuilder.header("Authorization", "SAPISIDHASH ${timestamp}_${hash}")
                requestBuilder.header("X-Origin", "https://www.youtube.com")
            }
        }

        // 2. Fallback OAuth Bearer Token (if present from Credential Manager)
        val token = secureStorage.getAccessToken()
        if (token != null && !token.startsWith("sec_local_token_") && !token.startsWith("google_web_session_") && originalRequest.header("Authorization") == null) {
            requestBuilder.header("Authorization", "Bearer $token")
        }

        // 3. Optional YouTube API Key
        val customKey = secureStorage.getCustomApiKey()
        if (customKey != null && originalRequest.url.host.contains("googleapis.com")) {
            val url = originalRequest.url.newBuilder()
                .addQueryParameter("key", customKey)
                .build()
            requestBuilder.url(url)
        }

        return chain.proceed(requestBuilder.build())
    }

    private fun extractCookieValue(cookieHeader: String, name: String): String? {
        val regex = Regex("""(?:^|;\s*)${Regex.escape(name)}=([^;]*)""")
        return regex.find(cookieHeader)?.groupValues?.get(1)?.trim()
    }

    private fun sha1(input: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
