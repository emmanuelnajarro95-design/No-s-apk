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
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.webkit.CookieManager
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
import org.json.JSONObject
import java.net.URL

private const val AUTOMATION_SCRIPT = """
(function () {
    const visible = function (el) {
        if (!el) return false;
        const s = window.getComputedStyle(el);
        const r = el.getBoundingClientRect();
        return s.display !== 'none' && s.visibility !== 'hidden' &&
            Number(s.opacity || 1) > 0 && r.width > 0 && r.height > 0;
    };

    const fields = Array.from(document.querySelectorAll(
        'textarea[name="g-recaptcha-response"], input[name="g-recaptcha-response"], ' +
        'textarea[name="h-captcha-response"], input[name="h-captcha-response"], ' +
        'input[name="cf-turnstile-response"], textarea[name="cf-turnstile-response"]'
    ));
    const hasCaptchaToken = fields.some(function (el) {
        return (el.value || '').trim().length > 20;
    });
    const captchaFrame = Array.from(document.querySelectorAll('iframe')).some(function (el) {
        return visible(el) && /captcha|recaptcha|turnstile|hcaptcha/i.test(
            (el.src || '') + ' ' + (el.title || '')
        );
    });
    const captchaField = document.querySelector(
        'input[name*="captcha" i], textarea[name*="captcha" i], ' +
        'input[id*="captcha" i], textarea[id*="captcha" i]'
    );
    const captchaText = /verify you are human|complete the captcha|solve the captcha|security check|are you human|no soy un robot|verifica que eres humano|complete la verificacion humana|completa el captcha/i
        .test((document.body && document.body.innerText || '').slice(0, 12000));
    if (!hasCaptchaToken && (captchaFrame || (captchaField && visible(captchaField)) || captchaText)) {
        return { state: 'captcha' };
    }

    const pageText = (document.body && document.body.innerText || '').slice(0, 12000);
    const adRequirement = /(watch|view|visit|click)\\s+(this\\s+|an?\\s+)?(ad|advertisement|sponsor)|(?:ad|advertisement|sponsor|anuncio|publicidad).{0,70}(to continue|to unlock|to get|para continuar|para desbloquear|para obtener)|(?:para continuar|para desbloquear).{0,70}(anuncio|publicidad)|disable (your )?ad ?block|desactiva.{0,50}bloqueador de anuncios/i.test(pageText);
    if (adRequirement) return { state: 'ad_required' };

    const timerWait = /(please wait|wait before|wait for|espera|aguarda).{0,60}\\b\\d+\\s*(s|sec|secs|seconds|segundos)\\b/i.test(pageText);
    if (timerWait) return { state: 'wait' };

    const normalize = function (value) {
        return (value || '').replace(/\(\s*\d+\s*s?\s*\)\s*$/i, '')
            .replace(/[^\p{L}\p{N}\s]/gu, ' ')
            .replace(/\s+/g, ' ').trim().toLowerCase();
    };
    const allowed = /^(continue|continue to download|continue to site|proceed|next|go on|get link|get download link|download|download now|download file|descargar|descargar ahora|continuar|continuar al sitio|siguiente|seguir|obtener enlace|generar enlace|ir al enlace)$/i;
    const adHosts = /doubleclick\.net|googlesyndication|adservice|popads|exoclick|propellerads|taboola|outbrain|revcontent/i;
    const inAdContainer = function (el) {
        let node = el;
        while (node && node !== document.body) {
            const marker = ((node.id || '') + ' ' + (typeof node.className === 'string' ? node.className : '')).toLowerCase();
            if (/(^|[\s_-])(ad|ads|advert|advertisement|sponsor|sponsored|banner)([\s_-]|$)/i.test(marker)) return true;
            if (/sponsored|advertisement|publicidad|anuncio patrocinado/i.test(node.getAttribute('aria-label') || '')) return true;
            node = node.parentElement;
        }
        return false;
    };

    const candidates = Array.from(document.querySelectorAll(
        'button, input[type="submit"], input[type="button"], a[href], [role="button"]'
    ));
    for (const el of candidates) {
        if (!visible(el) || el.disabled || inAdContainer(el)) continue;
        const label = normalize(el.innerText || el.value || el.getAttribute('aria-label') || el.title || '');
        if (!allowed.test(label)) continue;

        const rawHref = el.getAttribute('href');
        if (el.tagName === 'A') {
            if ((el.getAttribute('target') || '').toLowerCase() === '_blank') continue;
            let target;
            try { target = new URL(rawHref, location.href); } catch (_) { continue; }
            if (target.protocol !== 'https:' || adHosts.test(target.hostname)) continue;
            const sameOrigin = target.origin === location.origin;
            const directFile = /\.(apk|zip|7z|rar|pdf|obb)(?:$|[?#])/i.test(target.href);
            if (!sameOrigin && !directFile) continue;
        }

        const form = el.form || (el.closest ? el.closest('form') : null);
        if (form) {
            let action;
            try { action = new URL(form.getAttribute('action') || location.href, location.href); }
            catch (_) { continue; }
            if (action.protocol !== 'https:' || action.origin !== location.origin) continue;
        }

        const key = location.href + '|' + label + '|' + el.tagName;
        window.__linkInspectorClicked = window.__linkInspectorClicked || {};
        if (window.__linkInspectorClicked[key]) continue;
        window.__linkInspectorClicked[key] = true;
        el.click();
        return { state: 'clicked', label: label };
    }
    return { state: 'wait' };
})();
"""

