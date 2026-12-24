package app.tasbih.cloud

import app.tasbih.R
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.withTransaction
import app.tasbih.data.AppDatabase
import app.tasbih.data.SessionStatus
import app.tasbih.data.SyncChangeEntity
import app.tasbih.diag.DiagnosticLog
import app.tasbih.diag.LogSource
import app.tasbih.memorize.remote.MemorizeMerge
import app.tasbih.memorize.remote.toDto
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Аккаунт на сервере. [cursor] = null — первая синхронизация ещё не прошла. */
data class CloudAccount(
    val server: String = CloudSync.SERVER,
    val username: String? = null,
    val token: String? = null,
    val cursor: Long? = null,
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
    /** Вход без регистрации: имя и секрет придумал сервер, секрет хранится только здесь. */
    val guest: Boolean = false,
) {
    val loggedIn get() = token != null
}

private val Context.cloudStore by preferencesDataStore(name = "cloud")

/**
 * Синхронизация с сервером: отправить изменения с телефона, забрать новое.
 * Правило то же, что на сервере: побеждает более позднее updatedAt.
 * Открытое занятие на телефоне с сервера никогда не перезаписывается.
 */
class CloudSync(
    private val context: Context,
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val log: DiagnosticLog,
    /** Настройки кольца для сохранения на сервере; null — кольцо ещё не прочитано. */
    private val ringSettings: () -> JSONObject?,
) {
    private fun api(server: String, token: String? = null) = CloudApi(context.resources, server, token)
    private fun str(id: Int) = context.getString(id)

    private object Keys {
        val username = stringPreferencesKey("username")
        val token = stringPreferencesKey("token")
        val cursor = longPreferencesKey("cursor")
        val lastSyncAt = longPreferencesKey("last_sync_at")
        val lastError = stringPreferencesKey("last_error")
        val ringHash = stringPreferencesKey("ring_settings_hash")
        val guestSecret = stringPreferencesKey("guest_secret")
        /** Журнал на сервере: когда отправляли и время последней отправленной строки. */
        val logSentAt = longPreferencesKey("log_sent_at")
        val logSentTo = longPreferencesKey("log_sent_to")
    }

    private val store = context.applicationContext.cloudStore
    private val dao = db.cloud()
    private val mutex = Mutex()

    val account: StateFlow<CloudAccount> = store.data.map { p ->
        CloudAccount(
            SERVER, p[Keys.username], p[Keys.token], p[Keys.cursor], p[Keys.lastSyncAt], p[Keys.lastError],
            guest = p[Keys.guestSecret] != null,
        )
    }.stateIn(scope, SharingStarted.Eagerly, CloudAccount())

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /** Будит цикл синхронизации; значение — причина (для журнала). */
    private val wake = Channel<String>(Channel.CONFLATED)

    /**
     * Попросить синхронизацию (приложение открыто, появилась сеть). Выполнится, если есть что отправить,
     * прошлая не удалась или с последней прошло больше [FRESH_MS].
     */
    fun requestSync(reason: String) {
        wake.trySend(reason)
    }

    /**
     * Один цикл на всё: синхронизация при запуске, через минуту после изменений, при открытии приложения
     * и при появлении сети. После ошибки — повтор через 15 с, минуту, затем раз в 5 минут; появление сети
     * или открытие приложения повторяют сразу (во сне Android таймеры стоят, а сеть закрыта).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        watchNetwork()
        // Файл журнала сменился: отправить сейчас, не дожидаясь суток. Не вышло (нет сети) —
        // журнал остаётся «к отправке» и уйдёт со следующей удачной синхронизацией.
        log.onRotate = {
            scope.launch {
                store.edit { it[Keys.logSentAt] = 0L }
                uploadLogIfDue()
            }
        }
        scope.launch {
            var reason = "запуск"
            var failures = 0
            while (true) {
                val p = store.data.first()
                if (p[Keys.token] == null) {
                    failures = 0
                } else if (failures > 0 || reason == REASON_CHANGES || due(p[Keys.lastSyncAt], p[Keys.lastError])) {
                    failures = if (syncNow(reason)) 0 else failures + 1
                }
                val wait = if (failures > 0) RETRY_MS[minOf(failures, RETRY_MS.size) - 1] else null
                reason = if (wait == null) wake.receive() else withTimeoutOrNull(wait) { wake.receive() } ?: "повтор"
            }
        }
        scope.launch {
            combine(account.map { it.loggedIn }, dao.observePending(), dao.observeMemorizeDirty()) { on, a, b -> on && a + b > 0 }
                .distinctUntilChanged()
                .collectLatest { need ->
                    if (!need) return@collectLatest
                    delay(CHANGES_DELAY_MS)
                    requestSync(REASON_CHANGES)
                }
        }
    }

    private suspend fun due(lastSyncAt: Long?, lastError: String?): Boolean {
        if (lastError != null || lastSyncAt == null) return true
        if (System.currentTimeMillis() - lastSyncAt > FRESH_MS) return true
        return dao.observePending().first() + dao.observeMemorizeDirty().first() > 0
    }

    /** Сеть появилась или Android снова её разрешил (после сна) — догнать несделанное. */
    private fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = requestSync("сеть появилась")
                override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                    if (!blocked) requestSync("сеть разрешена")
                }
            })
        }.onFailure { log.warn(LogSource.APP, "Не слежу за сетью: ${it.message}") }
    }

    private suspend fun current() = store.data.first().let { p ->
        CloudAccount(SERVER, p[Keys.username], p[Keys.token], p[Keys.cursor])
    }

    // ------------------------------------------------------------------ аккаунт

    /** Вход или регистрация. Всё, что уже есть на телефоне, ставится в очередь на отправку. */
    suspend fun login(username: String, password: String, register: Boolean) {
        val url = SERVER
        val api = api(url)
        val r = if (register) api.register(username.trim(), password) else api.login(username.trim(), password)
        signedIn(url, r, guestSecret = null)
        log.info(LogSource.APP, "Аккаунт: ${if (register) "регистрация" else "вход"} ${r.getJSONObject("user").getString("username")}")
    }

    /** Вход без регистрации: сервер заводит аккаунт, телефон запоминает его секрет. */
    suspend fun loginGuest() {
        val url = SERVER
        val r = api(url).guest()
        signedIn(url, r, guestSecret = r.getString("secret"))
        log.info(LogSource.APP, "Аккаунт: вход без регистрации")
    }

    /** Задать гостевому аккаунту имя и пароль: данные остаются, секрет больше не нужен. */
    suspend fun claim(username: String, password: String) {
        val acc = current()
        val token = acc.token ?: throw CloudException(401, str(R.string.err_login_required))
        val r = api(acc.server, token).claim(username.trim(), password)
        store.edit {
            it[Keys.token] = r.getString("accessToken")
            it[Keys.username] = r.getJSONObject("user").getString("username")
            it.remove(Keys.guestSecret)
            it.remove(Keys.lastError)
        }
        log.info(LogSource.APP, "Аккаунт: заданы имя и пароль")
    }

    private suspend fun signedIn(url: String, r: JSONObject, guestSecret: String?) {
        store.edit {
            it[Keys.token] = r.getString("accessToken")
            it[Keys.username] = r.getJSONObject("user").getString("username")
            if (guestSecret != null) it[Keys.guestSecret] = guestSecret else it.remove(Keys.guestSecret)
            it.remove(Keys.cursor)
            it.remove(Keys.lastError)
            it.remove(Keys.ringHash)
        }
        val now = System.currentTimeMillis()
        db.withTransaction {
            dao.enqueueZikrs(now); dao.enqueueSequences(now); dao.enqueueSessions(now); dao.enqueueRingDays(now)
            dao.markAllMemorizeDirty()
        }
        scope.launch { syncNow("вход") }
    }

    /** Выход: данные на телефоне остаются. Гостевой аккаунт после выхода не вернуть — секрет забывается. */
    suspend fun logout() {
        store.edit {
            it.remove(Keys.token); it.remove(Keys.username); it.remove(Keys.cursor); it.remove(Keys.lastError)
            it.remove(Keys.guestSecret)
        }
        log.info(LogSource.APP, "Аккаунт: выход")
    }

    // ------------------------------------------------------------------ поделиться

    /** Без аккаунта поделиться и добавить нельзя — заводим его сами, без регистрации. */
    private suspend fun ensureAccount(): CloudAccount {
        if (!current().loggedIn) loginGuest()
        return current()
    }

    /**
     * Код из 7 знаков для зикра ([SharedKind.ZIKR]) или поминания ([SharedKind.SEQUENCE]).
     * Сначала синхронизация — чтобы сервер знал последнюю версию. Повторно — тот же код.
     */
    suspend fun shareCode(kind: SharedKind, id: String): String {
        val acc = ensureAccount()
        if (!syncNow("поделиться")) throw CloudException(0, account.value.lastError ?: str(R.string.err_sync_failed))
        return api(acc.server, current().token).createShare(kind.api, id).getString("code")
    }

    /** Что лежит под кодом — показать перед добавлением. Вход не нужен. */
    suspend fun preview(code: String): SharedPreview =
        SharedPreview.parse(api(current().server).openShare(SharedPreview.normalize(code)))

    /** Добавить себе по коду. Возвращает вид и id добавленного (уже на телефоне). */
    suspend fun importCode(code: String): Pair<SharedKind, String> {
        val acc = ensureAccount()
        val r = api(acc.server, current().token).importShare(SharedPreview.normalize(code))
        syncNow("добавлено по коду")
        return SharedKind.of(r.getString("kind")) to r.getString("itemId")
    }

    suspend fun weeklyStats(tz: String, weekStart: String?): JSONObject {
        val acc = current()
        return api(acc.server, acc.token ?: throw CloudException(401, str(R.string.err_login_required))).weeklyStats(tz, weekStart)
    }

    // ------------------------------------------------------------------ синхронизация

    /** true — прошла успешно (или делать нечего, потому что вход не выполнен). */
    suspend fun syncNow(reason: String): Boolean = mutex.withLock {
        val acc = current()
        val token = acc.token ?: return@withLock true
        _syncing.value = true
        try {
            try {
                runSync(acc, token, reason)
            } catch (e: CloudException) {
                // Токен истёк: гостевой аккаунт входит заново своим секретом.
                val fresh = if (e.code == 401) reloginGuest(acc) else null
                if (fresh == null) throw e
                runSync(acc.copy(token = fresh), fresh, reason)
            }
            scope.launch { uploadLogIfDue() }
            true
        } catch (e: CloudException) {
            val text = if (e.code == 401) str(R.string.err_login_again) else e.message ?: str(R.string.error)
            store.edit {
                it[Keys.lastError] = text
                if (e.code == 401) { it.remove(Keys.token); it.remove(Keys.cursor); it.remove(Keys.guestSecret) }
            }
            log.warn(LogSource.APP, "Синхронизация ($reason) не удалась: $text" + (e.detail?.let { " ($it)" } ?: ""))
            false
        } catch (e: org.json.JSONException) {
            store.edit { it[Keys.lastError] = str(R.string.server_bad_response) }
            log.error(LogSource.APP, "Синхронизация ($reason): непонятный ответ сервера: ${e.message}")
            false
        } finally {
            _syncing.value = false
        }
    }

    private suspend fun runSync(acc: CloudAccount, token: String, reason: String) {
        val api = api(acc.server, token)
        var cursor = acc.cursor
        var sent = 0
        var received = 0
        if (cursor == null) {
            // Первая синхронизация: сначала забрать то, что уже есть в аккаунте, и объединить одинаковое,
            // чтобы стартовые зикры с двух телефонов не задвоились.
            val (c, n) = pullAll(api, null, merge = true)
            cursor = c; received += n
        }
        var memo = db.memorize().dirty()
        while (true) {
            val batch = dao.pending(BATCH)
            if (batch.isEmpty() && memo.isEmpty()) break
            val (body, count) = buildPush(batch, memo, cursor)
            val resp = api.sync(body)
            val sentMemo = memo
            received += db.withTransaction {
                batch.forEach { dao.sent(it.tbl, it.id, it.changedAt) }
                clearMemorizeDirty(sentMemo)
                apply(resp, merge = false)
            }
            sent += count
            memo = emptyList()
            cursor = resp.getLong("cursor")
            if (resp.optBoolean("hasMore")) {
                val (c, n) = pullAll(api, cursor, merge = false)
                cursor = c; received += n
            }
            if (batch.size < BATCH) break
        }
        if (sent == 0 && acc.cursor != null) {
            val (c, n) = pullAll(api, cursor, merge = false)
            cursor = c; received += n
        }
        pushRingSettings(api)
        store.edit {
            it[Keys.cursor] = cursor!!
            it[Keys.lastSyncAt] = System.currentTimeMillis()
            it.remove(Keys.lastError)
        }
        if (sent + received > 0) log.info(LogSource.APP, "Синхронизация ($reason): отправлено $sent, получено $received")
    }

    private suspend fun reloginGuest(acc: CloudAccount): String? {
        val secret = store.data.first()[Keys.guestSecret] ?: return null
        val name = acc.username ?: return null
        val token = api(acc.server).login(name, secret).getString("accessToken")
        store.edit { it[Keys.token] = token }
        log.info(LogSource.APP, "Аккаунт: токен обновлён по секрету")
        return token
    }

    private suspend fun pullAll(api: CloudApi, since: Long?, merge: Boolean): Pair<Long, Int> {
        var cursor = since
        var received = 0
        do {
            val resp = api.sync(JSONObject().put("since", cursor ?: JSONObject.NULL))
            received += db.withTransaction { apply(resp, merge) }
            cursor = resp.getLong("cursor")
        } while (resp.optBoolean("hasMore"))
        return (cursor ?: 0L) to received
    }

    private suspend fun buildPush(
        batch: List<SyncChangeEntity>, memo: List<app.tasbih.memorize.MemorizeItemEntity>, cursor: Long?,
    ): Pair<JSONObject, Int> {
        val changes = JSONObject()
        val deletions = JSONArray()
        val byTbl = batch.groupBy { it.tbl }
        fun deleted(tbl: String, found: Set<String>) =
            byTbl[tbl].orEmpty().filter { it.id !in found }.forEach { deletions.put(CloudJson.deletion(tbl, it.id, it.changedAt)) }

        byTbl["zikrs"]?.map { it.id }?.let { ids ->
            val rows = dao.zikrs(ids)
            changes.put("zikrs", JSONArray(rows.map(CloudJson::zikr)))
            deleted("zikrs", rows.map { it.id }.toSet())
        }
        byTbl["sequences"]?.map { it.id }?.let { ids ->
            val rows = dao.sequences(ids)
            val items = dao.sequenceItems(ids).groupBy { it.sequenceId }
            changes.put("sequences", JSONArray(rows.map { CloudJson.sequence(it, items[it.id].orEmpty()) }))
            deleted("sequences", rows.map { it.id }.toSet())
        }
        byTbl["sessions"]?.map { it.id }?.let { ids ->
            val rows = dao.sessions(ids)
            val items = dao.sessionItems(ids).groupBy { it.sessionId }
            changes.put("sessions", JSONArray(rows.map { CloudJson.session(it, items[it.id].orEmpty()) }))
            deleted("sessions", rows.map { it.id }.toSet())
        }
        byTbl["ringDays"]?.map { it.id }?.let { ids ->
            val rows = dao.ringDays(ids).filter { it.updatedAt > 0 }
            changes.put("ringDays", JSONArray(rows.map(CloudJson::ringDay)))
        }
        if (memo.isNotEmpty()) changes.put("memorize", JSONArray(memo.map { CloudJson.memorize(it.toDto()) }))

        val body = JSONObject().put("since", cursor ?: JSONObject.NULL).put("changes", changes).put("deletions", deletions)
        return body to batch.size + memo.size
    }

    private suspend fun clearMemorizeDirty(sent: List<app.tasbih.memorize.MemorizeItemEntity>) {
        val memoDao = db.memorize()
        memoDao.upsertAll(sent.mapNotNull { s -> memoDao.get(s.id)?.takeIf { it.updatedAt == s.updatedAt }?.copy(dirty = false) })
    }

    /** Применить изменения из ответа сервера. Вызывается внутри транзакции. Возвращает, сколько записей принято. */
    private suspend fun apply(resp: JSONObject, merge: Boolean): Int {
        val ch = resp.optJSONObject("changes") ?: return 0
        var applied = 0
        val zikrDao = db.zikrs()
        val sequenceDao = db.sequences()
        val sessionDao = db.sessions()

        // Зикры.
        val zikrs = ch.optJSONArray("zikrs").objects()
        val remoteZikrIds = zikrs.map { it.getString("id") }.toSet()
        val twins = if (merge) dao.zikrs().filter { it.id !in remoteZikrIds }.toMutableList() else mutableListOf()
        val doneZikrs = mutableListOf<String>()
        for (o in zikrs) {
            val id = o.getString("id")
            val local = zikrDao.get(id)
            if (!o.isNull("deletedAt")) {
                if (local != null && local.updatedAt <= o.getLong("deletedAt")) { zikrDao.delete(id); doneZikrs += id; applied++ }
                continue
            }
            val remote = CloudJson.zikr(o)
            if (local != null && local.updatedAt > remote.updatedAt) continue
            zikrDao.upsert(remote)
            doneZikrs += id; applied++
            if (local == null) {
                val twin = twins.firstOrNull { it.text == remote.text && it.transliteration == remote.transliteration } ?: continue
                twins.remove(twin)
                dao.remapSequenceZikr(twin.id, id)
                dao.remapSessionZikr(twin.id, id)
                zikrDao.delete(twin.id)
            }
        }
        if (doneZikrs.isNotEmpty()) dao.forget("zikrs", doneZikrs)

        // Поминания.
        val sequences = ch.optJSONArray("sequences").objects()
        val remoteSeqIds = sequences.map { it.getString("id") }.toSet()
        val seqTwins = if (merge) {
            val items = dao.allSequenceItems().groupBy { it.sequenceId }
            dao.sequences().filter { it.id !in remoteSeqIds }.map { it to items[it.id].orEmpty().map { i -> i.zikrId to i.target } }.toMutableList()
        } else mutableListOf()
        val doneSeqs = mutableListOf<String>()
        for (o in sequences) {
            val id = o.getString("id")
            val local = sequenceDao.get(id)
            if (!o.isNull("deletedAt")) {
                if (local != null && local.updatedAt <= o.getLong("deletedAt")) { sequenceDao.delete(id); doneSeqs += id; applied++ }
                continue
            }
            val (remote, items) = CloudJson.sequence(o)
            if (local != null && local.updatedAt > remote.updatedAt) continue
            val known = items.filter { zikrDao.get(it.zikrId) != null }.mapIndexed { i, it -> it.copy(position = i) }
            sequenceDao.upsert(remote)
            sequenceDao.deleteItems(id)
            sequenceDao.insertItems(known)
            doneSeqs += id; applied++
            if (local == null) {
                val steps = known.map { it.zikrId to it.target }
                val twin = seqTwins.firstOrNull { (s, st) -> s.name == remote.name && st == steps } ?: continue
                seqTwins.remove(twin)
                dao.remapSessionSequence(twin.first.id, id)
                sequenceDao.delete(twin.first.id)
            }
        }
        if (doneSeqs.isNotEmpty()) dao.forget("sequences", doneSeqs)

        // История занятий. Открытое занятие на телефоне не трогаем, открытые с другого устройства не заводим.
        val doneSessions = mutableListOf<String>()
        for (o in ch.optJSONArray("sessions").objects()) {
            val id = o.getString("id")
            val local = sessionDao.get(id)
            if (local != null && (local.status == SessionStatus.ACTIVE || local.status == SessionStatus.PAUSED)) continue
            if (!o.isNull("deletedAt")) {
                if (local != null && local.updatedAt <= o.getLong("deletedAt")) { sessionDao.delete(id); doneSessions += id; applied++ }
                continue
            }
            val (remote, items) = CloudJson.session(o, local)
            if (local == null && (remote.status == SessionStatus.ACTIVE || remote.status == SessionStatus.PAUSED)) continue
            if (local != null && local.updatedAt > remote.updatedAt) continue
            sessionDao.upsert(remote)
            dao.deleteSessionItems(id)
            sessionDao.upsertItems(items)
            doneSessions += id; applied++
        }
        if (doneSessions.isNotEmpty()) dao.forget("sessions", doneSessions)

        // Нажатия на кольце: телефон с кольцом — главный, с сервера берём только дни, которых здесь нет.
        val doneDays = mutableListOf<String>()
        for (o in ch.optJSONArray("ringDays").objects()) {
            if (!o.isNull("deletedAt")) continue
            val day = CloudJson.ringDay(o)
            if (db.ringDays().get(day.day) != null) continue
            db.ringDays().upsert(day)
            doneDays += day.day; applied++
        }
        if (doneDays.isNotEmpty()) dao.forget("ringDays", doneDays)

        // Заучивание: своя отметка dirty, слияние как в MemorizeMerge.
        val memoDao = db.memorize()
        val memo = ch.optJSONArray("memorize").objects().mapNotNull { o ->
            val dto = CloudJson.memorize(o)
            MemorizeMerge.merge(memoDao.get(dto.id), dto)
        }
        if (memo.isNotEmpty()) { memoDao.upsertAll(memo); applied += memo.size }
        return applied
    }

    // ------------------------------------------------------------------ журнал

    private val logMutex = Mutex()

    /**
     * Раз в сутки — новые строки журнала на сервер (после удачной синхронизации, значит, связь есть).
     * Первый раз — не больше чем за [LOG_FIRST_MS]. Координаты вырезает [DiagnosticLog.fileLinesSince].
     */
    private suspend fun uploadLogIfDue() {
        if (!logMutex.tryLock()) return
        try {
            val p = store.data.first()
            val token = p[Keys.token] ?: return
            val now = System.currentTimeMillis()
            if (now - (p[Keys.logSentAt] ?: 0L) < LOG_EVERY_MS) return
            val after = maxOf(p[Keys.logSentTo] ?: 0L, now - LOG_FIRST_MS)
            val chunk = withContext(Dispatchers.IO) { log.fileLinesSince(after) }
            if (chunk == null) {
                store.edit { it[Keys.logSentAt] = now }
                return
            }
            val gz = withContext(Dispatchers.IO) {
                val out = java.io.ByteArrayOutputStream()
                java.util.zip.GZIPOutputStream(out).use { it.write(chunk.text.toByteArray(Charsets.UTF_8)) }
                out.toByteArray()
            }
            val device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}"
            val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
            try {
                api(SERVER, token).uploadLog(gz, device, version, chunk.fromMs, chunk.toMs)
            } catch (e: CloudException) {
                log.warn(LogSource.APP, "Журнал не отправлен на сервер: ${e.message}" + (e.detail?.let { " ($it)" } ?: ""))
                // Связь или сервер — попробуем со следующей синхронизацией; сервер отказал — завтра.
                if (e.code in 400..499 && e.code != 401 && e.code != 429) store.edit { it[Keys.logSentAt] = now }
                return
            }
            store.edit { it[Keys.logSentAt] = now; it[Keys.logSentTo] = chunk.toMs }
            log.info(LogSource.APP, "Журнал отправлен на сервер: ${chunk.lines} строк, ${gz.size / 1024} КБ")
        } finally {
            logMutex.unlock()
        }
    }

    // ------------------------------------------------------------------ настройки кольца

    private suspend fun pushRingSettings(api: CloudApi) {
        val settings = ringSettings() ?: return
        val hash = settings.toString()
        if (store.data.first()[Keys.ringHash] == hash) return
        try {
            api.putRingSettings(settings, System.currentTimeMillis())
            store.edit { it[Keys.ringHash] = hash }
        } catch (e: CloudException) {
            if (e.code == 0 || e.code == 401) throw e
            // Сервер не принял настройки — не повод останавливать синхронизацию остального.
            log.warn(LogSource.APP, "Настройки кольца не сохранены на сервере: ${e.message}")
            store.edit { it[Keys.ringHash] = hash }
        }
    }

    companion object {
        /** Сервер Tasbih. */
        const val SERVER = "https://tasbih.batipy.dev"
        private const val BATCH = 300
        private const val CHANGES_DELAY_MS = 60_000L
        private const val REASON_CHANGES = "изменения"
        /** Повторы после неудачи: 15 с, минута, затем раз в 5 минут. */
        private val RETRY_MS = longArrayOf(15_000L, 60_000L, 5 * 60_000L)
        /** Открыли приложение, появилась сеть: синхронизировать, если с прошлой прошло больше. */
        private const val FRESH_MS = 2 * 60_000L
        private const val LOG_EVERY_MS = 24 * 3600_000L
        private const val LOG_FIRST_MS = 3 * 24 * 3600_000L
    }
}
