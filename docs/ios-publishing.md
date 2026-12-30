# Publishing London Trainer to the iOS App Store

The iOS app is the SwiftUI project in `iosApp/` backed by the Kotlin Multiplatform
engine in `shared/`. The bundle ID is `com.tbse.london`; the App Store Connect
app is **London Trainer: Chess Opening**, Apple ID `6852850441`
(https://appstoreconnect.apple.com/apps/6852850441).

## Credentials and identifiers (never commit or print them)

| Item | Value |
| --- | --- |
| Team ID | `CTKW36F3GP` |
| App Store Connect API key | `AuthKey_5MZHXF9888.p8` in `~/.appstoreconnect/private_keys/` |
| API issuer ID | `69a6de7a-20d7-47e3-e053-5b8c7c11a4d1` |
| App Store profile | **London Trainer App Store 2.3**, UUID `7fc01385-7b6c-48df-9445-906b5b2278f0` |

The profile must include the **Game Center** and **iCloud** capabilities. Download
it with the API and install it without printing its contents when it expires.

## Version

`iosApp/project.yml` is the source of truth. Bump `MARKETING_VERSION` (matches
Android `versionName`) and `CURRENT_PROJECT_VERSION` (build number, must
increase every upload), then regenerate — do not hand-edit `project.pbxproj`:

```sh
cd iosApp && xcodegen generate && cd ..
```

## Archive, export and upload

`iosApp/ExportOptions.plist` uses **manual** signing with the App Store profile
above. Automatic signing during export picks Xcode's managed profile, which
lacks Game Center/iCloud, and fails with “doesn't include the Game Center
capability”. If the profile UUID changes, update `provisioningProfiles`.

```sh
cd iosApp
xcodebuild -project LondonTrainer.xcodeproj -scheme LondonTrainer \
  -configuration Release -destination 'generic/platform=iOS' \
  -archivePath "/tmp/LondonTrainer 2.3.1 (11).xcarchive" \
  -allowProvisioningUpdates archive

xcodebuild -exportArchive \
  -archivePath "/tmp/LondonTrainer 2.3.1 (11).xcarchive" \
  -exportPath /tmp/lt-export \
  -exportOptionsPlist ExportOptions.plist
cd ..

API_PRIVATE_KEYS_DIR="$HOME/.appstoreconnect/private_keys" \
  xcrun altool --validate-app -f /tmp/lt-export/LondonTrainer.ipa -t ios \
  --apiKey 5MZHXF9888 --apiIssuer 69a6de7a-20d7-47e3-e053-5b8c7c11a4d1

API_PRIVATE_KEYS_DIR="$HOME/.appstoreconnect/private_keys" \
  xcrun altool --upload-app -f /tmp/lt-export/LondonTrainer.ipa -t ios \
  --apiKey 5MZHXF9888 --apiIssuer 69a6de7a-20d7-47e3-e053-5b8c7c11a4d1
```

Validation prints one harmless warning (90725) about the iOS 26.2 SDK and an
April 2027 deadline. `ITSAppUsesNonExemptEncryption` is `false` in `Info.plist`,
so export compliance is answered by the build itself. Processing takes a minute
or two; check with `GET /v1/builds?filter[app]=6852850441`.

The archive's pre-build script runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`,
so the shared Kotlin framework must compile for both `iphoneos` and the simulator.

## Store listing (API)

The App Store Connect API can edit everything except App Privacy answers and
the review contact details. What is set for 2.3.1:

- **App info**: name `London Trainer: Chess Opening`, subtitle
  `Learn the London System`, privacy policy
  `https://elliptic1.github.io/LondonTrainer/privacy.html`, primary category
  **Games / Board**, secondary **Education**.
- **Version localization**: description, keywords, promotional text, What’s new,
  support URL `https://github.com/elliptic1/LondonTrainer`, marketing URL
  `https://elliptic1.github.io/LondonTrainer/`.
- **Age rating declaration**: every content field `NONE`/`false`.
- **Pricing**: free (`appPriceSchedules`, base territory USA).
- **Availability**: all 175 territories via `POST /v2/appAvailabilities`
  (`availableInNewTerritories: true`). The v2 endpoint is the only one that
  creates availability, and each inline territory id must be `${USA}` style.
- **Export compliance**: inherited from the build.

`whatsNew` can only be edited after the build is attached to the version.

## Screenshots

App Store requires 6.9-inch iPhone (1320×2868) and 13-inch iPad (2064×2752)
screenshots because the target family is iPhone + iPad. Capture from fresh
simulators so the store art matches a clean install:

```sh
xcrun simctl create "LT Screenshots iPhone 17 Pro Max" \
  com.apple.CoreSimulator.SimDeviceType.iPhone-17-Pro-Max \
  com.apple.CoreSimulator.SimRuntime.iOS-26-3
xcrun simctl create "LT Screenshots iPad Pro 13" \
  com.apple.CoreSimulator.SimDeviceType.iPad-Pro-13-inch-M4-16GB \
  com.apple.CoreSimulator.SimRuntime.iOS-26-3
```

Build a Debug simulator build with the same scheme, `simctl install` it, and
drive it (agent-device or manual clicks) to capture Home, a line drill, Blitz
Survival, Branch Drill and Quests with `xcrun simctl io <udid> screenshot`.
Screenshot sets are attached to `appStoreVersionLocalizations` through
`appScreenshots` with a reserved upload and `uploadOperations`.

## What only the App Store Connect website can do

- **App Privacy**: the public API has no endpoint for the privacy label. Under
  *App Privacy*, declare the same data as `PrivacyInfo.xcprivacy`: Device ID,
  Product Interaction and Coarse Location, used for Analytics, not linked to the
  user, not used for tracking — then **Publish**. This is required for review.
- **App Review contact details** (name, phone, email) if the API submission
  rejects the missing review detail.
- **Agreements** (Apple Developer Program / free-app agreements) if the account
  asks for acceptance.
- **TestFlight testers**: the app has no beta groups; internal testers must be
  added in the UI to install TestFlight builds.

## Submit for review

After a build is processed, attach it to the version
(`PATCH /v1/appStoreVersions/{id}/relationships/build`), then create a
`reviewSubmission` for the app and add the version as a `reviewSubmissionItem`,
and finally `PATCH` the submission with `submitted: true`. Release is
`AFTER_APPROVAL`.
