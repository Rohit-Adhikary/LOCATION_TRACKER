package com.pathtrace.tracker.data.supabase

import com.pathtrace.tracker.BuildConfig
import com.pathtrace.tracker.data.SupabaseSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class SupabaseAuthResult {
    data class Authenticated(val session: SupabaseSession) : SupabaseAuthResult()
    data class EmailConfirmationRequired(val email: String) : SupabaseAuthResult()
    data class Error(val message: String) : SupabaseAuthResult()
}

data class CloudRollupSummary(
    val computedOn: String,
    val generatedAt: String,
    val trips: Int,
    val totalDistanceMeters: Double,
    val totalMovingMs: Long,
    val totalStoppedMs: Long,
    val avgMovingSpeedMps: Float,
    val maxSpeedMps: Float,
    val totalPoints: Int,
    val totalCachedHits: Int,
    val topPlaceName: String?
)

class SupabaseClient(
    private val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val isConfigured: Boolean
        get() = baseUrl.startsWith("https://") && publishableKey.isNotBlank()

    suspend fun signUp(email: String, password: String): SupabaseAuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext SupabaseAuthResult.Error("Supabase credentials missing from build.")
        val payload = JSONObject().put("email", email.trim()).put("password", password)
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/signup")
            .header("apikey", publishableKey)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        executeAuthRequest(req, email.trim(), allowNoSession = true)
    }

    suspend fun signIn(email: String, password: String): SupabaseAuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext SupabaseAuthResult.Error("Supabase credentials missing from build.")
        val payload = JSONObject().put("email", email.trim()).put("password", password)
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=password")
            .header("apikey", publishableKey)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        executeAuthRequest(req, email.trim(), allowNoSession = false)
    }

    suspend fun refreshSession(refreshToken: String): SupabaseAuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext SupabaseAuthResult.Error("Supabase credentials missing from build.")
        val payload = JSONObject().put("refresh_token", refreshToken)
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
            .header("apikey", publishableKey)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        executeAuthRequest(req, "", allowNoSession = false)
    }

    suspend fun signOut(accessToken: String) = withContext(Dispatchers.IO) {
        if (!isConfigured || accessToken.isBlank()) return@withContext
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/logout")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $accessToken")
            .post("{}".toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    private fun executeAuthRequest(
        req: Request,
        fallbackEmail: String,
        allowNoSession: Boolean
    ): SupabaseAuthResult {
        return try {
            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = parseSupabaseError(body, "Auth failed (HTTP ${response.code})")
                    return SupabaseAuthResult.Error(msg)
                }
                val json = JSONObject(body)
                val accessToken = json.optString("access_token")
                val refreshToken = json.optString("refresh_token")
                val userObj = json.optJSONObject("user")
                val userId = userObj?.optString("id").orEmpty()
                val email = userObj?.optString("email").orEmpty().ifBlank { fallbackEmail }

                if (accessToken.isBlank() || userId.isBlank()) {
                    return if (allowNoSession) {
                        SupabaseAuthResult.EmailConfirmationRequired(email)
                    } else {
                        SupabaseAuthResult.Error("Supabase returned an empty session.")
                    }
                }
                val expiresIn = json.optLong("expires_in", 3600L)
                val expiresAt = (System.currentTimeMillis() / 1000L) + expiresIn
                SupabaseAuthResult.Authenticated(
                    SupabaseSession(
                        accessToken = accessToken,
                        refreshToken = refreshToken,
                        expiresAtEpochSec = expiresAt,
                        userId = userId,
                        email = email
                    )
                )
            }
        } catch (e: IOException) {
            SupabaseAuthResult.Error("Network error: ${e.localizedMessage ?: "offline"}")
        } catch (e: Exception) {
            SupabaseAuthResult.Error(e.localizedMessage ?: "Unexpected auth error")
        }
    }

    suspend fun upsertRows(
        table: String,
        accessToken: String,
        rows: JSONArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (rows.length() == 0) return@withContext Result.success(Unit)

        val req = Request.Builder()
            .url("$baseUrl/rest/v1/$table?on_conflict=id")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $accessToken")
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(rows.toString().toRequestBody(jsonMedia))
            .build()

        runCatching {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    throw IOException(parseSupabaseError(body, "Upload to $table failed (HTTP ${response.code})"))
                }
            }
        }
    }

    suspend fun fetchRows(
        table: String,
        accessToken: String,
        orderBy: String,
        limit: Int = 1000,
        offset: Int = 0
    ): Result<JSONArray> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/$table?select=*&order=$orderBy&limit=$limit&offset=$offset")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(parseSupabaseError(body, "Fetch from $table failed (HTTP ${response.code})"))
                }
                JSONArray(body)
            }
        }
    }

    suspend fun fetchCloudAnalytics(
        accessToken: String,
        days: Int = 30,
        endpointUrl: String = "https://pathtrace-analytics.vercel.app/api/analytics"
    ): Result<CloudRollupSummary> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$endpointUrl?days=$days")
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(parseSupabaseError(body, "Cloud analytics HTTP ${response.code}"))
                }
                val json = JSONObject(body)
                val all = json.getJSONObject("allTime")
                val topArr = json.optJSONArray("topPlaces")
                val topName = if (topArr != null && topArr.length() > 0) {
                    topArr.getJSONObject(0).optString("name").takeIf { it.isNotBlank() }
                } else null
                CloudRollupSummary(
                    computedOn = json.optString("computedOn", "vercel"),
                    generatedAt = json.optString("generatedAt"),
                    trips = all.optInt("trips"),
                    totalDistanceMeters = all.optDouble("totalDistanceMeters", 0.0),
                    totalMovingMs = all.optLong("totalMovingMs", 0L),
                    totalStoppedMs = all.optLong("totalStoppedMs", 0L),
                    avgMovingSpeedMps = all.optDouble("avgMovingSpeedMps", 0.0).toFloat(),
                    maxSpeedMps = all.optDouble("maxSpeedMps", 0.0).toFloat(),
                    totalPoints = all.optInt("totalPoints"),
                    totalCachedHits = all.optInt("totalCachedHits"),
                    topPlaceName = topName
                )
            }
        }
    }

    private fun parseSupabaseError(body: String, fallback: String): String {
        return runCatching {
            val obj = JSONObject(body)
            obj.optString("msg")
                .ifBlank { obj.optString("message") }
                .ifBlank { obj.optString("error_description") }
                .ifBlank { obj.optString("error") }
                .ifBlank { fallback }
        }.getOrDefault(fallback)
    }
}
