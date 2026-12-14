package com.foxcloud.resolvedores

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink

/**
 * Dotanborito (el reproductor de HentaiLA, en cdn.dotanborito.net).
 *
 * El embed /play/<hash> es una SPA de Vite sin reproductor en el HTML: el
 * bundle arma el video como https://cdn.dotanborito.net/m3u8/<hash>, un HLS
 * que responde 200 con el Referer del sitio. Aqui se salta la SPA y se entrega
 * el HLS directamente.
 */
class DotanboritoFox(private val dominio: String = "https://cdn.dotanborito.net") :
    ExtractorApi() {
    override val name = "Fox Dotanborito"
    override val mainUrl = dominio
    override val requiresReferer = true

    private val cabeceras = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36",
        "Accept" to "*/*"
    )

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val codigo = url.substringAfter("/play/", "").substringBefore("/").substringBefore("?").trim()
        if (codigo.length < 16) return

        val host = "https://" + url.substringAfter("://").substringBefore('/')
        val hls = "$host/m3u8/$codigo"
        val remitente = referer ?: "https://hentaila.com/"

        // Solo se entrega si el manifiesto responde de verdad.
        val texto = runCatching {
            app.get(hls, headers = cabeceras, referer = remitente).text
        }.getOrNull() ?: return
        if (!texto.contains("#EXTM3U")) return

        callback(
            newExtractorLink(name, "Dotanborito", hls, ExtractorLinkType.M3U8) {
                this.referer = remitente
                this.quality = Qualities.Unknown.value
            }
        )
    }
}
