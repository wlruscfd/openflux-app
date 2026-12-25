package org.openflux.app.ui.home

import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.openflux.app.R

private const val OK_HOME = "https://ok.ru/"
private const val OK_LOGIN_UA =
    "Mozilla/5.0 (Linux; Android 13; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

@Composable
fun OkLoginDialog(onDismiss: () -> Unit, onCaptured: (String) -> Unit) {
    val context = LocalContext.current
    var found by remember { mutableStateOf(false) }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = OK_LOGIN_UA
            settings.loadsImagesAutomatically = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {}
            loadUrl(OK_HOME)
        }
    }

    fun collectCookies(): String {
        val manager = CookieManager.getInstance()
        val urls = listOf(OK_HOME, "https://m.ok.ru/", webView.url.orEmpty(), "https://ok.ru/")
        val merged = LinkedHashMap<String, String>()
        urls.filter { it.isNotBlank() }.forEach { url ->
            manager.getCookie(url)?.split(";")?.forEach { part ->
                val pair = part.trim()
                if (pair.isEmpty() || !pair.contains('=')) return@forEach
                merged[pair.substringBefore('=')] = pair.substringAfter('=')
            }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val cookies = collectCookies()
            if (cookies.contains("AUTH_TOKEN=")) {
                found = true
                delay(600)
                onCaptured(cookies)
                return@LaunchedEffect
            }
            delay(1000)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { webView.destroy() }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.ok_login_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(if (found) R.string.ok_login_found else R.string.ok_login_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.ok_login_cancel))
                    }
                }
                HorizontalDivider()
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}
