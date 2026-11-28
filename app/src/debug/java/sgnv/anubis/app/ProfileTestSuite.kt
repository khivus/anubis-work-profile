package sgnv.anubis.app

import sgnv.anubis.app.data.model.*

/** Development-only checks. Mutation is restricted to CheckVPN and temporary test policies. */
object ProfileTestSuite {
    suspend fun run(app: AnubisApp, mutate: Boolean, record: (String) -> Unit) {                // Exercise the real Room migration without Shizuku or production data.
                val file = app.getDatabasePath("profile_migration_instrumentation.db")
                file.parentFile?.mkdirs()
                app.deleteDatabase(file.name)
                android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
                    old.execSQL("CREATE TABLE managed_apps (packageName TEXT NOT NULL PRIMARY KEY, `group` TEXT NOT NULL)")
                    old.execSQL("INSERT INTO managed_apps VALUES ('com.example.checkvpn', 'LOCAL')")
                    old.version = 3
                }
                val db = androidx.room.Room.databaseBuilder(app,
                    sgnv.anubis.app.data.db.AppDatabase::class.java, file.name)
                    .addMigrations(sgnv.anubis.app.data.db.AppDatabase.profileMigration(7, 91)).build()
                try {
                    val migrated = db.managedAppDao().getAll().single()
                    check(migrated.userId == 7 && migrated.userSerial == 91L && migrated.group == AppGroup.LOCAL)
                    db.managedAppDao().insert(ManagedApp("com.example.checkvpn", AppGroup.VPN_ONLY, 13, 92))
                    check(db.managedAppDao().getAll().size == 2)
                    check(db.managedAppDao().get("com.example.checkvpn", 7, 91)?.group == AppGroup.LOCAL)
                    check(db.managedAppDao().get("com.example.checkvpn", 13, 92)?.group == AppGroup.VPN_ONLY)
                    check(db.managedAppDao().get("com.example.checkvpn", 13, 93) == null)
                    db.managedAppDao().delete("com.example.checkvpn", 13, 92)
                    check(db.managedAppDao().getAll().single() == migrated)
                    record("PASS Room v3 migration, independent policies, serial matching, targeted deletion")
                } finally { db.close(); app.deleteDatabase(file.name) }
                val manager = app.shizukuManager
                repeat(40) {
                    if (!manager.isAvailable() || !manager.hasPermission()) kotlinx.coroutines.delay(100)
                }
                record("Shizuku API result: ${runCatching { rikka.shizuku.Shizuku.checkSelfPermission() }} uid=${android.os.Process.myUid()}")
                check(manager.isAvailable() && manager.hasPermission()) { "Shizuku available=${manager.isAvailable()}, permission=${manager.hasPermission()}" }
                val access = manager.profiles
                val profiles = access.profiles()
                check(profiles.isNotEmpty())
                record("PASS discovery: $profiles")
                check(profiles.map { it.serial }.distinct().size == profiles.size)
                val snapshots = profiles.associateWith { profile ->
                    runCatching { access.applications(profile) }.onFailure {
                        record("UNSUPPORTED enumeration user ${profile.userId}: ${it.cause?.message ?: it.message}")
                    }.getOrDefault(emptyList())
                }
                snapshots.forEach { (profile, apps) -> record("user ${profile.userId}: ${apps.size} packages") }
                val targets = snapshots.flatMap { (profile, apps) ->
                    apps.filter { it.packageName == "com.example.checkvpn" }.map {
                        AppIdentity(it.packageName, profile.userId, profile.serial)
                    }
                }
                targets.forEach { target ->
                    check(runCatching { access.validate(target.copy(serial = Long.MAX_VALUE)) }.isFailure)
                    record("PASS recycled serial rejected: ${target.key}")
                }
                if (mutate) targets.forEach { target ->
                    val profile = profiles.single { it.userId == target.userId }
                    if (profile.shellRestricted) {
                        val before = targets.associateWith { access.application(it).enabled }
                        check(manager.freezeApp(target.key).isFailure)
                        check(runCatching { access.launch(target) }.isFailure)
                        before.forEach { (id, enabled) -> check(access.application(id).enabled == enabled) }
                        app.orchestrator.launchLocal(target.key,
                            sgnv.anubis.app.settings.AppSettings.loadSelectedVpnClient(app), null)
                        check(app.orchestrator.lastError.value?.contains("no_debugging_features") == true)
                        val shortcut = android.content.Intent(app, sgnv.anubis.app.service.ShortcutActivity::class.java)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("package", target.key).putExtra("group", "LOCAL")
                        val previous = app.appRepository.getAppGroup(target.key)
                        try {
                            app.appRepository.setAppGroup(target.key, AppGroup.LOCAL)
                            app.startActivity(shortcut)
                            kotlinx.coroutines.delay(1000)
                            check(app.orchestrator.lastError.value?.contains("no_debugging_features") == true)
                            before.forEach { (id, enabled) -> check(access.application(id).enabled == enabled) }
                        } finally {
                            if (previous == null) app.appRepository.removeApp(target.key)
                            else app.appRepository.setAppGroup(target.key, previous)
                        }
                        record("PASS owner restriction rejected freeze/launch/orchestration/shortcut without changing any copy: ${target.key}")
                        return@forEach
                    }
                    if (!access.application(target).enabled) {
                        val owned = manager.ownedFrozenKeys()
                        check(manager.unfreezeApp(target.key).isFailure)
                        check(!access.application(target).enabled)
                        check(manager.ownedFrozenKeys() == owned)
                        record("PASS externally disabled app preserved: ${target.key}")
                    } else {
                        val counterparts = targets.filter { it != target }.associateWith { access.application(it).enabled }
                        try {
                            manager.freezeApp(target.key).getOrThrow()
                            check(!access.application(target).enabled)
                            counterparts.forEach { (other, enabled) -> check(access.application(other).enabled == enabled) }
                            record("PASS targeted freeze, counterpart unchanged: ${target.key}")
                        } finally { manager.unfreezeApp(target.key).getOrThrow() }
                        check(access.application(target).enabled)
                        record("PASS targeted restore: ${target.key}")
                        access.launch(target)
                        record("PASS targeted launch: ${target.key}")
                    }
                }
                }
}
