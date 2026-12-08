package edu.virginia.cs4720.crew.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Context.stepDataStore by preferencesDataStore(name = "steps")

/**
 * XP-3 step counting. Per-day step totals live on the device in DataStore; only this week's
 * total is published to the crew leaderboard (crews/{crewId}/weekly/{weekId_uid}).
 */
class StepRepository(private val store: DataStore<Preferences>) {

    /** True once the user has opted in to step counting. */
    val enabled: Flow<Boolean> = store.data.map { it[ENABLED] ?: false }

    suspend fun setEnabled(enabled: Boolean) {
        store.edit { prefs ->
            prefs[ENABLED] = enabled
            // Forget the baseline so steps taken while opted out are never counted later.
            if (!enabled) prefs.remove(LAST_HARDWARE_TOTAL)
        }
    }

    fun observeDay(day: String): Flow<Int> = store.data.map { it[dayKey(day)] ?: 0 }

    fun observeWeek(weekStart: LocalDate): Flow<Int> = store.data.map { prefs ->
        (0L until 7L).sumOf { prefs[dayKey(Dates.dayKey(weekStart.plusDays(it)))] ?: 0 }
    }

    suspend fun weekSteps(weekStart: LocalDate = Dates.weekStart()): Int = observeWeek(weekStart).first()

    /**
     * Sensor.TYPE_STEP_COUNTER reports steps since boot. We remember the last total we saw and
     * add only the difference to [day].
     */
    suspend fun recordHardwareTotal(day: String, totalSinceBoot: Long) {
        store.edit { prefs ->
            val delta = StepCounterMath.delta(prefs[LAST_HARDWARE_TOTAL], totalSinceBoot)
            prefs[LAST_HARDWARE_TOTAL] = totalSinceBoot
            if (delta > 0) {
                val key = dayKey(day)
                prefs[key] = ((prefs[key] ?: 0) + delta).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
            pruneOldDays(prefs)
        }
    }

    /** Keep only the last few weeks of per-day totals. */
    private fun pruneOldDays(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        val cutoff = Dates.dayKey(Dates.today().minusDays(RETENTION_DAYS))
        prefs.asMap().keys
            .filter { it.name.startsWith(DAY_PREFIX) && it.name.removePrefix(DAY_PREFIX) < cutoff }
            .forEach { prefs.remove(it) }
    }

    companion object {
        private const val DAY_PREFIX = "day_"
        private const val RETENTION_DAYS = 28L
        private val ENABLED = booleanPreferencesKey("enabled")
        private val LAST_HARDWARE_TOTAL = longPreferencesKey("last_hardware_total")

        private fun dayKey(day: String) = intPreferencesKey("$DAY_PREFIX$day")

        fun from(context: Context) = StepRepository(context.applicationContext.stepDataStore)
    }
}

/** Pure math for the cumulative hardware counter (unit-testable). */
object StepCounterMath {
    /**
     * @param lastTotal last total we stored, or null right after opting in.
     * @param currentTotal value just reported by the sensor.
     * @return new steps to add.
     */
    fun delta(lastTotal: Long?, currentTotal: Long): Long = when {
        lastTotal == null -> 0L                    // first reading: this is the baseline
        currentTotal < lastTotal -> currentTotal   // device rebooted; counter restarted at 0
        else -> currentTotal - lastTotal
    }
}
