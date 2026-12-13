# Install and configure ARC Volume

Replace the placeholders with your TV's details and use an authorised ADB connection.

## Install and open the helper

```text
adb -s <TV_IP>:<ADB_PORT> install -r build/arc-helper/arc-helper.apk
adb -s <TV_IP>:<ADB_PORT> shell am start -n local.arcvolume/.MainActivity
```

Allow **Display over other apps** through the TV's permission screen. CEC log reading requires a separate ADB grant:

```text
adb -s <TV_IP>:<ADB_PORT> shell pm grant local.arcvolume android.permission.READ_LOGS
```

READ_LOGS is broader than the specific HDMI tags used by this prototype. Review the source before granting it. Without it, the helper uses a TV-volume fallback, which may not match the receiver.

Optional Denon-style display configuration (no network wake):

```text
adb -s <TV_IP>:<ADB_PORT> shell am start -n local.arcvolume/.MainActivity --es soundbar_name AVR-X250BT --ez yamaha_wake_enabled false --ez cec_percent true
```

An incoming supported CEC name report can replace the saved name. A true percentage is not the same as the Denon's native 0–98 scale or dB display.

## Optional Yamaha RX-V473 wake

Only for the supported Yamaha: connect Ethernet, enable Network Standby, and obtain the UPnP UUID from that receiver's description. Confirm model and identity first. Never reuse another user's UUID.

```text
adb -s <TV_IP>:<ADB_PORT> shell am start -n local.arcvolume/.MainActivity --es soundbar_name RX-V473 --es yamaha_host <CURRENT_PRIVATE_IP> --es yamaha_identity <VERIFIED_UPNP_UUID> --ez yamaha_wake_enabled true
```

The address is a cache; the helper verifies it and rediscovers the configured UUID if needed. Wake checks are triggered by TV wake/service startup, not by independently proving that an external box has finished booting.

## Disable or remove the helper

Use **Disable helper & auto start** to stop the overlay, or use the Yamaha control to disable wake only. To remove CEC log access or remove the app, use the corresponding command below. Uninstalling erases the app's settings.

~~~text
adb -s <TV_IP>:<ADB_PORT> shell pm revoke local.arcvolume android.permission.READ_LOGS
adb -s <TV_IP>:<ADB_PORT> uninstall local.arcvolume
~~~
