# TATE — Native iOS Implementation Plan & Technical Specification (Phase 6)

> **Platform Honesty Notice**: Unlike Android, iOS does **not** permit third-party applications to intercept incoming cellular SMS messages (`127`) in the background or read notifications posted by other apps (Telebirr). The native iOS version of TATE must **never** claim or promise automatic background SMS detection or system notification listening. All payment recording on iOS is manual-first (Manual Telebirr Entry + Quick Cash Entry), unless an official, Apple- and Ethio telecom–authorized integration becomes available in the future.

---

## 1. Product Identity, Branding & UX Parity

Preserve identical visual identity, privacy guarantees, and domain terminology with Android (`TATE — Transport Assistant & Transaction Engine`):

| Attribute | iOS Specification |
| :--- | :--- |
| **App Name / Subtitle** | `TATE` / `Transport Assistant & Transaction Engine` |
| **Bundle Identifier** | `com.aistudio.tate.driver` (unique per release build) |
| **Target OS & Stack** | iOS 17.0+, native **Swift** & **SwiftUI**, Swift Charts, Swift Concurrency (`async`/`await`) |
| **Default / Secondary Language** | Amharic (`am`, default) and English (`en`), stored locally via `Localizable.xcstrings` |
| **Theme Support** | Light, Dark, and System (`AppThemeMode`) using matching semantic Color Asset tokens |
| **Brand Palette** | Primary Emerald (`#0F6B4E` / `#56DBA7`), Secondary Addis Ochre (`#B36800` / `#FFB95E`), Tertiary Telebirr Sky (`#0B6BCB` / `#8EC5FF`), Accent Crimson (`#C62828` / `#FF6E6E`), Surfaces (`#F6F8F5` / `#0E1311`), Corner radii `10pt / 16pt / 24pt` |
| **Logo Asset** | Shared custom vector emblem (public transport vehicle + wallet + digital transaction pulse) exported as PDF/SVG in `Assets.xcassets` |
| **Currency & Formatting** | Ethiopian Birr (`ETB` / `ብር`); amounts rounded to 2 decimals (`#,##0` if whole integer, `#,##0.00` otherwise) |
| **Calendar & Timezone** | Ethiopian (`ETHIOPIAN` default, 13 months incl. Pagume) and Gregorian (`GREGORIAN`), strictly evaluated in `TimeZone(identifier: "Africa/Addis_Ababa")` (`UTC+3`) |
| **Privacy Home Dashboard Rule** | Home screen displays **only** individual payment rows (passenger name, masked/entered phone, amount in ETB, time, Telebirr/Cash badge) and the instant **New Trip** action. **Never** display daily, weekly, monthly, yearly, passenger, or trip income totals on Home. |

---

## 2. Clean Architecture & Module Structure

Organize the Xcode workspace into decoupled Swift Package / module layers mirroring Android's `domain`, `data`, `platform`, and `ui` separation:

