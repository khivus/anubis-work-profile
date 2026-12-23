package sgnv.anubis.app.data.model

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val group: AppGroup? = null,
    val isDisabled: Boolean = false,
    val identity: AppIdentity,
    val profileName: String,
) {
    val key: String get() = identity.key
    fun shortcutLabel(showProfile: Boolean): String {
        val name = label.ifBlank { packageName }
        return if (showProfile) "$name · $profileName" else name
    }
}
