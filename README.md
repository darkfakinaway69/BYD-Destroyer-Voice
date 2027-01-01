# BYD Destroyer Voice

A voice app for head units without Google services (BYD DiLink 3.0, Android 10+). Google Maps, BYD Destroyer Assistant and every other app that reads aloud can use it. It speaks without internet.

![Voice with the GLaDOS voice speaking](docs/voice.png)

- Comes with a GLaDOS voice ([GLaDOS_TTS](https://huggingface.co/DavesArmoury/GLaDOS_TTS) by DavesArmoury, CC BY 4.0)
- Comes with a JARVIS voice ([piper-jarvis-high](https://huggingface.co/vishalrao8/piper-jarvis-high) by vishalrao8, MIT)
- Import other Piper voices: the `.onnx` file and its `.onnx.json` file, in many languages
- Directions don't wait for a long answer: the answer pauses, then goes on
- Speed, pitch, tone and even volume
- Starts with the car, so the first words come right away
- Updates in the app: a notification says when a new version is ready
- Log file to save or share when something goes wrong
- App in English, Español, Русский, 简体中文, Português (Brasil), ไทย and Bahasa Indonesia

## Get more voices

1. Search [Hugging Face](https://huggingface.co/models?search=piper) for `piper`, or for a name or language, like `glados`.
2. Open a voice and look at **Files**. It works if there are two files that belong together: one ending in `.onnx` and one ending in `.onnx.json`.
3. Download both. If there's a choice of quality, medium is best for a head unit.
4. Put them in Download or on a USB stick, then tap **Import** in the app.

Good places to start:
- [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices/tree/main): Piper's own collection, in many languages. [Listen to them here](https://rhasspy.github.io/piper-samples/).
- [DavesArmoury/GLaDOS_TTS](https://huggingface.co/DavesArmoury/GLaDOS_TTS): the GLaDOS voice that comes with the app.
- [vishalrao8/piper-jarvis-high](https://huggingface.co/vishalrao8/piper-jarvis-high): the JARVIS voice that comes with the app.

Only `.pth`, `.ckpt`, `.nemo` or `.safetensors` files? Then it won't work.

## Use it

Install the app, then pick BYD Destroyer Voice under **App › Open voice settings**.

On BYD, untick the app under **Disable Autostart**. Do this again after every update, or the voice may start late.

## Licenses

This app includes espeak-ng (GPL 3.0). See `app/src/main/assets/licenses`. Every voice has a license of its own. The GLaDOS character belongs to Valve; JARVIS belongs to Marvel. This app has nothing to do with Valve or Marvel.
