package org.openflux.app.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import mobile.Mobile
import mobile.Protector
import org.openflux.app.MainActivity
import org.openflux.app.OpenFluxApplication
import org.openflux.app.R
import org.openflux.app.data.BALANCER_PROFILE_ID
import org.openflux.app.data.ManualTransport
import org.openflux.app.data.ProfileBalancer
import org.openflux.app.data.SplitTunnelMode
import org.openflux.app.data.isReadyToConnect
import org.openflux.app.data.toStartTunnelConfigJson

class OpenFluxVpnService : VpnService(), Protector {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var establishedFd: Int? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var healthChecker: TunnelHealthChecker? = null
    private var stateObserverJob: Job? = null
    private var latestToken: AttemptToken? = null
    private var activeProfileName: String? = null

    override fun protect(fd: Long): Boolean = super.protect(fd.toInt())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == null) {
            serviceScope.launch {
                val token = ConnectionCommands.restoreDesired(applicationContext, SessionMode.VPN)
                if (token == null) {
                    stopSelf()
                } else {
                    connect(token)
                }
            }
            return START_STICKY
        }
        when (intent.action) {
            ACTION_DISCONNECT -> {
                startForeground(NOTIFICATION_ID, buildNotification())
                val attemptId = intent.getLongExtra(ConnectionCommands.EXTRA_ATTEMPT_ID, 0L).takeIf { it > 0L }
                val reason = runCatching {
                    StopReason.valueOf(intent.getStringExtra(ConnectionCommands.EXTRA_STOP_REASON).orEmpty())
                }.getOrDefault(StopReason.User)
                val handle = ConnectionCommands.handleStopIntent(applicationContext, SessionMode.VPN, attemptId, reason)
                stopAttempt(handle)
                return START_NOT_STICKY
            }
            ACTION_CONNECT -> {
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
                if (profileId == null) {
                    finishStaleStart()
                    return START_NOT_STICKY
                }
                val attemptId = intent.getLongExtra(ConnectionCommands.EXTRA_ATTEMPT_ID, 0L)
                val token = resolveToken(profileId, attemptId)
                if (token == null) {
                    finishStaleStart()
                    return START_NOT_STICKY
                }
                connect(token)
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun finishStaleStart() {
        startForeground(NOTIFICATION_ID, buildNotification())
        if (ConnectionHub.liveAttempt(SessionMode.VPN) == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun resolveToken(profileId: String, attemptId: Long): AttemptToken? {
        if (attemptId > 0L) {
            val token = AttemptToken(attemptId, SessionMode.VPN, profileId)
            return token.takeIf { ConnectionHub.machine.isCurrent(it) }
        }
        val live = ConnectionHub.liveAttempt(SessionMode.VPN)
        if (live != null && live.profileId == profileId) return live
        val token = ConnectionHub.machine.beginAttempt(SessionMode.VPN, profileId, AttemptOrigin.User)
        ConnectionPersistence(applicationContext).clearDesired()
        return token
    }

    private fun connect(token: AttemptToken) {
        latestToken = token
        startForeground(NOTIFICATION_ID, buildNotification())
        observeState(token)
        serviceScope.launch {
            ConnectionHub.startMutex.withLock {
                runConnect(token)
            }
        }
    }

    private suspend fun runConnect(token: AttemptToken) {
        val machine = ConnectionHub.machine
        if (!machine.isCurrent(token)) return
        ConnectionHub.gate.releaseOwner()
        if (!machine.isCurrent(token)) return

        healthChecker?.stop()
        healthChecker = null
        unregisterNetworkCallback()
        clearOneWayTrafficAlert()

        val app = application as OpenFluxApplication
        val profile = app.profileRepository.getById(token.profileId)
        if (profile == null) {
            failAttempt(token, "profile not found", null, recordFailure = false)
            return
        }
        if (!profile.isReadyToConnect) {
            val reason = if (profile.manualTransport == ManualTransport.LEGACY) {
                "this profile uses a removed transport - open the profile and pick a supported one"
            } else {
                "key not resolved yet - open the profile and tap \"Check key\""
            }
            failAttempt(token, reason, profile, recordFailure = true)
            return
        }
        activeProfileName = profile.name

        if (!machine.isCurrent(token)) return

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(profile.mtu)
            .addAddress(VPN_ADDRESS_V4, 24)
            .addAddress(VPN_ADDRESS_V6, 128)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .addDnsServer(VPN_DNS_SERVER)
        applySplitTunneling(app, builder)

        val siteSplitMode = app.settingsRepository.splitTunnelSitesMode.first()
        val siteSplitSites = app.settingsRepository.splitTunnelSites.first()
        val scriptsDir = app.transportUpdater.scriptsDir()

        val pfd: ParcelFileDescriptor? = try {
            builder.establish()
        } catch (t: Throwable) {
            if (machine.isCurrent(token)) failAttempt(token, t.message ?: "VPN permission not granted", profile, recordFailure = false)
            return
        }
        if (pfd == null) {
            if (machine.isCurrent(token)) failAttempt(token, "VPN permission not granted", profile, recordFailure = false)
            return
        }
        val fd = pfd.detachFd()
        establishedFd = fd
        if (!machine.isCurrent(token)) {
            releaseEstablishedFd()
            return
        }
        machine.markInterfaceReady(token)
        val callback = ConnectionHub.callback(token)
        val started = try {
            ConnectionHub.gate.start(
                token = token,
                isCurrent = { machine.isCurrent(token) },
                startAction = {
                    Mobile.startTunnel(
                        fd.toLong(),
                        profile.toStartTunnelConfigJson(
                            siteSplitMode,
                            siteSplitSites,
                            scriptsDir = scriptsDir,
                            dnsListen = VPN_DNS_SERVER,
                        ),
                        this@OpenFluxVpnService,
                        callback,
                    )
                },
            )
        } catch (t: Throwable) {
            failAttempt(token, t.message ?: "startTunnel failed", profile, recordFailure = true)
            return
        }
        if (!started) {
            releaseEstablishedFd()
            return
        }
        establishedFd = null
        if (!machine.isCurrent(token)) {
            ConnectionHub.gate.stopOwned(token.id, SessionMode.VPN)
            return
        }

        ConnectionPersistence(applicationContext).saveDesired(profile.id, SessionMode.VPN)
        app.settingsRepository.setLastConnectedProfileId(profile.id)
        app.profileHealthStore.recordSuccess(profile.id)
        if (profile.autoReconnect) registerNetworkCallback(token)
        val checker = TunnelHealthChecker(serviceScope, machine, token, { ok ->
            if (machine.setConnectivity(token, ok)) {
                if (ok == false) handleOneWayTraffic(token) else clearOneWayTrafficAlert()
            }
        }, "vpn")
        healthChecker = checker
        checker.start()
    }

    private fun releaseEstablishedFd() {
        val fd = establishedFd ?: return
        establishedFd = null
        runCatching {
            if (java.io.File("/proc/self/fd/$fd").exists()) {
                ParcelFileDescriptor.adoptFd(fd).close()
            }
        }
    }

    private fun observeState(token: AttemptToken) {
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            ConnectionHub.state.collect { snapshot ->
                if (snapshot.attemptId == token.id && snapshot.mode == SessionMode.VPN && snapshot.isActive) {
                    updateNotification()
                }
            }
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val snapshot = ConnectionHub.state.value
        val attemptId = snapshot.attemptId
        val text = when (snapshot.phase) {
            ConnectionPhase.Connecting -> getString(R.string.vpn_notification_connecting)
            ConnectionPhase.Establishing -> getString(R.string.vpn_notification_establishing)
            ConnectionPhase.Connected -> getString(R.string.vpn_notification_connected, activeProfileName.orEmpty())
            ConnectionPhase.Recovering -> getString(R.string.vpn_notification_recovering)
            ConnectionPhase.Stopping -> getString(R.string.vpn_notification_stopping)
            else -> getString(R.string.vpn_notification_connecting)
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnectIntent = PendingIntent.getService(
            this, 0, Intent(this, OpenFluxVpnService::class.java)
                .setAction(ACTION_DISCONNECT)
                .putExtra(ConnectionCommands.EXTRA_ATTEMPT_ID, attemptId)
                .putExtra(ConnectionCommands.EXTRA_STOP_REASON, StopReason.User.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, OpenFluxApplication.VPN_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.vpn_notification_disconnect_action), disconnectIntent)
            .setOngoing(true)
            .build()
    }

    private fun stopAttempt(handle: StopHandle) {
        serviceScope.launch {
            ConnectionHub.startMutex.withLock {
                val snapshot = ConnectionHub.state.value
                val keepRunningForNewer = snapshot.mode == SessionMode.VPN &&
                    snapshot.attemptId != 0L &&
                    snapshot.attemptId != handle.attemptId &&
                    snapshot.phase != ConnectionPhase.PermissionRequired &&
                    snapshot.isActive
                if (handle.attemptId > 0L) {
                    ConnectionHub.gate.stopOwned(handle.attemptId, SessionMode.VPN)
                }
                if (!keepRunningForNewer) {
                    if (latestToken == null || latestToken?.id == handle.attemptId) {
                        latestToken = null
                    }
                    healthChecker?.stop()
                    healthChecker = null
                    unregisterNetworkCallback()
                    clearOneWayTrafficAlert()
                    releaseEstablishedFd()
                    ConnectionHub.machine.finishStop(handle)
                    stateObserverJob?.cancel()
                    stateObserverJob = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun failAttempt(
        token: AttemptToken,
        message: String,
        profile: org.openflux.app.data.Profile?,
        recordFailure: Boolean,
    ) {
        val machine = ConnectionHub.machine
        val applied = machine.fail(token, message)
        val snapshotAfter = ConnectionHub.state.value
        val ownsError = snapshotAfter.attemptId == token.id &&
            snapshotAfter.phase == ConnectionPhase.Error
        if (applied && ownsError) {
            ConnectionPersistence(applicationContext).clearDesired()
            if (recordFailure && profile != null) {
                val app = application as OpenFluxApplication
                app.profileHealthStore.recordFailure(profile.id, message)
            }
        }
        ConnectionHub.gate.stopOwned(token.id, SessionMode.VPN)
        releaseEstablishedFd()
        healthChecker?.stop()
        healthChecker = null
        unregisterNetworkCallback()
        clearOneWayTrafficAlert()
        if (snapshotAfter.phase == ConnectionPhase.Stopping && snapshotAfter.attemptId == token.id) return
        val newerServiceActive = snapshotAfter.isActive &&
            snapshotAfter.attemptId != token.id &&
            !(snapshotAfter.mode == SessionMode.VPN && snapshotAfter.phase == ConnectionPhase.PermissionRequired)
        if (!newerServiceActive && (latestToken == null || latestToken?.id == token.id)) {
            latestToken = null
            stateObserverJob?.cancel()
            stateObserverJob = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun registerNetworkCallback(token: AttemptToken) {
        unregisterNetworkCallback()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        var initialized = false
        var lastChangeAt = 0L
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!initialized) {
                    initialized = true
                    return
                }
                notifyNetworkChange(token)
            }

            override fun onLost(network: Network) {
                if (initialized) notifyNetworkChange(token)
            }

            private fun notifyNetworkChange(t: AttemptToken) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastChangeAt < NETWORK_CHANGE_DEBOUNCE_MS) return
                val snapshot = ConnectionHub.state.value
                if (!ConnectionHub.machine.isCurrent(t) || snapshot.mode != SessionMode.VPN || !snapshot.isStoppable) return
                lastChangeAt = now
                ConnectionHub.machine.beginRecovery(t)
                runCatching { Mobile.networkChanged() }
            }
        }
        runCatching { cm.registerNetworkCallback(request, cb) }.onSuccess { networkCallback = cb }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private suspend fun applySplitTunneling(app: OpenFluxApplication, builder: Builder) {
        val mode = app.settingsRepository.splitTunnelMode.first()
        if (mode != SplitTunnelMode.INCLUDE) {
            for (pkg in setOf(packageName) + WEBVIEW_PACKAGES) {
                try {
                    builder.addDisallowedApplication(pkg)
                } catch (e: PackageManager.NameNotFoundException) {
                }
            }
        }
        if (mode == SplitTunnelMode.OFF) return
        val packages = app.settingsRepository.splitTunnelApps.first()
        for (pkg in packages) {
            try {
                when (mode) {
                    SplitTunnelMode.EXCLUDE -> builder.addDisallowedApplication(pkg)
                    SplitTunnelMode.INCLUDE -> if (pkg != packageName) builder.addAllowedApplication(pkg)
                    SplitTunnelMode.OFF -> Unit
                }
            } catch (e: PackageManager.NameNotFoundException) {
            }
        }
    }

    override fun onRevoke() {
        val token = latestToken
        val machine = ConnectionHub.machine
        val snapshot = ConnectionHub.state.value
        val wasCurrent = token != null && machine.isCurrent(token) && snapshot.mode == SessionMode.VPN && snapshot.isStoppable
        if (wasCurrent) {
            val activeToken = token!!
            val message = getString(R.string.connection_error_permission_revoked)
            machine.fail(activeToken, message)
            ConnectionPersistence(applicationContext).clearDesired()
            ConnectionHub.logs.appendLifecycle("error:$message")
        }
        serviceScope.launch {
            ConnectionHub.startMutex.withLock {
                if (token != null) ConnectionHub.gate.stopOwned(token.id, SessionMode.VPN)
                val current = ConnectionHub.state.value
                val keepForNewer = token != null &&
                    current.mode == SessionMode.VPN &&
                    current.attemptId != token.id &&
                    current.isActive &&
                    current.phase != ConnectionPhase.PermissionRequired &&
                    current.phase != ConnectionPhase.Stopping
                if (!keepForNewer) {
                    releaseEstablishedFd()
                    healthChecker?.stop()
                    healthChecker = null
                    unregisterNetworkCallback()
                    clearOneWayTrafficAlert()
                    if (latestToken == null || latestToken?.id == token?.id) latestToken = null
                    stateObserverJob?.cancel()
                    stateObserverJob = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onDestroy() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        healthChecker?.stop()
        healthChecker = null
        unregisterNetworkCallback()
        clearOneWayTrafficAlert()
        latestToken?.let { token ->
            val machine = ConnectionHub.machine
            if (machine.isCurrent(token)) {
                machine.fail(token, "service stopped")
                ConnectionPersistence(applicationContext).clearDesired()
                ConnectionHub.logs.appendLifecycle("error:service stopped")
            } else {
                val snapshot = ConnectionHub.state.value
                if (snapshot.phase == ConnectionPhase.Stopping && snapshot.attemptId == token.id) {
                    machine.finishStop(StopHandle(token.id, SessionMode.VPN, snapshot.stopReason ?: StopReason.User))
                }
            }
            ConnectionHub.gate.stopOwned(token.id, SessionMode.VPN)
        }
        releaseEstablishedFd()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleOneWayTraffic(token: AttemptToken) {
        postOneWayTrafficAlert()
        val snapshot = ConnectionHub.state.value
        if (snapshot.attemptId != token.id) return
        val profileId = snapshot.profileId ?: return
        val app = application as OpenFluxApplication
        app.profileHealthStore.recordFailure(profileId, "one-way traffic")
        serviceScope.launch {
            if (app.settingsRepository.activeProfileId.first() != BALANCER_PROFILE_ID) return@launch
            val profiles = app.profileRepository.observeAll().first()
            val next = ProfileBalancer.pick(profiles, app.profileHealthStore.health.value, app.profileHealthStore::isInCooldown)
            if (next != null && next.id != profileId && ConnectionHub.machine.isCurrent(token)) {
                ConnectionCommands.startVpnNow(applicationContext, next.id, AttemptOrigin.Balancer)
            }
        }
    }

    private fun postOneWayTrafficAlert() {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, OpenFluxApplication.ALERTS_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.alerts_one_way_traffic_title))
            .setContentText(getString(R.string.alerts_one_way_traffic_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.alerts_one_way_traffic_text)))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        getSystemService(android.app.NotificationManager::class.java).notify(ONE_WAY_ALERT_NOTIFICATION_ID, notification)
    }

    private fun clearOneWayTrafficAlert() {
        getSystemService(android.app.NotificationManager::class.java).cancel(ONE_WAY_ALERT_NOTIFICATION_ID)
    }

    companion object {
        const val ACTION_CONNECT = "org.openflux.app.action.CONNECT"
        const val ACTION_DISCONNECT = "org.openflux.app.action.DISCONNECT"
        const val EXTRA_PROFILE_ID = "profile_id"

        private const val NOTIFICATION_ID = 1
        private const val ONE_WAY_ALERT_NOTIFICATION_ID = 3
        private const val VPN_ADDRESS_V4 = "10.111.0.2"
        private const val VPN_ADDRESS_V6 = "fd00:6f70:666c::2"
        private const val VPN_DNS_SERVER = "10.111.0.1"
        private const val NETWORK_CHANGE_DEBOUNCE_MS = 5000L
        private val WEBVIEW_PACKAGES = setOf("com.google.android.webview", "com.android.webview")
    }
}
