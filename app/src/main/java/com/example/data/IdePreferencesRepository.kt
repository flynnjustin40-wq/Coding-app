package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ideDataStore by preferencesDataStore(name = "codeforge_prefs")

data class IdePreferences(
    val fontSizeSp: Float = 14f,
    val tabWidth: Int = 2,
    val showLineNumbers: Boolean = true,
    val wordWrap: Boolean = false,
    val themeMode: String = "dark", // "dark", "light", "system"
)

class IdePreferencesRepository(private val context: Context) {
    private object Keys {
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val TAB_WIDTH = intPreferencesKey("tab_width")
        val LINE_NUMBERS = booleanPreferencesKey("show_line_numbers")
        val WORD_WRAP = booleanPreferencesKey("word_wrap")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val preferences: Flow<IdePreferences> = context.ideDataStore.data.map { prefs ->
        IdePreferences(
            fontSizeSp = prefs[Keys.FONT_SIZE] ?: 14f,
            tabWidth = prefs[Keys.TAB_WIDTH] ?: 2,
            showLineNumbers = prefs[Keys.LINE_NUMBERS] ?: true,
            wordWrap = prefs[Keys.WORD_WRAP] ?: false,
            themeMode = prefs[Keys.THEME_MODE] ?: "dark",
        )
    }

    suspend fun setFontSize(sizeSp: Float) {
        context.ideDataStore.edit { it[Keys.FONT_SIZE] = sizeSp.coerceIn(11f, 22f) }
    }

    suspend fun setTabWidth(width: Int) {
        context.ideDataStore.edit { it[Keys.TAB_WIDTH] = if (width == 4) 4 else 2 }
    }

    suspend fun setShowLineNumbers(show: Boolean) {
        context.ideDataStore.edit { it[Keys.LINE_NUMBERS] = show }
    }

    suspend fun setWordWrap(wrap: Boolean) {
        context.ideDataStore.edit { it[Keys.WORD_WRAP] = wrap }
    }

    suspend fun setThemeMode(mode: String) {
        context.ideDataStore.edit { it[Keys.THEME_MODE] = mode }
    }
}
