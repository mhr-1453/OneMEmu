package com.onememu.app.data

enum class AppLanguage(val id: String, val label: String) {
    EN("en", "English"),
    TR("tr", "Türkçe");

    companion object {
        fun fromId(id: String?): AppLanguage =
            entries.firstOrNull { it.id == id } ?: EN
    }
}
