package app.tasbih.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.tasbih.protocol.Q07Layout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class DiagSettings(
    /** Отвечать P07 на каждый новый Q07 (штатный обмен). */
    val autoAck: Boolean = true,
    val q07Layout: Q07Layout = Q07Layout(),
    val lastAddress: String? = null,
    val lastName: String? = null,
    /** Подключаться к lastAddress при запуске (сбрасывается кнопкой «Отключить»). */
    val connectOnStart: Boolean = false,
    /** Переподключаться при обрыве и при запуске. */
    val autoReconnect: Boolean = true,
    /** Не гасить экран телефона на экране счёта. */
    val keepScreenOn: Boolean = true,
    /** Координаты для кольца (округлены до ~1 км); null — не заданы, время не синхронизируется. */
    val ringLat: Double? = null,
    val ringLon: Double? = null,
    /** Когда кольцо последний раз подтвердило время (Q01), мс. */
    val lastTimeSyncMs: Long? = null,
    /** Метод расчёта намазов (номер на кольце, см. PrayerMethods); null — не выбирался в приложении. */
    val prayerMethod: Int? = null,
    val hanafiAsr: Boolean = false,
    /** «адрес кольца|индекс языка», про который уже спросили, переключить ли язык кольца на язык приложения. */
    val ringLanguageAsked: String? = null,
    /** Вибрация каждые N нажатий на кольце (P24); 0 — выключена. Кольцо значение не сообщает, храним здесь. */
    val countVibration: Int = 0,
) {
    val hasRingLocation: Boolean get() = ringLat != null && ringLon != null
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val autoAck = booleanPreferencesKey("auto_ack")
        // v2: раскладка по iQIBLA Life 2.10.1. Сохранённые ранее (v1) значения не применяются.
        val tick = intPreferencesKey("q07_v2_tick_index")
        val count = intPreferencesKey("q07_v2_count_index")
        val channel = intPreferencesKey("q07_v2_channel_index")
        val lastAddress = stringPreferencesKey("last_address")
        val lastName = stringPreferencesKey("last_name")
        val connectOnStart = booleanPreferencesKey("connect_on_start")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val ringLat = doublePreferencesKey("ring_lat")
        val ringLon = doublePreferencesKey("ring_lon")
        val lastTimeSync = longPreferencesKey("last_time_sync")
        val prayerMethod = intPreferencesKey("prayer_method")
        val hanafiAsr = booleanPreferencesKey("hanafi_asr")
        val ringLanguageAsked = stringPreferencesKey("ring_language_asked")
        val countVibration = intPreferencesKey("count_vibration")
    }

    val settings: Flow<DiagSettings> = context.dataStore.data.map { it.toSettings() }

    private fun Preferences.toSettings(): DiagSettings {
        val d = Q07Layout()
        return DiagSettings(
            autoAck = this[Keys.autoAck] ?: true,
            q07Layout = Q07Layout(
                tickIndex = this[Keys.tick] ?: d.tickIndex,
                countIndex = this[Keys.count] ?: d.countIndex,
                channelIndex = this[Keys.channel] ?: d.channelIndex,
            ),
            lastAddress = this[Keys.lastAddress],
            lastName = this[Keys.lastName],
            connectOnStart = this[Keys.connectOnStart] ?: (this[Keys.lastAddress] != null),
            autoReconnect = this[Keys.autoReconnect] ?: true,
            keepScreenOn = this[Keys.keepScreenOn] ?: true,
            ringLat = this[Keys.ringLat],
            ringLon = this[Keys.ringLon],
            lastTimeSyncMs = this[Keys.lastTimeSync],
            prayerMethod = this[Keys.prayerMethod],
            hanafiAsr = this[Keys.hanafiAsr] ?: false,
            ringLanguageAsked = this[Keys.ringLanguageAsked],
            countVibration = this[Keys.countVibration] ?: 0,
        )
    }

    suspend fun setAutoAck(value: Boolean) = context.dataStore.edit { it[Keys.autoAck] = value }

    suspend fun setLayout(layout: Q07Layout) = context.dataStore.edit {
        it[Keys.tick] = layout.tickIndex
        it[Keys.count] = layout.countIndex
        it[Keys.channel] = layout.channelIndex
    }

    suspend fun resetLayout() = context.dataStore.edit {
        it.remove(Keys.tick)
        it.remove(Keys.count)
        it.remove(Keys.channel)
    }

    suspend fun setLastDevice(address: String, name: String?, connectOnStart: Boolean = true) = context.dataStore.edit {
        it[Keys.lastAddress] = address
        if (name != null) it[Keys.lastName] = name else it.remove(Keys.lastName)
        it[Keys.connectOnStart] = connectOnStart
    }

    suspend fun setConnectOnStart(value: Boolean) = context.dataStore.edit { it[Keys.connectOnStart] = value }

    suspend fun setRingLanguageAsked(value: String) = context.dataStore.edit { it[Keys.ringLanguageAsked] = value }

    suspend fun setCountVibration(value: Int) = context.dataStore.edit { it[Keys.countVibration] = value }

    suspend fun setAutoReconnect(value: Boolean) = context.dataStore.edit { it[Keys.autoReconnect] = value }

    suspend fun setKeepScreenOn(value: Boolean) = context.dataStore.edit { it[Keys.keepScreenOn] = value }

    /** Координаты округляются до 2 знаков (~1 км). null — забыть. */
    suspend fun setRingLocation(lat: Double?, lon: Double?) = context.dataStore.edit {
        if (lat == null || lon == null) {
            it.remove(Keys.ringLat); it.remove(Keys.ringLon)
        } else {
            it[Keys.ringLat] = roundCoord(lat); it[Keys.ringLon] = roundCoord(lon)
        }
    }

    suspend fun setPrayer(method: Int, hanafiAsr: Boolean) = context.dataStore.edit {
        it[Keys.prayerMethod] = method
        it[Keys.hanafiAsr] = hanafiAsr
    }

    suspend fun setLastTimeSync(ms: Long) = context.dataStore.edit { it[Keys.lastTimeSync] = ms }
}

fun roundCoord(v: Double): Double = Math.round(v * 100.0) / 100.0