```text
TateIOS/
├── Packages/
│   ├── TateDomain/          # Pure Swift (Foundation-only; macOS/Linux/iOS testable)
│   │   ├── Models.swift                 # PaymentMethod, TransactionSource, TripRecord, ReportAnalytics, AppSettings
│   │   ├── EthiopicCalendarConverter.swift # JDN math (ETHIOPIAN_EPOCH_JDN = 1723856), Africa/Addis_Ababa dayKey
│   │   ├── ReportCalculator.swift       # Daily, Weekly (Mon–Sun), Monthly, Yearly, Trip aggregation engine
│   │   ├── ThresholdValidator.swift     # Strictly < thresholdEtb for Telebirr; unbounded > 0 for Cash
│   │   ├── ActivationVerifier.swift     # Offline TATE1 token parsing & Curve25519 Ed25519 verification
│   │   └── CryptoEnvelope.swift         # Cross-platform RSA-2048 OAEP + AES-256-GCM + PBKDF2-HMAC-SHA256 specs
│   ├── TateData/            # Local Persistence (SQLite via GRDB.swift)
│   │   ├── TateDatabase.swift           # Schema + DatabaseMigrator (WAL mode, foreign keys)
│   │   ├── Tables.swift                 # Record structs matching Android Room entities 1:1
│   │   └── TateRepository.swift         # Atomic db.write { ... } transactions + Combine/AsyncStream publishers
│   ├── TateSecurity/        # Apple Hardware & Keychain Layer
│   │   ├── KeychainStore.swift          # Keychain wrapper for installationId & reportKey
│   │   ├── BiometricAuthenticator.swift # LocalAuthentication (LAContext: Face ID / Touch ID)
│   │   └── CryptokitSecurityProvider.swift # CryptoKit AES.GCM, Curve25519, CommonCrypto PBKDF2, SecKey RSA-OAEP
│   └── TatePlatform/        # iOS System Services
│       ├── MidnightScheduler.swift      # BGAppRefreshTask + significantTimeChange + scene foreground catch-up
│       ├── AlertFeedbackPlayer.swift    # AudioServices / AVAudioPlayer + UINotificationFeedbackGenerator
│       └── ReportExportManager.swift    # UIGraphicsPDFRenderer (PDF) + lightweight OOXML ZIP (.xlsx)
└── TateApp/                 # SwiftUI App Target
    ├── Theme/               # Color tokens, Dynamic Type Amharic/English typography, Shapes
    ├── Navigation/          # Adaptive NavigationSplitView (iPad) / NavigationStack + Drawer/Menu (iPhone)
    ├── ViewModels/          # @Observable MainViewModel & SecurityViewModel
    └── Views/
        ├── WelcomeOnboardingView.swift  # Logo, Amharic/English switch, Driver setup, skippable tutorial
        ├── ActivationView.swift         # Installation UUID v4 display, Copy ID, Paste/Scan offline TATE1 token
        ├── HomeDashboardView.swift      # Individual payment feed + instant New Trip button (no totals)
        ├── AddEditPaymentSheet.swift    # Manual Telebirr & Quick Cash entry + edit/delete manual records
        ├── TripsHistoryView.swift       # Active trip card, optional route edit, closed trip list
        ├── ReportsView.swift            # Biometric/PIN gate + 5 report tabs + Swift Charts + PDF/XLSX ShareLink
        ├── SettingsView.swift           # Driver profile, language, calendar, theme, threshold, alerts, security
        └── HelpAboutView.swift          # Platform-accurate FAQ (manual entry explanation) & installation details
```

### Persistence Choice: SQLite (`GRDB.swift`)
Use **SQLite via `GRDB.swift`** (with `DatabaseMigrator`) rather than `SwiftData` for direct schema and concurrency parity with Android Room:
- Enforces atomic multi-table updates (`db.write`) across `transactions`, `trips`, `daily_aggregates`, `seen_telebirr_ids`, and `sealed_report_deltas`.
- Preserves unique constraints (`telebirrTxId`, `tokenDigestSha256`, `tokenId`) and compound indexes (`(dayKey, timestamp)`, `(dayKey, startedAt)`, `(tripId)`).
- Supports explicit, tested forward schema migrations without CloudKit entitlement overhead.

---

## 3. Payment Entry & iOS Platform Rules

### 3.1 Supported Payment Entry Workflows
1. **Manual Telebirr Entry (`TransactionSource.MANUAL_TELEBIRR`)**:
   - Fields: `amountEtb` (required, `> 0`), `passengerName` (optional), `passengerPhone` (optional), `telebirrTxId` (optional, trimmed & uppercased), `note` (optional), `timestamp` (defaults to current `Africa/Addis_Ababa` instant).
   - **Threshold Rule (Identical to Android)**: Reject if `round2(amountEtb) >= settings.telebirrThresholdEtb` (default `100.0 ETB`) via `ThresholdExceededError`.
   - **Transaction ID Uniqueness**: If `telebirrTxId` is provided, reject duplicates present in `transactions.telebirrTxId` or `seen_telebirr_ids`.
   - Mark `isImmutable = false` so the driver can correct manual entry mistakes.

2. **Quick Cash Entry (`TransactionSource.MANUAL_CASH`)**:
   - Fields: `amountEtb` (required, `> 0`), optional `note`, `passengerName`, `passengerPhone`.
   - **No upper threshold**: Cash payments are never blocked by `telebirrThresholdEtb`.
   - Mark `isImmutable = false`.

