Fixes for freezing, stuttering and reconnecting. If you use both apps, **update both**.

### Tuned for OpenBuds
- Fixed Tuned freezing, and being closed by Android, when you tapped a button or opened the song info with buds connected.

### OpenBuds 0.3.1
- **Fixed a reconnect loop** after changing music quality: OpenBuds could keep switching the codec each time the buds came back.
- **LDAC now starts on Adaptive** instead of a fixed 990 kbps, which could make music stall. You can still pick Best in Music quality.
- **Buttons respond at once**, and quick taps no longer queue up.
- **Smoother screens**: Bluetooth no longer holds up the app, and the home screen stops redrawing when nothing moves.

These fixes were tested on an emulator with simulated buds, so please [report](https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management/issues) how they work on real ones.

### Install
Download **OpenBuds.apk** and **Tuned-for-OpenBuds.apk** and install them over the old versions. Your settings stay, except that the LDAC quality goes back to Adaptive.

Requires Android 8.0 or newer. Not made or endorsed by realme.
