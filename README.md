<p align="center"><img src="docs/banner.png" alt="Crumbcam: eleven terrible little cameras in one good app"></p>

<p align="center">
<a href="https://crumbcam.retrominic.workers.dev"><img src="https://img.shields.io/badge/Try_it-in_your_browser-E3B12F?style=for-the-badge" alt="Try it in your browser"></a>
<a href="../../releases"><img src="https://img.shields.io/badge/Android_10%2B-APK-2F6185?style=for-the-badge" alt="Download the APK for Android 10 or newer"></a>
<img src="https://img.shields.io/badge/Uploads-none-6F4FBF?style=for-the-badge" alt="No uploads">
<a href="LICENSE"><img src="https://img.shields.io/badge/License-MITNC--1.0-C4281F?style=for-the-badge" alt="License: MITNC-1.0"></a>
</p>

Crumbcam is a free camera that takes pictures like the tiny, wonderful, awful cameras of 1996 to 2007. No ads, no account, no subscription, no shot limit.

**[Try it in your browser](https://crumbcam.retrominic.workers.dev)** on an iPhone, an Android phone or a laptop. Allow the camera and shoot. Or **[get the Android app](../../releases)**, which does more.

<img src="docs/demo.gif" align="right" width="270" alt="The app changing color as different cameras are picked">

### Pick a camera, and the app becomes it

The whole screen is the camera's plastic body. The viewfinder runs the same simulation as the saved file, so what you see is what you get.

- **Photo, video, loop, strip, double.** Loops save as GIFs. Hold the shutter for a burst.
- **Use pictures you already have.** Import up to 50 photos at once, or a video.
- **Change your mind later.** A clean copy stays inside the app, so a photo can be redeveloped with another camera.
- **Flash both ways.** The LED on the back, a white screen for selfies.
- **All the trimmings.** Date stamp, frames, pixel stickers, timer, grid, tap to focus, five picture shapes.
- **Straight to your gallery.** Everything lands in `DCIM/Crumbcam`, and imported photos keep their original date.

To install the app, **[download the latest APK](../../releases)**, open it on your phone, and allow the install when Android asks.

<br clear="both">

## Browser or app?

| | Browser | Android app |
|---|---|---|
| All eleven cameras, live | Yes | Yes |
| Photo, video, loop, strip, double | Yes | Yes |
| Tune a camera and share it | Yes, as a link | Yes, as text |
| Use a photo you already have | One at a time | Up to 50 at once |
| Convert a video | No | Yes |
| Burst, frames, stickers, redevelop later | No | Yes |
| Saves to your gallery by itself | No, you tap Save | Yes |
| Opens with no connection | Yes, after the first visit | Yes |

### Put the browser version on your Home Screen

It then opens full screen and works with no connection.

- **iPhone or iPad:** open the site in Safari, tap **Share** (behind **•••** on some versions), then **Add to Home Screen**. Open it from the new icon once while online.
- **Android:** open the site in Chrome, tap **⋮**, then **Add to Home screen**.
- **Computer:** use the install icon in the address bar of Chrome or Edge, or **File > Add to Dock** in Safari on a Mac.

Save your pictures before you close it, because unsaved ones are erased.

### Your pictures stay with you

- **The app** has no internet permission, so Android itself stops it from sending anything.
- **The website** is a handful of static files with no server code behind it. It sets no cookies, has no tracking, and carries [a rule](web/public/_headers) that makes your browser refuse data connections from the page. It keeps a copy of its own files on your device so it can open offline, and the helper that does this may only contact this website. To check, load it, turn on airplane mode, and keep shooting.

## The cameras

All made up. The flaws are modeled on real hardware.

![The same room through all eleven cameras](docs/cameras.jpg)

## Make your own

<img src="docs/edit.png" align="right" width="250" alt="Adding a frame and a sticker to a photo">
<img src="docs/tune.png" align="right" width="250" alt="Tuning a camera with sliders">

Twenty-nine sliders cover light, color, lens, sensor, file and tape. Sensor size, frame rate and color mode are adjustable too.

Save the result and it joins your shelf. Share it and it becomes one line of text:

```
crumb1|Moss|240|12|color|owl|noise=60,saturation=140,tint=50,jpeg=70
```

Copy that, then open Settings and choose **Paste a recipe**. In the browser, it is in the menu.

The parts are: format, name, sensor lines, frames per second, color mode, body, and every slider that is not at zero, in percent.

<br clear="both">

## Why it looks right

There is no color filter laid over a photo. Every frame goes through the steps a cheap camera would put it through, live, on the GPU.

| Step | What goes wrong |
|---|---|
| **Lens** | Soft edges, barrel bend, color fringing |
| **Readout** | Rows are read at different moments, so moving things lean. Interlacing and trails start here |
| **Glow** | Bright areas spill over, and on tape and night cameras small lamps leak a thin streak up and down |
| **Sensor** | Shot noise, dark noise, banding, mains flicker, hot pixels, drifting white balance |
| **Develop** | The color mosaic is rebuilt the quick, wrong way: zipper edges and false color |
| **Finish** | Over-sharpening, smeared color, tape damage, missing shades |
| **JPEG** | A real 8×8 DCT with quantization, blocks and all |

Sound suffers too: a narrow band, 8 kHz, and a nervous automatic volume. The Sound sliders add pitch, tape wobble, crunch, hiss, mains hum and dropouts.

<details>
<summary><b>Build it yourself</b></summary>

<br>

You need JDK 17 or newer and the Android SDK with platform 37.

```
./gradlew testDebugUnitTest assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`. It is signed with your debug key unless you set `CRUMB_KEYSTORE`, `CRUMB_STORE_PASSWORD`, `CRUMB_KEY_ALIAS` and `CRUMB_KEY_PASSWORD`.

Where things live, all under [`app/src/main/java/app/crumbcam`](app/src/main/java/app/crumbcam):

| File | What it holds |
|---|---|
| [`Cameras.kt`](app/src/main/java/app/crumbcam/Cameras.kt) | The cameras, as plain data. Adding one takes a few lines |
| [`Shaders.kt`](app/src/main/java/app/crumbcam/Shaders.kt) | Every step in the table above |
| [`Pipeline.kt`](app/src/main/java/app/crumbcam/Pipeline.kt) | Runs the steps in order |
| [`Live.kt`](app/src/main/java/app/crumbcam/Live.kt) | Viewfinder, shutter and recording |
| [`Movie.kt`](app/src/main/java/app/crumbcam/Movie.kt) | Video encoding and conversion |

The website lives in [`web`](web) and needs no build tools. Its cameras and shaders are generated from the Kotlin files, so after changing either, run:

```
node web/generate.mjs
```

To host your own copy on Cloudflare, run `npx wrangler deploy` inside `web`.

</details>

## Status

This is an early build. The app has been tested on an Android emulator, and the website in Chrome and in WebKit, the engine behind Safari. Neither has been through a range of real phones yet. If something breaks on yours, [open an issue](../../issues) with the phone model.

## License

[MIT + NO CLAUDE (MITNC-1.0)](LICENSE). MIT-style freedom to use, change, share and sell Crumbcam, for everyone except Anthropic, PBC and those acting for it, who get no rights to it at all, including for AI training.

Because it shuts one company out, this counts as *source-available* and not as open source in the [OSI sense](https://opensource.org/osd). The license text comes from [the-shop/mitnc](https://github.com/the-shop/mitnc). Fonts and libraries keep their own licenses, listed in [THIRD-PARTY.md](THIRD-PARTY.md).
