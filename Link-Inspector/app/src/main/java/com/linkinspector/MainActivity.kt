package com.linkinspector

import android.app.Activity
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.database.Cursor
import android.provider.OpenableColumns
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

private data class LinkCheck(
    val finalUrl: String,
    val statusCode: Int,
    val contentType: String?,
    val contentLength: Long,
    val fileName: String,
    val isDownloadable: Boolean,
    val note: String
)

class MainActivity : Activity() {
    private lateinit var linkInput: EditText
    private lateinit var actionButton: Button
    private lateinit var resultText: TextView
    private lateinit var copyButton: Button
    private lateinit var browserButton: Button
    private lateinit var chromeButton: Button
    private lateinit var chooseDownloadButton: Button
    private lateinit var selectedFileText: TextView

    companion object {
        private const val PICK_DOWNLOAD_REQUEST = 4107
    }
    private var lastResult: LinkCheck? = null
    private var lastInputUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(24))
            setBackgroundColor(0xFFF5F7FA.toInt())
        }

        val title = TextView(this).apply {
            text = "LINK INSPECTOR"
            textSize = 25f
            setTextColor(0xFF102A43.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        layout.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "Revisa el destino de un enlace y descarga archivos directos."
            textSize = 15f
            setTextColor(0xFF526477.toInt())
        }
        layout.addView(subtitle, withMargins(matchWrap(), top = 8, bottom = 20))

        linkInput = EditText(this).apply {
            hint = "Pega aquí tu enlace HTTPS"
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(0xFF102A43.toInt())
            setHintTextColor(0xFF8293A5.toInt())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        layout.addView(linkInput, withMargins(LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
        ), bottom = 14))

        actionButton = Button(this).apply {
            text = "Resolver y descargar"
            isAllCaps = false
            textSize = 16f
        }
        layout.addView(actionButton, withMargins(matchWrap(), bottom = 18))

        resultText = TextView(this).apply {
            text = "Pega un enlace y pulsa el botón. Solo se siguen redirecciones HTTP normales."
            textSize = 15f
            setTextColor(0xFF243B53.toInt())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        layout.addView(resultText, withMargins(matchWrap(), bottom = 12))

        browserButton = Button(this).apply {
            text = "Abrir en navegador integrado"
            isAllCaps = false
            isEnabled = false
        }
        layout.addView(browserButton, withMargins(matchWrap(), bottom = 8))

        chromeButton = Button(this).apply {
            text = "Abrir enlace en Chrome"
            isAllCaps = false
        }
        layout.addView(chromeButton, withMargins(matchWrap(), bottom = 8))

        chooseDownloadButton = Button(this).apply {
            text = "Buscar archivo descargado en Chrome"
            isAllCaps = false
        }
        layout.addView(chooseDownloadButton, withMargins(matchWrap(), bottom = 8))

        selectedFileText = TextView(this).apply {
            text = "Archivo de Chrome: todavía no has seleccionado una descarga."
            textSize = 13f
            setTextColor(0xFF526477.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        layout.addView(selectedFileText, withMargins(matchWrap(), bottom = 12))

        copyButton = Button(this).apply {
            text = "Copiar destino final"
            isAllCaps = false
            isEnabled = false
        }
        layout.addView(copyButton, withMargins(matchWrap(), bottom = 20))

        val safety = TextView(this).apply {
            text = "Seguridad: la app no evita anuncios, CAPTCHA, verificaciones ni controles anti-bot. No instala APKs. Descarga únicamente cuando tú pulsas el botón y el destino responde como archivo directo. No instales APKs de fuentes que no conozcas."
            textSize = 13f
            setTextColor(0xFF6B4E16.toInt())
        }
        layout.addView(safety, matchWrap())

        scroll.addView(layout)
        setContentView(scroll)

        actionButton.setOnClickListener { resolveAndDownload() }
        browserButton.setOnClickListener { openBrowser() }
        chromeButton.setOnClickListener { openInChrome() }
        chooseDownloadButton.setOnClickListener { chooseChromeDownload() }
        copyButton.setOnClickListener { copyFinalUrl() }
    }

    private fun resolveAndDownload() {
        val raw = linkInput.text.toString().trim()
        if (raw.isBlank()) {
            resultText.text = "Primero pega un enlace."
            return
        }

        val parsed = runCatching { URL(raw) }.getOrNull()
        if (parsed == null || (parsed.protocol != "https") ||
            parsed.host.isNullOrBlank() || parsed.userInfo != null
        ) {
            resultText.text = "Enlace no válido. Usa una dirección HTTPS segura."
            return
        }

        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(linkInput.windowToken, 0)

        lastResult = null
        lastInputUrl = raw
        browserButton.isEnabled = false
        copyButton.isEnabled = false
        actionButton.isEnabled = false
        actionButton.text = "Revisando…"
        resultText.text = "Comprobando redirecciones públicas. Esto no resuelve páginas que requieren anuncios, JavaScript o verificaciones."

        Thread {
            val outcome = runCatching { inspectLink(raw) }
            runOnUiThread {
                actionButton.isEnabled = true
                actionButton.text = "Resolver y descargar"
                val check = outcome.getOrNull()
                if (check == null) {
                    browserButton.isEnabled = true
                    resultText.text = "No se pudo comprobar con una petición directa: ${outcome.exceptionOrNull()?.message ?: "error de conexión"}. Abre la página en el navegador integrado para que cargue normalmente."
                    return@runOnUiThread
                }

                lastResult = check
                lastInputUrl = check.finalUrl
                browserButton.isEnabled = !check.isDownloadable
                copyButton.isEnabled = true
                val type = check.contentType ?: "desconocido"
                val size = if (check.contentLength >= 0) {
                    "\nTamaño indicado: ${check.contentLength} bytes"
                } else ""

                if (check.isDownloadable) {
                    resultText.text = "ARCHIVO DIRECTO DETECTADO\n\nDestino: ${check.finalUrl}\nTipo: $type\nHTTP: ${check.statusCode}$size\nNombre: ${check.fileName}\n\nIniciando la descarga en la carpeta Descargas de Android. La app no abrirá ni instalará el archivo."
                    enqueueDownload(check)
                } else {
                    resultText.text = "NO HAY DESCARGA DIRECTA\n\nPágina: ${check.finalUrl}\nTipo: $type\nHTTP: ${check.statusCode}\n\n${check.note}\n\nPuedes abrir la página en el navegador integrado y completar manualmente los pasos visibles. La app no los omite."
                }
            }
        }.start()
    }

    private fun openBrowser() {
        val url = lastInputUrl ?: linkInput.text.toString().trim()
        val intent = Intent(this, BrowserActivity::class.java)
        intent.putExtra(BrowserActivity.EXTRA_URL, url)
        startActivity(intent)
    }


    private fun openInChrome() {
        val url = linkInput.text.toString().trim()
        if (!isSafeHttpsUrl(url)) {
            resultText.text = "Pega primero un enlace HTTPS válido."
            return
        }

        val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.android.chrome")
        }
        runCatching {
            startActivity(chromeIntent)
            resultText.text = "Chrome está abierto con tu enlace. Completa allí los pasos normales del sitio. Cuando termine la descarga, vuelve aquí y pulsa «Buscar archivo descargado en Chrome»."
        }.onFailure {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                resultText.text = "No se encontró Chrome; abrí el enlace con el navegador disponible. Al terminar, vuelve aquí y busca la descarga."
            }.onFailure {
                resultText.text = "No se pudo abrir el enlace. Comprueba que Chrome esté instalado."
            }
        }
    }

    private fun chooseChromeDownload() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            putExtra(Intent.EXTRA_TITLE, "Selecciona el archivo descargado")
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(picker, PICK_DOWNLOAD_REQUEST)
        }.onFailure {
            Toast.makeText(this, "No se pudo abrir el selector de archivos.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_DOWNLOAD_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        val displayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "archivo seleccionado"

        val mimeType = contentResolver.getType(uri) ?: "tipo desconocido"
        selectedFileText.text = "Archivo seleccionado: $displayName\nTipo: $mimeType\nEstá guardado en el dispositivo. La app no lo abre ni instala automáticamente."
        resultText.text = "Descarga localizada. Revisa que el nombre y el origen del archivo sean los esperados antes de usarlo."
    }

    private fun isSafeHttpsUrl(value: String): Boolean {
        val parsed = runCatching { URL(value) }.getOrNull() ?: return false
        return parsed.protocol == "https" && !parsed.host.isNullOrBlank() && parsed.userInfo == null
    }

    private fun inspectLink(raw: String): LinkCheck {
        var current = URL(raw)
        var method = "HEAD"

        for (hop in 0..8) {
            if (current.protocol != "https") {
                throw IllegalArgumentException("La redirección apunta a un protocolo no admitido.")
            }

            val connection = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 12_000
                requestMethod = method
                setRequestProperty("User-Agent", "LinkInspectorAndroid/1.0")
                setRequestProperty("Accept", "*/*")
                if (method == "GET") {
                    setRequestProperty("Range", "bytes=0-0")
                }
            }

            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    return LinkCheck(current.toString(), code, null, -1, "archivo", false,
                        "El servidor respondió con una redirección sin destino visible.")
                }
                if (hop == 8) throw IllegalStateException("El enlace tiene demasiadas redirecciones.")
                val next = URL(current, location)
                if (current.protocol == "https" && next.protocol == "http") {
                    throw IllegalStateException("El servidor intentó bajar de HTTPS a HTTP; se detuvo por seguridad.")
                }
                current = next
                method = "HEAD"
                continue
            }

            if (method == "HEAD" && (code == 405 || code == 501)) {
                connection.disconnect()
                method = "GET"
                continue
            }

            val type = connection.contentType?.substringBefore(";")?.trim()?.lowercase(Locale.ROOT)
            val length = connection.getHeaderFieldLong("Content-Length", -1L)
            val disposition = connection.getHeaderField("Content-Disposition").orEmpty()
            val filename = resolveFileName(current, disposition)
            val lowerName = filename.lowercase(Locale.ROOT)
            val htmlPage = type == "text/html" || type == "application/xhtml+xml"
            val knownFileExtension = listOf(
                ".apk", ".zip", ".7z", ".rar", ".pdf", ".mp3", ".mp4",
                ".png", ".jpg", ".jpeg", ".webp", ".obb"
            ).any { lowerName.endsWith(it) }
            val attachment = disposition.contains("attachment", ignoreCase = true)
            val usefulMime = type != null && !type.startsWith("text/") &&
                !type.contains("json") && !type.contains("xml")
            val downloadable = code in 200..299 && !htmlPage &&
                (attachment || knownFileExtension || usefulMime)

            connection.disconnect()

            val note = when {
                code == 401 || code == 403 || code == 429 ->
                    "El servidor exige autorización o limita la solicitud. La app no intenta evitar esos controles."
                htmlPage ->
                    "El destino es una página web, no un archivo directo. Puede requerir JavaScript, anuncios, CAPTCHA o una verificación manual."
                code !in 200..299 ->
                    "El servidor no entregó un archivo descargable."
                else ->
                    "El servidor no confirmó que el destino sea un archivo descargable."
            }

            return LinkCheck(
                finalUrl = current.toString(),
                statusCode = code,
                contentType = type,
                contentLength = length,
                fileName = filename,
                isDownloadable = downloadable,
                note = note
            )
        }

        throw IllegalStateException("No se pudo resolver el enlace.")
    }

    private fun resolveFileName(url: URL, disposition: String): String {
        val encoded = Regex(
            """filename\*?=(?:UTF-8''|")?([^";]+)""",
            RegexOption.IGNORE_CASE
        ).find(disposition)?.groupValues?.getOrNull(1)?.trim()

        val fromHeader = encoded?.let {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull()
        }
        val fromPath = url.path.substringAfterLast('/').takeIf { it.isNotBlank() }
        val candidate = (fromHeader ?: fromPath ?: "descarga").trim().trim('"')
        val safe = candidate.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .take(100).trim().trim('.')
        return safe.ifBlank { "descarga" }
    }

    private fun enqueueDownload(check: LinkCheck) {
        runCatching {
            val request = DownloadManager.Request(Uri.parse(check.finalUrl))
                .setTitle(check.fileName)
                .setDescription("Descarga solicitada desde Link Inspector")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, check.fileName)

            check.contentType?.let { request.setMimeType(it) }
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            resultText.append("\n\nDescarga añadida a Descargas. Revisa el origen del archivo antes de abrirlo.")
        }.onFailure {
            resultText.append("\n\nNo se pudo iniciar la descarga: ${it.message ?: "error"}")
        }
    }

    private fun copyFinalUrl() {
        val url = lastResult?.finalUrl ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Destino final", url))
        resultText.append("\n\nDestino copiado.")
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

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
