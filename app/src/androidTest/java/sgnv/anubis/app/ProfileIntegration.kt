package sgnv.anubis.app

import android.app.Instrumentation
import android.os.Bundle
import kotlinx.coroutines.runBlocking

class ProfileIntegration : Instrumentation() {
    private var mutate = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        mutate = arguments?.getString("mutate") == "true"
        start()
    }
    override fun onStart() {
        waitForIdleSync()
        val report = StringBuilder()
        val result = runCatching {
            runBlocking {
                ProfileTestSuite.run(targetContext.applicationContext as AnubisApp, mutate) { report.appendLine(it) }
            }
        }
        result.exceptionOrNull()?.let { report.appendLine("FAIL: ${android.util.Log.getStackTraceString(it)}") }
        finish(if (result.isSuccess) 0 else 1, Bundle().apply { putString("stream", report.toString()) })
    }
}
