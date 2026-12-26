# OpenVPN 3 Android integration — implementation notes

## Goal
Run VPN Gate OpenVPN profiles inside Persik VPN. Do not export profiles to another app. Keep the existing WireGuard backend and Aéza server unchanged.

## Upstream engine
- Upstream: https://github.com/OpenVPN/openvpn3
- Client API: `client/ovpncli.hpp`
- Android/iOS tunnel abstraction: `openvpn/tun/builder/base.hpp` (`TunBuilderBase`)
- Upstream client wrapper: `client/ovpncli.i` (SWIG interface)
- The OpenVPN 3 core is a C++ library, not an Android AAR. The Android layer must provide JNI bindings and implement the tunnel callbacks.

## Required Android bridge
1. Add an Android `VpnService` dedicated to OpenVPN. It must not reuse WireGuard's `GoBackend.VpnService`.
2. Ask for consent with `VpnService.prepare()` before starting the service.
3. Implement native `TunBuilderBase` callbacks for interface creation, IPv4/IPv6 addresses, routes, DNS, MTU, establish/release.
4. For each tunnel socket supplied by the core, call Android `VpnService.protect(fd)` to prevent routing the transport socket back into the tunnel.
5. Transfer the established TUN descriptor to native code with explicit ownership rules; close it on disconnect/revoke.
6. Expose a small Kotlin API: start(profile), stop(), state/log callbacks. Keep the core off the UI thread.
7. Validate inline certificates/keys and reject unsupported external file references. Never log private keys or credentials.

## Native build
- Android NDK + CMake; build one shared library per ABI (arm64-v8a initially, then armeabi-v7a/x86_64 as required).
- Build/link OpenVPN 3 core and its pinned dependencies for each ABI. Generate JNI/SWIG bindings against the same pinned upstream revision.
- CI must fail if any ABI fails to compile or the native library is absent from the APK.

## Licensing / supply chain
Use the official OpenVPN 3 upstream source under its applicable MPL-2.0 option where available (verify the exact checked-out LICENSE.md and all dependency licenses at the pinned revision). Preserve copyright/license notices and publish modifications to MPL-covered files as required. Do not copy AGPL-only Android client implementations into this app.

## Acceptance tests before enabling the UI
- Build all configured ABIs and verify `libpersik_openvpn3.so` is packaged.
- Connect to a controlled test OpenVPN server; verify handshake, DNS, IPv4/IPv6 routes, traffic, disconnect, revoke, and reconnect.
- Verify WireGuard still connects and disconnects unchanged.
- Verify no profile is sent to another application.
- Only then wire the VPN Gate server picker to the in-app engine.

## Current status
The app currently only downloads/parses VPN Gate profiles. Its active connection path is WireGuard-only. Profile export to an external OpenVPN app is an interim path and is not an in-app OpenVPN engine.

## Build investigation (pinned revision)

The upstream CMake project is not directly suitable as an Android app subdirectory:
- The root project adds desktop CLI, server, unit-test and OS-agent targets.
- The upstream dependency helper selects desktop dependency paths and uses pkg-config.
- The core requires C++20 and the upstream client API is a class library; the Android-facing tunnel must be supplied by this app.
- The documented API flow is to evaluate a profile, configure a client, then run `OpenVPNClient::connect()` on a worker thread. `connect()` blocks until the session ends.
- `TunBuilderBase` is the intended OS tunnel abstraction. Its callbacks must map to Android's `VpnService.Builder`; Android additionally requires the app to protect the OpenVPN transport socket.

Therefore the next implementation must use an app-owned Android CMake target that compiles only the required core sources and pinned dependencies for each ABI. It must not call `add_subdirectory(openvpn3)` on the upstream root CMake file or attempt to link a desktop CLI binary into the APK.

## Android runtime requirements

- The VPN service must be declared with `android.permission.BIND_VPN_SERVICE` and the `android.net.VpnService` intent filter.
- Request user consent through `VpnService.prepare()`.
- Build the TUN interface from the OpenVPN core's address, route, DNS and MTU callbacks.
- Call `VpnService.protect(socketFd)` for the core's underlying network socket.
- Keep the OpenVPN connection worker and JNI callbacks off the Compose/UI thread.
- Stop and release native resources on explicit disconnect, service revoke, and process shutdown.

These requirements follow the official OpenVPN 3 developer guide and Android VPN service documentation. They are implementation requirements, not evidence that the app currently supports in-app OpenVPN.

## Current verified build state

The GitHub Actions run verifies the pinned submodule and builds the existing Android app successfully. It does **not** yet compile OpenVPN 3 C++, package a native library, or provide an OpenVPN connection service. The APK must not be described as containing a working in-app OpenVPN engine until native ABI build and device connection tests pass.


## NDK toolchain preflight added

CI now installs Android NDK r27.2 and CMake 3.22.1, then compiles a tiny JNI/C++20 syntax probe for `arm64-v8a` at Android API 26. This validates the Android compiler, sysroot and JNI headers before attempting the OpenVPN core build.

This is deliberately a **toolchain preflight only**: it does not compile OpenVPN 3 or package an OpenVPN shared library. The next native stage must add and build the pinned core plus its required dependencies, then implement the real `OpenVPNClient`/ `TunBuilderBase` JNI bridge.


## SWIG binding generation check added

CI now installs SWIG and runs the pinned upstream `client/ovpncli.i` interface through SWIG's Java/C++ generator. The generated wrapper and Java proxy files are checked in the build workspace. This validates generation against the exact pinned headers; it does not yet compile/link the generated wrapper or provide a runtime connection. The generated sources are kept out of the app source tree until the JNI/tunnel adapter and native dependency build are implemented together.
