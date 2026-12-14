# HentaiLA (hentaila.com)

Hentai en espanol. Extension de sitio: **no resuelve reproductores**, solo
consigue las direcciones y las entrega a la lista global de extractores.

## Mapa del sitio

La raiz redirige a `/hub`. Aplicacion con Tailwind y catalogo server-side.

| Zona | Direccion | Paginacion |
|---|---|---|
| Catalogo | `/catalogo?page=N` | 20 fichas, 50 paginas |
| Genero | `/catalogo?genre=<slug>&page=N` | si |
| Buscador | `/catalogo?search=<texto>` | si |
| Ficha | `/media/<slug>` | trae sus episodios |
| Episodio | `/media/<slug>/<numero>` | - |

Comprobado contra el sitio:

- El parametro de busqueda es **`search`**. Con `?q=` el sitio devuelve el
  catalogo entero sin filtrar (se probo con "demon": 20 fichas sin relacion).
- Las tarjetas son enlaces `/media/<slug>`; el titulo esta en un `h3` del mismo
  bloque y la portada en el `figure` de al lado, por eso el bloque se busca
  subiendo desde el enlace.
- Los episodios son enlaces `/media/<slug>/<numero>`. Cuando la ficha no tiene
  ninguno se abre como pelicula.
- El ano va en la linea de la cabecera ("OVA • 2025 • Temporada Verano").

## Servidores

| Servidor | Quien lo resuelve |
|---|---|
| Dotanborito (`cdn.dotanborito.net/play/<hash>`) | FoxResolvedores (`DotanboritoFox`) |

El embed es una SPA de Vite sin reproductor en el HTML: el bundle arma el video
como `https://cdn.dotanborito.net/m3u8/<hash>`, un HLS que responde 200 con el
Referer del sitio. `DotanboritoFox` se salta la SPA y entrega ese manifiesto.
