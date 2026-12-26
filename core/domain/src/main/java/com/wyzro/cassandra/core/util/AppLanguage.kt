package com.wyzro.cassandra.core.util

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object AppLanguage {
    val supported: List<String> = listOf("system", "en", "in")

    private const val PREFS = "cassandra_language"
    private const val KEY = "language"

    fun current(context: Context): String {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "system") ?: "system"
    }

    fun set(context: Context, language: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, language)
            .apply()
    }

    fun wrap(context: Context): Context {
        val language = current(context)
        if (language == "system") return context
        val locale = Locale.forLanguageTag(language)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
