package com.miouu.browser.model

enum class BottomBarStyle(
    val id: String,
    val displayName: String,
) {
    FLOATING(
        id = "floating",
        displayName = "悬浮底栏",
    ),
    TRADITIONAL(
        id = "traditional",
        displayName = "传统底栏",
    );

    companion object {
        fun fromId(id: String?): BottomBarStyle {
            return entries.firstOrNull { it.id == id } ?: FLOATING
        }
    }
}
