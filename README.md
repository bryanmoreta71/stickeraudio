# Sticker Audio 🎵

App Android (Kotlin + Jetpack Compose) para crear **stickers animados de WhatsApp a partir de un video**, guardando también el **audio** de ese mismo tramo.

## Cómo funciona

1. Pulsa **«Desde video»** (o comparte un video desde la galería hacia la app).
2. Elige el tramo con el control deslizante (máx. 8 s). La vista previa lo reproduce en bucle con sonido.
3. Elige encuadre: *Ajustar* (bordes transparentes) o *Recortar* (llena el cuadrado).
4. Pulsa **«Crear sticker con audio»**. La app:
   - extrae los fotogramas y genera un **WebP animado 512×512 de menos de 500 KB** (ajusta calidad y FPS automáticamente);
   - recorta el **audio** del mismo tramo sin recodificarlo (`.m4a` normalmente).
5. Con 3 o más stickers, pulsa **«Añadir / actualizar en WhatsApp»** para instalar el paquete.

Al tocar un sticker se reproduce su audio, y puedes enviar el audio o el sticker directamente a WhatsApp.

## Stickers con sonido de WhatsApp (nov. 2026)

WhatsApp está activando poco a poco los **stickers con sonido**: se crean dentro de su propio editor de stickers (a partir de una foto o un video) y suenan al tocarlos. Según lo publicado hasta ahora, **no hay una API pública** para que apps externas añadan el audio: el paquete de stickers de terceros (`ContentProvider`) solo admite la imagen WebP. Por eso esta app guarda el **sticker animado + el clip de audio** por separado.

Otros requisitos de WhatsApp que la app respeta: mínimo 3 y máximo 30 stickers por paquete, 512×512 px, ≤ 500 KB, ≤ 10 s, icono de bandeja 96×96 PNG.

## Compilar

Requisitos: Android Studio (Ladybug o posterior) o JDK 17+ con Android SDK 35.

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

`minSdk` 28 (Android 9).

## Estructura

| Archivo | Qué hace |
|---|---|
| `media/AnimatedWebpEncoder.kt` | Monta el WebP animado (RIFF/VP8X/ANIM/ANMF) en Kotlin puro, usando el codificador WebP de Android por fotograma. Sin FFmpeg ni librerías nativas. |
| `media/VideoFrameExtractor.kt` | Saca fotogramas con `MediaMetadataRetriever` (3 hilos) y los encaja en 512×512. |
| `media/AudioExtractor.kt` | Recorta la pista de audio con `MediaExtractor` + `MediaMuxer`. |
| `media/StickerMaker.kt` | Orquesta todo y busca la calidad que cabe en 500 KB. |
| `data/StickerRepository.kt` | Guarda stickers, audios e índice JSON en almacenamiento interno. |
| `whatsapp/StickerContentProvider.kt` | `ContentProvider` con el contrato que WhatsApp lee para importar el paquete. |
| `whatsapp/WhatsAppHelper.kt` | Intents para añadir el paquete y compartir archivos. |
| `ui/` | Pantallas Compose (lista y editor). |
