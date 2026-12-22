# Swipe Control

Swipe in any Android app by moving your head. Turn left or right, or nod up or down, and the app
sends that swipe to whatever is in front. Everything runs on the phone; the app has no internet
permission.

This project was previously GazeTap (eye cursor and head swipes). That version is in the git history.

## How it works

- Front camera at about 480×360 and 30 fps, MediaPipe Face Landmarker (GPU, CPU fallback).
- Direction comes from where the nose points relative to the eyes, so moving your body or the phone
  does not count as a swipe.
- A quick movement fires before it is finished. One movement gives one swipe: come back towards the
  middle to do the next. Slow drifting only moves the resting position.
- Tracking runs in a foreground service, gestures in a separate accessibility process.

## Use

1. Open the app, press **Start** and allow the camera.
2. Press **Enable swiping in other apps** and turn on *Swipe Control gestures*.
   If Android blocks it for a sideloaded app: Settings → Apps → Swipe Control → ⋮ →
   Allow restricted settings.
3. Adjust **Sensitivity**. If a direction is backwards, use the reverse switches.

## Build

1. Download
   [face_landmarker.task](https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task)
   into `android/app/src/main/assets/`.
2. Optional release signing: create `android/keystore.properties` with `storeFile`, `storePassword`,
   `keyAlias` and `keyPassword`. Without it the debug key is used.
3. `cd android && ./gradlew :app:testReleaseUnitTest :app:assembleRelease`

The APK is in `android/app/build/outputs/apk/release/` (arm64 only).
