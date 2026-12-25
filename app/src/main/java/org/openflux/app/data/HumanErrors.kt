package org.openflux.app.data

import androidx.annotation.StringRes
import org.openflux.app.R

object HumanErrors {

    private class Rule(@StringRes val message: Int, pattern: String) {
        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    private val rules = listOf(
        Rule(R.string.error_human_profile_not_found, """profile not found"""),
        Rule(R.string.error_human_vpn_permission, """vpn permission|permission not granted"""),
        Rule(R.string.error_human_captcha, """captcha"""),
        Rule(R.string.error_human_rate_limited, """\b429\b|too many requests|rate.?limit"""),
        Rule(R.string.error_human_auth, """\b40[13]\b|unauthori[sz]ed|forbidden|auth_failed|auth failed|authentication|token expired|invalid token"""),
        Rule(R.string.error_human_key, """decrypt|cipher|\be2e\b|bad key|invalid key|key_token"""),
        Rule(R.string.error_human_dns, """no such host|\blookup\b|\bdns\b|name resolution|unknownhost"""),
        Rule(R.string.error_human_no_network, """network is unreachable|no route to host|network unreachable"""),
        Rule(R.string.error_human_timeout, """timeout|timed out|deadline exceeded"""),
        Rule(R.string.error_human_refused, """connection refused"""),
        Rule(R.string.error_human_tls, """\btls\b|x509|certificate"""),
        Rule(R.string.error_human_interrupted, """connection reset|broken pipe|\beof\b|use of closed|websocket: close"""),
        Rule(R.string.error_human_not_found, """\b404\b|not found|no such room"""),
        Rule(R.string.error_human_server, """\b50[0234]\b|bad gateway|service unavailable"""),
        Rule(R.string.error_human_script, """\bscript\b|javascript|goja|panic"""),
    )

    @StringRes
    fun messageFor(rawDetail: String): Int =
        rules.firstOrNull { it.regex.containsMatchIn(rawDetail) }?.message ?: R.string.error_human_unknown
}
