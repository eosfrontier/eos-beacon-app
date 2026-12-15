package nl.eosfrontier.beacon

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small connection and alert log: logcat, plus `beacon-log.txt` in the app's files folder, so a
 * night's disconnects can be read back (Phase 0 tests 1 and 5). Setup can share it.
 */
object AppLog {
    private const val TAG = "Beacon"
    private const val MAX_BYTES = 512 * 1024
    private val format = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private lateinit var file: File

    /** Opens the log file. Call once from [BeaconApp.onCreate]. */
    @Synchronized
    fun init(context: Context) {
        file = File(context.filesDir, "beacon-log.txt")
        if (file.exists() && file.length() > MAX_BYTES) {
            file.writeText(file.readText().takeLast(MAX_BYTES / 2))
        }
    }

    /** Adds one line, e.g. `log("socket", "connected")`. Safe from any thread. */
    @Synchronized
    fun log(tag: String, message: String) {
        val line = "${format.format(Date())} [$tag] $message"
        Log.i(TAG, line)
        if (::file.isInitialized) {
            file.appendText(line + "\n")
        }
    }

    /** The log's last 200 KB, for sharing. */
    @Synchronized
    fun text(): String {
        if (!::file.isInitialized || !file.exists()) {
            return ""
        }
        return file.readText().takeLast(200_000)
    }
}
