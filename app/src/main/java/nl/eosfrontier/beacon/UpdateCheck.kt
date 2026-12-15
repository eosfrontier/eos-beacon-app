package nl.eosfrontier.beacon

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A release on GitHub: its version ("0.2.4", from the tag "v0.2.4") and its page.
 * [NONE] stands for "no newer version", or the check being off.
 */
data class Release(val version: String, val url: String) {
    val isNone: Boolean get() = version.isEmpty()

    companion object {
        val NONE = Release("", "")
    }
}

/**
 * Looks for a newer version of the app on GitHub, for the banner on the home screen ([UpdateBanner]).
 * It asks the app's repo, eosfrontier/eos-beacon-app ([BuildConfig.UPDATE_CHECK_URL]); a build with that
 * left empty doesn't check, and then nothing goes over the network.
 * When on, it asks GitHub's "latest release" API at most every 12 hours, from the home screen and the
 * service's hourly heartbeat. GitHub allows 60 such requests an hour per address, so at an event with
 * many phones behind one Wi-Fi some checks may fail; they try again 12 hours later.
 */
object UpdateCheck {
    private const val URL = BuildConfig.UPDATE_CHECK_URL
    private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile
    private var checking = false

    /** Whether this build checks at all. */
    val enabled: Boolean get() = URL.isNotBlank()

    /** Shows what an earlier check found, unless it is installed by now or was dismissed. Call once from [BeaconApp]. */
    fun restore(context: Context) {
        val prefs = Prefs(context)
        BeaconState.update.value = visible(prefs.latestRelease, BuildConfig.VERSION_NAME, prefs.dismissedVersion)
    }

    /** Asks GitHub for the latest release, if the last check is 12 hours ago or more. From any thread. */
    fun checkIfDue(context: Context) {
        if (!enabled) {
            return
        }
        val prefs = Prefs(context.applicationContext)
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheck in 0 until CHECK_EVERY_MS) {
            return
        }
        synchronized(this) {
            if (checking) {
                return
            }
            checking = true
        }
        prefs.lastUpdateCheck = now
        worker.execute {
            try {
                val release = fetch() ?: return@execute
                prefs.latestRelease = release
                val shown = visible(release, BuildConfig.VERSION_NAME, prefs.dismissedVersion)
                BeaconState.update.value = shown
                AppLog.log("update", "latest release: ${release.version.ifEmpty { "none" }}" + if (shown.isNone) "" else ", newer than ${BuildConfig.VERSION_NAME}")
            } finally {
                checking = false
            }
        }
    }

    /** Hides the banner until a version after this one comes out. */
    fun dismiss(context: Context) {
        val release = BeaconState.update.value
        Prefs(context).dismissedVersion = release.version
        BeaconState.update.value = Release.NONE
        AppLog.log("update", "banner for ${release.version} dismissed")
    }

    /** [release] if it is newer than [current] and wasn't [dismissed]; else [Release.NONE]. */
    internal fun visible(release: Release, current: String, dismissed: String): Release =
        if (!release.isNone && isNewer(release.version, current) && release.version != dismissed) release else Release.NONE

    /**
     * Whether version [candidate] comes after [current], number by number: "0.10.0" after "0.9.1".
     * A leading "v" and a suffix such as "-scantest" don't count.
     */
    internal fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) {
                return x > y
            }
        }
        return false
    }

    /** The release in GitHub's "latest release" answer; [Release.NONE] for a draft, a pre-release or no tag. */
    internal fun parse(json: String): Release = try {
        val o = JSONObject(json)
        val tag = o.optString("tag_name").trim()
        if (tag.isEmpty() || o.optBoolean("draft") || o.optBoolean("prerelease")) {
            Release.NONE
        } else {
            Release(tag.removePrefix("v").removePrefix("V"), o.optString("html_url"))
        }
    } catch (e: JSONException) {
        AppLog.log("update", "unreadable answer: ${e.message}")
        Release.NONE
    }

    private fun numbers(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { it.toIntOrNull() ?: 0 }

    /** GitHub's answer; null when it couldn't be fetched (then the stored one stays). */
    private fun fetch(): Release? = try {
        val request = Request.Builder().url(URL).header("Accept", "application/vnd.github+json").build()
        client.newCall(request).execute().use { response ->
            when {
                response.isSuccessful -> parse(response.body.string())
                // 404: the repo has no release yet.
                response.code == 404 -> Release.NONE
                else -> {
                    AppLog.log("update", "check: HTTP ${response.code}")
                    null
                }
            }
        }
    } catch (e: IOException) {
        AppLog.log("update", "check: ${e.javaClass.simpleName} ${e.message}")
        null
    }
}

/**
 * The bar under the IC date on the home screen while a newer version is out: a tap opens its GitHub
 * page, the ✕ hides it until the next version.
 */
@Composable
fun UpdateBanner(scheme: Scheme) {
    val context = LocalContext.current
    val release by BeaconState.update.collectAsState()
    if (release.isNone) {
        return
    }
    val accent = scheme.title.color
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(accent.copy(alpha = 0.12f))
            .clickable {
                AppLog.log("update", "opening the page of ${release.version}")
                context.startActivity(Intent(Intent.ACTION_VIEW, release.url.toUri()))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text("NEW VERSION ${release.version}", color = accent, fontFamily = BeaconFonts.profont, fontSize = 12.sp, letterSpacing = 1.sp)
            Text(
                "You have ${BuildConfig.VERSION_NAME}. Tap to download it; it installs over this one.",
                color = Schemes.TEXT.color,
                fontFamily = BeaconFonts.titillium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.Center) {
            Text(
                "✕",
                modifier = Modifier.clickable { UpdateCheck.dismiss(context) }.padding(horizontal = 14.dp, vertical = 10.dp),
                color = Schemes.MUTED.color,
                fontSize = 16.sp,
            )
        }
    }
}
