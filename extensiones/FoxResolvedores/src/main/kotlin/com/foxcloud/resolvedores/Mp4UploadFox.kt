package com.foxcloud.resolvedores

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.Jsoup

/**
 * MP4Upload.
 *
 * El reproductor nuevo (vjs10) ya no arma la direccion con JavaScript: el
 * propio HTML del embed trae <video src="https://aN.mp4upload.com:183/d/.../video.mp4">.
 * Solo hay que leerla. La URL lleva token y cambia en cada peticion, por eso se
 * pide el embed en el momento y no se guarda nada.
 */
class Mp4UploadFox(private val dominio: String = "https://www.mp4upload.com") : ExtractorApi() {
    override val name = "Mp4Upload Fox"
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
        val remitente = referer ?: mainUrl
        val pagina = runCatching {
            app.get(url, headers = cabeceras, referer = remitente).text
        }.getOrNull() ?: return

        val doc = runCatching { Jsoup.parse(pagina, url) }.getOrNull() ?: return

        // Primero el <video src>, luego el poster como respaldo no sirve: solo
        // vale una direccion que termine en video.mp4.
        val video = doc.selectFirst("video[src]")?.attr("src")?.takeIf { it.startsWith("http") }
            ?: Regex("""https?://[a-z0-9.-]*mp4upload\.com[^"'\s]+\.mp4""")
                .find(pagina)?.value
            ?: return

        callback(
            newExtractorLink(name, "Mp4Upload Fox", video, ExtractorLinkType.VIDEO) {
                this.referer = remitente
                this.quality = Qualities.Unknown.value
            }
        )
    }
}
