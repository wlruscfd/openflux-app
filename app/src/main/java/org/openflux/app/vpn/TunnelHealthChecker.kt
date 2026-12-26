package org.openflux.app.vpn

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TunnelHealthChecker(
    private val scope: CoroutineScope,
    private val machine: ConnectionStateMachine,
    private val token: AttemptToken,
    private val onResult: (Boolean?) -> Unit,
    private val tag: String = "tunnel",
) {
    private var job: Job? = null

    fun start() {
        stop()
        job = scope.launch {
            var baselineSent = 0L
            var baselineReceived = 0L
            var oneWaySince: Long? = null

            while (isActive) {
                delay(CHECK_INTERVAL_MS)

                val snapshot = machine.state.value
                if (snapshot.attemptId != token.id || snapshot.phase == ConnectionPhase.Idle ||
                    snapshot.phase == ConnectionPhase.Error || snapshot.phase == ConnectionPhase.Stopping
                ) {
                    return@launch
                }
                if (!snapshot.channelReady) {
                    baselineSent = snapshot.stats.bytesSent
                    baselineReceived = snapshot.stats.bytesReceived
                    oneWaySince = null
                    onResult(null)
                    continue
                }

                val current = snapshot.stats
                val sentDelta = current.bytesSent - baselineSent
                val receivedDelta = current.bytesReceived - baselineReceived

                when {
                    receivedDelta > 0 -> {
                        baselineSent = current.bytesSent
                        baselineReceived = current.bytesReceived
                        oneWaySince = null
                        onResult(true)
                    }
                    sentDelta >= MIN_SENT_BYTES_TO_JUDGE -> {
                        val since = oneWaySince ?: System.currentTimeMillis().also { oneWaySince = it }
                        if (System.currentTimeMillis() - since >= ONE_WAY_CONFIRM_MS) {
                            Log.i(
                                "OpenFluxHealth",
                                "$tag verdict=ONE_WAY sent=$sentDelta recv=$receivedDelta " +
                                    "totalSent=${current.bytesSent} totalRecv=${current.bytesReceived} " +
                                    "heldMs=${System.currentTimeMillis() - since}",
                            )
                            onResult(false)
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        private const val CHECK_INTERVAL_MS = 2_500L
        private const val MIN_SENT_BYTES_TO_JUDGE = 20_000L
        private const val ONE_WAY_CONFIRM_MS = 7_000L
    }
}