class BrowserActivity : Activity() {
    companion object {
        const val EXTRA_URL = "com.linkinspector.EXTRA_URL"
    }

    private lateinit var webView: WebView
    private lateinit var addressText: TextView
    private lateinit var statusText: TextView
    private lateinit var automaticButton: Button

    private val automationHandler = Handler(Looper.getMainLooper())
    private var automaticMode = false
    private var automaticStartedAt = 0L
    private var automaticStepCount = 0
    private var lastAutomationMessage = ""

    private val automationLoop = object : Runnable {
        override fun run() {
            if (!automaticMode || isFinishing) return

            if (automaticStepCount >= 30) {
                pauseAutomaticMode("Se alcanzó el límite de 30 pasos. Revisa la página y vuelve a iniciar el modo automático si hace falta.")
                return
            }
            if (System.currentTimeMillis() - automaticStartedAt > 20 * 60 * 1000L) {
                pauseAutomaticMode("El recorrido lleva 20 minutos. Se pausó para evitar que siga indefinidamente.")
                return
            }

            webView.evaluateJavascript(AUTOMATION_SCRIPT) { rawResult ->
                if (!automaticMode || isFinishing) return@evaluateJavascript
                val result = runCatching { JSONObject(rawResult ?: "{}") }.getOrNull()
                when (result?.optString("state")) {
                    "captcha" -> setAutomationStatus(
                        "CAPTCHA o verificación humana detectada. Resuélvela tú en esta página; cuando termine, la app continuará sola."
                    )
                    "ad_required" -> pauseAutomaticMode(
                        "La página exige un paso de publicidad. La app no pulsará anuncios ni saltará ese requisito. Complétalo en la página y pulsa Reanudar automático."
                    )
                    "clicked" -> {
                        automaticStepCount += 1
                        val label = result.optString("label").ifBlank { "Continuar" }
                        setAutomationStatus("Paso " + automaticStepCount + ": pulsé «" + label + "». Esperando la siguiente página o descarga.")
                    }
                    "wait" -> setAutomationStatus(
                        "Modo automático activo. Esperando que aparezca el siguiente botón normal del sitio…"
                    )
                    else -> setAutomationStatus(
                        "No pude interpretar el siguiente paso. Puedes usar los controles de la página manualmente."
                    )
                }
            }

            automationHandler.postDelayed(this, 1700L)
        }
    }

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
            text = "NAVEGADOR AUTOMÁTICO"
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
        controls.addView(actionButton("Chrome") {
            openInExternalBrowser()
        }, weightParams())
        root.addView(controls, withMargins(matchWrap(), bottom = 6))

        automaticButton = actionButton("Pausar automático") {
            if (automaticMode) {
                pauseAutomaticMode("Modo automático pausado por ti.")
            } else {
                startAutomaticMode()
            }
        }
        root.addView(automaticButton, withMargins(matchWrap(), bottom = 6))

