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

/**
 * HentaiTK (hentaitk.net): hentai subtitulado al espanol.
 *
 * Lo que hay que saber del sitio (comprobado navegando la web entera):
 * - Es WordPress con un tema de videotube. Las listas llegan dibujadas en el
 *   HTML, sin JavaScript: cada ficha es un article con su enlace /video/<slug>/
 *   y su imagen con carga diferida (data-src).
 * - La portada es la lista de RECIENTES del sitio (88 fichas, la mas nueva
 *   arriba) y no tiene paginacion propia: /page/2/ devuelve exactamente la misma
 *   lista que la portada. El catalogo paginado de verdad es /hentais/page/N/,
 *   con 24 fichas por pagina y 70 paginas.
 * - Cada categoria pagina igual: /categories/<slug>/page/N/.
 * - Buscador de WordPress /?s=<texto>, con 50 resultados por pagina.
 * - IMPORTANTE: el sitio cachea con LiteSpeed y esa cache devuelve la pagina
 *   equivocada muy a menudo (la ficha de una obra responde con una pagina de
 *   resultados de busqueda, y al reves). Por eso TODAS las peticiones llevan un
 *   parametro anti-cache: con el, la ficha de Kyonyuu Princess Saimin carga su
 *   reproductor en vez de "Has buscado kyonyuu".
 * - Cada /video/<slug>/ es UNA obra (una OVA, un episodio suelto). No hay
 *   fichas con lista de episodios: la serie se reparte en varias fichas
 *   (OVA 1, OVA 2...), asi que cada una se abre como pelicula.
 * - Reproductores: la ficha lleva los servidores en iframes sueltos dentro del
 *   HTML (vidara.to, streamcash.to y otros). Los iframes de publicidad son de
 *   realsrv, mndsrv, adtng y cloudfront. Aqui se descartan esos y se entrega
 *   TODO lo demas: antes se filtraba con una lista blanca de hosts y por eso se
 *   perdian servidores validos como streamcash.
 *
 * Aqui NO se resuelve ningun reproductor: se entregan las direcciones a la
 * lista global de extractores. Vidara y Streamcash los resuelve la app.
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
        "Accept-Language" to "es-ES,es;q=0.9",
        "Cache-Control" to "no-cache"
    )

    /** Filas de la portada: recientes tal cual salen en la web y el catalogo. */
    override val mainPage = mainPageOf(
        "$mainUrl/" to "Recientes",
        "$mainUrl/hentais/page/" to "Hentais",
        "$mainUrl/categories/hentais-2026/page/" to "Estrenos 2026",
        "$mainUrl/categories/hentais-2027/page/" to "Hentais 2027",
        "$mainUrl/categories/hentai-sin-censura/page/" to "Sin censura",
        "$mainUrl/categories/hentai-con-censura/page/" to "Con censura"
    )

    private companion object {
        const val AGENTE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36"

        const val REINTENTOS = 3
        const val TOTAL_MS = 45_000L

        /** Tope de pestañas de servidor que se recorren por ficha. */
        const val MAX_PESTANAS = 12

        /** Aunque el HTML no anuncie pestañas, se prueban al menos estas. */
        const val PESTANAS_MINIMAS = 6

        /** Publicidad del sitio. Todo iframe que no sea de aqui se entrega. */
        val ANUNCIOS = listOf(
            "realsrv", "mndsrv", "adtng", "cloudfront", "googletagmanager",
            "googlesyndication", "doubleclick", "tsyndicate", "jwpcdn",
            "facebook", "adsterra", "popads", "exoclick", "juicyads"
        )
    }

    // ---------------------------------------------------------------- red

    /**
     * El sitio cachea con LiteSpeed y sirve la pagina equivocada: una ficha
     * puede responder con la busqueda de su propio slug. Un parametro distinto
     * en cada peticion salta esa cache.
     */
    private fun conAntiCache(url: String): String {
        val marca = System.currentTimeMillis().toString() + (100..999).random()
        val separador = if (url.contains("?")) "&" else "?"
        return "$url${separador}nc=$marca"
    }

    private suspend fun pedir(url: String, intentos: Int = REINTENTOS): String? {
        repeat(intentos) { intento ->
            runCatching { return app.get(conAntiCache(url), headers = cabeceras).text }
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

    private fun esAnuncio(src: String): Boolean {
        val limpio = src.lowercase()
        if (limpio.isBlank()) return true
        if (!limpio.startsWith("http")) return true
        return ANUNCIOS.any { limpio.contains(it) }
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
        val mayor = doc.select("a[href]").mapNotNull { enlace ->
            Regex("""/page/(\d+)/""").find(enlace.attr("href"))?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        return mayor > 1
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        // La portada es una sola pagina de recientes; el resto de filas pagina.
        val esPortada = request.data == "$mainUrl/"
        val url = if (esPortada) request.data else request.data + page
        val doc = documento(url) ?: return newHomePageResponse(request, emptyList(), false)
        val items = tarjetas(doc)
        val sigue = items.isNotEmpty() && !esPortada && haySiguiente(doc)
        return newHomePageResponse(request, items, sigue)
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

        // Si aun asi llega una pagina de busqueda, no es una ficha: se descarta
        // en vez de devolver una obra con datos de otra.
        if (doc.selectFirst("body.search-results") != null) return null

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

    /**
     * El sitio reparte los servidores en PESTANAS: la ficha limpia solo trae el
     * de la pestaña 1 y cada ?tape=N sirve un reproductor distinto (en Kyonyuu
     * Princess Saimin son 5: streamcash, lplaygo, bysebuho, playmogo y
     * morencius). La paginacion .post-tape del HTML dice cuantas hay cuando
     * aparece; si no, se prueban PESTANAS_MINIMAS.
     *
     * Las pestañas se piden EN PARALELO: en serie eran 6 paginas de 210 KB y la
     * espera se notaba. Una pestaña que vuelve sin servidores se reintenta una
     * vez, porque la cache del sitio a veces devuelve la pagina de busqueda.
     */
    private fun pestanas(doc: Document): Int {
        val maximo = Regex("""[?&]tape=(\d+)""").findAll(doc.html())
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 1
        return maximo.coerceIn(1, MAX_PESTANAS)
    }

    private fun servidoresDe(doc: Document, salida: MutableSet<String>): Int {
        val antes = salida.size
        doc.select("iframe[src]").forEach { marco ->
            val src = absoluto(marco.attr("src"))
            if (!esAnuncio(src)) salida.add(src)
        }
        return salida.size - antes
    }

    private suspend fun servidoresDePestana(data: String, numero: Int): List<String> {
        val separador = if (data.contains("?")) "&" else "?"
        val destino = "$data${separador}tape=$numero"
        repeat(2) {
            val doc = documento(destino)
            if (doc != null) {
                val hallados = mutableSetOf<String>()
                servidoresDe(doc, hallados)
                if (hallados.isNotEmpty()) return hallados.toList()
            }
        }
        return emptyList()
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = documento(data) ?: return false

        val embeds = linkedSetOf<String>()
        servidoresDe(doc, embeds)

        val total = maxOf(pestanas(doc), PESTANAS_MINIMAS)
        if (total > 1) {
            val resto = coroutineScope {
                (2..total).map { numero -> async { servidoresDePestana(data, numero) } }
                    .flatMap { it.await() }
            }
            embeds.addAll(resto)
        }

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
