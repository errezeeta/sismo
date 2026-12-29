# Sismo

El sismógrafo de tu cuerpo: una app de Android que escribe lo que mide una Fitbit Air en una tira de papel que recorres con el dedo.

![El día, la noche y la evolución, con datos inventados](docs/sismo.png)

- **Día.** Pulso, pasos, sueño y entrenamientos en una sola línea de tiempo. La aguja está quieta; se mueve el papel.
- **Noche.** Fases minuto a minuto, el pulso mientras duermes y a qué hora te acuestas.
- **Evolución.** Once medidas en 7, 30 o 90 días.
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
python -m unittest discover -s backend/tests        # servidor
```

`git tag -a vX.Y.Z` y `git push` del tag publican el APK firmado; la app lo ofrece sola. El servidor se despliega a mano con *Deploy server*. Los permisos de Google Cloud están atados a un repositorio: para desplegar desde este hay que pasar antes `backend/scripts/setup_gcp_wif.sh` y copiar las variables.

En `backend/`, lo de Sismo está en `sismo.py` y `google_client.py`. El resto de rutas (`/api/*`, `/bridge/*`) son de la app anterior, [fitbit-air-dashboard](https://github.com/errezeeta/fitbit-air-dashboard).

Letras: Bricolage Grotesque y Martian Mono, con licencia OFL (`licenses/`).
