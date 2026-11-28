package sgnv.anubis.app

import android.app.Activity
import android.os.Bundle
import kotlinx.coroutines.runBlocking

/** ADB diagnostic entry point, present only in debug and guarded by shell's DUMP permission. */
class ProfileProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mutate = intent.getBooleanExtra("mutate", false)
        Thread {
            val report = StringBuilder()
            runCatching {
                runBlocking {
                    ProfileTestSuite.run(application as AnubisApp, mutate) { report.appendLine(it) }
                }
            }.onFailure { report.appendLine("FAIL: ${android.util.Log.getStackTraceString(it)}") }
            java.io.File(filesDir, "profile-probe.txt").writeText(report.toString())
            android.util.Log.i("ProfileProbe", report.toString())
            runOnUiThread { finish() }
        }.start()
    }
}
