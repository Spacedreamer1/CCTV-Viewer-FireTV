# CCTV Viewer for Fire TV Stick

Native Android TV / Fire TV application built in Kotlin with LibVLC to stream 4-channel H.265 RTSP feeds from a local DVR in a 2x2 grid.

## Features
- **2x2 Multi-View Grid:** Simultaneous low-latency RTSP-over-TCP playback (`streamType=sub`).
- **HD Fullscreen Mode:** Select any quadrant with the Fire TV remote to switch that channel to full-screen HD (`streamType=main`) and press **Back** or **Select** to return.
- **On-Device Motion Detection:** Real-time frame-difference luminance detection (`PixelCopy`) with red border and `MOTION` badge alerts.

## Setup
1. Update `dvrIp`, `user`, and `pass` in `app/src/main/java/com/example/cctvviewer/MainActivity.kt`.
2. Build with `gradle assembleDebug`.
3. Sideload via ADB: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
