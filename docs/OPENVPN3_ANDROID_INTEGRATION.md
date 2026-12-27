# OpenVPN 3 Android integration

## Current state (verified 2026-12-27)

The app currently has a WireGuard backend (`GoBackend`) for the paid/private WireGuard profile. VPN Gate discovery is implemented in `VpnGateRepository`, but selecting a VPN Gate server calls `MainActivity.exportVpnGateProfile()`, writes an `.ovpn` file, and launches Android's `ACTION_SEND` chooser. There is no OpenVPN tunnel engine or OpenVPN `VpnService` in this repository yet.

The `VpnGateVpnService.kt` file referenced in an earlier implementation plan does not exist in this branch.

## Chosen direction

Use the official OpenVPN 3 core as the in-process OpenVPN engine, with a small JNI bridge and an Android `VpnService` implementation owned by Persik VPN. Do not treat the profile export/chooser flow as a VPN connection.

Official upstream:
- https://github.com/OpenVPN/openvpn3
- https://github.com/OpenVPN/openvpn3/blob/master/client/ovpncli.hpp
- https://github.com/OpenVPN/openvpn3/blob/master/openvpn/tun/builder/base.hpp
- https://github.com/OpenVPN/openvpn3/blob/master/doc/developer_guide.md

## Licensing gate

OpenVPN 3 is offered under MPL-2.0 or AGPL-3.0-only (with the stated OpenSSL exception). Select and document the applicable license before vendoring or linking the core, retain upstream notices, and publish modifications to covered files as required by the selected license.

Do not copy the OpenVPN for Android application/UI from schwabe/ics-openvpn into this project as a shortcut. Its own developer documentation states that the app is GPL-licensed and that a closed-source custom UI requires a separate paid license. It is not a drop-in Android library.

Reference:
- https://github.com/OpenVPN/openvpn3/blob/master/LICENSE.md
- https://github.com/schwabe/ics-openvpn/blob/master/doc/README.txt

## Required implementation stages

1. Pin an official OpenVPN 3 revision and vendor it as a traceable upstream source/submodule, including required dependency revisions and license notices.
2. Build the core with Android NDK/CMake for `arm64-v8a` and `armeabi-v7a`; generate SWIG/JNI bindings or a narrow JNI wrapper around `ClientAPI::OpenVPNClient`.
3. Implement an Android `VpnService` and a C++ `TunBuilderBase` adapter. The adapter must translate addresses, routes, DNS, MTU, and the TUN file descriptor to/from Android's `VpnService.Builder`.
4. Run the OpenVPN client on a worker thread; provide thread-safe start/stop, connection events, logs, and bounded connection timeouts.
5. Connect VPN Gate profiles directly to this in-process engine. Normalize/validate profiles and reject unsupported directives clearly; do not export them to another app.
6. Implement failover across a small number of candidate relays, with cancellation and per-server result reporting.
7. Add tests for profile parsing, route/DNS setup, stop/reconnect, timeout, and both Android ABIs. Only then enable the in-app VPN Gate Connect action.

## Important safety requirements

- Never report "connected" merely because the native client started; report connected only after the core confirms connection and the Android TUN interface is established.
- On failure, stop the native session and close the TUN descriptor; do not leave a half-created VPN active.
- Protect the transport socket from VPN routing and handle network changes.
- Avoid logging private keys, certificates, credentials, or full profiles.
- Do not silently downgrade TLS/security settings to make public relays connect.
- Keep the existing WireGuard path separate; VPN Gate OpenVPN must not replace or corrupt the paid WireGuard profile.

## Build status

This document records the verified architecture and implementation requirements only. It does not claim that OpenVPN 3 is integrated, that an APK has been built, or that VPN Gate currently connects inside the app.

## Repository integration progress

- The official upstream repository is now pinned as a Git submodule at
  `app/src/main/cpp/openvpn3`.
- Pinned upstream commit: `ec2e6b347a57d2974f75b36c8483a18a78093979`
  (upstream master as checked on 2026-12-27).
- `.github/workflows/android-apk.yml` now checks out recursive submodules and
  runs on this feature branch, so CI receives the exact OpenVPN 3 source tree.

This is source acquisition only. The Android app still does not call OpenVPN 3:
there is not yet a SWIG/JNI binding, Android TunBuilder adapter, OpenVPN
VpnService, or working native build. The existing VPN Gate action still exports
the profile to another app until those pieces are implemented and tested.
