# Dice Nook

Native Android app built with Kotlin and Jetpack Compose. See README.md for usage.

- Keep rolling available in one tap. Put appearance and odds controls in the menu.
- Sample results from the configured face weights. Keep motion and collisions in `DicePhysics.kt`. Use a fixed mesh symmetry throughout the replay to show the sampled face without changing the trajectory. Show the total once the dice settle.
- Keep expected and observed odds comparable. Reset samples when the underlying distribution changes.
- Keep dice PMFs discrete and show continuous PDFs in a separate teaching view.
- Use the existing Gradle wrapper. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` after changes and check interactions on an Android device when available.
