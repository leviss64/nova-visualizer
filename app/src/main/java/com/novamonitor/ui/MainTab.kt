package com.novamonitor.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.novamonitor.R
import com.novamonitor.ui.components.NovaIcons

/** Abas principais do app. */
enum class MainTab(@StringRes val label: Int) {
    DASHBOARD(R.string.nav_dashboard),
    FILES(R.string.nav_files),
    BACKUP(R.string.nav_backup),
    SETTINGS(R.string.nav_settings);

    val icon: ImageVector
        get() = when (this) {
            DASHBOARD -> NovaIcons.Dashboard
            FILES -> NovaIcons.Folder
            BACKUP -> NovaIcons.Inventory2
            SETTINGS -> NovaIcons.Settings
        }
}
