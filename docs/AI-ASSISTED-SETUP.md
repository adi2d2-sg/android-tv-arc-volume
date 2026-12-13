# Adapt ARC Volume with an AI assistant

Open this repository in Codex, Claude Code, Antigravity, Grok, or another assistant. Share your TV model and firmware, receiver model, and HDMI wiring. Use an authorised ADB connection from the assistant's terminal, or review and run its commands yourself.

## 1. Inspect the firmware and adapt the display

> Inspect my TV's current CEC/audio logs and compare their formats with the helper parsers. Configure a truthful receiver label and volume representation. Distinguish ARC availability, power state, mute state and actual audio. The Yamaha wake feature must remain off unless I have a compatible RX-V473 with Network Standby enabled and have verified its unique network identity. Do not send power/input/volume commands to an unverified device.

The helper cannot give an ordinary app unrestricted CEC-control privileges. It observes supported logs and uses the specific Yamaha local network API for its optional wake workaround.

## 2. Test on your hardware

> Change one setting at a time. Before editing, record its current value and how to restore it. For CEC failures, capture a timestamped startup sequence. For audio failure, record the receiver's actual input format/channel count. Do not infer discrete 5.1 from speaker activity or a Netflix badge. Separate hardware capabilities from interoperability tested on my devices.

Build and install with the [install guide](INSTALL.md). Compare volume changes and mute with the receiver display. Test Yamaha wake separately if you have the supported model and enabled that feature. Record which checks you ran on actual hardware.

## 3. Share the result

> Document the TV firmware and receiver you tested, the commands to build and roll back, and any remaining limitations. Review the files before sharing them and keep local addresses, receiver UUIDs, logs, settings backups and signing keys out of commits.
