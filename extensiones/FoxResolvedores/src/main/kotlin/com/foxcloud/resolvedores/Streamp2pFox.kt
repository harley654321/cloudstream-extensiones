package com.foxcloud.resolvedores

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.json.JSONObject

/**
 * Streamp2p (el "Streamp2p" de Tio Donghua, en tiodonghua.playerp2p.online).
 *
 * El embed es una pagina de una sola pantalla que lleva el codigo del video en
 * el fragmento (#q58wgq) y lo canjea en /api/public/resolve?file1=<codigo>,
 * que devuelve {"url": ...} con el reproductor real. Aqui se hace ese canje y
 * se entrega la direccion resultante a la lista global de extractores.
 *
 * Aviso: al escribir esto el canje contestaba 404 "not found" con todos los
 * codigos probados (viejos y recien subidos) y la propia pagina muestra el
 * boton de "en mantenimiento", asi que hoy este servidor casi nunca da video.
 * Se deja igual porque, cuando vuelva, la extension no necesita cambios.
 */
class Streamp2pFox(private val dominio: String = "https://tiodonghua.playerp2p.online") :
    ExtractorApi() {
    override val name = "Fox Streamp2p"
    override val mainUrl = dominio
    override val requiresReferer = false

    private val cabeceras = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36",
        "Accept" to "application/json, text/plain, */*"
    )

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val host = url.substringAfter("://").substringBefore('/').ifBlank { return }
        val codigo = url.substringAfter("#", "").substringBefore("?").trim()
        if (codigo.isBlank()) return

        val canje = runCatching {
            app.get(
                "https://$host/api/public/resolve?file1=$codigo&host=$host",
                headers = cabeceras + ("X-Forwarded-Host" to host),
                referer = referer ?: "https://$host/"
            ).text
        }.getOrNull() ?: return

        val destino = runCatching { JSONObject(canje).optString("url") }.getOrNull()
        if (destino.isNullOrBlank() || !destino.startsWith("http")) return

        loadExtractor(destino, "https://$host/", subtitleCallback, callback)
    }
}
