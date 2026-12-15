package com.foxcloud.hentaila

import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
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
 * HentaiLA (hentaila.com): hentai en espanol.
 *
 * Lo que hay que saber del sitio (comprobado navegando la web entera):
 * - La raiz redirige a /hub. El catalogo es /catalogo?page=N con 20 fichas por
 *   pagina y 50 paginas, y admite genero y busqueda en la misma ruta:
 *   /catalogo?genre=<slug>&page=N y /catalogo?search=<texto>. El parametro de
 *   busqueda es "search" (con "q" el sitio devuelve el catalogo entero).
 * - Las tarjetas son enlaces /media/<slug> con el titulo en un h3 del mismo
 *   bloque y la portada en el figure de al lado.
 * - Ficha /media/<slug>: titulo, portada (og:image), sinopsis (meta
 *   description), generos como enlaces /catalogo?genre=, ano en el texto de la
 *   cabecera ("OVA • 2025 • Temporada Verano") y los episodios como enlaces
 *   /media/<slug>/<numero>.
 * - Reproductor: cada episodio monta un iframe a
 *   https://cdn.dotanborito.net/play/<hash>. Ese reproductor es una SPA de Vite
 *   que arma el video como https://cdn.dotanborito.net/m3u8/<hash>, un HLS que
 *   responde 200 con el Referer del sitio. Lo resuelve DotanboritoFox en
 *   FoxResolvedores.
 *
 * Aqui NO se resuelve ningun reproductor: se entregan las direcciones a la
 * lista global de extractores.
 */
class HentaiLAProvider : MainAPI() {
    override var mainUrl = "https://hentaila.com"
    override var name = "HentaiLA"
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

    /** Filas de la portada: el catalogo y los generos que mas pesan en el sitio. */
    override val mainPage = mainPageOf(
        "$mainUrl/catalogo?page=" to "Últimos",
        "$mainUrl/catalogo?genre=tetonas&page=" to "Tetonas",
        "$mainUrl/catalogo?genre=vanilla&page=" to "Vanilla",
        "$mainUrl/catalogo?genre=escolares&page=" to "Escolares",
        "$mainUrl/catalogo?genre=milfs&page=" to "Milfs",
        "$mainUrl/catalogo?genre=netorare&page=" to "Netorare"
    )

    private companion object {
        const val AGENTE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36"

        const val REINTENTOS = 3
        const val TOTAL_MS = 18_000L

        /** Publicidad del sitio. Todo iframe que no sea de aqui se entrega. */
        val ANUNCIOS = listOf(
            "adtng", "realsrv", "tsyndicate", "googletagmanager", "googlesyndication",
            "doubleclick", "cloudfront", "facebook", "adsterra", "popads",
            "exoclick", "juicyads", "jwpcdn"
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

    /**
     * Se entrega cualquier iframe que no sea publicidad. Con una lista blanca
     * de hosts se perdian servidores validos que el sitio añade con el tiempo.
     */
    private fun esAnuncio(src: String): Boolean {
        val limpio = src.lowercase()
        if (limpio.isBlank() || !limpio.startsWith("http")) return true
        return ANUNCIOS.any { limpio.contains(it) }
    }

    /** Sube desde el enlace hasta el bloque que tiene titulo y portada. */
    private fun bloque(enlace: Element): Element {
        var actual = enlace
        repeat(4) {
            if (actual.selectFirst("h3") != null && actual.selectFirst("img") != null) return actual
            actual = actual.parent() ?: return enlace
        }
        return enlace
    }

    // ------------------------------------------------------------ tarjetas

    private fun tarjetas(doc: Document): List<SearchResponse> {
        val salida = mutableListOf<SearchResponse>()
        val vistos = mutableSetOf<String>()

        doc.select("a[href^=/media/]").forEach { enlace ->
            val href = enlace.attr("href").trim()
            // Solo fichas: /media/<slug>. Los episodios llevan un numero detras.
            if (!Regex("""^/media/[A-Za-z0-9._-]+/?$""").matches(href)) return@forEach
            val destino = absoluto(href)
            if (!vistos.add(destino)) return@forEach

            val caja = bloque(enlace)
            val titulo = caja.selectFirst("h3")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: enlace.selectFirst("span.sr-only")?.text()?.trim()
                ?.removePrefix("Ver ")?.takeIf { it.isNotEmpty() }
                ?: return@forEach

            val poster = caja.selectFirst("img")?.let { img ->
                val src = img.attr("src").ifBlank { img.attr("data-src") }
                if (src.isBlank() || src.startsWith("data:")) null else absoluto(src)
            }

            salida.add(newMovieSearchResponse(titulo, destino, TvType.NSFW) {
                this.posterUrl = poster
            })
        }
        return salida
    }

    private fun haySiguiente(doc: Document, page: Int): Boolean {
        val mayor = doc.select("a[href]").mapNotNull { enlace ->
            Regex("""[?&]page=(\d+)""").find(enlace.attr("href"))?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        return mayor > page
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val doc = documento(request.data + page) ?: return newHomePageResponse(request, emptyList(), false)
        val items = tarjetas(doc)
        return newHomePageResponse(request, items, items.isNotEmpty() && haySiguiente(doc, page))
    }

    // ----------------------------------------------------------- buscador

    override suspend fun search(query: String): List<SearchResponse> {
        val buscado = URLEncoder.encode(query, "UTF-8")
        val doc = documento("$mainUrl/catalogo?search=$buscado") ?: return emptyList()
        return tarjetas(doc)
    }

    // -------------------------------------------------------------- ficha

    private fun episodios(doc: Document, slug: String, portada: String?): List<Episode> {
        val patron = Regex("""^/media/""" + Regex.escape(slug) + """/?(\d+)/?$""")
        val vistos = mutableSetOf<Int>()
        val salida = mutableListOf<Episode>()

        doc.select("a[href]").forEach { enlace ->
            val href = enlace.attr("href").trim()
            val numero = patron.find(href)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            if (!vistos.add(numero)) return@forEach
            salida.add(
                newEpisode(absoluto(href)) {
                    this.name = "Episodio $numero"
                    this.episode = numero
                    this.posterUrl = portada
                }
            )
        }
        return salida.sortedBy { it.episode ?: 0 }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = documento(url) ?: return null

        val titulo = doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?.substringBefore("|")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null

        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?.takeIf { it.isNotBlank() }?.let { absoluto(it) }
        val sinopsis = doc.selectFirst("meta[name=description]")?.attr("content")
            ?.trim()?.takeIf { it.isNotEmpty() }

        val generos = doc.select("a[href*=/catalogo?genre=]").map { it.text().trim() }
            .filter { it.isNotEmpty() && it.length < 30 }.distinct()

        // El ano va en la linea de la cabecera: "OVA • 2025 • Temporada Verano".
        val anio = Regex("""[•·]\s*((?:19|20)\d{2})\s*[•·]""").find(doc.text())
            ?.groupValues?.get(1)?.toIntOrNull()

        val slug = url.substringAfter("/media/").substringBefore("/").substringBefore("?")
        val lista = episodios(doc, slug, poster)

        if (lista.isEmpty()) {
            return newMovieLoadResponse(titulo, url, TvType.NSFW, url) {
                this.posterUrl = poster
                this.plot = sinopsis
                this.tags = generos
                this.year = anio
            }
        }

        return newTvSeriesLoadResponse(titulo, url, TvType.NSFW, lista) {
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
            .filterNot { esAnuncio(it) }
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
