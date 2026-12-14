package com.foxcloud.hentaitk

import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * HentaiTK (hentaitk.net): hentai subtitulado al espanol.
 *
 * Lo que hay que saber del sitio (comprobado navegando la web entera):
 * - Es WordPress con un tema de videotube. Las listas llegan dibujadas en el
 *   HTML, sin JavaScript: cada ficha es un article con su enlace /video/<slug>/
 *   y su imagen con carga diferida (data-src).
 * - Catalogo /hentais/page/N/ con 24 fichas por pagina y 70 paginas. La
 *   paginacion de WordPress marca la ultima con la ausencia de
 *   "a.next.page-numbers", asi que eso es lo que se mira.
 * - Cada categoria pagina igual: /categories/<slug>/page/N/. Se comprobo en
 *   hentais-2026 (50 enlaces por pagina) y hentai-sin-censura.
 * - Buscador de WordPress /?s=<texto>. Devuelve obras, no capitulos sueltos.
 * - Cada /video/<slug>/ es UNA obra (una OVA, un episodio suelto). No hay
 *   fichas con lista de episodios: la serie se reparte en varias fichas
 *   (OVA 1, OVA 2...), asi que cada una se abre como pelicula.
 * - Reproductor: un unico iframe a vidara.to dentro de .player-wrap. Los demas
 *   iframes de la pagina son publicidad (realsrv, mndsrv, adtng), por eso se
 *   filtra por host de video antes de llamar a los extractores.
 *
 * Aqui NO se resuelve ningun reproductor: se entregan las direcciones a la
 * lista global de extractores. Vidara lo resuelve la app.
 */
class HentaiTKProvider : MainAPI() {
    override var mainUrl = "https://hentaitk.net"
    override var name = "HentaiTK"
    override var lang = "es"
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.NSFW)

    private val cabeceras = mapOf(
        "User-Agent" to AGENTE,
        "Accept" to "text/html,application/xhtml+xml",
        "Accept-Language" to "es-ES,es;q=0.9"
    )

    /** Filas de la portada: el catalogo general y las categorias que el sitio enlaza. */
    override val mainPage = mainPageOf(
        "$mainUrl/hentais/page/" to "Últimos",
        "$mainUrl/categories/hentais-2026/page/" to "Estrenos 2026",
        "$mainUrl/categories/hentais-2027/page/" to "Hentais 2027",
        "$mainUrl/categories/hentai-sin-censura/page/" to "Sin censura",
        "$mainUrl/categories/hentai-con-censura/page/" to "Con censura"
    )

    private companion object {
        const val AGENTE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36"

        const val REINTENTOS = 3
        const val TOTAL_MS = 18_000L

        /** Hosts de video que si valen. La publicidad del sitio se queda fuera. */
        val HOSTS = listOf(
            "vidara", "voe.sx", "streamtape", "streamwish", "filemoon", "byse",
            "morencius", "vidhide", "dood", "ok.ru", "rumble", "dailymotion",
            "embedwish", "uqload", "mixdrop", "luluvdo", "vidoza", "streamsb"
        )
    }

    // ---------------------------------------------------------------- red

    private suspend fun pedir(url: String, intentos: Int = REINTENTOS): String? {
        repeat(intentos) { intento ->
            runCatching { return app.get(url, headers = cabeceras).text }
            if (intento < intentos - 1) Thread.sleep(400L * (intento + 1))
        }
        return null
    }

    private suspend fun documento(url: String): Document? {
        val texto = pedir(url) ?: return null
        return runCatching { Jsoup.parse(texto, url) }.getOrNull()
    }

    private fun absoluto(url: String): String = when {
        url.startsWith("http") -> url
        url.startsWith("//") -> "https:$url"
        else -> mainUrl + "/" + url.trimStart('/')
    }

    private fun esVideo(src: String): Boolean {
        val limpio = src.lowercase()
        if (limpio.isBlank() || limpio.startsWith("about:")) return false
        return HOSTS.any { limpio.contains(it) }
    }

    // ------------------------------------------------------------ tarjetas

    private fun tarjetas(doc: Document): List<SearchResponse> {
        val salida = mutableListOf<SearchResponse>()
        val vistos = mutableSetOf<String>()

        doc.select("article").forEach { articulo ->
            val enlace = articulo.selectFirst("a[href*=/video/]")?.attr("href")
                ?.takeIf { it.isNotBlank() } ?: return@forEach
            val destino = absoluto(enlace)
            if (!vistos.add(destino)) return@forEach

            val titulo = articulo.selectFirst(".post-title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: articulo.selectFirst("img")?.attr("alt")?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@forEach

            val imagen = articulo.selectFirst("img")
            val poster = imagen?.let { img ->
                val src = img.attr("data-src").ifBlank { img.attr("src") }
                if (src.isBlank() || src.startsWith("data:")) null else absoluto(src)
            }

            salida.add(newMovieSearchResponse(titulo, destino, TvType.NSFW) {
                this.posterUrl = poster
            })
        }
        return salida
    }

    private fun haySiguiente(doc: Document): Boolean {
        if (doc.selectFirst("a.next.page-numbers") != null) return true
        // Sin marca de "siguiente", queda la comprobacion por numero de pagina.
        val mayor = doc.select("a[href]").mapNotNull { enlace ->
            Regex("""/page/(\d+)/""").find(enlace.attr("href"))?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        return mayor > 1
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val doc = documento(request.data + page) ?: return newHomePageResponse(request, emptyList(), false)
        val items = tarjetas(doc)
        return newHomePageResponse(request, items, items.isNotEmpty() && haySiguiente(doc))
    }

    // ----------------------------------------------------------- buscador

    override suspend fun search(query: String): List<SearchResponse> {
        val buscado = URLEncoder.encode(query, "UTF-8")
        val doc = documento("$mainUrl/?s=$buscado") ?: return emptyList()
        return tarjetas(doc)
    }

    // -------------------------------------------------------------- ficha

    override suspend fun load(url: String): LoadResponse? {
        val doc = documento(url) ?: return null

        val titulo = doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?.substringBefore("|")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null

        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?.takeIf { it.isNotBlank() }?.let { absoluto(it) }
        val sinopsis = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?.trim()?.takeIf { it.isNotEmpty() }

        val generos = doc.select("a[href*=/categories/]").map { it.text().trim() }
            .filter { it.isNotEmpty() && it.length < 40 }.distinct()

        // El ano no viene en un campo propio: se lee de la categoria "Hentais 2026".
        val anio = generos.mapNotNull { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            .maxOrNull()

        return newMovieLoadResponse(titulo, url, TvType.NSFW, url) {
            this.posterUrl = poster
            this.plot = sinopsis
            this.tags = generos
            this.year = anio
        }
    }

    // ------------------------------------------------------------ enlaces

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = documento(data) ?: return false

        val embeds = doc.select("iframe[src]").map { absoluto(it.attr("src")) }
            .filter { esVideo(it) }
            .distinct()
        if (embeds.isEmpty()) return false

        val encontrado = AtomicBoolean(false)
        val emitidos = Collections.synchronizedSet(mutableSetOf<String>())

        withTimeoutOrNull(TOTAL_MS) {
            coroutineScope {
                embeds.forEach { embed ->
                    async {
                        runCatching {
                            loadExtractor(embed, data, subtitleCallback) { enlace ->
                                if (emitidos.add(enlace.url.trim())) {
                                    encontrado.set(true)
                                    callback(enlace)
                                }
                            }
                        }
                    }
                }
            }
        }
        return encontrado.get()
    }
}
