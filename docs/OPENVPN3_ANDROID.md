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
