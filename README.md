# OpenBuds

**Next-level control for realme Buds on Android.** Battery, noise control, sound, touch controls and Bluetooth codec, in one Material 3 app.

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

This needs a Tuned version with OpenBuds support. You can turn it off under **Music quality**.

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

1. Pair your buds in Android's Bluetooth settings.
2. Close or force-stop realme Link. Only one app can talk to the buds at a time.
3. Open OpenBuds and follow the setup.

Requires Android 8.0 or newer. For the popup over other apps, allow **Display over other apps** when setup asks.

## Build it yourself

You need JDK 17 and Android SDK 35.

```bash
git clone https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management.git
cd Openbuds-Next-Level-Buds-Management
./gradlew :app:assembleDebug        # build
./gradlew :app:testDebugUnitTest    # unit tests
```

The release build is signed with your local debug key. Set up your own key before you distribute it.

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
