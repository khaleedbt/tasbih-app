package app.tasbih.cloud

import app.tasbih.R
import android.content.res.Resources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Ошибка сервера: [code] — HTTP-код, 0 — нет связи. */
class CloudException(val code: Int, message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** Для журнала: что на самом деле случилось (класс и текст исходной ошибки). */
    val detail: String? get() = cause?.let { "${it.javaClass.simpleName}: ${it.message ?: "—"}" }
}

/**
 * HTTP-клиент Tasbih API. Без сторонних библиотек: HttpURLConnection и org.json.
 * [res] — тексты своих ошибок и язык для сервера (Accept-Language).
 */
class CloudApi(private val res: Resources, private val baseUrl: String, private val token: String? = null) {

    suspend fun register(username: String, password: String): JSONObject =
        call("POST", "/auth/register", JSONObject().put("username", username).put("password", password)) as JSONObject

    suspend fun login(username: String, password: String): JSONObject =
        call("POST", "/auth/login", JSONObject().put("username", username).put("password", password)) as JSONObject

    /** Вход без регистрации → токен и секрет для повторного входа. */
    suspend fun guest(): JSONObject = call("POST", "/auth/guest", null) as JSONObject

    /** Гостевому аккаунту — имя и пароль. */
    suspend fun claim(username: String, password: String): JSONObject =
        call("POST", "/auth/claim", JSONObject().put("username", username).put("password", password)) as JSONObject

    suspend fun sync(body: JSONObject): JSONObject = call("POST", "/sync", body) as JSONObject

    suspend fun putRingSettings(settings: JSONObject, updatedAt: Long): JSONObject =
        call("PUT", "/ring/settings", JSONObject().put("settings", settings).put("updatedAt", updatedAt)) as JSONObject

    suspend fun createShare(kind: String, itemId: String): JSONObject =
        call("POST", "/shares", JSONObject().put("kind", kind).put("itemId", itemId)) as JSONObject

    suspend fun openShare(code: String): JSONObject = call("GET", "/shares/$code", null) as JSONObject

    suspend fun importShare(token: String): JSONObject = call("POST", "/shares/$token/import", null) as JSONObject

    suspend fun weeklyStats(tz: String, weekStart: String?): JSONObject {
        val q = "tz=" + java.net.URLEncoder.encode(tz, "UTF-8") + (weekStart?.let { "&weekStart=$it" } ?: "")
        return call("GET", "/stats/weekly?$q", null) as JSONObject
    }

    /** Журнал диагностики: [gzipped] — текст в gzip. */
    suspend fun uploadLog(gzipped: ByteArray, device: String, appVersion: String, fromMs: Long, toMs: Long): JSONObject {
        val enc = { v: String -> java.net.URLEncoder.encode(v, "UTF-8") }
        val q = "device=${enc(device.take(100))}&appVersion=${enc(appVersion.take(32))}&fromMs=$fromMs&toMs=$toMs"
        return call("POST", "/diag/logs?$q", null, raw = gzipped, rawType = "application/gzip") as JSONObject
    }

    private suspend fun call(
        method: String, path: String, body: JSONObject?, raw: ByteArray? = null, rawType: String? = null,
    ): Any = withContext(Dispatchers.IO) {
        val conn = try {
            URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw CloudException(0, res.getString(R.string.err_bad_server_url))
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Accept-Language", res.configuration.locales[0].toLanguageTag())
            token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            if (raw != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", rawType ?: "application/octet-stream")
                conn.setFixedLengthStreamingMode(raw.size)
                conn.outputStream.use { it.write(raw) }
            } else if (body != null || method == "POST") {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write((body ?: JSONObject()).toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code >= 400) throw CloudException(code, errorText(code, text))
            when {
                text.isBlank() -> JSONObject()
                text.trimStart().startsWith("[") -> JSONArray(text)
                else -> JSONObject(text)
            }
        } catch (e: CloudException) {
            throw e
        } catch (e: IOException) {
            throw CloudException(0, res.getString(R.string.err_no_connection), e)
        } finally {
            conn.disconnect()
        }
    }

    private fun errorText(code: Int, body: String): String {
        val detail = runCatching { JSONObject(body).get("detail") }.getOrNull()
        val text = when (detail) {
            is String -> detail
            // Ошибки проверки полей FastAPI: [{loc, msg}, …].
            is JSONArray -> detail.objects().joinToString("; ") { it.optString("msg") }
            else -> null
        }
        return text?.takeIf { it.isNotBlank() } ?: when {
            // 429 от nginx (ограничение входа) и 5xx приходят без JSON.
            code == 429 -> res.getString(R.string.err_too_many)
            code in 502..504 -> res.getString(R.string.err_server_down)
            else -> res.getString(R.string.err_server_code, code)
        }
    }
}
