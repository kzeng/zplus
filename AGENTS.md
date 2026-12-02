# Repository Guidelines

## Project Structure & Module Organization

This is an Android application repository. `app/build.gradle.kts` configures the `com.kzeng.zplus` application, Kotlin, Jetpack Compose, ABI-specific APKs, and release shrinking. Application sources and resources belong under the conventional `app/src/main/` tree; unit and instrumented tests belong under `app/src/test/` and `app/src/androidTest/`. Release automation is in `.github/workflows/android-release.yml`. Do not edit generated files under `app/build/`.

This checkout currently contains the app build script and generated build output, but not the root Gradle files, wrapper, or source tree. Restore those project files before attempting a build.

## Build, Test, and Development Commands

Use JDK 17, as required by the module and CI. From the repository root, the expected wrapper commands are:

- `./gradlew :app:assembleDebug` — build the debug APK set for universal and supported ABIs.
- `./gradlew :app:testDebugUnitTest` — run local JVM unit tests.
- `./gradlew :app:connectedDebugAndroidTest` — run device or emulator instrumentation tests.

The wrapper is absent from this checkout, so these commands become available after restoring it and the root Gradle configuration. CI builds debug APKs on pushes to `main` and manual workflow runs.

## Coding Style & Naming Conventions

Use Kotlin for app code and Kotlin DSL for Gradle configuration. Follow existing project formatting; use four spaces for Kotlin and Gradle blocks, descriptive `PascalCase` type names, and `camelCase` functions and properties. Keep Android resources in `snake_case` filenames (for example, `player_screen.xml`). There is no formatter or linter configuration visible in this checkout; avoid introducing a new style tool without project agreement.

## Testing Guidelines

Place JVM tests in `app/src/test` and device-dependent tests in `app/src/androidTest`. Name test classes after the subject with a `Test` suffix and test behaviors clearly. Run the matching Gradle task above and report emulator/device requirements for instrumentation results.

## Commit & Pull Request Guidelines

This repository has no preexisting commit convention. Use concise imperative commit subjects (for example, `Fix player state restoration`). PRs should explain the user-visible change, link relevant issues, list validation commands and results, and include screenshots for UI changes. Update app versioning deliberately when preparing a release; CI derives the release tag from `versionName` in `app/build.gradle.kts`.

## Security & Configuration

Never commit signing keys, `keystore.properties`, passwords, or API credentials. Keep local signing configuration outside version control and verify release signing inputs before distributing artifacts.