3. **Editing & Deletion for Manual Entries**:
   - Available directly from Home payment row actions/detail sheet for any entry with `isImmutable == false`.
   - **Edit**: Re-validates `amount > 0`, Telebirr `< threshold` (for `TELEBIRR` rows only), updated `telebirrTxId` uniqueness, recomputes `dayKey`, atomically adjusts the linked `TripRecord` and `DailyAggregate` deltas (including reversing the old `dayKey` and crediting the new `dayKey` if the date changed), and writes encrypted `SealedReportDelta` rows if Report Protection is enabled.
   - **Delete**: Requires explicit user confirmation dialog, deletes the transaction row, and applies negative deltas to both the linked trip and daily aggregate (plain or sealed delta).
   - **Immutability Guard**: Any record with `isImmutable == true` (reserved for future authorized integrations) rejects edit/delete operations.

4. **Future Authorized Integration Hook (Stubless Protocol Boundary)**:
   - Define a clean `protocol AuthorizedTelebirrPaymentProvider` in `TateDomain` without UI promises, background SMS workarounds, or fake data.
   - Only enable an implementation if an officially licensed Ethio telecom / Telebirr merchant API, webhook-to-local-receiver flow, or Apple-authorized payment notification framework becomes available.

---

## 4. Offline Trip Management, Midnight Rollover, Retention & Reports

### 4.1 Trip Lifecycle (`Africa/Addis_Ababa`)
- **Start New Trip**: Immediately closes any active trip(s) without a confirmation dialog, creates a sequential `tripNumber` (`maxForDay + 1`) under the current `Africa/Addis_Ababa` `dayKey` (`YYYY-MM-DD`), accepts optional route/destination label (or quick blank reset), and increments `tripCount` in `daily_aggregates`.
- **Automatic Midnight Closure**:
  - Whenever an app scene becomes active (`scenePhase == .active`), `UIApplication.significantTimeChangeNotification` / `NSCalendarDayChanged` fires, or a `BGAppRefreshTask` executes, run `runMidnightCatchUpIfNeeded()`.
  - Any active trip whose `dayKey < currentDayKey` is closed with `endedAt = endOfDayInclusiveMillis(trip.dayKey)` (`23:59:59.999` EAT), preserving all transactions and totals intact.
- **50-Detail Pruning Rule**:
  - Maintain `MAX_DETAILS_PER_DAY = 50`. When a day exceeds 50 transaction rows, prune oldest detail rows beyond 50 while retaining exact `telebirrAmountEtb`, `telebirrCount`, `cashAmountEtb`, `cashCount`, and `tripCount` in `daily_aggregates` (incrementing `prunedCount`).

### 4.2 Calendar System & Formatting Parity
- **Dual Calendar Support**: `Ethiopian` (default, 13 months: Meskerem..Pagume, `ዓ.ም` / `EC`) and `Gregorian` (`Jan..Dec`).
- **Golden Epoch Constant**: `ETHIOPIAN_EPOCH_JDN = 1723856`, using identical integer Julian Day Number (JDN) conversion formulas (`gregorianToJdn`, `jdnToGregorian`, `ethiopicToJdn`, `jdnToEthiopic`).
- **Immutability Rule**: Switching `CalendarSystem` or `AppLanguage` in Settings **never** alters persisted UTC timestamps or Gregorian-Addis-Ababa `dayKey` values—only grouping (`MONTHLY`/`YEARLY`) and presentation strings change.

### 4.3 Reports, Charts & Offline Export
- **Five Categories**: `DAILY`, `WEEKLY` (Monday–Sunday in `Africa/Addis_Ababa`), `MONTHLY`, `YEARLY`, `TRIP`.
- **Metrics**: Telebirr ETB & count, Cash ETB & count, Combined ETB, Passenger count, Transaction count, Average payment per passenger, Telebirr/Cash %, and Highest & Lowest active income days (excluding days where `totalPassengers == 0 && totalAmountEtb == 0 && tripCount == 0`, tie-broken deterministically by `dayKey`).
- **Charts (`Swift Charts`)**: Bar/comparison charts powered directly by `ReportAnalytics.buckets` (no placeholder data).
- **Offline Export**: `UIGraphicsPDFRenderer` for PDF reports and a self-contained OOXML ZIP builder for `.xlsx` workbooks, exported locally via `ShareLink` / `UIActivityViewController` (zero network calls).

