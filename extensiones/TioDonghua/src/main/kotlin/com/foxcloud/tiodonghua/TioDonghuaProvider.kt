package com.foxcloud.tiodonghua

import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tio Donghua (tiodonghua.com, que redirige a tiodonghua.lat): donghuas y
 * animes chinos subtitulados al espanol.
 *
 * Lo que hay que saber del sitio (comprobado navegando la web entera):
 * - La web es Next.js y el catalogo lo sirve una API propia en
 *   https://tioplayer.cloudlatino.com/api/v1, sin galletas ni token: basta
 *   mandar Accept: application/json. Esa API es la que usa esta extension,
 *   porque el HTML de las fichas solo trae los primeros capitulos.
 * - Catalogo /donghuas?page=N con 24 fichas por pagina y un bloque
 *   "pagination" (current_page, last_page, total, has_more). El sitio entero
 *   son 30 donghuas y 5 peliculas: es un catalogo pequeno.
 * - Filtros de verdad en la misma ruta: ?status=ongoing|completed|upcoming,
 *   ?genre=<slug>, ?year=<ano>, ?sort=recent|views|rating. Los generos salen
 *   de /genres con su numero de obras.
 * - Buscador /search?q=<texto>. Devuelve obras, con "type": "donghua" o
 *   "pelicula". Aqui solo se muestran los donghuas: las peliculas estan todas
 *   detras del muro VIP y su ficha no lleva ni un reproductor publico (se
 *   comprobo en /peliculas y en las cinco fichas /pelicula/<slug>).
 * - Ficha /donghuas/<slug>: titulo, titulo original, sinopsis, portada, banner,
 *   ano, nota, generos y "seasons" con sus episodios dentro (id, numero,
 *   titulo e imagen). Ojo: la lista de episodios es la que el sitio tiene
 *   publicada, no la que anuncia la etiqueta "N episodios". Perfect World
 *   anuncia 288 y sirve 98 (1-95 y 286-288, con salto real entre medias: el
 *   "siguiente" del 95 es el 286), y siete fichas recien agregadas todavia no
 *   tienen ninguno. Se muestra lo que hay, sin inventar capitulos.
 * - Reproduccion /episodes/<id>: JSON con "sources", una entrada por servidor
 *   (Byse, VidHide, VOE, Vidara, Rumble, Dailymotion, OK.ru, Streamp2p) con su
 *   "embed_url" y su idioma. Todo el catalogo esta en espanol: no hay pista
 *   latino ni subtitulada separada.
 * - La pagina /ver/<id> dibuja esos mismos reproductores en el HTML, pero el
 *   JSON pesa 5 KB contra 74 KB, asi que se usa el JSON.
 *
 * Aqui NO se resuelve ningun reproductor: esta extension solo consigue las
 * direcciones y se las entrega a la lista global de extractores. VOE, Vidara y
 * Dailymotion los pone la app; Byse, OK.ru y Rumble necesitan FoxResolvedores;
 * VidHide (dominio rotatorio tipo morencius.com) tambien, porque el extractor
 * de la app solo conoce los dominios de su lista.
 */
class TioDonghuaProvider : MainAPI() {
    override var mainUrl = "https://tiodonghua.lat"
    override var name = "Tio Donghua"
    override var lang = "es"
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    /** La API del sitio. Todo el catalogo sale de aqui. */
    private val api = "https://tioplayer.cloudlatino.com/api/v1"

    private val cabeceras = mapOf(
        "User-Agent" to AGENTE,
        "Accept" to "application/json, text/plain, */*",
        "Accept-Language" to "es-ES,es;q=0.9"
    )

