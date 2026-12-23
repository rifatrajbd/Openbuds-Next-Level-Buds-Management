<div align="center">

# OpenBuds

**Next-level control for realme Buds on Android.**<br>
Battery, noise control, sound, touch controls and Bluetooth codec, in one Material 3 app.

[![Download OpenBuds](https://img.shields.io/badge/Download-OpenBuds_APK-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/releases/latest/download/OpenBuds.apk)
[![Download Tuned with OpenBuds support](https://img.shields.io/badge/Download-Tuned_for_OpenBuds-4285F4?style=for-the-badge&logo=android&logoColor=white)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/releases/latest/download/Tuned-for-OpenBuds.apk)

[![Release](https://img.shields.io/github/v/release/rifatrajbd/Openbuds-Next-Level-Buds-Management?label=release)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/rifatrajbd/Openbuds-Next-Level-Buds-Management/total?label=downloads)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/releases)
[![Stars](https://img.shields.io/github/stars/rifatrajbd/Openbuds-Next-Level-Buds-Management?style=flat)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/stargazers)
[![Issues](https://img.shields.io/github/issues/rifatrajbd/Openbuds-Next-Level-Buds-Management)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/issues)
[![Last commit](https://img.shields.io/github/last-commit/rifatrajbd/Openbuds-Next-Level-Buds-Management)](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/commits/main)
[![License](https://img.shields.io/github/license/rifatrajbd/Openbuds-Next-Level-Buds-Management)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)

</div>

![Home, connection popup, music quality and setup](docs/screens.webp)

> **Early version.** OpenBuds has been tested with simulated buds and an Android emulator. Testing on real buds is just starting, so please [report what works and what doesn't](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/issues), along with your buds' model.

## Features

- **Connection popup**: a 3D case opens and shows the battery of both buds and the case. Drag to turn it.
- **Noise control**: noise cancelling, transparency and strength, also from a Quick Settings tile.
- **Sound**: equaliser with your own curves, dynamic bass, Golden Sound hearing test, and Hi-Res audio.
- **Music quality**: see the Bluetooth codec in use, switch to LDAC and other codecs, or let the app always pick the best (Android 13 or newer).
- **Fit**: ear tip fit test and noise cancelling calibrated to your ears.
- **Controls**: touch gestures, dual connection, game mode, and find my buds.

OpenBuds only shows what your buds say they support, so the list depends on the model.

## Better with Tuned Music

[Tuned Music](https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince) and OpenBuds work together:

- Tuned shows your buds' battery and codec in the player, and can switch noise control.
- Tuned offers an equaliser measured for your exact buds, when there is one.
- While Tuned plays, OpenBuds turns off game mode. If Tuned's headphone EQ is on, the buds' own preset is set to Balanced so the two don't stack. Your settings come back afterwards.

This needs [Tuned for OpenBuds](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/releases/latest/download/Tuned-for-OpenBuds.apk), which installs over your current Tuned. You can turn it off under **Music quality**.

## Supported buds

| Series | Models |
|---|---|
| Air | Air8 Pro, Air8, Air7 Pro, Air7, Air6 Pro, Air6, Air 5 Pro, Air 5, Air 3S |
| T | T500 Pro, T500, T310, T300, T200, T200x, T200 Lite, T110, T100, T01 |
| N | N1 Pro, N1 |
| Wireless | Wireless 6 ANC, 6, 6 Neo, 5 ANC, 3, 3 Neo |
| Clip | Buds Clip |

Other realme Buds connect too, and the app finds out what they can do. Support for more brands is planned.

## Getting started

1. Download [OpenBuds.apk](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/releases/latest/download/OpenBuds.apk) and open it. Android may ask you to allow installing from your browser.
2. Pair your buds in Android's Bluetooth settings.
3. Close or force-stop realme Link. Only one app can talk to the buds at a time.
4. Open OpenBuds and follow the setup.

Requires Android 8.0 or newer. For the popup over other apps, allow **Display over other apps** when setup asks.

## Build it yourself

You need JDK 17 and Android SDK 35.

```bash
git clone https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management.git
cd Openbuds-Next-Level-Buds-Management
./gradlew :app:assembleDebug        # build
./gradlew :app:testDebugUnitTest    # unit tests
```

Without a `secrets.properties` file that points to a signing key, release builds use your local debug key. A build signed with a different key can't update the published app.

## How it fits together

| Folder | What's there |
|---|---|
| `core` | Models, state and the buds' protocol, free of Android code |
| `bt` | Bluetooth connection, service, codec control and the link to Tuned |
| `three` | The 3D buds: shapes built in code and an OpenGL ES renderer |
| `ui` | Jetpack Compose screens |

To add a brand, implement `BudsProtocol` and list its models in `Catalog`.

## Thanks

What we know about the protocol comes from the people who worked it out first: [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge), QuickBuds, BudsLink, OneBuds, and an earlier, unrelated project also called openbuds. Headphone measurements in Tuned come from [AutoEq](https://github.com/jaakkopasanen/AutoEq).

## Author

Made by **Md Rifat Hossan** · [GitHub](https://github.com/rifatrajbd) · [rifatraj.com](https://rifatraj.com)

## License

The code is under the [MIT License](LICENSE). Product pictures (`product_*.webp`) and the realme name belong to realme and are not covered by it. OpenBuds is an independent project, not made or endorsed by realme.
