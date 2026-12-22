package com.linkinspector

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.URL

class BrowserActivity : Activity() {
    companion object {
        const val EXTRA_URL = "com.linkinspector.EXTRA_URL"
    }

    private lateinit var webView: WebView
    private lateinit var addressText: TextView
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val startUrl = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
        if (!isSafeHttpsUrl(startUrl)) {
            Toast.makeText(this, "Solo se permiten enlaces HTTPS.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(8))
            setBackgroundColor(0xFFF5F7FA.toInt())
        }

        val heading = TextView(this).apply {
            text = "NAVEGADOR LINK INSPECTOR"
            textSize = 18f
            setTextColor(0xFF102A43.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(heading, matchWrap())

        addressText = TextView(this).apply {
            text = startUrl
            textSize = 12f
            setTextColor(0xFF526477.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(0xFFFFFFFF.toInt())
            setOnClickListener { copyCurrentAddress() }
        }
        root.addView(addressText, withMargins(matchWrap(), top = 8, bottom = 6))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        controls.addView(actionButton("Atrás") {
            if (webView.canGoBack()) webView.goBack()
        }, weightParams())
        controls.addView(actionButton("Recargar") {
            webView.reload()
        }, weightParams())
        controls.addView(actionButton("Abrir en Chrome") {
            openInExternalBrowser()
        }, weightParams())
        root.addView(controls, withMargins(matchWrap(), bottom = 6))

        statusText = TextView(this).apply {
            text = "Cargando la página normalmente. Completa solo los pasos que el sitio muestre."
            textSize = 12f
            setTextColor(0xFF526477.toInt())
        }
        root.addView(statusText, withMargins(matchWrap(), bottom = 6))

        webView = WebView(this)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val next = request?.url?.toString().orEmpty()
                if (!isSafeHttpsUrl(next)) {
                    statusText.text = "Se bloqueó una navegación que no usa HTTPS."
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank() && isSafeHttpsUrl(url)) {
                    addressText.text = url
                }
                statusText.text = "Cargando…"
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank() && isSafeHttpsUrl(url)) {
                    addressText.text = url
                }
                statusText.text = "Página cargada. Si hay pasos, complétalos tú en esta página. Toca la dirección para copiarla."
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                val code = errorResponse?.statusCode ?: return
                if (request?.isForMainFrame == true && code in listOf(401, 403, 429)) {
                    statusText.text = "El sitio respondió HTTP $code. Puede exigir una verificación o limitar esta solicitud; continúa solo con las instrucciones normales que aparezcan."
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    statusText.text = "No se pudo cargar la página. Prueba «Abrir en Chrome»."
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                statusText.text = if (newProgress < 100) {
                    "Cargando página: $newProgress%"
                } else {
                    "Página cargada. Completa solo los pasos que el sitio muestre."
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!isSafeHttpsUrl(url)) {
                Toast.makeText(this, "Descarga bloqueada: el enlace no usa HTTPS.", Toast.LENGTH_LONG).show()
            } else {
                val filename = safeFileName(contentDisposition, url)
                AlertDialog.Builder(this)
                    .setTitle("Descarga solicitada por la página")
                    .setMessage("Archivo: $filename\nTipo: ${mimeType ?: "desconocido"}\n\n¿Quieres guardarlo en Descargas? No se instalará automáticamente.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Descargar") { _, _ ->
                        enqueueDownload(url, userAgent, filename, mimeType)
                    }
                    .show()
            }
        })

        root.addView(webView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        webView.loadUrl(startUrl)
    }

    private fun enqueueDownload(url: String, userAgent: String, filename: String, mimeType: String?) {
        runCatching {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(filename)
                .setDescription("Descarga solicitada manualmente desde Link Inspector")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)

            if (userAgent.isNotBlank()) request.addRequestHeader("User-Agent", userAgent)
            if (!mimeType.isNullOrBlank()) request.setMimeType(mimeType)

            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            Toast.makeText(this, "Descarga añadida a Descargas. No se instalará automáticamente.", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "No se pudo iniciar la descarga: ${it.message ?: "error"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun safeFileName(contentDisposition: String?, url: String): String {
        val headerName = contentDisposition?.let {
            Regex("""filename\*?=(?:UTF-8''|")?([^";]+)""", RegexOption.IGNORE_CASE)
                .find(it)?.groupValues?.getOrNull(1)
        }
        val pathName = runCatching { URL(url).path.substringAfterLast('/') }.getOrNull()
        val candidate = (headerName ?: pathName ?: "archivo").trim().trim('"')
        val cleaned = candidate.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .take(100).trim().trim('.')
        return cleaned.ifBlank { "archivo" }
    }

    private fun copyCurrentAddress() {
        val current = webView.url ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Dirección actual", current))
        Toast.makeText(this, "Dirección copiada.", Toast.LENGTH_SHORT).show()
    }

    private fun openInExternalBrowser() {
        val current = webView.url ?: intent.getStringExtra(EXTRA_URL).orEmpty()
        if (!isSafeHttpsUrl(current)) return
        runCatching {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(current)))
        }.onFailure {
            Toast.makeText(this, "No se encontró un navegador disponible.", Toast.LENGTH_LONG).show()
        }
    }

    private fun isSafeHttpsUrl(value: String): Boolean {
        val parsed = runCatching { URL(value) }.getOrNull() ?: return false
        return parsed.protocol == "https" && !parsed.host.isNullOrBlank() && parsed.userInfo == null
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
        marginEnd = dp(4)
    }

    private fun withMargins(
        params: LinearLayout.LayoutParams,
        top: Int = 0,
        bottom: Int = 0
    ): LinearLayout.LayoutParams {
        params.topMargin = dp(top)
        params.bottomMargin = dp(bottom)
        return params
    }
}
