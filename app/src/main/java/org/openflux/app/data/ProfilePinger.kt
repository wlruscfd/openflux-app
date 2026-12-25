package org.openflux.app.data

import android.util.Log
import mobile.Callback
import org.openflux.app.OpenFluxApplication
import org.openflux.app.R
import org.openflux.app.vpn.OpenFluxSocks5Service
import org.openflux.app.vpn.OpenFluxVpnService
import org.openflux.app.vpn.TunnelStatus
import mobile.Mobile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.CountDownLatch

private const val TAG = "ProfilePinger"

object ProfilePinger {

    const val PING_TIMEOUT_MS = 30_000L
    private const val HTTP_TIMEOUT_MS = 8000
    private const val CHECK_URL = "http://cp.cloudflare.com/generate_204"

    class PingResult(
        val latencyMs: Long?,
        val error: String?,
    )

    private val mutex = Mutex()

    suspend fun ping(profile: Profile, app: OpenFluxApplication): PingResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val vpn = OpenFluxVpnService.callback.status.value
            val socks5 = OpenFluxSocks5Service.callback.status.value
            val vpnActive = vpn is TunnelStatus.Connected || vpn is TunnelStatus.Connecting
            val socks5Active = socks5 is TunnelStatus.Connected || socks5 is TunnelStatus.Connecting
            if (vpnActive || socks5Active) {
                return@withContext PingResult(null, app.getString(R.string.ping_stop_vpn))
            }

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
            val startedAt = System.currentTimeMillis()
            try {
                runCatching {
                    Mobile.startSocks5Proxy(
                        profile.toStartTunnelConfigJson(scriptsDir = app.transportUpdater.scriptsDir()),
                        "127.0.0.1:$port",
                        cb,
                    )
                }.onFailure {
                    return@withContext PingResult(null, it.message ?: app.getString(R.string.error_human_unknown))
                }
                val connected = withTimeoutOrNull(PING_TIMEOUT_MS) {
                    latch.await()
                    status == "connected"
                } ?: false
                if (!connected) {
                    val reason = if (status.startsWith("error")) {
                        HumanErrors.messageFor(status)
                    } else {
                        R.string.error_human_timeout
                    }
                    return@withContext PingResult(null, app.getString(reason))
                }
                val latency = try {
                    measureLatency(port)
                } catch (e: IOException) {
                    Log.i(TAG, "ping ${profile.name}: http failed: ${e.message}")
                    return@withContext PingResult(null, HumanErrors.messageFor(e.message ?: "").let(app::getString))
                }
                Log.i(TAG, "ping ${profile.name}: connect=${System.currentTimeMillis() - startedAt}ms latency=${latency}ms")
                PingResult(latency, null)
            } finally {
                Mobile.stopSocks5Proxy()
            }
        }
    }

    private fun measureLatency(port: Int): Long {
        httpProbe(port)
        var best = Long.MAX_VALUE
        repeat(2) {
            val startedAt = System.nanoTime()
            httpProbe(port)
            best = minOf(best, (System.nanoTime() - startedAt) / 1_000_000)
        }
        return best.coerceAtLeast(1)
    }

    private fun httpProbe(port: Int) {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
        val connection = URL(CHECK_URL).openConnection(proxy) as HttpURLConnection
        try {
            connection.connectTimeout = HTTP_TIMEOUT_MS
            connection.readTimeout = HTTP_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.requestMethod = "GET"
            val code = connection.responseCode
            if (code !in 200..399) throw IOException("HTTP $code")
        } finally {
            connection.disconnect()
        }
    }
}