---

## 5. Security Architecture (iOS Keychain, LocalAuthentication & Activation)

### 5.1 Installation Identity (`UUID v4`)
- On first launch, generate a cryptographically secure `UUID().uuidString.lowercased()` (RFC 4122 v4).
- Store in iOS Keychain under service `com.aistudio.tate.driver.identity`, account `installation_id`, with `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly` and `kSecAttrSynchronizable = kCFBooleanFalse` (never synced to iCloud Keychain, never derived from hardware/phone identifiers).

### 5.2 Optional Report Protection, PIN Recovery & Destructive Reset
Preserve the exact cryptographic epoch architecture from Android (`SecurityConfig` + `SealedReportDelta`):
1. **Unlocked by Default When Disabled**: App launch, Home, Payment entry, and Trips never require authentication.
2. **Enabling Protection**:
   - Require PIN (`>= 4` chars) + optional Face ID/Touch ID toggle.
   - Generate 256-bit `reportKey` (`SecRandomCopyBytes`), a fresh `securityEpochId` (UUID v4), and an `RSA-2048` keypair.
   - Derive a 256-bit `pinKek` using `PBKDF2-HMAC-SHA256` (`100,000` iterations, 16-byte random salt) via `CommonCrypto` and wrap `reportKey` with `AES.GCM` (12-byte random nonce + 16-byte tag).
   - Generate a recovery code formatted `TATE-XXXX-XXXX-XXXX` using the exact 32-character unambiguous alphabet (`ABCDEFGHJKLMNPQRSTUVWXYZ23456789`), derive `recoveryKek` via PBKDF2-HMAC-SHA256, and wrap `reportKey` with `AES.GCM`.
   - Wrap `rsaPrivateKey` with `reportKey` (`AES.GCM`).
   - Optionally store `reportKey` in Keychain (`kSecAttrAccessibleWhenUnlockedThisDeviceOnly`, gated cleanly behind `LAContext().evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, ...)`).
   - Seal all existing `daily_aggregates` and `trips` payloads using hybrid `RSA-OAEP-SHA256` + `AES-256-GCM`, zeroing plaintext columns on sealed rows.
3. **Writing New Payments While Reports Are Locked**:
   - Because `rsaPublicKey` stays readable in `security_config`, new payments/trips encrypt incremental `SealedReportDelta` blobs immediately without forcing biometric/PIN unlock on Home. Deltas fold into sealed summaries upon next unlock.
4. **No Auto-Lock While Viewing**: Once unlocked in `ReportsView`, keep `sessionPrivateKey` unlocked in memory until the driver navigates away or taps Lock (do not interrupt active reading).
5. **PIN Recovery & Security Reset**:
   - **Recovery Code**: Enter `TATE-XXXX-XXXX-XXXX` (normalized uppercase, trimmed) → unwrap `reportKey` → set new PIN (re-wraps `reportKey` with new PIN salt).
   - **Both PIN & Recovery Lost (Destructive Reset)**: Explicit multi-step confirmation clearly warning that previously protected reports will become **permanently unreadable**. Executing reset deletes Keychain report key items (`SecItemDelete`), wipes `sealed_report_deltas`, deletes protected `daily_aggregates`, redacts protected trip financials, and clears `security_config` so future keys cannot decrypt prior epochs.

### 5.3 Offline Installation-Specific Signed Activation
- **Token Format (100% Wire-Compatible with Android Desktop Tool)**:
  `TATE1.<base64urlPayload>.<base64urlEd25519Signature>` (unpadded URL-safe Base64), where UTF-8 payload is `<installationUuidV4>|<issuedAtEpochSec>|<expiresAtEpochSec>|<tokenId>`.
