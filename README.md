# SupplyTrack

SupplyTrack is a native Android app for running a small supply chain from your phone. It covers inventory, purchase orders, deliveries, supplier quotes and invoices, and suppliers.

Built with Kotlin, Jetpack Compose (Material 3), Room and Navigation Compose. All data is stored on the device, with no backend.

## Features

- **Dashboard**: shows inventory value, product count, low-stock alerts, and pending and in-transit shipments.
- **Inventory**: search by name, SKU, category or bin, and filter to low-stock items.
  - Each product has a reorder point, unit cost, warehouse location and supplier.
  - Stock changes only through **Receive** and **Issue** or through shipments. Every change is recorded in the product's stock history.
- **Shipments**: purchase orders (`PO-…`, inbound) and sales shipments (`SO-…`, outbound) move through `Pending → In transit → Delivered`. A shipment can be cancelled until it ships.
  - An outbound shipment removes stock when it is dispatched. The dispatch is blocked if there isn't enough stock.
  - An inbound shipment adds stock when it is received. It can arrive in several deliveries, be closed short, or come to more than was ordered.
  - Choosing a product for a purchase order fills in its supplier and lead-time ETA.
- **Quotes**: compare what each supplier would really charge for the quantity you need.
  - The full cost includes delivery, duty and other charges, converted to one currency. It allows for minimum orders and pack sizes.
  - A charge the supplier didn't state is flagged, never counted as zero. You can copy a message asking for the missing details.
  - Record which quote you chose and why, and share the comparison as text.
  - Turn the chosen quote into a purchase order that keeps the agreed price and charges.
- **Invoices**: check a supplier's invoice before paying it. Open a purchase order and add the invoice there.
  - The quantity is checked against what arrived, and the price and charges against what was agreed. Earlier invoices for the same order are taken into account.
  - Differences are listed with their cost, and can be copied as a message to the supplier. Paying an invoice that doesn't match needs a reason.
  - "Mark as paid" only records a payment. The app moves no money. Amounts exclude VAT.
- **Suppliers**: contact details and lead times.

Sample data is loaded on first launch so you can try the app right away.

## Requirements

- Android 8.0 (API 26) or newer
- To build it yourself: JDK 17 and the Android SDK (Android Studio Ladybug or newer works)

## Getting the APK

**Direct download of the latest build:**
[SupplyTrack-debug.apk](https://github.com/salilhoskeri-hue/MobileApp/releases/latest/download/SupplyTrack-debug.apk)
(also on the repo's [Releases](https://github.com/salilhoskeri-hue/MobileApp/releases) page).
Every merge into `main` rebuilds it automatically.

Install it on an Android 8.0+ phone or emulator. You need to allow installs from unknown sources.

Builds of other branches are attached to their workflow run in the **Actions** tab, as the `SupplyTrack-debug-apk` artifact (a zip containing `app-debug.apk`).

### Signing key

Android installs an update over an existing app only if both are signed with the same key. The workflow signs with a key kept in two repository secrets, and publishes nothing without them:

- `ANDROID_KEYSTORE_BASE64`: a PKCS12 keystore holding a key with the alias `supplytrack`, encoded as base64
- `ANDROID_KEYSTORE_PASSWORD`: its password

Create the keystore once, outside the repo:

```bash
keytool -genkeypair -storetype PKCS12 -keystore supplytrack.p12 -alias supplytrack \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=SupplyTrack"
```

Keep a private backup of the file and its password, and never commit them. If they are lost, everyone has to uninstall the app before the next update.

## Building locally

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # APK at app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug        # install on a connected device or emulator
```

You can also open the project in Android Studio and press **Run**.

## Project layout

```
app/src/main/java/com/supplytrack/app/
├── data/        Room entities, DAOs, database, repository, sample data
├── domain/      Pure business rules (shipment lifecycle, inventory metrics, quote costs, order terms, deliveries, invoice checks), unit-tested
└── ui/          Compose screens + ViewModels: dashboard, inventory, shipments, orders, invoices, quotes, suppliers
```

## Publishing to Google Play

1. Create an upload keystore and add a `signingConfigs` block to `app/build.gradle.kts`. Keep the keystore out of git.
2. Run `./gradlew bundleRelease` to build an `.aab`. The release build has R8 minification enabled.
3. Upload the `.aab` in the Google Play Console.
