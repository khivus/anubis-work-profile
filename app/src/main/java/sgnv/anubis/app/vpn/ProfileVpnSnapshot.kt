package sgnv.anubis.app.vpn

/** Strict parser for the current per-user VPN summary, never historical event-log entries. */
object ProfileVpnSnapshot {
    class MissingProfile(userId: Int) : IllegalStateException("VPN summary missing for profile $userId")
    fun activeType(dump: String, userId: Int): Int {
        require(dump.lineSequence().any { it.trim() == "VPNs:" }) { "Per-profile VPN summary unavailable" }
        val sections = Regex("(?m)^  ([0-9]+):[^\\r\\n]*$").findAll(dump).toList()
        val index = sections.indexOfFirst { it.groupValues[1].toInt() == userId }
        if (index < 0) throw MissingProfile(userId)
        val end = sections.getOrNull(index + 1)?.range?.first ?: dump.length
        val section = dump.substring(sections[index].range.last + 1, end)
        val type = Regex("(?m)^    Active vpn type: (-?[0-9]+)\\s*$").find(section)
            ?.groupValues?.get(1)?.toInt() ?: error("Unsupported VPN summary for profile $userId")
        require(type >= -1) { "Unknown VPN type" }
        return type
    }
}
