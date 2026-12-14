# HentaiTK (hentaitk.net)

Hentai subtitulado al espanol. Extension de sitio: **no resuelve reproductores**,
solo consigue las direcciones y las entrega a la lista global de extractores.

## Mapa del sitio

WordPress con tema de videotube. Todo llega dibujado en el HTML, sin JavaScript.

| Zona | Direccion | Paginacion |
|---|---|---|
| Ultimos | `/hentais/page/N/` | 24 fichas, 70 paginas |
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

## Servidores

| Servidor | Quien lo resuelve |
|---|---|
| Vidara (`vidara.to`) | extractor de la app |
