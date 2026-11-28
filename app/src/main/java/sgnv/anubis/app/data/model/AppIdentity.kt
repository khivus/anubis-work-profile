package sgnv.anubis.app.data.model

/** Stable persisted identity. User IDs alone can be reused after profile removal. */
data class AppIdentity(val packageName: String, val userId: Int, val serial: Long) {
    init {
        require(packageName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*")))
        require(userId >= 0 && serial >= 0)
    }
    val key: String get() = "$userId:$serial:$packageName"
    companion object {
        fun parse(key: String): AppIdentity {
            val parts = key.split(':')
            require(parts.size == 3) { "Invalid application identity" }
            return AppIdentity(parts[2], parts[0].toInt(), parts[1].toLong())
        }
    }
}

data class AndroidProfile(
    val userId: Int,
    val serial: Long,
    val name: String,
    val type: String,
    val state: ProfileState,
    val shellRestricted: Boolean = false,
)
enum class ProfileState { ACTIVE, LOCKED, PAUSED, UNAVAILABLE }
