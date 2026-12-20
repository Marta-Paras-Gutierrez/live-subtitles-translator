# Subtítulos en vivo

App para Android que escucha el audio de otras apps (TikTok, Instagram, YouTube…) y muestra
subtítulos traducidos al español en una ventanita flotante. Todo se procesa en el propio móvil
(Whisper para la voz y ML Kit para la traducción): sin límite de uso y sin enviar audio a ningún servidor.

> Estado: **v0.2**. Captura el audio, lo transcribe con Whisper, lo traduce y lo muestra.
> La v0.1 ya se probó en un Xiaomi 15 (la captura de audio funciona en YouTube).

## Cómo está organizado

| Archivo | Qué hace |
|---|---|
| `MainActivity.kt` | Pantalla inicial: idioma, calidad del modelo, permisos y descarga del modelo |
| `CaptureService.kt` | Servicio que captura el audio del sistema y mueve todo el flujo |
| `AudioSegmenter.kt` | Corta el audio en frases usando los silencios |
| `WhisperTranscriber.kt` | Voz a texto con Whisper (librería sherpa-onnx) |
| `ModelManager.kt` | Descarga los modelos de Whisper la primera vez |
| `SubtitleTranslator.kt` | Traducción sin conexión con ML Kit |
| `SubtitleOverlay.kt` | Ventanita flotante con el subtítulo (se arrastra con el dedo) |

## Cómo probarla

1. Instala [Android Studio](https://developer.android.com/studio) (gratis).
2. **Descarga la librería de voz** (no está en el repositorio por su tamaño):
   - Ve a <https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4>
   - En *Assets* descarga **`sherpa-onnx-2.0.4.aar`**
   - Guárdalo en la carpeta **`app/libs/`** de este proyecto
   - Si esa versión no existe, usa la última de <https://github.com/k2-fsa/sherpa-onnx/releases>
     y cambia el nombre del archivo en `app/build.gradle.kts` (línea `implementation(files(...))`)
3. En Android Studio: `File > Open` y elige esta carpeta. Espera a que termine la sincronización de Gradle.
4. Activa en el móvil el modo desarrollador y la *Depuración USB*, conéctalo por cable y pulsa ▶ **Run**.
5. Abre la app, elige el idioma del vídeo y la calidad, y pulsa **Iniciar subtítulos**.
   Concede los permisos (mostrar sobre otras apps, audio y captura). Si hace falta, vuelve a pulsar
   Iniciar tras cada permiso.
6. La primera vez descarga el modelo de voz (usa wifi) y, al empezar, el modelo de traducción del idioma.
   Después ya funciona sin conexión.
7. Abre TikTok, Instagram o YouTube y reproduce un vídeo con voz.

### Idiomas mezclados

Elige el idioma **principal** y marca los otros que también puedan oírse. Whisper detecta el idioma
de cada frase solo entre esos candidatos y cada frase se traduce con el modelo de su idioma.
Con un solo idioma marcado no detecta nada y es lo más preciso. Debajo de cada subtítulo
se ve, en pequeño, `[idioma detectado] texto original` para poder comprobar los fallos.

La restricción a idiomas candidatos usa una opción reciente de sherpa-onnx. Si tu `.aar` no la trae,
Whisper detectará entre todos los idiomas y se confundirá más: usa la release más nueva.

### Calidad del modelo

| Opción | Cuándo usarla |
|---|---|
| Rápido (tiny) | Pruebas rápidas; precisión baja |
| Equilibrado (base) | Inglés con voces claras |
| Preciso (small) | Tailandés, chino, coreano, japonés; es el más lento y el que más pesa |

Si los subtítulos tardan más de 3 o 4 segundos, prueba con un modelo más pequeño.

En HyperOS puede que tengas que permitir "Mostrar ventanas emergentes mientras se ejecuta
en segundo plano" y poner el ahorro de batería de la app en "Sin restricciones".

## Hoja de ruta

- [x] 1. Captura de audio y subtítulo flotante
- [x] 2. Whisper en el móvil + traducción (en pruebas)
- [ ] 3. Afinar tailandés → español (la traducción pasa por inglés, puede perder matices)
- [ ] 4. Tamaño y color del subtítulo, más idiomas
- [ ] 5. Colores distintos según quién habla (detección de voces)
- [ ] 6. APK firmado en GitHub Releases
- [ ] 7. Versión de ordenador (Python)

## Privacidad y seguridad

- El audio se procesa en el móvil y no se envía a ningún sitio.
- `INTERNET` solo se usa para descargar, una vez, los modelos de Whisper (desde Hugging Face, por HTTPS)
  y los de traducción (desde Google, vía ML Kit).
- Permisos: captura de audio, mostrar sobre otras apps y notificación del servicio.
- Respeta los términos de cada plataforma y los derechos de autor del contenido.

## Licencias de terceros

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx): Apache-2.0
- Modelos Whisper de OpenAI (convertidos por sherpa-onnx): MIT
- ML Kit Translation: términos de Google ML Kit

## Subirlo a GitHub

```bash
git init
git add .
git commit -m "Subtítulos en vivo v0.2"
git branch -M main
git remote add origin https://github.com/TU_USUARIO/subtitulos-en-vivo.git
git push -u origin main
```

El archivo `.aar` está en `.gitignore` a propósito: cada persona que clone el proyecto lo descarga del paso 2.
