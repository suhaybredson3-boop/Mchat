package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mataan_preferences")

enum class AppLanguage(val code: String, val nativeLabel: String, val isRtl: Boolean) {
    ENGLISH("en", "English", false),
    SOMALI("so", "Af-Soomaali", false),
    ARABIC("ar", "العربية", true);

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

data class LocalAppPreferences(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val preferencesFlow: Flow<LocalAppPreferences> = context.applicationContext.dataStore.data
        .map { prefs ->
            LocalAppPreferences(
                language = AppLanguage.fromCode(prefs[Keys.LANGUAGE_CODE]),
                themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE])
            )
        }

    suspend fun setLanguage(language: AppLanguage) {
        context.applicationContext.dataStore.edit { prefs ->
            prefs[Keys.LANGUAGE_CODE] = language.code
        }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.applicationContext.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.key
        }
    }
}
