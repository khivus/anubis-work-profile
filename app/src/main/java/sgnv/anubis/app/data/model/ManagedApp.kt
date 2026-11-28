package sgnv.anubis.app.data.model

import androidx.room.Entity

@Entity(tableName = "managed_apps", primaryKeys = ["packageName", "userId", "userSerial"])
data class ManagedApp(
    val packageName: String,
    val group: AppGroup,
    val userId: Int,
    val userSerial: Long,
) {
    val identity: AppIdentity get() = AppIdentity(packageName, userId, userSerial)
    val key: String get() = identity.key
}
