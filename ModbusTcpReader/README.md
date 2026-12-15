# Modbus TCP Reader V1.0

Android native Kotlin starter project.

## Fixed Modbus settings
- TCP port: 502
- Function code: FC03 (Read Holding Registers)
- Start address: 0
- Quantity: 3 registers
- Slave ID: default 1 (editable)
- Polling: 1 second (optional)

## Build
1. Install Android Studio (JDK 17 recommended).
2. Open this folder as an existing Android Studio project.
3. Allow Gradle sync to download Android Gradle Plugin 8.7.3 and Kotlin plugin 2.0.21.
4. Connect an Android phone with USB debugging enabled, or create an emulator.
5. Run the `app` configuration.

## Network notes
- The phone must have IP reachability to the Modbus TCP device (same LAN/Wi-Fi or routed network).
- The device must accept TCP connections on port 502.
- Android requires the INTERNET permission, included in the manifest.
- Register values are displayed as unsigned 16-bit decimal integers (0–65535).
- Address 0 means protocol register offset 0. Some device manuals label this as 40001; follow the device's addressing convention.

## Implementation
The app uses a TCP socket and builds/parses Modbus TCP MBAP/PDU frames directly; no external Modbus library is required.

## Build APK through GitHub Actions (without local Android Studio)
1. Create a GitHub repository and upload this project folder.
2. Push the files to the `main` or `master` branch.
3. Open the repository's **Actions** tab.
4. Run **Build Android APK** (or wait for the push-triggered build).
5. Download the `ModbusTcpReader-debug-apk` artifact from the completed workflow run and extract `app-debug.apk`.

The APK is a debug-signed build for testing and internal installation, not a Play Store release.
