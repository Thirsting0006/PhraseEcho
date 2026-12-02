package com.example.phraseecho.domain

import java.util.Locale
import android.os.LocaleList

/** The persisted translation preference, independent of UI and learning language. */
sealed interface TranslationTarget {
    data object FollowSystem : TranslationTarget

    data class Manual(val language: SupportedLanguage) : TranslationTarget

    val storageValue: String
        get() = when (this) {
            FollowSystem -> FOLLOW_SYSTEM_VALUE
            is Manual -> language.code
        }

    fun resolve(systemLocales: List<Locale>): SupportedLanguage? = when (this) {
        FollowSystem -> systemLocales.asSequence()
            .map { locale -> locale.language.lowercase(Locale.ROOT) }
            .mapNotNull { base -> SupportedLanguage.entries.find { it.baseCode == base } }
            .firstOrNull()
        is Manual -> language
    }

    companion object {
        const val FOLLOW_SYSTEM_VALUE = "followSystem"

        fun fromStorage(value: String?): TranslationTarget =
            when (value) {
                FOLLOW_SYSTEM_VALUE, null -> FollowSystem
                else -> SupportedLanguage.fromCode(value)?.let(::Manual) ?: FollowSystem
            }
    }
}

/** Current Android system preference order, read when a translation is requested. */
fun systemPreferredLocales(): List<Locale> {
    val locales = LocaleList.getDefault()
    return (0 until locales.size()).map(locales::get)
}
