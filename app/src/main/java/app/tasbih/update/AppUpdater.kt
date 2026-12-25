package app.tasbih.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.os.Build
import app.tasbih.TasbihApp
import app.tasbih.cloud.CloudSync
import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Сборка на сервере: то, что отдаёт GET /app/latest. */
data class Release(
    val versionCode: Long,
    val versionName: String,
    val url: String,
    val sha256: String,
    val size: Long,
    val notes: String,
) {
    companion object {
        fun parse(json: JSONObject) = Release(
            versionCode = json.getLong("versionCode"),
            versionName = json.getString("versionName"),
            url = json.getString("url"),
            sha256 = json.getString("sha256").lowercase(),
            size = json.getLong("size"),
            notes = json.optString("notes", ""),
        )
    }
}

sealed interface UpdateState {
    data object None : UpdateState
    data object Checking : UpdateState
    data class Available(val release: Release) : UpdateState
    /** [done] из [Release.size] байт. */
    data class Downloading(val release: Release, val done: Long) : UpdateState
    data class Ready(val release: Release, val file: File) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class Failed(val release: Release?, val message: String) : UpdateState
}

/**
 * Автообновление: раз в [CHECK_EVERY_MS] спрашивает сервер о новой версии, по Wi-Fi сразу скачивает,
 * ставит по нажатию через PackageInstaller (Android спросит подтверждение). Сборку проверяет по SHA-256.
 */
