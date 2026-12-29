# Sismo

El sismógrafo de tu cuerpo: una app de Android que escribe lo que mide una Fitbit Air en una tira de papel que recorres con el dedo.

![El día, la noche y la evolución, con datos inventados](docs/sismo.png)

- **Día.** Pulso, pasos, sueño y entrenamientos en una sola línea de tiempo. La aguja está quieta; se mueve el papel.
- **Noche.** Fases minuto a minuto, el pulso mientras duermes y a qué hora te acuestas.
- **Evolución.** Once medidas de un vistazo y cada una en 7, 30 o 90 días.
- **Tu semana.** Un sismograma con un renglón por día y una sola cosa en la que fijarse.
- **Qué te sienta bien.** Notas a boli sobre la tira (café, alcohol, estrés…) y lo que tienen en común tus mejores noches. Son coincidencias, no causas.
- **Widget**, ficha de cada entreno, calco de un día sobre otro e imágenes para compartir.
- **Lo tuyo.** Cada cifra se compara con la franja en la que caen 6 de cada 10 de tus últimos 30 días, no con la media de nadie.

Uso personal: el servidor solo acepta una cuenta de Google. No es un producto sanitario.

## Cómo llegan los datos

`Fitbit Air → Google Health API → servidor (Cloud Run) → app`

El permiso de Google se queda en el servidor (Secret Manager). La app recibe una sesión propia, que se renueva con el uso, y guarda lo leído cifrado en el móvil para abrir al instante y funcionar sin conexión.

| Código | Qué ha pasado | Qué hace la app |
|---|---|---|
| 401 | la sesión ha terminado | pide conectar |
| 409 `google_expired` | Google ha caducado el permiso | pide conectar; los datos guardados siguen ahí |
| 409 `google_permission` | falta una casilla al dar permiso | pide conectar |
| 502 `google_unavailable` | Google no responde | ofrece reintentar |

Si el proyecto de Google Cloud está «en pruebas», Google caduca el permiso cada 7 días. Se evita publicando la app en la pantalla de consentimiento de OAuth.

## Desarrollo

```sh
./gradlew testDebugUnitTest                         # app
SISMO_SHOTS=/tmp/capturas ./gradlew testDebugUnitTest   # y guarda las pantallas
python -m unittest discover -s server/tests        # servidor
```

`git tag -a vX.Y.Z` y `git push` del tag publican el APK firmado; la app lo ofrece sola. El servidor se despliega a mano con *Deploy server*. Los permisos de Google Cloud están atados a la rama `main` de este repositorio.

Letras: Bricolage Grotesque y Martian Mono, con licencia OFL (`licenses/`).
