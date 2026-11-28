package sgnv.anubis.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import sgnv.anubis.app.data.model.AppGroup
import sgnv.anubis.app.data.model.ManagedApp

class AppGroupConverter {
    @TypeConverter
    fun fromAppGroup(group: AppGroup): String = group.name

    @TypeConverter
    fun toAppGroup(name: String): AppGroup = try {
        AppGroup.valueOf(name)
    } catch (e: IllegalArgumentException) {
        // Defensive fallback for downgrade / forward-compat: an older build reading
        // a row with a newer enum value shouldn't crash. Treat unknown as LOCAL
        // (most-restrictive), user can re-classify from the UI.
        AppGroup.LOCAL
    }
}

@Database(entities = [ManagedApp::class], version = 4, exportSchema = false)
@TypeConverters(AppGroupConverter::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun managedAppDao(): ManagedAppDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun profileMigration(userId: Int, serial: Long) = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                check(userId >= 0 && serial >= 0) { "Cannot migrate without current user identity" }
                db.execSQL("CREATE TABLE managed_apps_v4 (packageName TEXT NOT NULL, `group` TEXT NOT NULL, userId INTEGER NOT NULL, userSerial INTEGER NOT NULL, PRIMARY KEY(packageName, userId, userSerial))")
                db.execSQL("INSERT INTO managed_apps_v4 SELECT packageName, `group`, $userId, $serial FROM managed_apps")
                db.execSQL("DROP TABLE managed_apps")
                db.execSQL("ALTER TABLE managed_apps_v4 RENAME TO managed_apps")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "vpn_stealth.db"
                )
                    .addMigrations(profileMigration(
                        android.os.Process.myUid() / 100_000,
                        context.getSystemService(android.os.UserManager::class.java)
                            .getSerialNumberForUser(android.os.Process.myUserHandle())
                    ))
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
