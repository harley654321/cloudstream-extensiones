# Tio Donghua (tiodonghua.com → tiodonghua.lat)

Donghuas y animes chinos subtitulados al español. Extensión de sitio: **no
resuelve reproductores**, solo consigue las direcciones y las entrega a la lista
global de extractores (los de la app más los de FoxResolvedores).

## Mapa del sitio

El dominio `tiodonghua.com` redirige a **`tiodonghua.lat`** (canónico). La web es
Next.js, pero el catálogo entero lo sirve una API propia:

```
https://tioplayer.cloudlatino.com/api/v1
```

No pide galletas ni token: basta `Accept: application/json`. La extensión usa esa
API y no el HTML, porque el HTML de una ficha solo trae los primeros capítulos de
cada temporada.

| Zona | Dirección | Paginación |
|---|---|---|
| Catálogo | `/donghuas?page=N` | 24 por página, `pagination.has_more` |
| En emisión | `/donghuas?status=ongoing&page=N` | sí |
| Finalizados | `/donghuas?status=completed&page=N` | sí |
| Próximamente | `/donghuas?status=upcoming` | 1 obra |
| Géneros | `/donghuas?genre=<slug>&page=N` | sí |
| Orden | `?sort=recent\|views\|rating` | sí |
| Año | `?year=<año>` | sí |
| Buscador | `/search?q=<texto>` | devuelve obras |
| Ficha | `/donghuas/<slug>` | trae `seasons[].episodes[]` |
| Episodio | `/episodes/<id>` | trae `sources[]` |
| Lista de géneros | `/genres` | con `series_count` |

Comprobado contra el sitio:

- El catálogo entero son **30 donghuas y 5 películas** (`/sitemap.xml` lo
  confirma). Es un sitio pequeño y muy nuevo.
- Las **películas no tienen reproducción pública**: `/movies/<slug>` no trae ni
  un reproductor, `/pelicula/<slug>` tampoco, y las cinco están con
  `is_locked: true` (muro VIP con carpetas de Google Drive). Por eso la
  extensión no las lista: una ficha que no puede reproducir nada es peor que no
  tenerla.
- La ficha de una serie trae las temporadas con sus episodios, pero **son los
  que el sitio tiene publicados, no los que anuncia la etiqueta**. Perfect World
  anuncia 288 y sirve 98 (1–95 y 286–288, con salto real: el "siguiente" del 95
  es el 286). Siete fichas recién agregadas todavía no tienen ninguno. La
  extensión muestra lo que hay, sin inventar capítulos.
- La página `/ver/<id>` dibuja los mismos reproductores en el HTML, pero pesa
  74 KB contra los 5 KB del JSON. Se usa el JSON y se manda `/ver/<id>` como
  `Referer`, que es lo que exige Byse.
- **Todo el catálogo está en español.** Se revisaron episodios de ocho series:
  los 28 enlaces encontrados eran `Español`. No hay pista latino ni subtitulada
  separada, así que no hay nada que ordenar por idioma.

## Portadas

Se piden tal cual las sirve el sitio (`tioplayer.cloudlatino.com/storage/...`),
igual que en el resto de la fábrica: ni intermediarios ni reducciones.

## Servidores

| Servidor | Quién lo resuelve |
|---|---|
| Byse (`byselapuix.com`) | FoxResolvedores (sobre AES-256-GCM de `/api/videos/<código>`) |
| VidHide (`morencius.com`) | FoxResolvedores (`VidHideFox`: el extractor de la app solo conoce su lista de dominios) |
| VOE | extractor de la app |
| Vidara (`vidara.to`) | extractor de la app |
| Dailymotion | extractor de la app |
| OK.ru | FoxResolvedores (el de la app busca mp4 y OK.ru ya solo da HLS) |
| Rumble | FoxResolvedores |
| Streamp2p (`tiodonghua.playerp2p.online`) | FoxResolvedores (`Streamp2pFox`); hoy su API contesta 404 "not found" con todos los códigos probados y la propia página muestra "en mantenimiento" |

Verificado a mano antes de publicar: el sobre de Byse descifra a un
`master.m3u8` 1080p, el empaquetado de VidHide deja un `master.m3u8` 720p que
responde 200 con el `Referer` del embed, y OK.ru y Dailymotion entregan sus
pistas por los caminos de siempre.

## Filas de la portada

Las mismas que el sitio ofrece en su menú y en `/explorar`, todas con
paginación real: Recién agregados, En emisión, Top más vistos, Mejor valorados,
Finalizados, Acción y Cultivo.

No hay fila de "Últimos capítulos": el sitio no publica una lista global de
episodios (ni `/episodes`, ni `/episodes/all`, ni `/episodes/latest` funcionan;
las dos últimas dan 500) y la portada solo enseña obras. Fabricarla pidiendo la
ficha de cada serie sería una fila a costa de 24 peticiones por página.
