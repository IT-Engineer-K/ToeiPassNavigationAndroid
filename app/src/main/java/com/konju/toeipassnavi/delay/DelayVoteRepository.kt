package com.konju.toeipassnavi.delay

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.ceil

enum class DelayVoteStatus(val wireValue: String) {
    DELAY("delay"),
    NORMAL("normal")
}

data class DelayLineInfo(
    val delay: Int,
    val normal: Int
)

data class CachedDelayStatus(
    val fetchedAtMs: Long,
    val lines: Map<String, DelayLineInfo>
)

data class DelayStatusSnapshot(
    val configured: Boolean,
    val lines: Map<String, DelayLineInfo>,
    val fromCache: Boolean,
    val error: String? = null
)

sealed class DelayVoteSubmitResult {
    data class Success(
        val lineId: String,
        val status: DelayVoteStatus,
        val cooldownMinutes: Int
    ) : DelayVoteSubmitResult()

    data class RateLimited(val cooldownMinutes: Int) : DelayVoteSubmitResult()
    data class Error(val code: String) : DelayVoteSubmitResult()
}

data class DelayVoteHttpResponse(
    val statusCode: Int,
    val body: String
)

interface DelayVoteTransport {
    suspend fun getDelayStatus(url: String): DelayVoteHttpResponse
    suspend fun postDelayVote(url: String, jsonBody: String): DelayVoteHttpResponse
}

