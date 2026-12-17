# Contributing

## Before making changes

- Open an issue to discuss substantial features or architectural changes.
- Keep changes focused and explain their purpose.
- Do not commit secrets, real vault data, signing keys, or generated build output.

## Development checks

Run:

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

## Pull requests

Include a clear summary, testing performed, and security/privacy impact. Changes affecting authentication, encryption, file access, or storage should explain the threat or behavior being addressed.
