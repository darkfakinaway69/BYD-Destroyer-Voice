# BYD Destroyer Voice

A voice app for head units without Google services (BYD DiLink 3.0, Android 10+). Google Maps, BYD Destroyer Assistant and every other app that reads aloud can use it. It works without internet.

- Comes with a GLaDOS voice ([GLaDOS_TTS](https://huggingface.co/DavesArmoury/GLaDOS_TTS) by DavesArmoury, CC BY 4.0)
- Import other Piper voices: the `.onnx` file and its `.onnx.json` file, in many languages
- Directions don't wait for a long answer: the answer pauses, then goes on
- Speed, pitch, tone and even volume

## Get more voices

1. Listen on [Piper voice samples](https://rhasspy.github.io/piper-samples/) and note the voice's name.
2. Download it from Hugging Face: [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices/tree/main). Open its language, name and quality. Medium is best for a head unit.
3. Get both files: `.onnx` and `.onnx.json`.
4. Put them in Download or on a USB stick, then tap **Import** in the app.

Other Piper voices work too. `.pth`, `.ckpt` and `.nemo` files don't.

## Use it

Install the app, then pick BYD Destroyer Voice under **App › Open voice settings**.

## Licenses

This app includes espeak-ng (GPL 3.0). See `app/src/main/assets/licenses`. Every voice has a license of its own. The GLaDOS character belongs to Valve; this app has nothing to do with Valve.
