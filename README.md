# AIRIS
Air-gesture + voice control for Android (Kotlin, CameraX, MediaPipe Hand Landmarker, AccessibilityService).

## Build (no PC needed)
1. Create a GitHub repo, upload this project (or upload AIRIS.zip as one file).
2. Make sure `.github/workflows/build.yml` exists in the repo (create it on GitHub by pasting the file from this zip).
3. Actions tab -> "Build AIRIS APK" -> download artifact `AIRIS-debug-apk` -> install on the phone.
The workflow downloads `hand_landmarker.task` itself. If building locally, put that file in app/src/main/assets/.

## First run
Open AIRIS -> INITIALISE AIRIS (grants camera/mic/notifications) -> enable "AIRIS" under Settings > Accessibility > Installed apps.
Then say "Hi Airis" ... "Initiate AirControl", or tap ACTIVATE AIRCONTROL.

## Gestures
Point index = move | quick pinch = tap | hold pinch = long press | hold then move = drag | quick pinch+swing = scroll | open palm = pause (point to resume)
