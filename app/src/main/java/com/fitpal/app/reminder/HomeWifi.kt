package com.fitpal.app.reminder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The weigh-in's "Only when I'm home" (spec 20 §3): which Wi-Fi the phone is on, by name.
 *
 * Android treats a Wi-Fi name as location: it's only readable with fine location permission (and, from the
 * background — the reminder's alarm — with "Allow all the time"), and with location services on. Anything else
 * reads as null, and the caller stays quiet rather than guessing.
 */
object HomeWifi {

    enum class Problem { NO_PERMISSION, NO_BACKGROUND_PERMISSION, LOCATION_OFF }

    fun hasForegroundPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationOn(context: Context): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lm.isLocationEnabled
        else lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) || lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
    }

    /** What stops the reminder from seeing the Wi-Fi name, or null when nothing does. */
    fun problem(context: Context): Problem? = when {
        !hasForegroundPermission(context) -> Problem.NO_PERMISSION
        !hasBackgroundPermission(context) -> Problem.NO_BACKGROUND_PERMISSION
        !locationOn(context) -> Problem.LOCATION_OFF
        else -> null
    }

    /** The connected Wi-Fi's name without quotes, or null (not on Wi-Fi, no permission, hidden by Android). */
    suspend fun currentSsid(context: Context): String? {
        if (!hasForegroundPermission(context)) return null
        val fromCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ssidFromCallback(context) else null
        return fromCallback ?: ssidFromWifiManager(context)
    }

    /** Same name? Quotes and surrounding spaces don't count; case does (two networks can differ only by it). */
    fun sameNetwork(a: String?, b: String?): Boolean {
        val x = clean(a) ?: return false
        val y = clean(b) ?: return false
        return x == y
    }

    /** On one of the [saved] networks? */
    fun isHome(current: String?, saved: List<String>): Boolean = saved.any { sameNetwork(current, it) }

    fun clean(raw: String?): String? {
        val s = raw?.trim()?.removeSurrounding("\"")?.trim() ?: return null
        if (s.isEmpty() || s.equals(WifiManager.UNKNOWN_SSID.removeSurrounding("\""), ignoreCase = true) || s == "<unknown ssid>") return null
        return s
    }

    @Suppress("DEPRECATION")
    private fun ssidFromWifiManager(context: Context): String? = runCatching {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        clean(wm.connectionInfo?.ssid)
    }.getOrNull()

    /** Android 12+: the unredacted WifiInfo only reaches a callback registered with FLAG_INCLUDE_LOCATION_INFO. */
    private suspend fun ssidFromCallback(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        return withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { cont ->
                val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        val ssid = clean((caps.transportInfo as? WifiInfo)?.ssid)
                        if (ssid != null && cont.isActive) {
                            runCatching { cm.unregisterNetworkCallback(this) }
                            cont.resume(ssid)
                        }
                    }
                }
                runCatching { cm.registerNetworkCallback(request, callback) }.onFailure { if (cont.isActive) cont.resume(null) }
                // Unregistered as soon as an answer arrives (above), or here on the timeout.
                cont.invokeOnCancellation { runCatching { cm.unregisterNetworkCallback(callback) } }
            }
        }
    }
}