- **Verification on iOS**:
  - Extract raw 32-byte Ed25519 public key from the trailing 32 bytes of Android's 44-byte X.509 SPKI Base64 (`MCowBQYDK2VwAyEAw/Z6c7lhEm0fGnVlQ5yL4Y00enOjNlw4N5D4oj6cSAk=`).
  - Verify signature via `Curve25519.Signing.PublicKey(rawRepresentation:)` (`publicKey.isValidSignature(sigBytes, for: payloadBytes)`) **before** trusting payload fields.
  - Validate exact `installationId` match, `nowEpochSec <= expiresAtEpochSec`, `issuedAtEpochSec <= nowEpochSec + 300`, and single-use replay check (`used_activation_tokens` keyed by SHA-256 hex digest and `tokenId`).

---

## 6. Cross-Platform Compatibility & Shared Test Suite

Maintain a shared cross-platform fixture bundle (`shared-fixtures/tate_parity_vectors.json`) consumed identically by Android (`JUnit`/`Robolectric`) and iOS (`XCTest`):

| Test Suite | Android Reference | iOS Parity Assertions (`XCTest`) |
| :--- | :--- | :--- |
| **Calendar & Timezone** | `EthiopicCalendarConverterTest` | `2026-09-10` → `5 Pagume 2018`, `2026-09-11` → `1 Meskerem 2019`, `2023-09-11` → `6 Pagume 2015`, 2000-day JDN roundtrip, `Africa/Addis_Ababa` day boundary (`23:59:59` vs `00:00:00`) |
| **Threshold & Manual Entry** | `Phase2PaymentManagementTest` | Telebirr `99.99` accepted, `100.00` rejected (`>=`), Cash `500.00` accepted, duplicate `telebirrTxId` rejected, threshold change affects **future** entries only, manual edit/delete updates trip & day totals accurately |
| **Reports & Aggregations** | `Phase3TripsReportsExportTest` | 4-day / 5-trip fixture (`Sep 10–11, Dec 14–15, 2026`): Telebirr `160.00 ETB` (3), Cash `140.00 ETB` (4), Combined `300.00 ETB` (7 pax), Avg `42.857 ETB`, Highest `2026-12-15`, Lowest `2026-09-10`; Ethiopian Monthly splits Pagume 2018 vs Meskerem 2019 while Gregorian merges Sep 2026 |
| **Midnight & 50-Row Retention** | `Phase5BackgroundAndReliabilityTest` | Active trip from prior `dayKey` closes at `23:59:59.999` EAT; 55 inserts prune to 50 detail rows while keeping `daily_aggregates` totals and `prunedCount == 5` exact |
| **Crypto & Activation** | `CryptoAndActivationTest`, `Phase4SecurityAndActivationTest` | RFC 8032 Ed25519 Test Vector 1, valid `TATE1` token activation, wrong-UUID rejection, expired rejection, tampered signature rejection, replay rejection, recovery code PIN reset, and permanent data loss after destructive security reset |
| **Bilingual & Accessibility UI** | `Phase5UiMatrixRobolectricTest` | Amharic & English rendering, Light/Dark themes, iPhone SE (`320pt`) + Dynamic Type `accessibilityExtraExtraLarge`, iPad `NavigationSplitView`, empty & error states |

---

## 7. Phased iOS Delivery Roadmap

1. **Milestone 1 — Shared Parity Core (`TateDomain` + `tate_parity_vectors.json`)**: Implement pure Swift calendar converter, threshold rules, `ReportCalculator`, and `ActivationVerifier`; pass all shared vector tests first.
2. **Milestone 2 — Local Storage & Security (`TateData` + `TateSecurity`)**: Set up `GRDB.swift` SQLite schema, Keychain `installationId`, `PBKDF2` + `AES.GCM` + `RSA-OAEP` envelopes, `LocalAuthentication`, and `Curve25519` activation gate.
3. **Milestone 3 — UI Foundation & Payment Flows (`TateApp`)**: Build onboarding, Amharic/English + Light/Dark theming, privacy-preserving Home dashboard, Manual Telebirr & Quick Cash sheets, edit/delete confirmations, and Trip history.
4. **Milestone 4 — Reports, Charts, Export & Background Catch-Up**: Implement Swift Charts across all 5 report categories, PDF/XLSX `ShareLink` export, `BGAppRefreshTask` + foreground midnight catch-up, and iPhone/iPad + Dynamic Type accessibility QA.
