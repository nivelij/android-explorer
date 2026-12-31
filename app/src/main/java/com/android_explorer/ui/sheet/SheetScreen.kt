package com.android_explorer.ui.sheet

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android_explorer.data.drive.SheetExport
import com.android_explorer.util.FileOpener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.SequenceInputStream

// A reserved domain that can never resolve: every request to it is answered from the export.
private const val HOST = "sheet.invalid"

// Google's page scrolls inside a full-size box, which breaks pinch zoom, so let the page itself scroll
// and pin the column letters and row numbers instead. Because the page can be zoomed out, WebView mostly
// pans the visual viewport, which `position: sticky` ignores: the script passes that offset on.
private const val PAGE_HEAD = """<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=0.25, maximum-scale=5">
<style>
.ritz.grid-container{overflow:visible!important;height:auto!important;width:max-content!important}
.waffle thead th{position:sticky!important;top:var(--y,0px);z-index:3!important}
.waffle tbody th{position:sticky!important;inset-inline-start:var(--x,0px);z-index:2!important}
.waffle thead th:first-child{inset-inline-start:var(--x,0px);z-index:4!important}
</style>
<script>
(function(){
  var v=window.visualViewport,s=document.documentElement.style;
  function pin(){
    var rtl=document.querySelector('.grid-container[dir=rtl]');
    s.setProperty('--y',v.offsetTop+'px');
    s.setProperty('--x',(rtl?document.documentElement.clientWidth-v.offsetLeft-v.width:v.offsetLeft)+'px');
  }
  v.addEventListener('scroll',pin);
  v.addEventListener('resize',pin);
  addEventListener('load',pin);
})();
</script>
"""

/** Read-only viewer for a Google Sheet exported by Drive: one tab per sheet, pinch to zoom. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetScreen(file: File, onClose: () -> Unit) {
    BackHandler { onClose() }
    val sheet = remember(file) { runCatching { SheetExport(file) }.getOrNull() }
    DisposableEffect(sheet) { onDispose { sheet?.close() } }
    var tab by remember(file) { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text(file.nameWithoutExtension, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        },
    ) { padding ->
        if (sheet == null) {
            Box(Modifier.padding(padding).fillMaxSize()) {
                Text(
                    "Can't open this sheet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }
        } else {
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (sheet.tabs.size > 1) {
                    PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                        sheet.tabs.forEachIndexed { index, title ->
                            Tab(
                                selected = index == tab,
                                onClick = { tab = index },
                                text = { Text(title, maxLines = 1) },
                            )
                        }
                    }
                }
                val url = "https://$HOST/$tab"
                // On rotation WebView keeps the same content across the new width, which leaves a sheet
                // hugely magnified in landscape, so start over with a fresh one.
                key(LocalConfiguration.current.orientation) {
                    AndroidView(
                        factory = { sheetWebView(it, sheet) },
                        update = { if (it.url != url) it.loadUrl(url) },
                        onRelease = { it.destroy() },
                        // WebView otherwise paints its white background over the tab row.
                        modifier = Modifier.weight(1f).clipToBounds(),
                    )
                }
            }
        }
    }
}

// Charts are drawn by the scripts Google puts in the export. The page gets no bridge into the app.
@SuppressLint("SetJavaScriptEnabled")
private fun sheetWebView(context: Context, sheet: SheetExport): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.useWideViewPort = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    webViewClient = SheetWebViewClient(sheet)
}

private class SheetWebViewClient(private val sheet: SheetExport) : WebViewClient() {

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.url.host != HOST) return null
        val name = request.url.lastPathSegment.orEmpty()
        val tab = name.toIntOrNull()
        // Runs on a WebView thread, so the export may already be closed when the user leaves.
        val body = runCatching {
            if (tab != null) sheet.page(tab)?.let { withHead(it) } else sheet.resource(name)
        }.getOrNull() ?: return WebResourceResponse(null, null, 404, "Not Found", null, null)
        val mime = if (tab != null) "text/html" else mimeOf(name)
        return WebResourceResponse(mime, if (mime.startsWith("text/")) "UTF-8" else null, body)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (request.url.host == HOST) return false
        FileOpener.openUrl(view.context, request.url.toString())
        return true
    }

    private fun withHead(page: InputStream): InputStream =
        SequenceInputStream(ByteArrayInputStream(PAGE_HEAD.toByteArray()), page)

    private fun mimeOf(name: String): String = when (val ext = name.substringAfterLast('.', "").lowercase()) {
        "js" -> "text/javascript"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
