package org.openflux.app.data

import android.net.Uri

enum class QuickFieldKind { URL, URL_LIST, SECRET, NUMBER, TEXTAREA }

enum class QuickLinkRole { DOCUMENT, CALL, CONFERENCE, ROOM }

enum class QuickField(val key: String, val kind: QuickFieldKind) {
    DOC_URL("doc_url", QuickFieldKind.URL),
    DOC_URLS("doc_urls", QuickFieldKind.URL_LIST),
    MAX_TOKEN("max_token", QuickFieldKind.SECRET),
    MAX_UID("max_uid", QuickFieldKind.NUMBER),
    GUEST_TOKENS("guest_tokens", QuickFieldKind.TEXTAREA),
    OK_AUTH("ok_auth", QuickFieldKind.SECRET),
    OK_STREAMS("ok_streams", QuickFieldKind.NUMBER);

    companion object {
        fun fromKey(key: String): QuickField? = entries.firstOrNull { it.key == key }
    }
}

private val documentTransports = setOf(
    ManualTransport.YANDEX,
    ManualTransport.VOLGA,
    ManualTransport.MAILRU,
    ManualTransport.BOARDS,
    ManualTransport.MTS,
    ManualTransport.CUPS,
    ManualTransport.AVITO,
    ManualTransport.BITRIX,
    ManualTransport.PRUFFME,
)

private val callScriptMarkers = listOf("call", "ok", "turn", "jitsi", "webrtc", "meet")

fun Profile.availableQuickFields(): List<QuickField> = when (manualTransport) {
    ManualTransport.MAX -> listOf(QuickField.MAX_TOKEN, QuickField.MAX_UID)
    ManualTransport.YANDEX_MULTISTREAM -> listOf(QuickField.DOC_URLS)
    ManualTransport.OK -> listOf(QuickField.DOC_URL, QuickField.OK_STREAMS, QuickField.OK_AUTH)
    ManualTransport.DYNAMIC, ManualTransport.SCRIPT -> listOf(QuickField.DOC_URL, QuickField.GUEST_TOKENS)
    else -> listOf(QuickField.DOC_URL)
}

fun Profile.defaultQuickFields(): Set<QuickField> = when (manualTransport) {
    ManualTransport.MAX -> setOf(QuickField.MAX_TOKEN, QuickField.MAX_UID)
    ManualTransport.OK -> setOf(QuickField.DOC_URL, QuickField.OK_STREAMS, QuickField.OK_AUTH)
    else -> availableQuickFields().take(1).toSet()
}

fun Profile.resolveQuickFields(pinnedKeys: Set<String>?): List<QuickField> {
    val available = availableQuickFields()
    val pinned = pinnedKeys?.mapNotNull { QuickField.fromKey(it) }?.toSet() ?: defaultQuickFields()
    return available.filter { it in pinned }
}

fun Profile.linkRole(): QuickLinkRole = when {
    manualTransport in setOf(ManualTransport.TELEMOST, ManualTransport.DION, ManualTransport.KTALK) -> QuickLinkRole.CONFERENCE
    manualTransport in documentTransports -> QuickLinkRole.DOCUMENT
    docUrl.contains("joincall", ignoreCase = true) -> QuickLinkRole.CALL
    scriptId.lowercase().split('-', '_').any { it in callScriptMarkers } -> QuickLinkRole.CALL
    else -> QuickLinkRole.ROOM
}

fun Profile.quickFieldValue(field: QuickField): String = when (field) {
    QuickField.DOC_URL -> docUrl
    QuickField.DOC_URLS -> docUrls.filter { it.isNotBlank() }.joinToString("\n")
    QuickField.MAX_TOKEN -> maxToken
    QuickField.MAX_UID -> if (maxUid == 0L) "" else maxUid.toString()
    QuickField.GUEST_TOKENS -> guestTokens
    QuickField.OK_AUTH -> guestTokens
    QuickField.OK_STREAMS -> okStreams().toString()
}

fun Profile.withQuickFieldValue(field: QuickField, raw: String): Profile {
    val value = raw.trim()
    return when (field) {
        QuickField.DOC_URL -> copy(docUrl = value)
        QuickField.DOC_URLS -> copy(docUrls = value.lines().map { it.trim() }.filter { it.isNotEmpty() })
        QuickField.MAX_TOKEN -> copy(maxToken = value)
        QuickField.MAX_UID -> copy(maxUid = value.toLongOrNull() ?: 0L)
        QuickField.GUEST_TOKENS -> copy(guestTokens = value)
        QuickField.OK_AUTH -> copy(guestTokens = value)
        QuickField.OK_STREAMS -> copy(docUrl = withFragmentParam(docUrl, "streams", value))
    }
}

const val DEFAULT_OK_STREAMS = 9
const val MAX_OK_STREAMS = 16

fun Profile.okStreams(): Int =
    fragmentParam(docUrl, "streams")?.toIntOrNull()?.coerceIn(1, MAX_OK_STREAMS) ?: DEFAULT_OK_STREAMS

private fun fragmentParam(url: String, name: String): String? {
    val hash = url.indexOf('#')
    if (hash < 0) return null
    return url.substring(hash + 1).split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
}

private fun withFragmentParam(url: String, name: String, value: String): String {
    val hash = url.indexOf('#')
    val base = if (hash >= 0) url.substring(0, hash) else url
    val fragment = if (hash >= 0) url.substring(hash + 1) else ""
    val parts = fragment.split('&')
        .filter { it.isNotBlank() && !it.startsWith("$name=") }
        .toMutableList()
    if (value.isNotBlank()) parts.add("$name=$value")
    return if (parts.isEmpty()) base else base + "#" + parts.joinToString("&")
}

enum class QuickFieldError { INVALID_URL, TOO_FEW_URLS, NOT_A_NUMBER, OUT_OF_RANGE }

fun isValidWebUrl(value: String): Boolean {
    val uri = runCatching { Uri.parse(value.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
}

fun validateQuickField(field: QuickField, raw: String): QuickFieldError? {
    val value = raw.trim()
    return when (field.kind) {
        QuickFieldKind.URL -> if (value.isNotEmpty() && !isValidWebUrl(value)) QuickFieldError.INVALID_URL else null
        QuickFieldKind.URL_LIST -> {
            val urls = value.lines().map { it.trim() }.filter { it.isNotEmpty() }
            when {
                urls.any { !isValidWebUrl(it) } -> QuickFieldError.INVALID_URL
                urls.size < 2 -> QuickFieldError.TOO_FEW_URLS
                else -> null
            }
        }
        QuickFieldKind.NUMBER -> {
            if (value.isEmpty()) {
                null
            } else {
                val n = value.toLongOrNull()
                when {
                    n == null -> QuickFieldError.NOT_A_NUMBER
                    field == QuickField.OK_STREAMS && n !in 1..MAX_OK_STREAMS.toLong() -> QuickFieldError.OUT_OF_RANGE
                    else -> null
                }
            }
        }
        QuickFieldKind.SECRET, QuickFieldKind.TEXTAREA -> null
    }
}
