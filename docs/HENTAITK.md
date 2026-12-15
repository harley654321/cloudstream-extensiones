# HentaiTK (hentaitk.net)

Hentai subtitulado al espanol. Extension de sitio: **no resuelve reproductores**,
solo consigue las direcciones y las entrega a la lista global de extractores.

## Mapa del sitio

WordPress con tema de videotube. Todo llega dibujado en el HTML, sin JavaScript.

| Zona | Direccion | Paginacion |
|---|---|---|
| Recientes | `/` | una sola pagina (88 fichas) |
| Hentais | `/hentais/page/N/` | 24 fichas, 70 paginas |
| Categoria | `/categories/<slug>/page/N/` | si |
| Buscador | `/?s=<texto>` | una pagina |
| Ficha | `/video/<slug>/` | una sola obra |

Comprobado contra el sitio:

- La paginacion de WordPress marca la ultima pagina con la ausencia de
  `a.next.page-numbers` (la 70 no lo tiene; la 1 si). Esa es la senal que usa la
  extension, con el numero mayor de la paginacion como respaldo.
- Cada `/video/<slug>/` es **una obra** (una OVA o un episodio suelto). El sitio
  no agrupa episodios en fichas: la serie se reparte en fichas separadas
  (OVA 1, OVA 2...), asi que cada una se abre como pelicula.
- Las tarjetas usan carga diferida: la imagen real esta en `data-src`, no en
  `src` (que trae un gif de 1x1).
- El reproductor es un unico iframe a `vidara.to`. Los demas iframes de la ficha
  son publicidad (`realsrv`, `mndsrv`, `adtng`, `cloudfront`), por eso la
  extension filtra por host de video antes de llamar a los extractores.
- El ano no viene en un campo propio: se lee de la categoria "Hentais 2026".

## Dos trampas que costaron una version

**1. La cache de LiteSpeed sirve la pagina equivocada.** La ficha de una obra
responde con una pagina de resultados de busqueda ("Has buscado kyonyuu") y la
busqueda responde con una ficha. Comprobado con Kyonyuu Princess Saimin Ova 1:
la URL limpia no trae reproductor, y la misma URL con `?nc=<aleatorio>` si.
Por eso **todas** las peticiones llevan un parametro anti-cache distinto.

**2. No se puede filtrar con lista blanca de hosts.** El sitio cambia de
servidor cada pocas semanas y reparte entre vidara.to, streamcash.to, vtbe.to,
hqq.to/hqq.tv, sblona.com y lvturbo.com. Con lista blanca solo pasaba vidara y
todo lo demas salia como "enlaces no encontrados". Ahora se descarta solo la
publicidad (realsrv, mndsrv, adtng, cloudfront) y se entrega todo lo demas.

## Los servidores van por PESTAÑAS

La ficha limpia solo trae el reproductor de la primera pestaña. Cada `?tape=N`
sirve un servidor distinto, y el propio HTML publica la paginacion `.post-tape`
con cuantas hay. En Kyonyuu Princess Saimin Ova 1 son **5**:

| Pestaña | Host | Quien lo resuelve |
|---|---|---|
| 1 | `streamcash.to` | Streamcash (nativo de la app) |
| 2 | `lplaygo.com` | `LplaygoFox` (FoxResolvedores) |
| 3 | `bysebuho.com` | `ByseFox` (FoxResolvedores) |
| 4 | `playmogo.com` | Playmogo (nativo de la app) |
| 5 | `morencius.com` | `VidHideFox` (FoxResolvedores) |

La extension pide la pestaña 1 y despues sondea `?tape=2..N` **en paralelo**
(minimo hasta 6, tope 12), reintentando una vez la pestaña que vuelve vacia
porque la cache devuelve la pagina de busqueda, y entrega todos los servidores
juntos. Antes solo leia la pestaña 1; y antes de paralelizar eran 6 paginas de
210 KB en serie, de ahi la espera larga.

Otros hosts vistos en el sitio: `vidara.to` y `vtbe.to` (nativos), `sblona.com`
(Sblona), `lvturbo.com` (Lvturbo), `dood.ws` (DoodStream nativo). `hqq.to`/`hqq.tv` sigue sin extractor: su
reproductor pide `/player/embed_player.php` con anti-bot.
