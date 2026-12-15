package nl.eosfrontier.beacon

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Live state shared by the service, the screens, the notifications and the widget. Written on the
 * main thread only.
 */
object BeaconState {
    val connection = MutableStateFlow(ConnectionState.STOPPED)

    /** Since when the app is online or offline (epoch millis), 0 when unknown. */
    val connectionSince = MutableStateFlow(0L)

    /** Why the app is offline, e.g. "No address set". Empty while online. */
    val connectionProblem = MutableStateFlow("")

    /** Beacon's alert level, e.g. "Code Green - All clear". */
    val alertLevel = MutableStateFlow("")

    /** Portal status code: ok, active, unstable, multirequest, shutdown or maintenance. */
    val portalStatus = MutableStateFlow("ok")

    /** Canopy (orb) status code: active or inactive. */
    val canopyStatus = MutableStateFlow("active")

    /** Devices connected to Beacon, this phone included. */
    val connectedDevices = MutableStateFlow(0)

    /** The in-character date, e.g. "4 WEDNESDAY NOVEMBER 240NT". */
    val icDate = MutableStateFlow("")

    /** What is active now, after Beacon's priority rule. */
    val active = MutableStateFlow(ActiveBroadcast(Broadcast.STANDBY, emptyList()))

    /** The last broadcasts, newest first (resets left out). */
    val recent = MutableStateFlow<List<Broadcast>>(emptyList())

    /** On, vibration only, or off; set with [Sound.set]. */
    val soundMode = MutableStateFlow(SoundMode.ON)

    /** A newer version on GitHub, or [Release.NONE]; see [UpdateCheck]. */
    val update = MutableStateFlow(Release.NONE)

    /** What Beacon sent that the app doesn't understand ("Beacon changed"); empty when all is as expected. See [BeaconCheck]. */
    val beaconProblems = MutableStateFlow<List<String>>(emptyList())
}
