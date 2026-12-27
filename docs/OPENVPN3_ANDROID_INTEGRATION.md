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

Do not copy the OpenVPN for Android application/UI from schwabe/ics-openvpn into this project as a shortcut. Its own developer documentation states that the app is GPL-licensed and that a closed-source custom UI requires a separate paid license. It is not a drop-in Android library. Its Android native build was inspected only as an architectural reference; no GPL application code was copied.

Reference:
- https://github.com/OpenVPN/openvpn3/blob/master/LICENSE.md
- https://github.com/schwabe/ics-openvpn/blob/master/doc/README.txt

## Verified native-build constraints

The pinned OpenVPN 3 revision uses C++20 and its upstream `client/CMakeLists.txt` SWIG target is configured for Python, not Android Java. Its core dependency helper expects standalone Asio, LZ4, fmt, and either OpenSSL or mbedTLS (3.x); the upstream desktop CMake project also adds non-Android test and platform targets. Therefore, simply adding the upstream root CMake project as a Gradle externalNativeBuild target is not a valid Android integration.

The Android build needs a dedicated CMake target that:
- compiles the OpenVPN client implementation (`client/ovpncli.cpp`) with Android-specific definitions;
- builds or links Android-compatible pinned dependency sources (Asio, LZ4, fmt, and an Android TLS library);
- generates Java SWIG bindings or provides a narrow JNI wrapper;
- produces native libraries for `arm64-v8a` and `armeabi-v7a`.

The official `TunBuilderBase` callbacks must be bridged to Android's `VpnService.Builder`. In particular, address, route, DNS, MTU, TUN descriptor ownership, and transport-socket protection must be implemented rather than stubbed.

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

GitHub Actions run #77 for commit `3db6be3eab2e83609b81c0e0fc3e5fbd86da1f7a` completed successfully on 2026-12-27 and uploaded the existing debug APK. That run predates native CMake integration. The first native-build CI attempt (#82) failed during Android SDK setup before Gradle/CMake ran; the workflow was changed to use the SDK tools already present on GitHub-hosted Ubuntu runners. The native CMake build is therefore pending CI verification.

## Repository integration progress

- The official upstream repository is pinned as a Git submodule at
  `app/src/main/cpp/openvpn3`.
- Pinned upstream commit: `ec2e6b347a57d2974f75b36c8483a18a78093979`
  (upstream revision checked on 2026-12-27).
- `.github/workflows/android-apk.yml` checks out recursive submodules and
  runs on this feature branch, so CI receives the exact OpenVPN 3 source tree.

## Native build scaffold (in progress)

- `app/src/main/cpp/CMakeLists.txt` now defines an Android shared-library target that compiles the pinned OpenVPN 3 client source and its data-epoch implementation.
- Asio, fmt, LZ4, and mbedTLS are fetched from pinned upstream commits for the native build.
- Gradle now requests the Android NDK/CMake build for `arm64-v8a` and packages `libpersik_openvpn3.so`.
- `jni_bridge.cpp` and `OpenVpn3Native.kt` provide a small load/version smoke-test entry point. This is not a connection API and is not called by the VPN UI.
- CI checks that the native library is present in the APK. The build has not yet passed in CI; the workflow setup was corrected after the first native CI attempt failed before compilation.

The native client core is not yet connected to an Android `VpnService`. There is
no TunBuilder adapter, no start/stop session API, and no in-app VPN Gate tunnel.
The existing VPN Gate action still exports the profile to another app until
those pieces are implemented and tested. WireGuard remains unchanged.
