# CalculatorPlus

CalculatorPlus is an Android calculator application with private-vault functionality.

> Project status: in development. Confirm feature completeness and security properties through testing before describing a release as production-ready.

## Features

- Calculator interface
- Six-digit PIN authentication
- Biometric authentication
- AES-256-GCM encryption
- Encrypted notes
- File and folder management
- System appearance support

## Project information

| Property | Value |
|---|---|
| Android application ID | `com.openvidia.calculatorplus` |
| Android namespace | `com.openvidia.calculatorplus` |
| Minimum Android SDK | 26 |
| Java target | 17 |
| Kotlin | See root Gradle plugin configuration |

## Build with AndroidIDE

1. Clone or open this repository in AndroidIDE.
2. Allow Gradle sync to complete.
3. Ensure Android SDK components required by `app/build.gradle.kts` are installed.
4. Build with **Assemble Debug**, or run:

```bash
chmod +x ./gradlew
./gradlew :app:assembleDebug
```

The debug APK is generated under `app/build/outputs/apk/debug/`.

## Versioning

Releases use Semantic Versioning: `MAJOR.MINOR.PATCH`.

- `versionName` is the user-visible version, such as `1.0.0`.
- `versionCode` is the Android integer version and must increase for every distributed update.
- Git tags use a `v` prefix, such as `v1.0.0`.

Update `versionCode` and `versionName` in `app/build.gradle.kts` before tagging a release.

## GitHub Actions

- **Android CI** builds the debug APK and runs unit tests on pushes and pull requests.
- **Android Release** builds debug and signed release APKs when a `v*.*.*` tag is pushed.
- **Dependabot** checks Gradle dependencies and GitHub Actions weekly.

See [docs/BUILDING.md](docs/BUILDING.md) for signing and release setup.

## Security

Never commit PINs, private vault content, API keys, signing keys, keystores, or passwords. Read [SECURITY.md](SECURITY.md) before reporting a vulnerability.

## License

No open-source license has been selected yet. Until a license is added, do not assume that others have permission to reuse, modify, or distribute this code. See [docs/LICENSING.md](docs/LICENSING.md).
