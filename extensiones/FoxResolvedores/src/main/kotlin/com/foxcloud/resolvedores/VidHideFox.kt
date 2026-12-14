package com.foxcloud.resolvedores

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink

/**
 * VidHide con dominio rotatorio (el "VidHide" de Tio Donghua, hoy en
 * morencius.com).
 *
 * El extractor de la app solo conoce los dominios de su lista (vidhidepro,
 * filelions, vidhidevip, vidhidepre, vidhidehub...), asi que cuando el sitio
 * cambia de dominio no lo reconoce nadie. Aqui se hace lo mismo que hace el
 * extractor de la app: se pide el embed, se desarma el empaquetado
 * eval(function(p,a,c,k,e,d)) y se entrega el master.m3u8 que va dentro.
 *
 * El CDN del video exige el Referer del dominio que lo embebe, por eso se
 * manda el propio host del embed.
 */
class VidHideFox(private val dominio: String = "https://morencius.com") : ExtractorApi() {
    override val name = "Fox VidHide"
    override val mainUrl = dominio
    override val requiresReferer = true

    private val cabeceras = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml",
        "Accept-Language" to "es-ES,es;q=0.9"
    )

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val host = url.substringAfter("://").substringBefore('/').ifBlank { return }
        val remitente = referer ?: "https://$host/"

        val html = runCatching {
            app.get(url, headers = cabeceras, referer = remitente).text
        }.getOrNull() ?: return

        // El reproductor llega empaquetado: se desarma antes de buscar nada.
        val claro = desempaquetar(html)

        val hls = Regex("""https?://[^"'\s\\]+\.m3u8[^"'\s\\]*""").find(claro)?.value
            ?: Regex("""https?://[^"'\s\\]+/master\.txt[^"'\s\\]*""").find(claro)?.value
            ?: return

        callback(
            newExtractorLink(name, "VidHide", hls, ExtractorLinkType.M3U8) {
                this.referer = "https://$host/"
                this.quality = Qualities.Unknown.value
            }
        )
    }

    /**
     * Desarma el clasico eval(function(p,a,c,k,e,d)) de los reproductores
     * (el mismo que trae la app). Devuelve el texto tal cual si no hay nada
     * empaquetado.
     */
    private fun desempaquetar(html: String): String {
        val trozo = Regex("""\}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)""")
            .find(html) ?: return html
        val cuerpo = trozo.groupValues[1]
        val base = trozo.groupValues[2].toIntOrNull() ?: return html
        val total = trozo.groupValues[3].toIntOrNull() ?: return html
        val claves = trozo.groupValues[4].split("|")

        var salida = cuerpo
        for (indice in total - 1 downTo 0) {
            val clave = claves.getOrNull(indice) ?: continue
            if (clave.isEmpty()) continue
            // Se sustituye con lambda para que un "$" o una barra invertida en
            // la clave no se interpreten como grupo de reemplazo.
            salida = salida.replace(Regex("\\b" + indice.toString(base) + "\\b")) { clave }
        }
        return salida
    }
}
