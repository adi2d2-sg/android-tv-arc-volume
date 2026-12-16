# ARC Volume for Android TV

The TV woke up, but my Yamaha sometimes stayed in standby. The TV also gave me little feedback about which audio route was active or how loud the receiver was. ARC Volume adds a network wake fallback, a large volume overlay, and separate status messages for HDMI ARC and receiver power.

## How network wake handles missed CEC startup

With Network Standby enabled on my Yamaha RX-V473, the helper can recover when HDMI-CEC leaves the receiver in standby.

1. **Give HDMI-CEC time to work.** The helper waits 20 seconds after the TV wakes or the service starts while the screen is on. The manual power check starts immediately.
2. **Find the same receiver after a DHCP change.** The helper checks the cached IP against the configured UPnP UUID and model. If the address is stale, it uses SSDP on the local network to rediscover the receiver and verifies its identity again.
3. **Read power before sending a command.** If the Yamaha reports **Standby**, send an explicit **On**. If it already reports **On**, stop. A failed identity or power check skips the command.
4. **Check again.** The helper makes up to four checks, pausing five seconds between them, and sends at most three **On** commands. A confirmed response or a sleeping TV ends the attempt. If the checks run out, the overlay reports **Receiver power not confirmed**.

This wake path is specific to the RX-V473. On my Denon AVR-X250BT, the helper can learn the CEC name and display the reported volume. Network wake is disabled for the Denon.

![ARC Volume receiver power notice during earlier Yamaha testing](docs/screenshots/arc-helper-yamaha-development.png)

## Volume and ARC feedback you can read from the sofa

Press the usual volume buttons. The overlay shows a large number and progress bar, then clears after about three seconds. Choose 88, 112, or 144 sp and any corner of the screen.

| What the TV can tell us | How the helper uses it |
| --- | --- |
| Android exposes an HDMI ARC audio output | Shows **ARC connected** or **ARC unavailable** after a route change settles for 1.5 seconds. This describes the TV route. Receiver power is checked separately. |
| The audio system sends a supported CEC volume report | Reads the volume and mute bits. In AVR mode, the number is the reported CEC percentage. The receiver front panel may use a different scale. |
| The CEC reader is unavailable | Falls back to the TV media stream volume and mute after the reading settles. Those values can differ from the receiver state. |
| The TV sends a mute toggle and the resulting state is uncertain | Shows **Mute toggled · Unconfirmed**. |
| The receiver sends a supported CEC name report | Updates the displayed name. A manually configured label is available on firmware that does not expose the report. |

On the TCL BeyondTV2 with a Stage 360 soundbar, the TV reported ARC unavailable while the soundbar was still sending valid CEC volume reports. The helper now displays those readings as **HDMI-CEC volume**. The separate ARC status check still shows the TV's reported audio route. The helper settings screen also lets button labels wrap and scrolls when the controls need more space.

The CEC path depends on how your TV firmware logs HDMI events. During development I verified Yamaha standby recovery and DHCP rediscovery, and confirmed Denon CEC name detection. A full TV off/on cycle with the final Yamaha helper remained unverified.

## Build, install, or adapt it

Install PowerShell 7, JDK 17, Android SDK Platform 34, and Build-Tools 34.0.0. Use Android Platform-Tools for ADB.

~~~powershell
pwsh ./scripts/build.ps1 -AndroidSdkRoot "/path/to/Android/Sdk" -JavaHome "/path/to/jdk-17"
pwsh ./scripts/test.ps1 -JavaHome "/path/to/jdk-17"
~~~

The build writes **build/arc-helper/arc-helper.apk** and stores the development signing key under **.local/**. The checks cover CEC parsing and Yamaha address, response and identity handling.

- [Install, permissions, Yamaha configuration, and rollback](docs/INSTALL.md)
- [Adapt the helper with Codex, Claude Code, Antigravity, or Grok](docs/AI-ASSISTED-SETUP.md)
- [Optional Input Home launcher](https://github.com/adi2d2-sg/android-tv-input-home)
- [MIT licence](LICENSE)
