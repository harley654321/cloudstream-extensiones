package com.foxcloud.resolvedores

import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

/**
 * Extension de solo resolvedores: no tiene catalogo propio.
 * Registra los reproductores que la app NO trae de serie, para que los use
 * cualquier extension que llame a loadExtractor. Lo que CloudStream ya resuelve
 * (vidara.to, voe.sx, streamwish, vidoza...) se deja en manos de la app.
 */
@CloudstreamPlugin
class FoxResolvedoresPlugin : BasePlugin() {
    override fun load() {
        registerExtractorAPI(UqloadFox())
        // OK.ru: la app busca una lista de mp4 que ya no existe; aqui va el HLS.
        registerExtractorAPI(OkRuFox())
        // Rumble: el reproductor lleva las pistas mp4 dentro del propio HTML.
        registerExtractorAPI(RumbleFox())
        // Filemoon es Byse por dentro (misma API y mismo sobre cifrado).
        registerExtractorAPI(ByseFox("https://filemoon.sx"))
        registerExtractorAPI(ByseFox("https://bysekoze.com"))
        registerExtractorAPI(ByseFox("https://bysezoxexe.com"))
        registerExtractorAPI(ByseFox("https://byselapuix.com"))
        // ByseBuho: el servidor Byse de HentaiTK, con slug detras del codigo.
        registerExtractorAPI(ByseFox("https://bysebuho.com"))
        // VidHide con dominio rotatorio: el extractor de la app solo conoce su
        // lista de dominios, asi que los nuevos se resuelven aqui.
        registerExtractorAPI(VidHideFox("https://morencius.com"))
        // Streamp2p: el embed canjea su codigo en una API y devuelve el video.
        registerExtractorAPI(Streamp2pFox())
        // Dotanborito: el reproductor de HentaiLA. El HLS sale del hash del embed.
        registerExtractorAPI(DotanboritoFox())
        // Lplaygo: servidor de HentaiTK. Es LuluStream con la fuente empaquetada.
        registerExtractorAPI(LplaygoFox())
        // Voe: el nativo devuelve un 720p sin audio. Aqui se descifra el JSON
        // del embed y se entrega el master.m3u8 con su audio.
        registerExtractorAPI(VoeFox("https://voe.sx"))
        // MP4Upload: el HTML del embed ya trae la direccion del video.
        registerExtractorAPI(Mp4UploadFox("https://www.mp4upload.com"))
        registerExtractorAPI(Mp4UploadFox("https://mp4upload.com"))
    }
}