class HttpUrlConnectionDelayVoteTransport(
    private val timeoutMs: Int = DelayVoteCodec.DEFAULT_TIMEOUT_MS
) : DelayVoteTransport {

    override suspend fun getDelayStatus(url: String): DelayVoteHttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            useCaches = false
            setRequestProperty("Accept", "application/json")
        }
        return try {
            readResponse(conn)
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun postDelayVote(url: String, jsonBody: String): DelayVoteHttpResponse {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            useCaches = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setFixedLengthStreamingMode(bytes.size)
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            readResponse(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun readResponse(conn: HttpURLConnection): DelayVoteHttpResponse {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        return DelayVoteHttpResponse(statusCode = code, body = body)
    }
}

interface DelayVoteStorage {
    fun loadStatusCache(): CachedDelayStatus?
    fun saveStatusCache(entry: CachedDelayStatus)
    fun loadCooldowns(): Map<String, Long>
    fun saveCooldowns(cooldowns: Map<String, Long>)
}

class SharedPreferencesDelayVoteStorage(context: Context) : DelayVoteStorage {
    private val prefs: SharedPreferences? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadStatusCache(): CachedDelayStatus? {
        val raw = prefs?.getString(KEY_STATUS_CACHE, null) ?: return null
        return DelayVoteCodec.decodeStatusCache(raw)
    }

    override fun saveStatusCache(entry: CachedDelayStatus) {
        prefs?.edit { putString(KEY_STATUS_CACHE, DelayVoteCodec.encodeStatusCache(entry)) }
    }

    override fun loadCooldowns(): Map<String, Long> {
        val raw = prefs?.getString(KEY_COOLDOWNS, null) ?: return emptyMap()
        return DelayVoteCodec.decodeCooldowns(raw)
    }

    override fun saveCooldowns(cooldowns: Map<String, Long>) {
        prefs?.edit { putString(KEY_COOLDOWNS, DelayVoteCodec.encodeCooldowns(cooldowns)) }
    }

    companion object {
        private const val PREFS_NAME = "toei_delay_vote_prefs"
        private const val KEY_STATUS_CACHE = "delay_status_cache_v1"
        private const val KEY_COOLDOWNS = "delay_vote_cooldowns_v1"
    }
}

class InMemoryDelayVoteStorage(
    private var statusCache: CachedDelayStatus? = null,
    initialCooldowns: Map<String, Long> = emptyMap()
) : DelayVoteStorage {
    private var cooldowns: Map<String, Long> = initialCooldowns.toMap()

    override fun loadStatusCache(): CachedDelayStatus? = statusCache

    override fun saveStatusCache(entry: CachedDelayStatus) {
        statusCache = entry
    }

    override fun loadCooldowns(): Map<String, Long> = cooldowns

    override fun saveCooldowns(cooldowns: Map<String, Long>) {
        this.cooldowns = cooldowns.toMap()
    }
}

object DelayVoteCodec {
    const val STATUS_CACHE_TTL_MS = 4 * 60 * 1000L
    const val VOTE_COOLDOWN_MS = 30 * 60 * 1000L
    const val DEFAULT_TIMEOUT_MS = 4_000
    const val MIN_DELAY_THRESHOLD = 3
    const val TRANSFER_WALK_LINE_ID = "TRANSFER_WALK_LINE"

    // ToeiTraffic workers/delay-vote/src/allowed-lines.js (首都圏122路線) と同期
    val ALLOWED_LINE_IDS: Set<String> = setOf(
        "CHIBA_MONORAIL_1", "CHIBA_MONORAIL_2", "DISNEY_RESORT_LINE", "ENODEN_LINE",
        "HAKONE_CABLE", "HAKONE_TOZAN_RAIL", "HOKUSO_LINE",
        "JR_CHUO", "JR_HACHIKO", "JR_ITO", "JR_ITSUKAICHI", "JR_JOBAN", "JR_KAWAGOE",
        "JR_KEIHIN", "JR_KEIYO", "JR_MUSASHINO", "JR_NAMBU", "JR_NARITA", "JR_NEGISHI",
        "JR_OME", "JR_SAGAMI", "JR_SAIKYO", "JR_SOBU", "JR_SOTOBO", "JR_TAKASAKI",
        "JR_TOKAIDO", "JR_TSURUMI", "JR_UCHIBO", "JR_YAMANOTE", "JR_YOKOHAMA", "JR_YOKOSUKA",
        "KEIKYU_AIRPORT", "KEIKYU_DAISHI", "KEIKYU_KURIHAMA", "KEIKYU_MAIN", "KEIKYU_ZUSHI",
        "KEIO_BUS_LINE", "KEIO_DOBUTSUEN", "KEIO_INOKASHIRA", "KEIO_KEIBAJO",
        "KEIO_MAIN", "KEIO_SAGAMIHARA", "KEIO_TAKAO",
        "KEISEI_CHIBA", "KEISEI_CHIHARA", "KEISEI_HIGASHI_NARITA", "KEISEI_KANAMACHI",
        "KEISEI_MAIN", "KEISEI_MATSUDO", "KEISEI_NARITA_SKY", "KEISEI_OSHIAGE",
        "METRO_CHIYODA", "METRO_FUKUTOSHIN", "METRO_GINZA", "METRO_HANZOMON",
        "METRO_HIBIYA", "METRO_MARUNOUCHI", "METRO_MARUNOUCHI_BRANCH",
        "METRO_NAMBOKU", "METRO_TOZAI", "METRO_YURAKUCHO",
        "MINATOMIRAI_LINE", "MIR_TX", "NEW_SHUTTLE_LINE",
        "ODAKYU_ENOSHIMA", "ODAKYU_MAIN", "ODAKYU_TAMA",
        "RYUTETSU_LINE", "SAITAMA_RAILWAY_LINE", "SEASIDE_LINE_MAIN",
        "SEIBU_CHICHIBU", "SEIBU_HAIJIMA", "SEIBU_IKEBUKURO", "SEIBU_KOKUBUNJI",
        "SEIBU_SAYAMA", "SEIBU_SEIBUEN", "SEIBU_SHINJUKU", "SEIBU_TAMAGAWA",
        "SEIBU_TAMAKO", "SEIBU_TOSHIMA", "SEIBU_YAMAGUCHI", "SEIBU_YURAKUCHO",
        "SHIBAYAMA_LINE", "SHONAN_MONORAIL_LINE",
        "SOTETSU_IZUMINO", "SOTETSU_MAIN", "SOTETSU_SHIN_YOKOHAMA", "TAMA_MONORAIL_LINE",
        "TOBU_DAISHI", "TOBU_KAMEIDO", "TOBU_KIRYU", "TOBU_KOIZUMI", "TOBU_LINES",
        "TOBU_NIKKO", "TOBU_OGOSE", "TOBU_SANO", "TOBU_TOJO", "TOBU_URBAN_PARK", "TOBU_UTSUNOMIYA",
        "TOEI_ARAKAWA", "TOEI_ASAKUSA", "TOEI_BUS_MAIN", "TOEI_MITA",
        "TOEI_OEDO", "TOEI_SHINJUKU", "TOEI_TONERI",
        "TOKYO_MONORAIL_LINE",
        "TOKYU_DENENTOSHI", "TOKYU_IKEGAMI", "TOKYU_KODOMONOKUNI", "TOKYU_MEGURO",
        "TOKYU_OIMACHI", "TOKYU_SETAGAYA", "TOKYU_SHIN_YOKOHAMA", "TOKYU_TAMAGAWA", "TOKYU_TOYOKO",
        "TOYO_RAPID_LINE", "TWR_RINKAI", "YAMAMAN_LINE",
        "YOKOHAMA_BLUE", "YOKOHAMA_GREEN", "YURIKAMOME_LINE"
    )

    fun isLineSupported(lineId: String?): Boolean {
        val clean = lineId?.trim().orEmpty()
        return clean.isNotEmpty() && clean != TRANSFER_WALK_LINE_ID && clean in ALLOWED_LINE_IDS
    }

    private val HTTPS_URL_REGEX = Regex("^https://[a-zA-Z0-9.-]+(:\\d+)?(/\\S*)?$")
    private val LOCALHOST_URL_REGEX =
        Regex("^http://(localhost|127\\.0\\.0\\.1)(:\\d+)?(/\\S*)?$", RegexOption.IGNORE_CASE)

    fun sanitizeApiBaseUrl(rawUrl: String?): String {
        val trimmed = rawUrl.orEmpty().trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (HTTPS_URL_REGEX.matches(trimmed) || LOCALHOST_URL_REGEX.matches(trimmed)) {
            trimmed
        } else {
            ""
        }
    }

    fun normalizeLinesMap(rawLines: JSONObject?): Map<String, DelayLineInfo> {
        if (rawLines == null) return emptyMap()
        val result = LinkedHashMap<String, DelayLineInfo>()
        val keys = rawLines.keys()
        while (keys.hasNext()) {
            val lineId = keys.next().trim()
            if (lineId.isEmpty() || lineId == TRANSFER_WALK_LINE_ID) continue
            val counts = rawLines.optJSONObject(lineId) ?: continue
            val delay = counts.optInt("delay", 0).coerceAtLeast(0)
            val normal = counts.optInt("normal", 0).coerceAtLeast(0)
            if (delay >= MIN_DELAY_THRESHOLD && delay > normal) {
                result[lineId] = DelayLineInfo(delay = delay, normal = normal)
            }
        }
        return result
    }

    fun parseDelayStatusResponse(body: String): Map<String, DelayLineInfo> {
        if (body.isBlank()) return emptyMap()
        val root = JSONObject(body)
        return normalizeLinesMap(root.optJSONObject("lines"))
    }

    fun encodeStatusCache(entry: CachedDelayStatus): String {
        val linesObj = JSONObject()
        for ((lineId, info) in entry.lines) {
            linesObj.put(
                lineId,
                JSONObject()
                    .put("delay", info.delay)
                    .put("normal", info.normal)
            )
        }
        return JSONObject()
            .put("fetchedAt", entry.fetchedAtMs)
            .put("lines", linesObj)
            .toString()
    }

    fun decodeStatusCache(raw: String): CachedDelayStatus? {
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            if (!obj.has("fetchedAt")) return null
            val fetchedAt = obj.getLong("fetchedAt")
            val lines = normalizeLinesMap(obj.optJSONObject("lines"))
            CachedDelayStatus(fetchedAtMs = fetchedAt, lines = lines)
        } catch (_: Exception) {
            null
        }
    }

    fun encodeCooldowns(cooldowns: Map<String, Long>): String {
        val obj = JSONObject()
        for ((lineId, expiresAt) in cooldowns) {
            obj.put(lineId, expiresAt)
        }
        return obj.toString()
    }

    fun decodeCooldowns(raw: String): Map<String, Long> {
        if (raw.isBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optLong(key, 0L)
                if (value > 0L) {
                    result[key] = value
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

interface DelayVoteGateway {
    val isConfigured: Boolean
    fun getCachedStatusMap(): Map<String, DelayLineInfo>
    fun getDelayInfo(lineId: String): DelayLineInfo?
    fun getCooldownRemainingMinutes(lineId: String): Int
    fun getActiveCooldownMinutes(): Map<String, Int>
    suspend fun fetchDelayStatus(force: Boolean = false): DelayStatusSnapshot
    suspend fun submitVote(lineId: String, status: DelayVoteStatus): DelayVoteSubmitResult
}

/**
 * Cloudflare Workers 遅延投票 API と連携し、4分間の取得キャッシュと同一路線30分クールダウンを管理するリポジトリ。
 * API Base URL 未設定時は通信を行わず安全なフォールバック値を返す。
 */
class DelayVoteRepository(
    rawApiBaseUrl: String,
    private val storage: DelayVoteStorage,
    private val transport: DelayVoteTransport = HttpUrlConnectionDelayVoteTransport(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val statusTtlMs: Long = DelayVoteCodec.STATUS_CACHE_TTL_MS,
    private val cooldownMs: Long = DelayVoteCodec.VOTE_COOLDOWN_MS
) : DelayVoteGateway {

    constructor(context: Context, rawApiBaseUrl: String) : this(
        rawApiBaseUrl = rawApiBaseUrl,
        storage = SharedPreferencesDelayVoteStorage(context)
    )

    private val apiBaseUrl: String = DelayVoteCodec.sanitizeApiBaseUrl(rawApiBaseUrl)
    private val fetchMutex = Mutex()
    private val storageLock = Any()

    @Volatile
    private var inMemoryStatuses: Map<String, DelayLineInfo> = emptyMap()

    override val isConfigured: Boolean
        get() = apiBaseUrl.isNotEmpty()

    override fun getCachedStatusMap(): Map<String, DelayLineInfo> {
        if (!isConfigured) return emptyMap()
        val nowMs = clockMs()
        val fresh = getFreshCachedMap(nowMs)
        if (fresh != null) {
            inMemoryStatuses = fresh
            return fresh
        }
        return inMemoryStatuses
    }

    override fun getDelayInfo(lineId: String): DelayLineInfo? {
        if (!isConfigured || lineId.isBlank() || lineId == DelayVoteCodec.TRANSFER_WALK_LINE_ID) {
            return null
        }
        return getCachedStatusMap()[lineId]
    }

    override fun getCooldownRemainingMinutes(lineId: String): Int {
        if (lineId.isBlank()) return 0
        val nowMs = clockMs()
        val active = readAndPruneCooldowns(nowMs)
        val expiresAt = active[lineId] ?: return 0
        val remainingMs = expiresAt - nowMs
        return if (remainingMs > 0L) ceil(remainingMs / 60_000.0).toInt() else 0
    }

    override fun getActiveCooldownMinutes(): Map<String, Int> {
        if (!isConfigured) return emptyMap()
        val nowMs = clockMs()
        val active = readAndPruneCooldowns(nowMs)
        if (active.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Int>(active.size)
        for ((lineId, expiresAt) in active) {
            val remainingMs = expiresAt - nowMs
            if (remainingMs > 0L) {
                result[lineId] = ceil(remainingMs / 60_000.0).toInt()
            }
        }
        return result
    }

    override suspend fun fetchDelayStatus(force: Boolean): DelayStatusSnapshot {
        if (!isConfigured) {
            return DelayStatusSnapshot(configured = false, lines = emptyMap(), fromCache = false)
        }

        val nowInitial = clockMs()
        if (!force) {
            val fresh = getFreshCachedMap(nowInitial)
            if (fresh != null) {
                inMemoryStatuses = fresh
                return DelayStatusSnapshot(configured = true, lines = fresh, fromCache = true)
            }
        }

        return fetchMutex.withLock {
            val nowMs = clockMs()
            if (!force) {
                val fresh = getFreshCachedMap(nowMs)
                if (fresh != null) {
                    inMemoryStatuses = fresh
                    return@withLock DelayStatusSnapshot(configured = true, lines = fresh, fromCache = true)
                }
            }

            try {
                val response = withContext(ioDispatcher) {
                    transport.getDelayStatus("$apiBaseUrl/api/v1/delay-status")
                }
                if (response.statusCode !in 200..299) {
                    throw IOException("HTTP ${response.statusCode}")
                }
                val lines = DelayVoteCodec.parseDelayStatusResponse(response.body)
                inMemoryStatuses = lines
                synchronized(storageLock) {
                    storage.saveStatusCache(CachedDelayStatus(fetchedAtMs = nowMs, lines = lines))
                }
                DelayStatusSnapshot(configured = true, lines = lines, fromCache = false)
            } catch (e: Exception) {
                val stale = synchronized(storageLock) { storage.loadStatusCache() }
                val fallbackLines = stale?.lines ?: inMemoryStatuses
                DelayStatusSnapshot(
                    configured = true,
                    lines = fallbackLines,
                    fromCache = stale != null,
                    error = e.message ?: e::class.java.simpleName
                )
            }
        }
    }

    override suspend fun submitVote(lineId: String, status: DelayVoteStatus): DelayVoteSubmitResult {
        if (!isConfigured) {
            return DelayVoteSubmitResult.Error("not_configured")
        }
        val cleanLineId = lineId.trim()
        if (cleanLineId.isEmpty() || cleanLineId == DelayVoteCodec.TRANSFER_WALK_LINE_ID) {
            return DelayVoteSubmitResult.Error("invalid_line_id")
        }

        val nowMs = clockMs()
        val activeCooldowns = readAndPruneCooldowns(nowMs)
        val existingExpiry = activeCooldowns[cleanLineId]
        if (existingExpiry != null && existingExpiry > nowMs) {
            val remainingMinutes = ceil((existingExpiry - nowMs) / 60_000.0).toInt()
            return DelayVoteSubmitResult.RateLimited(remainingMinutes.coerceAtLeast(1))
        }

        val payloadJson = JSONObject()
            .put("lineId", cleanLineId)
            .put("status", status.wireValue)
            .toString()

        return try {
            val response = withContext(ioDispatcher) {
                transport.postDelayVote("$apiBaseUrl/api/v1/delay-vote", payloadJson)
            }
            val bodyJson = runCatching {
                if (response.body.isNotBlank()) JSONObject(response.body) else JSONObject()
            }.getOrElse { JSONObject() }

            if (response.statusCode == 429) {
                val retrySec = bodyJson.optLong("retryAfterSeconds", cooldownMs / 1000L)
                    .takeIf { it > 0L } ?: (cooldownMs / 1000L)
                recordCooldown(cleanLineId, nowMs, retrySec)
                return DelayVoteSubmitResult.RateLimited(ceil(retrySec / 60.0).toInt().coerceAtLeast(1))
            }

            if (response.statusCode !in 200..299 || !bodyJson.optBoolean("ok", false)) {
                val errCode = bodyJson.optString("error", "").ifBlank { "HTTP ${response.statusCode}" }
                return DelayVoteSubmitResult.Error(errCode)
            }

            val serverCooldownSec = bodyJson.optLong("cooldownSeconds", cooldownMs / 1000L)
                .takeIf { it > 0L } ?: (cooldownMs / 1000L)
            recordCooldown(cleanLineId, nowMs, serverCooldownSec)
            DelayVoteSubmitResult.Success(
                lineId = cleanLineId,
                status = status,
                cooldownMinutes = ceil(serverCooldownSec / 60.0).toInt().coerceAtLeast(1)
            )
        } catch (e: Exception) {
            DelayVoteSubmitResult.Error(e.message ?: e::class.java.simpleName)
        }
    }

    private fun getFreshCachedMap(nowMs: Long): Map<String, DelayLineInfo>? {
        val entry = synchronized(storageLock) { storage.loadStatusCache() } ?: return null
        val ageMs = nowMs - entry.fetchedAtMs
        return if (ageMs in 0 until statusTtlMs) entry.lines else null
    }

    private fun readAndPruneCooldowns(nowMs: Long): Map<String, Long> {
        synchronized(storageLock) {
            val raw = storage.loadCooldowns()
            if (raw.isEmpty()) return emptyMap()
            val cleaned = LinkedHashMap<String, Long>()
            var changed = false
            for ((key, expiresAt) in raw) {
                if (expiresAt > nowMs) {
                    cleaned[key] = expiresAt
                } else {
                    changed = true
                }
            }
            if (changed) {
                storage.saveCooldowns(cleaned)
            }
            return cleaned
        }
    }

    private fun recordCooldown(lineId: String, nowMs: Long, customCooldownSec: Long) {
        val durationMs = if (customCooldownSec > 0L) customCooldownSec * 1000L else cooldownMs
        synchronized(storageLock) {
            val current = storage.loadCooldowns()
            val updated = LinkedHashMap<String, Long>(current.size + 1)
            for ((key, expiresAt) in current) {
                if (expiresAt > nowMs) {
                    updated[key] = expiresAt
                }
            }
            updated[lineId] = nowMs + durationMs
            storage.saveCooldowns(updated)
        }
    }
}
