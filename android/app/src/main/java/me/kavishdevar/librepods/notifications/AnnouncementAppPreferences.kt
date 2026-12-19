package me.kavishdevar.librepods.notifications

import android.content.SharedPreferences
import androidx.core.content.edit

object AnnouncementAppPreferences {
    private const val MODE = "announcement_app_mode"
    private const val ALLOWED = "announcement_allowed_packages"
    private const val BLOCKED = "announcement_blocked_packages"

    fun isFilterKey(key: String?) = key == MODE || key == ALLOWED || key == BLOCKED

    fun read(prefs: SharedPreferences): AnnouncementAppFilter {
        val modeName = prefs.getString(MODE, null)
        return AnnouncementAppFilter(
            mode = AnnouncementAppFilter.Mode.entries.firstOrNull { it.name == modeName }
                ?: AnnouncementAppFilter.Mode.ALL,
            allowedPackages = prefs.getStringSet(ALLOWED, null).orEmpty().toSet(),
            blockedPackages = prefs.getStringSet(BLOCKED, null).orEmpty().toSet()
        )
    }

    fun write(prefs: SharedPreferences, filter: AnnouncementAppFilter) {
        prefs.edit {
            putString(MODE, filter.mode.name)
            putStringSet(ALLOWED, filter.allowedPackages)
            putStringSet(BLOCKED, filter.blockedPackages)
        }
    }
}
