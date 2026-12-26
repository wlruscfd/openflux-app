package org.openflux.app.data

import android.net.Uri
import android.util.Base64
import java.nio.charset.StandardCharsets
import org.json.JSONObject

// Shares a profile as openflux://import?data=<base64url-json>; the payload excludes the id, so import is a fresh draft.
object ProfileDeepLink {
    const val SCHEME = "openflux"
    const val HOST = "import"
    private const val DATA_PARAM = "data"

    fun buildUri(profile: Profile): Uri =
        Uri.parse("$SCHEME://$HOST").buildUpon()
            .appendQueryParameter(DATA_PARAM, encode(profile))
            .build()

    fun parse(uri: Uri): Profile? {
        if (!uri.scheme.equals(SCHEME, ignoreCase = true) || uri.host != HOST) return null
        val data = uri.getQueryParameter(DATA_PARAM) ?: return null
        return decode(data)
    }

    private fun encode(profile: Profile): String {
        val json = JSONObject().apply {
            put("name", profile.name)
            put("mode", if (profile.mode == ProfileMode.MANUAL) "manual" else "key")
            put("control_url", profile.controlUrl)
            put("key_token", profile.keyToken)
            put("transport", transportName(profile.manualTransport))
            put("doc_url", profile.docUrl)
            if (profile.dionGuests != 1) {
                put("dion_guests", profile.dionGuests)
            }
            // Omitted (rather than an empty array) for every transport but YANDEX_MULTISTREAM.
            if (profile.docUrls.isNotEmpty()) {
                put("doc_urls", org.json.JSONArray(profile.docUrls))
            }
            put("max_token", profile.maxToken)
            put("max_uid", profile.maxUid)
            put("mtu", profile.mtu)
            put("dns_upstream", profile.dnsUpstream)
            put("force_bootstrap_dns", profile.forceBootstrapDns)
            put("auto_reconnect", profile.autoReconnect)
            if (profile.e2eEncryption) {
                put("e2e_encryption", true)
            }
        }
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        return Base64.encodeToString(bytes, BASE64_FLAGS)
    }

    private fun decode(data: String): Profile? = runCatching {
        val bytes = Base64.decode(data, BASE64_FLAGS)
        val json = JSONObject(String(bytes, StandardCharsets.UTF_8))
        val docUrlsArray = json.optJSONArray("doc_urls")
        val rawTransport = json.optString("transport")
        val transport = parseTransportName(rawTransport)
        val requestedMode = if (json.optString("mode") == "manual") ProfileMode.MANUAL else ProfileMode.KEY
        val mode = if (transport == ManualTransport.MAILRU || transport == ManualTransport.BOARDS) {
            ProfileMode.MANUAL
        } else {
            requestedMode
        }
        val e2e = json.optBoolean("e2e_encryption", false) &&
            transport != ManualTransport.MAILRU && transport != ManualTransport.BOARDS && transport != ManualTransport.TELEMOST && transport != ManualTransport.DION && transport != ManualTransport.KTALK && transport != ManualTransport.CUPS && transport != ManualTransport.AVITO
        Profile(
            id = "",
            name = json.optString("name", ""),
            mode = mode,
            controlUrl = json.optString("control_url", ""),
            keyToken = json.optString("key_token", ""),
            manualTransport = transport,
            scriptId = if (transport == ManualTransport.DYNAMIC) rawTransport else "",
            guestTokens = json.optString("client_tokens", ""),
            docUrl = json.optString("doc_url", ""),
            dionGuests = json.optInt("dion_guests", 1).coerceIn(1, 4),
            docUrls = docUrlsArray?.let { arr -> List(arr.length()) { arr.optString(it, "") } } ?: emptyList(),
            maxToken = json.optString("max_token", ""),
            maxUid = json.optLong("max_uid", 0),
            mtu = json.optInt("mtu", 1400),
            dnsUpstream = json.optString("dns_upstream", "77.88.8.8"),
            forceBootstrapDns = json.optString("force_bootstrap_dns", ""),
            autoReconnect = json.optBoolean("auto_reconnect", true),
            e2eEncryption = e2e,
        )
    }.getOrNull()

    private val BASE64_FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
}
