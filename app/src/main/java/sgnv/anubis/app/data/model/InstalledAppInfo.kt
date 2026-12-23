package sgnv.anubis.app.data.model

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val group: AppGroup? = null,
    val isDisabled: Boolean = false,
    val identity: AppIdentity,
    val profileName: String,
    val isWorkProfile: Boolean
) {
    val key: String get() = identity.key
    val shortcutLabel: String get() = if (isWorkProfile) label.ifBlank { packageName } else "$label · $profileName"
}