    /**
     * Filas de la portada. Son los mismos cortes que ofrece el sitio en su
     * menu y en /explorar, todos con paginacion real.
     */
    override val mainPage = mainPageOf(
        "$api/donghuas?sort=recent&page=" to "Recien agregados",
        "$api/donghuas?status=ongoing&page=" to "En emision",
        "$api/donghuas?sort=views&page=" to "Top mas vistos",
        "$api/donghuas?sort=rating&page=" to "Mejor valorados",
        "$api/donghuas?status=completed&page=" to "Finalizados",
        "$api/donghuas?genre=accion&page=" to "Accion",
        "$api/donghuas?genre=cultivo&page=" to "Cultivo"
    )

    private companion object {
        const val AGENTE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36"

        const val REINTENTOS = 3

        /** Tope duro para resolver un episodio entero. */
        const val TOTAL_MS = 18_000L
    }

    // ---------------------------------------------------------------- red

    private suspend fun pedir(url: String, intentos: Int = REINTENTOS): String? {
        repeat(intentos) { intento ->
            runCatching { return app.get(url, headers = cabeceras).text }
            if (intento < intentos - 1) Thread.sleep(400L * (intento + 1))
        }
        return null
    }

    private suspend fun json(url: String): JSONObject? {
        val texto = pedir(url) ?: return null
        return runCatching { JSONObject(texto) }.getOrNull()
    }

    // ------------------------------------------------------------ tarjetas

    private fun ficha(obra: JSONObject): SearchResponse? {
        val slug = obra.optString("slug").trim().ifBlank { return null }
        val titulo = obra.optString("title").trim().ifBlank { return null }
        val poster = obra.optString("poster_url").trim().ifBlank { null }
        val etiqueta = obra.optString("latest_episode_badge").trim().ifBlank { null }

        // La etiqueta "T3. Cap 168" del sitio va en el nombre: en el catalogo
        // todas las fichas se parecen y asi se ve por donde va cada obra.
        val nombre = if (etiqueta != null) "$titulo ($etiqueta)" else titulo

        return newAnimeSearchResponse(nombre, fichaUrl(slug), TvType.Anime) {
            this.posterUrl = poster
        }
    }

    private fun fichaUrl(slug: String) = "$mainUrl/donghua/$slug"

    private fun tarjetas(objetos: JSONArray?): List<SearchResponse> {
        if (objetos == null) return emptyList()
        val salida = mutableListOf<SearchResponse>()
        val vistos = mutableSetOf<String>()
        for (indice in 0 until objetos.length()) {
            val obra = objetos.optJSONObject(indice) ?: continue
            // Las peliculas no tienen reproduccion publica: fuera del catalogo.
            if (obra.optString("type").equals("pelicula", true)) continue
            val tarjeta = ficha(obra) ?: continue
            if (!vistos.add(tarjeta.url)) continue
            salida.add(tarjeta)
        }
        return salida
    }

    private fun haySiguiente(raiz: JSONObject): Boolean {
        val paginacion = raiz.optJSONObject("pagination") ?: return false
        return paginacion.optBoolean("has_more", false)
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val raiz = json(request.data + page) ?: return newHomePageResponse(request, emptyList(), false)
        val items = tarjetas(raiz.optJSONArray("data"))
        return newHomePageResponse(request, items, items.isNotEmpty() && haySiguiente(raiz))
    }

    // ----------------------------------------------------------- buscador

    override suspend fun search(query: String): List<SearchResponse> {
        val buscado = URLEncoder.encode(query, "UTF-8")
        val raiz = json("$api/search?q=$buscado") ?: return emptyList()
        return tarjetas(raiz.optJSONArray("data"))
    }

    // -------------------------------------------------------------- ficha

    private fun nombreEpisodio(temporada: JSONObject, numero: Int): String {
        val etiqueta = if (temporada.optString("type").equals("special", true)) "Esp" else "T"
        val orden = temporada.optInt("season_number", 0)
        return if (orden > 0) "$etiqueta$orden Ep $numero" else "Ep $numero"
    }

