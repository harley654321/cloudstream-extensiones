package com.foxcloud.resolvedores

import android.util.Base64
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject

/**
 * Voe (voe.sx y sus dominios rotatorios).
 *
 * El extractor de la app se queda con un 720p sin audio. El embed de Voe no
 * trae el video en el HTML: trae un <script type="application/json"> con una
 * cadena cifrada, y el reproductor (js/loader.*.js) la descifra asi:
 *
 *   1. ROT13 sobre la cadena.
 *   2. Cambiar @$ ^^ ~@ %? *~ !! #& por guion bajo.
 *   3. Quitar los guiones bajos.
 *   4. Base64.
 *   5. Restar 3 a cada byte.
 *   6. Invertir la cadena.
 *   7. Base64 otra vez.
 *   8. JSON con source, fallback, multi_audio, audio_languages...
 *
 * El campo source es el master.m3u8 firmado y trae el audio de verdad.
 */
class VoeFox(private val dominio: String = "https://voe.sx") : ExtractorApi() {
    override val name = "Voe Fox"
    override val mainUrl = dominio
    override val requiresReferer = false

    private val cabeceras = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml",
        "Accept-Language" to "es-ES,es;q=0.9"
    )

    private fun rot13(texto: String): String = texto.map { letra ->
        when (letra) {
            in 'A'..'Z' -> ((letra - 'A' + 13) % 26 + 'A'.code).toChar()
            in 'a'..'z' -> ((letra - 'a' + 13) % 26 + 'a'.code).toChar()
            else -> letra
        }
    }.joinToString("")

    /** Devuelve el JSON del reproductor ya en claro, o null. */
    private fun descifrar(cifrado: String): JSONObject? {
        var paso = rot13(cifrado)
        listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&").forEach { simbolo ->
            paso = paso.replace(simbolo, "_")
        }
        paso = paso.replace("_", "")

        val primero = runCatching { Base64.decode(paso, Base64.DEFAULT) }.getOrNull() ?: return null
        val restado = ByteArray(primero.size) { indice -> (primero[indice].toInt() - 3).toByte() }
        restado.reverse()
        val segundo = runCatching {
            Base64.decode(String(restado, Charsets.ISO_8859_1), Base64.DEFAULT)
        }.getOrNull() ?: return null

        return runCatching { JSONObject(String(segundo, Charsets.UTF_8)) }.getOrNull()
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        // voe.sx no redirige por HTTP: responde una pagina con
        // window.location.href = '<dominio nuevo>/e/<code>'. Hay que seguirla a
        // mano porque aqui no hay navegador que ejecute ese JavaScript.
        var pagina = runCatching {
            app.get(url, headers = cabeceras, referer = referer, allowRedirects = true).text
        }.getOrNull() ?: return

        val marca = Regex("""<script type="application/json">([\s\S]*?)</script>""")
        repeat(3) {
            if (marca.containsMatchIn(pagina)) return@repeat
            val salto = Regex("""window\.location\.href\s*=\s*['"](https?://[^'"]+)['"]""")
                .find(pagina)?.groupValues?.get(1) ?: return@repeat
            pagina = runCatching {
                app.get(salto, headers = cabeceras, referer = url, allowRedirects = true).text
            }.getOrNull() ?: return@repeat
        }

        val bloque = marca.find(pagina)?.groupValues?.get(1) ?: return

        val cadena = runCatching {
            org.json.JSONArray(bloque.trim()).optString(0)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return

        val datos = descifrar(cadena) ?: return

        val fuente = datos.optString("source").takeIf { it.startsWith("http") }
        val respaldo = datos.optString("fallback").takeIf { it.startsWith("http") }
        val directo = datos.optString("direct_access_url").takeIf { it.startsWith("http") }

        // El master.m3u8 primero: es el que trae todas las pistas de audio.
        listOf(fuente, respaldo, directo).filterNotNull().distinct().forEach { enlace ->
            val esHls = enlace.contains(".m3u8")
            callback(
                newExtractorLink(
                    name,
                    if (esHls) "Voe Fox" else "Voe Fox MP4",
                    enlace,
                    if (esHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = mainUrl
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }
}
