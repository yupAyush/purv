package dev.purv.preferences

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settings by preferencesDataStore("recording")
object RetentionSettings {
    val minutes = listOf(5, 10, 15, 30, 60)
}
@Singleton
class RecordingPreferences @Inject constructor(@ApplicationContext private val context: Context) {
    private val key = intPreferencesKey("minutes")
    val minutes = context.settings.data.map { it[key]?.takeIf(RetentionSettings.minutes::contains) ?: 15 }
    suspend fun select(value: Int) {
        require(value in RetentionSettings.minutes)
        context.settings.edit { it[key] = value }
    }
}
