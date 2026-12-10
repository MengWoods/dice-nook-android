# Dice Nook

Roll dice and explore probability on Android.

## Play

- Tap the tray to roll. The 3D dice tumble, bounce off the tray and each other, and clatter on impact. Tap again while the dice are moving to toss them harder from where they are. Fast taps trigger a high-speed spin with a whirring sound. The effects build from Boost at 10 taps to Fire at 20 and Rocket at 30, with another burst every 10 taps. The app shows and counts the result once the dice settle.
- In **Settings**, choose 1–6 dice, a shape from D4 to D20, an adjustable dice size and view angle, a color, and a plastic, wood, metal, ice, or glass finish. Each material has its own impact sound. D6 supports pips or numbers. The app saves your settings.
- Tap the fullscreen icon above the tray to hide the tabs and system bars. Tap the exit icon, press Back, or hold the tray to exit. The fullscreen and settings icons work during a roll.

## Explore

- Drag the curve to change each face’s weight. Check the resulting percentages in the PMF chart, or tap **Fair** to reset the odds.
- Add 10, 100, or 1,000 simulated rolls to compare observed and expected results for individual faces or roll totals.
- Open **Continuous PDF** and adjust the interval to see the probability represented by the shaded area under a normal curve.

## Run

Open this folder in Android Studio. Select an emulator or connected Android phone and press **Run ▶**.

To test and build from a terminal, run `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Gradle writes the APK to `app/build/outputs/apk/debug/app-debug.apk`.


## Download a test APK

Each push to `main` runs the unit tests and builds a debug APK. Sign in to GitHub,
open [Build debug APK](https://github.com/MengWoods/dice-nook-android/actions/workflows/debug-apk.yml),
select the latest successful run, and download **app-debug.apk** under **Artifacts**.
You can also start a build with **Run workflow**.