class AppUpdater(
    private val context: Context,
    private val scope: CoroutineScope,
    private val log: DiagnosticLog,
    private val server: String = CloudSync.SERVER,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val dir get() = File(context.filesDir, "updates")
    private var job: Job? = null

    val installedVersion: Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(0L)

    val installedName: String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"

    fun start() {
        // Старые сборки, уже установленные или устаревшие, не держим.
        dir.listFiles()?.forEach { f -> if (versionOf(f) <= installedVersion) f.delete() }
        scope.launch {
            while (isActive) {
                val last = prefs.getLong(KEY_CHECKED, 0L)
                val wait = last + CHECK_EVERY_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                check(manual = false)
                job?.join()
                // Не дошли до сервера (нет сети, не нашёлся адрес) — повторить скоро, а не через 6 ч.
                if (prefs.getLong(KEY_CHECKED, 0L) < System.currentTimeMillis() - RETRY_MS) delay(RETRY_MS)
            }
        }
    }

    /** Проверить сейчас. [manual] — нажатием: тогда скачивать и по мобильной сети. */
    fun check(manual: Boolean) {
        if (job?.isActive == true) return
        job = scope.launch {
            val before = _state.value
            if (manual) _state.value = UpdateState.Checking
            val release = runCatching { fetchLatest() }.getOrElse { e ->
                log.warn(LogSource.APP, "Обновление: не удалось проверить: ${e.javaClass.simpleName}: ${e.message}")
                _state.value = if (manual) UpdateState.Failed(null, e.message ?: e.javaClass.simpleName) else before
                return@launch
            }
            prefs.edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply()
            if (release == null || release.versionCode <= installedVersion) {
                _state.value = UpdateState.None
                if (manual) log.info(LogSource.APP, "Обновление: новее $installedName нет")
                return@launch
            }
            log.info(LogSource.APP, "Обновление: есть ${release.versionName} (${release.versionCode}), стоит $installedName")
            val file = apkFile(release)
            if (file.exists() && file.length() == release.size) {
                _state.value = UpdateState.Ready(release, file)
                return@launch
            }
            _state.value = UpdateState.Available(release)
            if (manual || !isMetered()) download(release)
        }
    }

    /** Скачать (если ещё нет) и поставить. */
    fun update() {
        when (val s = _state.value) {
            is UpdateState.Ready -> install(s.release, s.file)
            is UpdateState.Available -> if (job?.isActive != true) job = scope.launch { download(s.release)?.let { install(s.release, it) } }
            is UpdateState.Failed -> check(manual = true)
            else -> Unit
        }
    }

    private suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        val conn = URL("$server/app/latest").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            when (conn.responseCode) {
                200 -> Release.parse(JSONObject(conn.inputStream.bufferedReader().readText()))
                404 -> null
                else -> throw java.io.IOException("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun download(release: Release): File? {
        val file = apkFile(release)
        val part = File(file.path + ".part")
        _state.value = UpdateState.Downloading(release, 0)
        log.info(LogSource.APP, "Обновление: скачиваю ${release.versionName}, ${release.size / 1024} КБ")
        return try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                dir.listFiles()?.forEach { if (it != part) it.delete() }
                val conn = URL(server + release.url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 60_000
                    if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var done = 0L
                    var shown = 0L
                    conn.inputStream.use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                done += n
                                if (done - shown > 256 * 1024) {
                                    shown = done
                                    _state.value = UpdateState.Downloading(release, done)
                                }
                            }
                        }
                    }
                    val sha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (done != release.size || sha != release.sha256) {
                        part.delete()
                        throw java.io.IOException("сборка повреждена ($done из ${release.size} байт)")
                    }
                    if (!part.renameTo(file)) throw java.io.IOException("не удалось сохранить")
                } finally {
                    conn.disconnect()
                }
            }
            log.info(LogSource.APP, "Обновление: ${release.versionName} скачана, SHA-256 совпала")
            _state.value = UpdateState.Ready(release, file)
            file
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            log.warn(LogSource.APP, "Обновление: не скачалось: ${e.message}")
            _state.value = UpdateState.Failed(release, e.message ?: e.javaClass.simpleName)
            null
        }
    }

    private fun install(release: Release, file: File) {
        log.info(LogSource.APP, "Обновление: ставлю ${release.versionName}")
        _state.value = UpdateState.Installing(release)
        scope.launch(Dispatchers.IO) {
            try {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(file.length())
                    // Если приложение уже ставило себя само, Android 12+ обновит без вопроса.
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("tasbih.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val intent = Intent(context, InstallResultReceiver::class.java)
                        .putExtra(EXTRA_VERSION, release.versionName)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
                }
            } catch (e: Exception) {
                log.warn(LogSource.APP, "Обновление: установка не началась: ${e.javaClass.simpleName}: ${e.message}")
                _state.value = UpdateState.Failed(release, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    internal fun onInstallResult(status: Int, message: String?, confirm: Intent?) {
        // Android может прислать ответ дважды: второй, когда установка уже не идёт, пропускаем.
        val release = (state.value as? UpdateState.Installing)?.release
        if (release == null && status != PackageInstaller.STATUS_SUCCESS) return
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                log.info(LogSource.APP, "Обновление: Android спрашивает подтверждение")
                confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> log.info(LogSource.APP, "Обновление: установлено")
            else -> {
                log.warn(LogSource.APP, "Обновление: не установлено, код $status: ${message ?: "—"}")
                val file = release?.let { apkFile(it) }?.takeIf { it.exists() }
                // «Отмена» в окне Android — не ошибка: сборка скачана, можно поставить позже.
                _state.value = if (status == PackageInstaller.STATUS_FAILURE_ABORTED && release != null && file != null) {
                    UpdateState.Ready(release, file)
                } else UpdateState.Failed(release, message ?: "код $status")
            }
        }
    }

    private fun apkFile(release: Release) = File(dir, "tasbih-${release.versionCode}.apk")

    private fun versionOf(f: File) = Regex("""tasbih-(\d+)\.apk""").find(f.name)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    private fun isMetered(): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    companion object {
        const val CHECK_EVERY_MS = 6 * 3600_000L
        const val RETRY_MS = 15 * 60_000L
        private const val KEY_CHECKED = "checked_at"
        internal const val EXTRA_VERSION = "version"
    }
}

/** Ответ PackageInstaller: спросить подтверждение у человека или показать ошибку. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? TasbihApp ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        @Suppress("DEPRECATION")
        val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_INTENT)
        app.updater.onInstallResult(status, message, confirm)
    }
}
