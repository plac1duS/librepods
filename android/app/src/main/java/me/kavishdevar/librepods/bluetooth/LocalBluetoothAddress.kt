package me.kavishdevar.librepods.bluetooth

internal object LocalBluetoothAddress {
    const val PREFERENCE_KEY = "self_mac_address"

    private val compact = Regex("[0-9a-fA-F]{12}")
    private val formatted = Regex("(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}")
    private val placeholders = setOf("00:00:00:00:00:00", "02:00:00:00:00:00", "FF:FF:FF:FF:FF:FF")

    /** The AirPods address can only rule out a value. It never identifies the phone. */
    fun normalize(value: String?, airPodsAddress: String? = null): String {
        val address = canonical(value)
        return address.takeUnless { it in placeholders || it == canonical(airPodsAddress) }.orEmpty()
    }

    private fun canonical(value: String?): String {
        val text = value?.trim().orEmpty()
        val address = when {
            compact.matches(text) -> text.chunked(2).joinToString(":")
            ':' in text -> text
            else -> text.replace('-', ':')
        }
        return address.takeIf { formatted.matches(it) }?.uppercase().orEmpty()
    }
}
