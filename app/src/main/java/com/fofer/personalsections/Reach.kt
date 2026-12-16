package com.fofer.personalsections

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Can the TV reach the server right now, and Tailscale help.
 *
 * The check only opens a connection to the server's port and closes it again; nothing is sent.
 *
 * Tailscale is turned on and off with the broadcasts its Android app accepts from automation
 * apps such as Tasker (action com.tailscale.ipn.CONNECT_VPN / DISCONNECT_VPN, receiver
 * com.tailscale.ipn.IPNReceiver). These names come from Tailscale's app code and community
 * posts, not an official API page, so they may change.
 */
object Reach {
    const val TS_PACKAGE = "com.tailscale.ipn"
    const val TS_RECEIVER = "com.tailscale.ipn.IPNReceiver"
    const val TS_CONNECT = "com.tailscale.ipn.CONNECT_VPN"
    const val TS_DISCONNECT = "com.tailscale.ipn.DISCONNECT_VPN"
    private const val TAG = "PersonalSections"
    /** How long after leaving the app before Tailscale is turned off, so a quick trip out doesn't flap it. */
    private const val OFF_DELAY_MS = 20_000L
    /** The one scheduled "turn Tailscale off" job; a new one replaces an older one. */
    private const val OFF_WORK = "tailscale-off"

    /** "http://100.1.2.3:8089/x" -> ("100.1.2.3", 8089). Null if the address can't be read. */
    fun hostPort(server: String): Pair<String, Int>? = try {
        val u = URI(server)
        val host = u.host ?: return null
        val port = if (u.port > 0) u.port else if (u.scheme.equals("https", true)) 443 else 80
        host.trim('[', ']') to port
    } catch (_: Exception) { null }

    /**
     * Tailscale's own addresses: 100.64.0.0/10, fd7a:115c:a1e0::/48, *.ts.net names, and a bare
     * name with no dots (a Tailscale short name such as "mediaserver").
     */
    fun isTailscaleHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']').trimEnd('.')
        if (h.endsWith(".ts.net")) return true
        if (h.isNotEmpty() && !h.contains('.') && !h.contains(':') && h != "localhost") return true
        if (h.startsWith("fd7a:115c:a1e0:")) return true
        val parts = h.split('.')
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        return nums[0] == 100 && nums[1] in 64..127
    }

    fun isTailscaleServer(server: String): Boolean = hostPort(server)?.let { isTailscaleHost(it.first) } ?: false

    /** True when a connection to the server's port opens within the timeout. */
    suspend fun reachable(server: String, timeoutMs: Int = 3_000): Boolean = withContext(Dispatchers.IO) {
        val (host, port) = hostPort(server) ?: return@withContext false
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun tailscaleInstalled(c: Context): Boolean = try {
        @Suppress("DEPRECATION")
        c.packageManager.getApplicationInfo(TS_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Opens the Tailscale app. False if it isn't installed. */
    fun openTailscale(c: Context): Boolean {
        val pm = c.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(TS_PACKAGE) ?: pm.getLaunchIntentForPackage(TS_PACKAGE) ?: return false
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    private fun send(c: Context, action: String) {
        c.sendBroadcast(Intent(action).setClassName(TS_PACKAGE, TS_RECEIVER))
        Log.i(TAG, "sent $action to Tailscale")
    }

    /** True when any VPN (Tailscale or another) is connected on this device. */
    fun vpnActive(c: Context): Boolean {
        val cm: ConnectivityManager = c.getSystemService(ConnectivityManager::class.java) ?: return false
        return try {
            @Suppress("DEPRECATION")
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        } catch (_: Exception) {
            false
        }
    }

    /** The setting is on, Tailscale is installed and the server is a Tailscale address. */
    fun autoApplies(c: Context, server: String): Boolean =
        Prefs.autoTailscale(c) && server.isNotEmpty() && isTailscaleServer(server) && tailscaleInstalled(c)

    /**
     * Asks Tailscale to connect when the setting applies and no VPN is on yet. Only then is
     * Tailscale marked as turned on by this app, so a Tailscale that was already on when the app
     * opened is never turned off by it. Returns true if the request was sent.
     */
    fun startIfNeeded(c: Context, server: String = Prefs.server(c)): Boolean {
        if (!autoApplies(c, server)) return false
        if (vpnActive(c)) {
            Log.i(TAG, "a VPN is already on" + if (Prefs.tailscaleByApp(c)) " (turned on earlier by this app)" else ", so this app will leave it alone")
            return false
        }
        send(c, TS_CONNECT)
        Prefs.setTailscaleByApp(c, true)
        return true
    }

    /** Checks the server a few times over about ten seconds while Tailscale connects. */
    suspend fun waitForServer(server: String): Boolean {
        for (wait in listOf(2_000L, 3_000L, 5_000L)) {
            delay(wait)
            if (reachable(server)) return true
        }
        return false
    }

    /**
     * The app came to the front: cancel a pending turn-off, and turn Tailscale on if the setting asks.
     */
    fun appForeground(c: Context) {
        val app = c.applicationContext
        try {
            WorkManager.getInstance(app).cancelUniqueWork(OFF_WORK)
        } catch (e: Exception) {
            Log.w(TAG, "couldn't cancel the Tailscale turn-off", e)
        }
        try {
            startIfNeeded(app)
        } catch (e: Exception) {
            Log.w(TAG, "couldn't ask Tailscale to connect", e)
        }
    }

    /**
     * Every screen of the app is gone from view (not a hand-off between screens, such as opening
     * the player). If this app turned Tailscale on, turn it off again after a short wait.
     *
     * The wait runs as a WorkManager job, not a timer inside the app. Android freezes or ends an
     * app soon after it leaves the screen, and a timer inside a frozen or ended app never fires,
     * which is how the turn-off was being missed. A WorkManager job is run by the system, so it
     * still happens after the app has been frozen or closed.
     */
    fun appBackground(c: Context) {
        val app = c.applicationContext
        if (!Prefs.tailscaleByApp(app)) {
            Log.i(TAG, "left the app; Tailscale wasn't turned on by this app, so it stays as it is")
            return
        }
        try {
            val job = OneTimeWorkRequestBuilder<TailscaleOffWorker>()
                .setInitialDelay(OFF_DELAY_MS, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(app).enqueueUniqueWork(OFF_WORK, ExistingWorkPolicy.REPLACE, job)
            Log.i(TAG, "left the app; Tailscale will be asked to disconnect in about ${OFF_DELAY_MS / 1000} s")
        } catch (e: Exception) {
            Log.w(TAG, "couldn't schedule the Tailscale turn-off, so asking now", e)
            turnOffIfLeft(app)
        }
    }

    /** Run by the scheduled job: turn Tailscale off if the app is still out of view and turned it on. */
    fun turnOffIfLeft(c: Context) {
        when {
            App.visibleScreens > 0 -> Log.i(TAG, "back in the app, so Tailscale stays on")
            !Prefs.tailscaleByApp(c) -> Log.i(TAG, "Tailscale wasn't turned on by this app, so it stays as it is")
            else -> {
                try {
                    send(c, TS_DISCONNECT)
                } catch (e: Exception) {
                    Log.w(TAG, "couldn't ask Tailscale to disconnect", e)
                }
                Prefs.setTailscaleByApp(c, false)
            }
        }
    }
}

/** The scheduled turn-off from [Reach.appBackground]. */
class TailscaleOffWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Reach.turnOffIfLeft(applicationContext)
        return Result.success()
    }
}