    private fun episodios(raiz: JSONObject, portadaSerie: String?): List<Episode> {
        val temporadas = raiz.optJSONArray("seasons") ?: return emptyList()
        val salida = mutableListOf<Episode>()
        val vistos = mutableSetOf<Int>()

        for (indice in 0 until temporadas.length()) {
            val temporada = temporadas.optJSONObject(indice) ?: continue
            val lista = temporada.optJSONArray("episodes") ?: continue
            for (posicion in 0 until lista.length()) {
                val capitulo = lista.optJSONObject(posicion) ?: continue
                val id = capitulo.optInt("id", 0)
                if (id <= 0 || !vistos.add(id)) continue
                val numero = capitulo.optInt("episode_number", 0)
                val imagen = capitulo.optString("thumbnail_url").trim().ifBlank { portadaSerie }
                salida.add(
                    newEpisode("$api/episodes/$id") {
                        this.name = nombreEpisodio(temporada, numero)
                        this.episode = numero
                        this.season = temporada.optInt("season_number", 0).takeIf { it > 0 }
                        this.posterUrl = imagen
                    }
                )
            }
        }

        // Orden de emision: temporada y despues numero de capitulo.
        return salida.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
    }

    override suspend fun load(url: String): LoadResponse? {
        val slug = url.substringAfter("/donghua/").substringBefore("/").substringBefore("?")
        if (slug.isBlank()) return null

        val raiz = json("$api/donghuas/$slug")?.optJSONObject("data") ?: return null
        val titulo = raiz.optString("title").trim().ifBlank { return null }
        val poster = raiz.optString("poster_url").trim().ifBlank { null }
        val banner = raiz.optString("banner_url").trim().ifBlank { null }
        val sinopsis = raiz.optString("synopsis").trim().ifBlank { null }
        val anio = raiz.optInt("release_year", 0).takeIf { it > 0 }
        val nota = raiz.optDouble("rating", 0.0).takeIf { it > 0.0 }

        val generos = mutableListOf<String>()
        raiz.optJSONArray("genres")?.let { lista ->
            for (indice in 0 until lista.length()) {
                lista.optJSONObject(indice)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { generos.add(it) }
            }
        }

        val lista = episodios(raiz, poster)

        return newTvSeriesLoadResponse(titulo, fichaUrl(slug), TvType.Anime, lista) {
            this.posterUrl = poster
            this.backgroundPosterUrl = banner
            this.plot = sinopsis
            this.year = anio
            this.tags = generos
            if (nota != null) this.score = Score.from10(nota)
        }
    }

    // ------------------------------------------------------------ enlaces

    /**
     * No se resuelve nada aqui. Se pide el JSON del episodio, se recogen las
     * direcciones de todos sus servidores y se entregan a la lista global de
     * extractores, todas a la vez y con tope de tiempo. El Referer que se
     * manda es la pagina /ver/<id> del sitio: Byse lo exige y los demas lo
     * ignoran.
     */
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val id = data.substringAfterLast('/').substringBefore("?").trim()
        if (id.isBlank()) return false

        val raiz = json(data)?.optJSONObject("data") ?: return false
        val fuentes = raiz.optJSONArray("sources") ?: return false

        val embeds = mutableListOf<String>()
        for (indice in 0 until fuentes.length()) {
            val fuente = fuentes.optJSONObject(indice) ?: continue
            val direccion = fuente.optString("embed_url").trim()
            if (direccion.startsWith("http")) embeds.add(direccion)
        }
        if (embeds.isEmpty()) return false

        val referer = "$mainUrl/ver/$id"
        val encontrado = AtomicBoolean(false)
        val emitidos = Collections.synchronizedSet(mutableSetOf<String>())

        withTimeoutOrNull(TOTAL_MS) {
            coroutineScope {
                embeds.forEach { embed ->
                    async {
                        runCatching {
                            loadExtractor(embed, referer, subtitleCallback) { enlace ->
                                // Dos servidores pueden dar la misma direccion.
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
