package com.foxcloud.resolvedores

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink

/**
 * Lplaygo (lplaygo.com), uno de los servidores de HentaiTK.
 *
 * Es LuluStream con otro nombre: la miniatura vive en img.lulustream.co y el
 * video en su CDN. El embed monta jwplayer con la fuente dentro de un bloque
 * empaquetado (eval(function(p,a,c,k,e,d))) con base 62, asi que aqui se
 * desempaqueta, se saca el master.m3u8 firmado y se entrega.
 */
class LplaygoFox(private val dominio: String = "https://lplaygo.com") : ExtractorApi() {
    override val name = "Fox Lplaygo"
    override val mainUrl = dominio
    override val requiresReferer = true

    private val cabeceras = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml"
    )

    /** Valor de una palabra del packer en la base que indique (2 a 62). */
    private fun valorBase(texto: String, base: Int): Int? {
        var total = 0
        for (letra in texto) {
            val digito = when (letra) {
                in '0'..'9' -> letra - '0'
                in 'a'..'z' -> letra - 'a' + 10
                in 'A'..'Z' -> letra - 'A' + 36
                else -> return null
            }
            if (digito >= base) return null
            total = total * base + digito
        }
        return total
    }

    /** Desempaqueta el bloque tipo Dean Edwards y devuelve el texto claro. */
    private fun desempaquetar(fuente: String): String? {
        val encontrado = Regex("""}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)""")
            .find(fuente) ?: return null
        val cuerpo = encontrado.groupValues[1]
        val base = encontrado.groupValues[2].toIntOrNull() ?: return null
        val palabras = encontrado.groupValues[4].split("|")
        return Regex("""\b[0-9a-zA-Z]+\b""").replace(cuerpo) { trozo ->
            val indice = valorBase(trozo.value, base)
            val reemplazo = indice?.let { palabras.getOrNull(it) }
            if (reemplazo.isNullOrEmpty()) trozo.value else reemplazo
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        // El embed se pide con el Referer de la ficha, pero el HLS se sirve con
        // el del propio Lplaygo.
        val peticion = referer ?: mainUrl
        val pagina = runCatching {
            app.get(url, headers = cabeceras, referer = peticion).text
        }.getOrNull() ?: return

        val patron = Regex("""(https?://[^"'\s\\]+\.m3u8[^"'\s\\]*)""")
        val video = patron.find(pagina)?.groupValues?.get(1)
            ?: desempaquetar(pagina)?.let { patron.find(it)?.groupValues?.get(1) }
            ?: return

        callback(
            newExtractorLink(name, "Lplaygo", video, ExtractorLinkType.M3U8) {
                this.referer = mainUrl
                this.quality = Qualities.Unknown.value
            }
        )
    }
}