        statusText = TextView(this).apply {
            text = "Abriendo el enlace…"
            textSize = 12f
            setTextColor(0xFF526477.toInt())
            setPadding(dp(8), dp(6), dp(8), dp(6))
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
                statusText.text = if (automaticMode) {
                    "Página nueva detectada. El modo automático está revisando los pasos normales."
                } else {
                    "Cargando…"
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank() && isSafeHttpsUrl(url)) {
                    addressText.text = url
                }
                if (automaticMode) {
                    automationHandler.removeCallbacks(automationLoop)
                    automationHandler.postDelayed(automationLoop, 900L)
                } else {
                    statusText.text = "Página cargada. Puedes navegar manualmente."
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                val code = errorResponse?.statusCode ?: return
                if (request?.isForMainFrame == true && code in listOf(401, 403, 429)) {
                    statusText.text = "El sitio respondió HTTP " + code + ". Puede exigir autorización o limitar la solicitud; no se intentará evitar ese control."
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
                if (newProgress < 100 && !automaticMode) {
                    statusText.text = "Cargando página: " + newProgress + "%"
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!isSafeHttpsUrl(url)) {
                Toast.makeText(this, "Descarga bloqueada: el enlace no usa HTTPS.", Toast.LENGTH_LONG).show()
            } else {
                val filename = safeFileName(contentDisposition, url)
                if (automaticMode && isLikelyFileDownload(url, contentDisposition, mimeType)) {
                    pauseAutomaticMode("Archivo detectado: " + filename + ". Iniciando la descarga en Descargas; no se instalará.")
                    enqueueDownload(url, userAgent, filename, mimeType)
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Descarga solicitada por la página")
                        .setMessage("Archivo: " + filename + "\nTipo: " + (mimeType ?: "desconocido") + "\n\n¿Quieres guardarlo en Descargas? No se instalará automáticamente.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Descargar") { _, _ ->
                            enqueueDownload(url, userAgent, filename, mimeType)
                        }
                        .show()
                }
            }
        })

        root.addView(webView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        webView.loadUrl(startUrl)
        startAutomaticMode()
    }

    private fun startAutomaticMode() {
        automaticMode = true
        automaticStartedAt = System.currentTimeMillis()
        automaticStepCount = 0
        lastAutomationMessage = ""
        automaticButton.text = "Pausar automático"
        statusText.text = "Modo automático activado. Tú resuelves el CAPTCHA si aparece; después seguiremos con los botones normales."
        automationHandler.removeCallbacks(automationLoop)
        automationHandler.postDelayed(automationLoop, 1800L)
    }

    private fun pauseAutomaticMode(message: String) {
        automaticMode = false
        automationHandler.removeCallbacks(automationLoop)
        if (::automaticButton.isInitialized) automaticButton.text = "Reanudar automático"
        if (::statusText.isInitialized) statusText.text = message
    }

    private fun setAutomationStatus(message: String) {
        if (lastAutomationMessage != message) {
            lastAutomationMessage = message
            statusText.text = message
        }
    }

    private fun isLikelyFileDownload(url: String, contentDisposition: String?, mimeType: String?): Boolean {
        val mime = mimeType.orEmpty().substringBefore(";").lowercase()
        val filename = safeFileName(contentDisposition, url).lowercase()
        val hasFileExtension = listOf(
            ".apk", ".zip", ".7z", ".rar", ".pdf", ".mp3", ".mp4",
            ".png", ".jpg", ".jpeg", ".webp", ".obb"
        ).any { filename.endsWith(it) }
        val attachment = contentDisposition.orEmpty().contains("attachment", ignoreCase = true)
        val fileMime = mime.startsWith("application/") ||
            mime.startsWith("audio/") || mime.startsWith("video/") || mime.startsWith("image/")
        return attachment || hasFileExtension || fileMime
    }

    private fun enqueueDownload(url: String, userAgent: String, filename: String, mimeType: String?) {
        runCatching {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(filename)
                .setDescription("Descarga solicitada desde Link Inspector")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)

            if (userAgent.isNotBlank()) request.addRequestHeader("User-Agent", userAgent)
            if (!mimeType.isNullOrBlank()) request.setMimeType(mimeType)
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
                request.addRequestHeader("Cookie", it)
            }
            webView.url?.takeIf { isSafeHttpsUrl(it) }?.let {
                request.addRequestHeader("Referer", it)
            }

            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            Toast.makeText(this, "Descarga añadida a Descargas. No se instalará automáticamente.", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "No se pudo iniciar la descarga: " + (it.message ?: "error"), Toast.LENGTH_LONG).show()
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
        automationHandler.removeCallbacksAndMessages(null)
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
