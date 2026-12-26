package org.openflux.app.vpn

import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import mobile.Callback

enum class TunnelLogKind {
    STARTING,
    STARTED,
    STOPPED,
    ERROR,
    ATTEMPT_CONNECTING,
    ATTEMPT_CONNECTED,
    ATTEMPT_RETRY,
    CAPTCHA_REQUIRED,
}

data class TunnelLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val kind: TunnelLogKind,
    val attempt: Int = 0,
    val delaySeconds: Int = 0,
    val reasonCode: String = "",
    val detail: String = "",
)

data class RawLogEntry(val id: Long, val timestampMillis: Long, val line: String)

private const val MAX_LOG_ENTRIES = 500
private const val MAX_RAW_LOG_ENTRIES = 2000
private val nextLogEntryId = AtomicLong(0)

class ConnectionLogStore {
    private val _log = MutableStateFlow<List<TunnelLogEntry>>(emptyList())
    val log: StateFlow<List<TunnelLogEntry>> = _log.asStateFlow()

    private val _rawLog = MutableStateFlow<List<RawLogEntry>>(emptyList())
    val rawLog: StateFlow<List<RawLogEntry>> = _rawLog.asStateFlow()

    fun appendLifecycle(status: String) {
        val kind = when {
            status == "connecting" -> TunnelLogKind.STARTING
            status == "connected" -> TunnelLogKind.STARTED
            status == "stopped" -> TunnelLogKind.STOPPED
            else -> TunnelLogKind.ERROR
        }
        val detail = if (kind == TunnelLogKind.ERROR) status.removePrefix("error:") else ""
        append(TunnelLogEntry(nextLogEntryId.getAndIncrement(), System.currentTimeMillis(), kind, detail = detail))
    }

    fun appendEvent(code: String, detail: String) {
        val entry = when (code) {
            "connecting" -> TunnelLogEntry(
                id = nextLogEntryId.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                kind = TunnelLogKind.ATTEMPT_CONNECTING,
                attempt = detail.toIntOrNull() ?: 0,
            )
            "connected" -> TunnelLogEntry(
                id = nextLogEntryId.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                kind = TunnelLogKind.ATTEMPT_CONNECTED,
                attempt = detail.toIntOrNull() ?: 0,
            )
            "captcha_required" -> TunnelLogEntry(
                id = nextLogEntryId.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                kind = TunnelLogKind.CAPTCHA_REQUIRED,
                detail = detail,
            )
            "retrying" -> {
                val parts = detail.split("|", limit = 4)
                TunnelLogEntry(
                    id = nextLogEntryId.getAndIncrement(),
                    timestampMillis = System.currentTimeMillis(),
                    kind = TunnelLogKind.ATTEMPT_RETRY,
                    attempt = parts.getOrNull(0)?.toIntOrNull() ?: 0,
                    delaySeconds = parts.getOrNull(1)?.toIntOrNull() ?: 0,
                    reasonCode = parts.getOrNull(2).orEmpty(),
                    detail = parts.getOrNull(3).orEmpty(),
                )
            }
            else -> null
        } ?: return
        append(entry)
    }

    fun appendRaw(line: String) {
        Log.i("GoRawLog", line.take(600))
        val entry = RawLogEntry(nextLogEntryId.getAndIncrement(), System.currentTimeMillis(), line)
        _rawLog.update { (it + entry).takeLast(MAX_RAW_LOG_ENTRIES) }
    }

    fun clear() {
        _log.value = emptyList()
        _rawLog.value = emptyList()
    }

    private fun append(entry: TunnelLogEntry) {
        _log.update { (it + entry).takeLast(MAX_LOG_ENTRIES) }
    }
}

class AttemptCallback(
    private val machine: ConnectionStateMachine,
    private val logs: ConnectionLogStore,
    private val token: AttemptToken,
) : Callback {
    override fun onStatus(status: String) {
        val accepted = machine.onStatus(token, status)
        if (accepted) logs.appendLifecycle(status)
    }

    override fun onStats(bytesSent: Long, bytesReceived: Long) {
        machine.onStats(token, bytesSent, bytesReceived)
    }

    override fun onLogEvent(code: String, detail: String) {
        val accepted = machine.onLogEvent(token, code, detail)
        if (accepted) logs.appendEvent(code, detail)
    }

    override fun onRawLog(line: String) {
        logs.appendRaw(line)
    }
}
