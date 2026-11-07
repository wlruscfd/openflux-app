package org.openflux.app.data

import android.util.Log
import mobile.Callback
import org.openflux.app.OpenFluxApplication
import mobile.Mobile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CountDownLatch

private const val TAG = "ProfilePinger"

/**
 * A real connection check for one profile: starts the tunnel with that profile's config,
 * waits for the carrier handshake to complete, and reports how long it took. The SOCKS5
 * proxy is global per process, so a ping must run while the user's tunnel is not.
 */
object ProfilePinger {

    const val PING_TIMEOUT_MS = 30_000L

    class PingResult(
        val latencyMs: Long?,
        val error: String?,
    )

    suspend fun ping(profile: Profile, app: OpenFluxApplication): PingResult = withContext(Dispatchers.IO) {
        Mobile.stopSocks5Proxy()
        val port = 18900 + (profile.id.hashCode().mod(400))
        val latch = CountDownLatch(1)
        var status = "starting"
        val cb = object : Callback {
            override fun onStatus(s: String) {
                status = s
                if (s == "connected" || s.startsWith("error") || s == "stopped") latch.countDown()
            }

            override fun onStats(bytesSent: Long, bytesReceived: Long) {}

            override fun onLogEvent(code: String, detail: String) {
                if (code == "dead") latch.countDown()
            }

            override fun onRawLog(line: String) {}
        }
        val t0 = System.currentTimeMillis()
        runCatching {
            Mobile.startSocks5Proxy(
                profile.toStartTunnelConfigJson(scriptsDir = app.transportUpdater.scriptsDir()),
                "127.0.0.1:$port",
                cb,
            )
        }.onFailure {
            return@withContext PingResult(null, it.message ?: "start failed")
        }
        val ok = withTimeoutOrNull(PING_TIMEOUT_MS) {
            latch.await(); status == "connected"
        } ?: false
        val latency = if (ok) System.currentTimeMillis() - t0 else null
        val err = if (!ok) status.takeIf { it.startsWith("error") || status == "stopped" } ?: "timeout" else null
        Log.i(TAG, "ping ${profile.name}: latency=$latency err=$err")
        Mobile.stopSocks5Proxy()
        PingResult(latency, err)
    }
}
