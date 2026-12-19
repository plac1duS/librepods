package me.kavishdevar.librepods.notifications

data class AnnouncementAppFilter(
    val mode: Mode = Mode.ALL,
    val allowedPackages: Set<String> = emptySet(),
    val blockedPackages: Set<String> = emptySet()
) {
    enum class Mode { ALL, ALLOWLIST, BLOCKLIST }

    val selection: Set<String>
        get() = when (mode) {
            Mode.ALL -> emptySet()
            Mode.ALLOWLIST -> allowedPackages
            Mode.BLOCKLIST -> blockedPackages
        }

    fun allows(packageName: String): Boolean = when (mode) {
        Mode.ALL -> true
        Mode.ALLOWLIST -> packageName in allowedPackages
        Mode.BLOCKLIST -> packageName !in blockedPackages
    }

    fun toggle(packageName: String): AnnouncementAppFilter {
        val updated = if (packageName in selection) selection - packageName else selection + packageName
        return when (mode) {
            Mode.ALL -> this
            Mode.ALLOWLIST -> copy(allowedPackages = updated)
            Mode.BLOCKLIST -> copy(blockedPackages = updated)
        }
    }
}
