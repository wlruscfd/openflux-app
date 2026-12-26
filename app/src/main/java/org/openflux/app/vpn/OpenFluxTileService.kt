package org.openflux.app.vpn

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.openflux.app.MainActivity
import org.openflux.app.OpenFluxApplication
import org.openflux.app.R
import org.openflux.app.data.ConnectionMode

class OpenFluxTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        updateTile(ConnectionHub.state.value)
        listenJob = scope.launch {
            ConnectionHub.state.collect { updateTile(it) }
        }
    }

    override fun onStopListening() {
        listenJob?.cancel()
        listenJob = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val snapshot = ConnectionHub.state.value
        if (snapshot.isStoppable) {
            ConnectionCommands.stop(this, StopReason.User)
            return
        }
        if (snapshot.phase == ConnectionPhase.Stopping) return

        scope.launch {
            val app = application as OpenFluxApplication
            val profileId = app.settingsRepository.activeProfileId.first()
            if (profileId == null) {
                openApp(profileIdToConnect = null)
                return@launch
            }
            val mode = app.settingsRepository.connectionMode.first()
            when (mode) {
                ConnectionMode.SOCKS5 -> ConnectionCommands.startSocks5(this@OpenFluxTileService, profileId, AttemptOrigin.Tile)
                ConnectionMode.VPN -> {
                    if (VpnService.prepare(this@OpenFluxTileService) == null) {
                        ConnectionCommands.startVpnNow(this@OpenFluxTileService, profileId, AttemptOrigin.Tile)
                    } else {
                        openApp(profileIdToConnect = profileId)
                    }
                }
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp(profileIdToConnect: String?) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            if (profileIdToConnect != null) {
                action = MainActivity.ACTION_CONNECT_FROM_TILE
                putExtra(OpenFluxVpnService.EXTRA_PROFILE_ID, profileIdToConnect)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile(snapshot: ConnectionSnapshot) {
        val tile = qsTile ?: return
        val active = when (snapshot.phase) {
            ConnectionPhase.Connecting,
            ConnectionPhase.Establishing,
            ConnectionPhase.Connected,
            ConnectionPhase.Recovering,
            ConnectionPhase.Stopping,
            -> true
            else -> false
        }
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when (snapshot.phase) {
                    ConnectionPhase.Connected -> R.string.tile_subtitle_connected
                    ConnectionPhase.Connecting, ConnectionPhase.Establishing -> R.string.tile_subtitle_connecting
                    ConnectionPhase.Recovering -> R.string.tile_subtitle_recovering
                    ConnectionPhase.Stopping -> R.string.tile_subtitle_stopping
                    ConnectionPhase.PermissionRequired -> R.string.tile_subtitle_permission
                    else -> R.string.tile_subtitle_disconnected
                },
            )
        }
        tile.updateTile()
    }
}
