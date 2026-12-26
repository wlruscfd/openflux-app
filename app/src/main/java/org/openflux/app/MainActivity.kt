package org.openflux.app

import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.openflux.app.ui.OpenFluxNavHost
import org.openflux.app.ui.theme.OpenFluxTheme
import org.openflux.app.vpn.AttemptToken
import org.openflux.app.vpn.ConnectionCommands
import org.openflux.app.vpn.ConnectionHub
import org.openflux.app.vpn.ConnectionPhase
import org.openflux.app.vpn.OpenFluxVpnService
import org.openflux.app.vpn.SessionMode
import org.openflux.app.vpn.StopReason

class MainActivity : ComponentActivity() {

    private var pendingVpnToken: AttemptToken? = null

    // MainActivity is launchMode="singleTask", so onNewIntent handles the deep link, not a fresh onCreate.
    private var deepLinkUri by mutableStateOf<Uri?>(null)

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val token = pendingVpnToken ?: currentPermissionToken()
        pendingVpnToken = null
        if (token == null) return@registerForActivityResult
        if (result.resultCode == RESULT_OK) {
            ConnectionCommands.grantVpnPermission(this, token)
        } else {
            ConnectionCommands.denyVpnPermission(this, token, getString(R.string.connection_error_permission_denied))
        }
    }

    private fun currentPermissionToken(): AttemptToken? {
        val snapshot = ConnectionHub.state.value
        if (snapshot.phase != ConnectionPhase.PermissionRequired) return null
        val profileId = snapshot.profileId ?: return null
        if (snapshot.mode != SessionMode.VPN || snapshot.attemptId == 0L) return null
        return AttemptToken(snapshot.attemptId, SessionMode.VPN, profileId)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* connecting proceeds regardless; the foreground notification just won't show without it pre-33 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        deepLinkUri = intent?.data
        handleTileConnectIntent(intent)

        setContent {
            CompositionLocalProvider(LocalOpenFluxApp provides application as OpenFluxApplication) {
                OpenFluxTheme {
                    OpenFluxNavHost(
                        onConnectRequested = ::requestConnect,
                        onDisconnectRequested = ::disconnect,
                        onSocks5Requested = ::startSocks5Service,
                        onSocks5StopRequested = ::stopSocks5Service,
                        deepLinkUri = deepLinkUri,
                        onDeepLinkHandled = { deepLinkUri = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkUri = intent.data
        handleTileConnectIntent(intent)
    }

    // Only needed the first time: Android's VPN consent dialog can't be shown from a TileService.
    private fun handleTileConnectIntent(intent: Intent?) {
        if (intent?.action != ACTION_CONNECT_FROM_TILE) return
        intent.getStringExtra(OpenFluxVpnService.EXTRA_PROFILE_ID)?.let(::requestConnect)
    }

    private fun requestConnect(profileId: String) {
        val live = ConnectionHub.state.value
        if (live.phase == ConnectionPhase.Stopping) return
        if (live.isStoppable) {
            disconnect()
            return
        }
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            pendingVpnToken = ConnectionCommands.beginVpnPermission(this, profileId)
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            pendingVpnToken = null
            ConnectionCommands.startVpnNow(this, profileId)
        }
    }

    private fun disconnect() {
        pendingVpnToken = null
        ConnectionCommands.stop(this, StopReason.User)
    }

    private fun startSocks5Service(profileId: String) {
        pendingVpnToken = null
        ConnectionCommands.startSocks5(this, profileId)
    }

    private fun stopSocks5Service() {
        pendingVpnToken = null
        ConnectionCommands.stop(this, StopReason.User)
    }

    companion object {
        /** See handleTileConnectIntent - OpenFluxTileService's own consent hand-off. */
        const val ACTION_CONNECT_FROM_TILE = "org.openflux.app.action.CONNECT_FROM_TILE"
    }
}
