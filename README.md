<div align="center">

<img src="docs/icon.svg" width="128" alt="Icono de Sismo: un latido de tinta sobre papel milimetrado rojo">

# Sismo

**El sismógrafo de tu cuerpo.**<br>
Tu Fitbit Air mide. Sismo lo escribe en una tira de papel que recorres con el dedo.

[**Descargar el APK**](../../releases/latest) · Android 10 o posterior

[![check](../../actions/workflows/check.yml/badge.svg)](../../actions/workflows/check.yml)

</div>

![El día, la noche, la semana y la evolución, con datos inventados](docs/sismo.png)

<div align="center"><sub>La persona de las capturas no existe. Duerme fenomenal, eso sí.</sub></div>

## Por qué

Las apps de salud te dan veinte tarjetas, tres anillos y una felicitación por levantarte del sofá. Yo quería ver **el día entero en un solo sitio**: a qué hora me desperté, cuándo corrí para coger el metro y qué le hizo a mi noche aquella cena a las once.

Resulta que ese aparato ya existía. Se llama sismógrafo: un papel que se mueve, una aguja que no, y todos los temblores en orden. Solo había que apuntarlo hacia dentro.

## Qué escribe

| | |
|---|---|
| **Día** | Pulso, pasos, sueño y entrenos en una sola tira que sigue de un día a otro sin cortes. La línea se pone roja cuando te sube el pulso, y al llegar a tus pasos cae un sello a la hora exacta. Es la única fiesta que monta la app. |
| **Noche** | Cuatro calles, de despierto a profundo, con el pulso escrito debajo. Se lee pasando el dedo. |
| **Evolución** | Once medidas en 7, 30 o 90 días. La tendencia delante y los días sueltos detrás, para que un martes malo no parezca una tragedia. |
| **Tu semana** | Un renglón por día, como en un observatorio, y **una sola cosa** en la que fijarte. |
| **Qué te sienta bien** | Anotas a boli el café, el alcohol o el estrés, y Sismo mira qué tienen en común tus mejores noches. |
| **Y además** | Widget, ficha de cada entreno, calco de un día sobre otro, imágenes para compartir y avisos que vienen apagados. |

## Principios

- **Lo tuyo, no la media.** Cada cifra se compara con la franja en la que caen 6 de cada 10 de tus últimos 30 días.
- **Coincidencias, no causas.** Si una diferencia no está clara, Sismo se calla. Hay una prueba que le da datos al azar para comprobar que no se inventa patrones.
- **Describe, no diagnostica.** No es un producto sanitario. Si algo te preocupa, mejor alguien con bata que alguien con un README.
- **Un dato que falta es un hueco**, nunca un cero.

> [!NOTE]
> Es un proyecto personal: el servidor solo acepta una cuenta de Google, la mía. Puedes curiosear el código, pero para usarla con tu pulsera necesitas tu propio servidor.

## Del pulso a la tinta

```mermaid
flowchart LR
  A[Fitbit Air] --> B[App de Fitbit] --> C[Google Health API] --> D[Servidor en Cloud Run] --> E[Sismo]
```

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

| Carpeta | Qué hay |
|---|---|
| `app/` | La app: Kotlin y Jetpack Compose. Las gráficas se dibujan a mano, sin librerías. |
| `server/` | El servidor: Python y FastAPI. |

## Créditos

Letras: Bricolage Grotesque y Martian Mono, con licencia OFL (`licenses/`). Los temblores son míos.

<sub>Proyecto no oficial, sin relación con Fitbit ni con Google.</sub>
