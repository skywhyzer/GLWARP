package com.glwarp.app.core

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.glwarp.app.model.VlessSubscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

object VlessSubscriptionFetcher {

    private val USER_AGENTS = listOf(
        "v2RayTun/3.12.0 (android)",
        "Happ/2.5.4/android",
        "sing-box/1.14.4",
        "v2rayNG/1.9.39"
    )

    suspend fun fetchSubscription(
        context: Context,
        url: String,
        existingId: String? = null,
        customName: String? = null
    ): Result<VlessSubscription> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!VlessUriParser.isHttpSubscriptionUrl(cleanUrl)) {
            return@withContext Result.failure(IllegalArgumentException("Укажите корректную ссылку https:// или http://"))
        }

        val subId = existingId ?: UUID.randomUUID().toString()
        val hwid = computeStableHwid(context)
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        var lastError: String? = null

        try {
            for (ua in USER_AGENTS) {
                val request = Request.Builder()
                    .url(cleanUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.8")
                    .header("X-HWID", hwid)
                    .header("X-Device-OS", "Android")
                    .header("X-Ver-OS", Build.VERSION.RELEASE ?: "14")
                    .header("X-Device-Model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                    .build()

                try {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = "HTTP ${response.code}"
                            return@use
                        }
                        val body = response.body?.string().orEmpty()
                        val nodes = VlessUriParser.parseSubscriptionPayload(body, subId)
                        if (nodes.isEmpty()) {
                            lastError = "Подписка не содержит VLESS-серверов"
                            return@use
                        }

                        val headerTitle = VlessUriParser.decodeHeaderTitle(
                            response.header("profile-title")
                                ?: response.header("x-profile-title")
                        )
                        val userInfo = VlessUriParser.parseUserInfoHeader(
                            response.header("subscription-userinfo")
                        )
                        val resolvedName = customName?.trim()?.takeIf { it.isNotEmpty() }
                            ?: headerTitle.takeIf { it.isNotEmpty() }
                            ?: VlessUriParser.fallbackSubscriptionNameFromUrl(cleanUrl)

                        return@withContext Result.success(
                            VlessSubscription(
                                id = subId,
                                name = resolvedName,
                                url = cleanUrl,
                                updatedAtMillis = System.currentTimeMillis(),
                                uploadBytes = userInfo?.uploadBytes ?: 0L,
                                downloadBytes = userInfo?.downloadBytes ?: 0L,
                                totalBytes = userInfo?.totalBytes ?: 0L,
                                expireSeconds = userInfo?.expireSeconds ?: 0L,
                                nodes = nodes
                            )
                        )
                    }
                } catch (e: Exception) {
                    lastError = e.message ?: e.javaClass.simpleName
                }
            }
        } finally {
            client.connectionPool.evictAll()
        }

        Result.failure(
            IllegalStateException(
                "Не удалось загрузить подписку (${lastError ?: "ошибка сети"}). " +
                    "Если панель заблокирована провайдером, включите WARP и повторите попытку."
            )
        )
    }

    private fun computeStableHwid(context: Context): String {
        val raw = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Exception) {
            null
        } ?: "${Build.MANUFACTURER}-${Build.MODEL}-${Build.BRAND}"
        val digest = MessageDigest.getInstance("SHA-256").digest("glwarp:$raw".toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }
}
