# Fox Resolvedores

Extension de solo resolvedores. No tiene catalogo: registra los reproductores
que la app no resuelve, o que resuelve mal, para que los use cualquier extension
que llame a `loadExtractor`. El nombre de cada resolvedor termina siempre en
**Fox** (Byse Fox, VidHide Fox, OK.ru Fox, Rumble Fox, Lplaygo Fox,
Dotanborito Fox, Uqload Fox, Streamp2p Fox, Voe Fox, Mp4Upload Fox), asi en la
lista de Fuentes se distingue lo que resuelve esta extension de lo que resuelve
la aplicacion.

## Voe Fox

El embed no trae el video: trae `<script type="application/json">` con una
cadena cifrada. El loader la descifra asi: ROT13 -> cambiar `@$ ^^ ~@ %? *~ !!
#&` por guion bajo -> quitar guiones bajos -> base64 -> restar 3 a cada byte ->
invertir la cadena -> base64 otra vez -> JSON con `source`, `fallback`,
`direct_access_url`, `multi_audio` y `audio_languages`. El `source` es un
`master.m3u8` firmado que trae el audio (el nativo de la app se quedaba con un
720p sin sonido). Ojo: `voe.sx` no redirige por HTTP, responde una pagina con
`window.location.href = '<dominio nuevo>/e/<code>'`, y hay que seguir ese salto.

## Mp4Upload Fox

El reproductor nuevo (vjs10) ya no arma la direccion con JavaScript: el HTML del
embed trae `<video src="https://aN.mp4upload.com:183/d/.../video.mp4">`. Se lee y
se entrega tal cual. El token cambia en cada peticion, por eso el embed se pide
en el momento. El video va por el puerto 183: el sandbox del agente solo sale por
443, pero el telefono conecta sin problema.

## Byse Fox

`/api/videos/<code>` (con el Referer del episodio) devuelve
`playback{version, key_parts[], iv, payload}`; la clave AES-256-GCM se arma
eligiendo `key_parts[version-1]` y `key_parts[31-version-1]`, se descifra con el
iv de 12 bytes y sale el `master.m3u8`. Funciona en los dominios clasicos
(filemoon.sx, bysekoze.com, bysezoxexe.com, byselapuix.com, bysebuho.com).

**Pendiente:** `byselapuix.com` en algunas fichas ya no usa esa API y monta un
reproductor en un iframe `https://ahetxy.org/<token>/<code>` con un
`access_challenge` contra `hello.ahetxy.org`. `/embed/settings` y
`/embed/playback` responden 403 "embedding from this domain is not allowed" sin
la sesion del iframe, y el token del path cambia en cada carga.

## Otros

- **OK.ru Fox**: HLS desde `hlsManifestUrl`.
- **Rumble Fox**: pistas mp4 dentro del HTML del reproductor.
- **VidHide Fox**: dominios rotatorios que el nativo no conoce (morencius.com).
- **Lplaygo Fox**: LuluStream con la fuente empaquetada en base 62.
- **Dotanborito Fox**: el HLS sale del hash del embed (`/play/<hash>` -> `/m3u8/<hash>`).
- **Uqload Fox**, **Streamp2p Fox**: heredados.
