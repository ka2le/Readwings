package dev.kalle.leaf

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.*
import java.io.ByteArrayInputStream
import java.net.URLConnection

internal interface PublicationBridge {
    @JavascriptInterface fun selecting(value: Boolean, centerX: Float, top: Float, bottom: Float, short: Boolean)
    @JavascriptInterface fun boundary(direction: Int)
    @JavascriptInterface fun position(raw: String)
    @JavascriptInterface fun ready()
}

@SuppressLint("SetJavaScriptEnabled")
internal fun publicationWeb(context: Context, publication: () -> Epub?, bridge: PublicationBridge,
    finished: (WebView) -> Unit, failed: (String) -> Unit): WebView = WebView(context).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            settings.blockNetworkLoads = true
            settings.textZoom = 100
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            addJavascriptInterface(bridge, "LeafBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    if(request.url.host=="leaf.local" && request.url.path?.startsWith("/__readwing_fonts/")==true) {
                        val resource=when(request.url.lastPathSegment) { "literata.ttf" -> R.font.literata; "garamond.ttf" -> R.font.garamond; else -> return blocked() }
                        return WebResourceResponse("font/ttf",null,context.resources.openRawResource(resource))
                    }
                    val publication = publication() ?: return blocked()
                    if (request.url.host != "leaf.local") return blocked()
                    return runCatching {
                        val file = Epub.safeFile(publication.directory, request.url.path.orEmpty().removePrefix("/"))
                        val extension = file.extension.lowercase()
                        val html = extension in listOf("html", "xhtml", "htm")
                        val mime = if (html) "text/html" else when (extension) {
                            "css" -> "text/css"; "svg" -> "image/svg+xml"; "woff" -> "font/woff"
                            "woff2" -> "font/woff2"; "otf" -> "font/otf"; "ttf" -> "font/ttf"
                            else -> URLConnection.guessContentTypeFromName(file.name) ?: "application/octet-stream"
                        }
                        WebResourceResponse(mime, if (html || extension == "css") "UTF-8" else null, 200, "OK",
                            mapOf("Content-Security-Policy" to "default-src 'none'; script-src 'none'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; object-src 'none'; base-uri 'none'; frame-src 'none'"), file.inputStream())
                    }.getOrElse { blocked() }
                }
                override fun onPageFinished(view: WebView, url: String) { finished(view) }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if(request.isForMainFrame) failed(error.description.toString())
                }
            }
}
private fun blocked() = WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
