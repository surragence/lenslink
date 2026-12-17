# LensLink · Android camera for OBS on macOS

Use your phone as a **1080p camera** in an OBS scene over local Wi-Fi. No account, watermark, subscription or cloud video relay. The camera app includes front and rear camera switching, rotation, mirroring and four looks.

**[LensLink website](https://lenslink-surragence.onrender.com/)** · [Download for Mac](https://github.com/surragence/lenslink/releases/latest/download/LensLink-Mac.zip) · [Android APK](https://github.com/surragence/lenslink/releases/latest/download/LensLink.apk) · [Release notes & checksums](https://github.com/surragence/lenslink/releases/latest)

The Mac ZIP includes the receiver, runtime, Android APK and a [short setup note](START%20HERE.txt). Download this ZIP rather than GitHub's **Source code** archive.

> [!IMPORTANT]
> **“Start LensLink.command” Not Opened?** The launcher isn’t notarized by Apple. If macOS says Apple could not verify it, first confirm you downloaded the ZIP from the [official LensLink release](https://github.com/surragence/lenslink/releases/latest).
>
> 1. Click **Done** in the warning. Keep the file.
> 2. Open the Apple menu → **System Settings → Privacy & Security**.
> 3. Scroll down to **Security**. Find **Start LensLink.command** and click **Open Anyway**.
> 4. Confirm **Open** if asked and authenticate with Touch ID or your Mac password.
>
> If **Open Anyway** is missing, double-click the launcher again and return to Privacy & Security. You usually only need to do this once per copy. [Apple’s instructions](https://support.apple.com/guide/mac-help/mh40616/mac)

## What you need

- Apple silicon or Intel Mac running a recent macOS with [OBS Studio](https://obsproject.com/download) and its Browser Source.
- Android 8 or later with a camera that supports 1920 × 1080. Use a separate mic in OBS.
- Both devices on the same local Wi-Fi. After installation, the camera connection does not require internet access.

## Quick start

1. Unzip **LensLink-Mac.zip** and double-click **Start LensLink.command**. If macOS blocks it, follow the **Not Opened** steps above. Allow local network access and incoming connections if prompted. Keep Terminal running. Reopen the dashboard at http://127.0.0.1:8765/ if needed.
2. On the same trusted Wi-Fi, scan the private Mac dashboard QR and download **LensLink 1.5**, or transfer `LensLink.apk` over USB. On Android 8 or newer, open the file and install LensLink. Return to the phone browser and tap **Pair with this Mac** to fill in the login details.
3. In OBS on this Mac select **Sources → + → Browser**. Keep **Local file** off. Enter `http://127.0.0.1:8765/camera`, width **1920**, height **1080**. Under **Settings → Video**, also set canvas and output to **1920 × 1080** for Full HD output. Leave **Shutdown source when not visible** off. Use **Add Existing** to reuse the source across scenes. Only one receiver at a time can connect. On a fresh load the source displays a waiting screen until Full HD video arrives. If video drops after that, the source becomes transparent.
4. In LensLink on Android, enter the Mac IPv4 address and 12 digits from the dashboard. Tap **Start camera** and allow camera access. Keep the app foregrounded. Rotate to landscape; for portrait change OBS dimensions to **1080 × 1920**. The on-phone buttons and preview labels are never transmitted.
5. When finished, tap **Stop** on the phone and press **Control-C** in the Mac Terminal window. The pairing code changes at each server start. OBS keeps its URL. If you start OBS before the receiver, refresh the Browser Source after starting LensLink.

### Links to use after installation

| Where | Address |
| --- | --- |
| Mac browser · pairing and diagnostics | [http://127.0.0.1:8765/](http://127.0.0.1:8765/) |
| OBS · Browser source URL | `http://127.0.0.1:8765/camera` |
| Android | Scan the QR displayed on your own Mac |

`127.0.0.1` always means **this device**. Those two links work on the Mac after you start the receiver. On the phone, use the Mac's Wi-Fi address instead.

Every running receiver generates its own random 12-digit code. Refreshing the dashboard keeps that session's code. Restarting the receiver generates a new one. The public download page never generates, collects or displays pairing codes.

## Performance and troubleshooting

- After updating, open **Properties → Refresh cache of current page** in your existing OBS Browser source. Wait for the dashboard to say **Ready for Direct Wi-Fi**. Start with **Smooth** (3.2 Mbps target), **Raw** (no grading) and **Use WebRTC** unchecked. Tap Smooth before starting to switch to **Detail** (5.2 Mbps). Both request 1080p at 30 fps.
- Direct mode displays the longest intervals between encoded frames on the phone, arrival on the Mac and decoded frames in OBS. At 30 fps a normal interval is about 33 ms. Intervals over 160 ms count as stalls. These intervals do not measure end-to-end latency. If Direct is unsupported, stop the camera and select **Use WebRTC**.
- Use **Rotate** to turn the image 90° per tap and **Mirror** to reverse left and right. Each lens remembers its own settings. **Retro** adds warm faded tones and animated film grain, **B&W** converts to monochrome and **Cinema** adds cool shadows and warm highlights. Looks and transforms are sent to OBS, controls are not.

- Use the 5 GHz or 6 GHz band near your router. Avoid guest Wi-Fi or networks that isolate devices. LensLink requests native 1080p at up to 30 fps. Frame rate or compression may change with conditions. If the decoder receives a lower resolution, the source is hidden until Full HD resumes. Use a separate microphone in OBS.
- If the phone cannot reach the Mac, check the IP, clock settings, macOS local network permission and firewall. Direct Wi-Fi and pairing use TCP 8765; optional WebRTC video uses UDP. No port forwarding is needed. If multiple Mac addresses appear, choose the one on the phone's network.
- If OBS stays blank, check that **OBS** says **Ready** on the dashboard and no other tab or source has the camera URL open. Refresh the source, then restart the camera. The OBS URL and dashboard are only served on this Mac.

## Privacy

The receiver uses Node.js 22 installed on this Mac. No cloud service or account is required. The APK is available to devices on the network while the receiver runs. Pairing uses HMAC-SHA256 to authenticate signaling over HTTP; Direct video uses per-frame AES-GCM over the LAN and WebRTC mode uses its own encryption. Keep the dashboard and code out of screen captures.

## Build from source

The downloaded release needs no development tools. For a source checkout on macOS, use Node.js 22, JDK 17 and the Android SDK license terms for Google's command-line tools. `build.sh` downloads and checks the Android 35 build tools, platform JAR and WebRTC archive. A new local signing key is created for a fresh checkout. Locally signed APKs cannot update an installation signed by the release key.

```sh
bash build.sh
zsh "Start LensLink.command"
```

`bash package-mac.sh` downloads the two official Node.js runtimes, verifies their SHA-256 hashes, and creates the distribution in `dist/`. For local checks install Playwright in `build/` and Chromium with Playwright; the direct playback test also needs FFmpeg.

```sh
npm install --prefix build playwright
node build/node_modules/playwright/cli.js install chromium --only-shell
node build/check.mjs
node build/check-direct.mjs
node build/check-looks.mjs
```

Only `site/` is published as the public static website. Run `mac/server.mjs` locally on each user's Mac.

`android/` contains the Android source. `mac/` contains the receiver and the bundled QR generator (Kazuhiko Arase, MIT). The Android video library is `io.github.webrtc-sdk:android:144.7559.15` (see `WebRTC-LICENSE.txt`). Run `bash build.sh` to rebuild using the local JDK 17 and Android 35 tools. Keep `build/key.p12` and `build/key.pass` private and backed up for future APK updates. Only send `LensLink.apk` to the phone.
