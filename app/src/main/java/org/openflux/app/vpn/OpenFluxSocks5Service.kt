package org.openflux.app.vpn

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import mobile.Mobile
import org.openflux.app.MainActivity
import org.openflux.app.OpenFluxApplication
import org.openflux.app.R
import org.openflux.app.data.BALANCER_PROFILE_ID
import org.openflux.app.data.ManualTransport
import org.openflux.app.data.ProfileBalancer
import org.openflux.app.data.isReadyToConnect
import org.openflux.app.data.toStartTunnelConfigJson

class OpenFluxSocks5Service : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var healthChecker: TunnelHealthChecker? = null
    private var stateObserverJob: Job? = null
    private var latestToken: AttemptToken? = null
    private var activeListenAddr: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == null) {
            serviceScope.launch {
                val token = ConnectionCommands.restoreDesired(applicationContext, SessionMode.SOCKS5)
                if (token == null) {
                    stopSelf()
                } else {
                    startToken(token)
                }
            }
            return START_STICKY
        }
        return when (intent.action) {
            ACTION_STOP -> {
                startForeground(NOTIFICATION_ID, buildNotification())
                val attemptId = intent.getLongExtra(ConnectionCommands.EXTRA_ATTEMPT_ID, 0L).takeIf { it > 0L }
                val reason = runCatching {
                    StopReason.valueOf(intent.getStringExtra(ConnectionCommands.EXTRA_STOP_REASON).orEmpty())
                }.getOrDefault(StopReason.User)
                val handle = ConnectionCommands.handleStopIntent(applicationContext, SessionMode.SOCKS5, attemptId, reason)
                stopAttempt(handle)
                START_NOT_STICKY
            }
            ACTION_START -> {
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
                if (profileId == null) {
                    finishStaleStart()
                    START_NOT_STICKY
                } else {
                    val attemptId = intent.getLongExtra(ConnectionCommands.EXTRA_ATTEMPT_ID, 0L)
                    val token = resolveToken(profileId, attemptId)
                    if (token == null) {
                        finishStaleStart()
                        START_NOT_STICKY
                    } else {
                        startToken(token)
                        START_STICKY
                    }
                }
            }
            else -> START_NOT_STICKY
        }
    }

    private fun finishStaleStart() {
        startForeground(NOTIFICATION_ID, buildNotification())
        if (ConnectionHub.liveAttempt(SessionMode.SOCKS5) == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun resolveToken(profileId: String, attemptId: Long): AttemptToken? {
        if (attemptId > 0L) {
            val token = AttemptToken(attemptId, SessionMode.SOCKS5, profileId)
            return token.takeIf { ConnectionHub.machine.isCurrent(it) }
        }
        val live = ConnectionHub.liveAttempt(SessionMode.SOCKS5)
        if (live != null && live.profileId == profileId) return live
        val token = ConnectionHub.machine.beginAttempt(SessionMode.SOCKS5, profileId, AttemptOrigin.User)
        ConnectionPersistence(applicationContext).clearDesired()
        return token
    }

    private fun startToken(token: AttemptToken) {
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

        val port = app.settingsRepository.socks5Port.first()
        val listenAddr = "127.0.0.1:$port"
        activeListenAddr = listenAddr
        val scriptsDir = app.transportUpdater.scriptsDir()
        val callback = ConnectionHub.callback(token)
        val started = try {
            ConnectionHub.gate.start(
                token = token,
                isCurrent = { machine.isCurrent(token) },
                startAction = {
                    Mobile.startSocks5Proxy(
                        profile.toStartTunnelConfigJson(scriptsDir = scriptsDir),
                        listenAddr,
                        callback,
                    )
                },
            )
        } catch (t: Throwable) {
            failAttempt(token, t.message ?: "startSocks5Proxy failed", profile, recordFailure = true)
            return
        }
        if (!started) return
        if (!machine.isCurrent(token)) {
            ConnectionHub.gate.stopOwned(token.id, SessionMode.SOCKS5)
            return
        }
        machine.markInterfaceReady(token)
        if (!machine.isCurrent(token)) {
            ConnectionHub.gate.stopOwned(token.id, SessionMode.SOCKS5)
            return
        }
        ConnectionPersistence(applicationContext).saveDesired(profile.id, SessionMode.SOCKS5)
        app.settingsRepository.setLastConnectedProfileId(profile.id)
        app.profileHealthStore.recordSuccess(profile.id)
        val checker = TunnelHealthChecker(serviceScope, machine, token, { ok ->
            if (machine.setConnectivity(token, ok)) {
                if (ok == false) handleOneWayTraffic(token) else clearOneWayTrafficAlert()
            }
        }, "socks5")
        healthChecker = checker
        checker.start()
    }

    private fun observeState(token: AttemptToken) {
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            ConnectionHub.state.collect { snapshot ->
                if (snapshot.attemptId == token.id && snapshot.mode == SessionMode.SOCKS5 && snapshot.isActive) {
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
            ConnectionPhase.Connecting -> getString(R.string.socks5_notification_connecting)
            ConnectionPhase.Establishing -> getString(R.string.socks5_notification_establishing, activeListenAddr.orEmpty())
            ConnectionPhase.Connected -> getString(R.string.socks5_notification_running, activeListenAddr.orEmpty())
            ConnectionPhase.Recovering -> getString(R.string.socks5_notification_recovering, activeListenAddr.orEmpty())
            ConnectionPhase.Stopping -> getString(R.string.socks5_notification_stopping)
            else -> getString(R.string.socks5_notification_connecting)
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 0, Intent(this, OpenFluxSocks5Service::class.java)
                .setAction(ACTION_STOP)
                .putExtra(ConnectionCommands.EXTRA_ATTEMPT_ID, attemptId)
                .putExtra(ConnectionCommands.EXTRA_STOP_REASON, StopReason.User.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, OpenFluxApplication.SOCKS5_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.socks5_notification_title))
            .setContentText(text)
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.vpn_notification_disconnect_action), stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun stopAttempt(handle: StopHandle) {
        serviceScope.launch {
            ConnectionHub.startMutex.withLock {
                val snapshot = ConnectionHub.state.value
                val keepRunningForNewer = snapshot.mode == SessionMode.SOCKS5 &&
                    snapshot.attemptId != 0L &&
                    snapshot.attemptId != handle.attemptId &&
                    snapshot.phase != ConnectionPhase.PermissionRequired &&
                    snapshot.isActive
                if (handle.attemptId > 0L) {
                    ConnectionHub.gate.stopOwned(handle.attemptId, SessionMode.SOCKS5)
                }
                if (!keepRunningForNewer) {
                    if (latestToken == null || latestToken?.id == handle.attemptId) {
                        latestToken = null
                    }
                    healthChecker?.stop()
                    healthChecker = null
                    clearOneWayTrafficAlert()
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
        ConnectionHub.gate.stopOwned(token.id, SessionMode.SOCKS5)
        healthChecker?.stop()
        healthChecker = null
        clearOneWayTrafficAlert()
        if (snapshotAfter.phase == ConnectionPhase.Stopping && snapshotAfter.attemptId == token.id) return
        val newerServiceActive = snapshotAfter.isActive &&
            snapshotAfter.attemptId != token.id &&
            snapshotAfter.phase != ConnectionPhase.PermissionRequired
        if (!newerServiceActive && (latestToken == null || latestToken?.id == token.id)) {
            latestToken = null
            stateObserverJob?.cancel()
            stateObserverJob = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        healthChecker?.stop()
        healthChecker = null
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
                    machine.finishStop(StopHandle(token.id, SessionMode.SOCKS5, snapshot.stopReason ?: StopReason.User))
                }
            }
            ConnectionHub.gate.stopOwned(token.id, SessionMode.SOCKS5)
        }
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
                ConnectionCommands.startSocks5(applicationContext, next.id, AttemptOrigin.Balancer)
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
        const val ACTION_START = "org.openflux.app.action.SOCKS5_START"
        const val ACTION_STOP = "org.openflux.app.action.SOCKS5_STOP"
        const val EXTRA_PROFILE_ID = "profile_id"

        private const val NOTIFICATION_ID = 2
        private const val ONE_WAY_ALERT_NOTIFICATION_ID = 4
    }
}
