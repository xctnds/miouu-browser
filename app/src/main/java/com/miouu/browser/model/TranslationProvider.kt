package com.miouu.browser.model

enum class TranslationProvider(
    val id: String,
    val displayName: String,
) {
    BING(
        id = "bing",
        displayName = "Bing",
    ),
    GOOGLE(
        id = "google",
        displayName = "Google",
    );

    companion object {
        fun fromId(id: String?): TranslationProvider {
            return entries.firstOrNull { it.id == id } ?: BING
        }
    }
}
