# Warehouse Count (Android)

A simple offline-first Android stock-counting app. Barcode scanning is performed on-device with the ZXing embedded scanner. Inventory records are stored in a local SQLite database and are not uploaded to a server.

## Build without Android Studio

1. Create a GitHub repository.
2. Extract the ZIP and upload all items directly into the repository root. Make sure the hidden `.github` folder is included.
3. Open **Actions**. The workflow named **Build Warehouse Count APK** runs after the upload, or can be started with **Run workflow**.
4. Open the successful run and download `WarehouseCount-debug-apk` under **Artifacts**.
5. Extract the downloaded ZIP and install `app-debug.apk` on an Android phone.

## Scan rules

- Location: exactly 8 digits.
- Part Number: letters and digits only, with at least one letter.
- First Part Number scan in a location asks for a quantity.
- Repeated scans of the same Part Number in the same location add 1.
- The same Part Number in another location is a separate record.
- Switching active location never deletes earlier records.

The first build needs internet access to download Android and Gradle dependencies. The installed app works offline.
