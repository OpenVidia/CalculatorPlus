# Building and releasing CalculatorPlus

## Local debug build

From the project root:

```bash
chmod +x ./gradlew
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Output: `app/build/outputs/apk/debug/`.

## Configure release signing in app/build.gradle.kts

Do not replace the whole Gradle file. Merge the following configuration into the existing `android {}` block. Add the `signingConfigs` block before `buildTypes`, then assign the signing config to the existing `release` build type.

```kotlin
signingConfigs {
    create("release") {
        storeFile = file(
            System.getenv("ANDROID_KEYSTORE_PATH")
                ?: "missing-release-keystore.jks"
        )
        storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: ""
        keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: ""
        keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: ""
    }
}

buildTypes {
    release {
        signingConfig = signingConfigs.getByName("release")
        // Keep your existing release options, such as isMinifyEnabled.
    }
}
```

If `buildTypes { release { ... } }` already exists, add only the `signingConfig` line inside it. Do not create a second `release` block.

The release workflow checks that all signing secrets exist before invoking Gradle. Local debug builds do not need these environment variables.

## Create a release keystore

Create one release keystore and keep it in a secure backup location outside the project and outside Git. For example, on a computer with the JDK:

```bash
keytool -genkeypair -v \
  -keystore calculatorplus-release.jks \
  -alias calculatorplus \
  -keyalg RSA \
  -keysize 3072 \
  -validity 10000
```

Record the keystore password, key alias, and key password in a password manager. Back up the keystore securely. Losing it can prevent updates signed with the same application ID from being installed as updates.

Do not create a new key for each release.

## Add GitHub Actions secrets

In the private GitHub repository, open:

**Settings → Secrets and variables → Actions → New repository secret**

Create these four secrets:

| Secret name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of the `.jks` file |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | `calculatorplus` (or the alias you chose) |
| `ANDROID_KEY_PASSWORD` | Key password |

Generate the base64 value locally without adding the keystore to Git:

Linux:
```bash
base64 -w 0 calculatorplus-release.jks
```

macOS:
```bash
base64 calculatorplus-release.jks | tr -d '\n'
```

Copy the resulting single-line value directly into the GitHub secret. Do not paste it into chat, an issue, a commit, or a workflow file.

## Publish a version

1. Update `versionCode` (increase it) and `versionName` in `app/build.gradle.kts`.
2. Update `docs/CHANGELOG.md`.
3. Build and test locally.
4. Commit and push the changes to `main`.
5. Create and push a semantic version tag matching `versionName`.

Example for version 1.0.0:

```bash
git add .
git commit -m "Prepare CalculatorPlus 1.0.0"
git push origin main

git tag -a v1.0.0 -m "CalculatorPlus 1.0.0"
git push origin v1.0.0
```

The Android Release workflow builds the debug and signed release APKs, then attaches both to a GitHub Release.

## Important release checks

- Verify the release APK installs on a test device.
- Verify an upgrade from the previous release preserves the expected app data.
- Keep the same signing key for future updates.
- Confirm `versionCode` increases for every distributed APK.
- Do not describe the app's encryption as independently audited unless it has actually been audited.
