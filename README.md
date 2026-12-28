# Eden Ledger

Offline-first personal finance, bill tracking, cash flow planning, and debt management.

Personal-use alpha in development. Current engineering branch and scope: [CONTINUE_HERE.md](CONTINUE_HERE.md).

## Development
Native Android (Kotlin/Compose with a Java calendar/money engine). JDK 17, Gradle 8.11.1, SDK 36; based on the hub's tested Android starter configuration. With those tools installed, run `gradle :core:test :app:assembleDebug :app:lintDebug`; on a disposable emulator run `gradle :app:connectedDebugAndroidTest`. The single GitHub verification workflow performs these checks and uploads a clearly labeled disposable QA APK only if green.

Debug package `com.edenpractical.ledger.debug` uses a disposable signer. **Synthetic data only; not a persistent personal update channel.** No real financial records, source notes, credentials, or backups in this repository. No public application release or persistent signer yet.
