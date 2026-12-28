package com.hnlauncher.tv.model

enum class SystemActionType {
    WIFI,
    BLUETOOTH,
    DISPLAY,
    SOUND,
    DATE_TIME,
    STORAGE,
    APPS,
    DEVICE_INFO,
    DEFAULT_LAUNCHER,
    POWER_INFO
}

data class SystemAction(
    val id: Int,
    val title: String,
    val subtitle: String,
    val glyph: String,
    val type: SystemActionType
)
