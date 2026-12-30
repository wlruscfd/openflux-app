# OpenFlux Android

[Русский](README.md) | **English**

Android client for [OpenFlux](https://github.com/wlruscfd/openflux-server) written in Kotlin and Jetpack Compose (`minSdk 26`, `targetSdk 35`, bundling the Go core in `openflux.aar`). Connects to your own [openflux-server](https://github.com/wlruscfd/openflux-server) or [openflux-relay](https://github.com/wlruscfd/openflux-relay) exit node; VPS setup is automated via [openflux-deploy](https://github.com/wlruscfd/openflux-deploy).

## Features

- **Two tunnel modes:** system-wide Android VPN (`OpenFluxVpnService`, plus Quick Settings `OpenFluxTileService`) or a local SOCKS5 proxy (`127.0.0.1:1080` by default, configurable port).
- **Split tunneling:** per-app (`OFF`/`EXCLUDE`/`INCLUDE`) and per-domain/site (`SiteSplitTunnelScreen`).
- **Profiles and links:** control-plane keys and manual transport profiles, latency-aware balancer (`ProfileBalancer`), `openflux://import?data=...` import/export with QR scanner, and optional token-keyed E2E encryption.
- **Transports:** defaults to `dion` (`dion_guests` 1–4 lanes); supports `mailru`, `mts`, `telemost`, `ktalk`, `cupsonline`, `avito`, `bitrix`, `pruffme`, `ok`, `script`, plus dynamic signed JS packages fetched from [openflux-transports](https://github.com/wlruscfd/openflux-transports) (`catalog.json`). Obsolete types (`yandex`, `vyandex`/`volga`, `yandex_multistream`, `boards`, `oneme`/`max`, `direct`) are rejected on import and connect.
- **VPS deploy and captcha UX:** built-in SSH Deploy tab (drives `openflux-deploy` `install.sh`), WebView captcha / OK login helpers, and exit cookie upload (`CookiePushClient`).

## Quick start and build

Requires Android SDK 35, JDK 17, and `app/app/libs/openflux.aar` (pre-placed for app builds or rebuilt from `server/bridge/`):

```bash
# 1. Optional: rebuild openflux.aar from ../server after changing Go code
(cd ../server && bash build_android_aar.sh ../app/app/libs)

# 2. Build debug APK (app/app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug
```

From the OpenFlux workspace root, reproducible AAR builds use `./tools/Build-Component.ps1 -Component aar -Source server`. `./gradlew :app:assembleRelease` uses a git-ignored `keystore/keystore.properties` if present.

## Verification

```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest
```

The bundled `app/app/src/main/assets/transports/dion.flux` asset is also checked from [openflux-transports](https://github.com/wlruscfd/openflux-transports): `python tools/check.py --app ../app`.

## Layout

| Path | Purpose |
| --- | --- |
| `app/src/main/java/org/openflux/app/data/` | Profile models (`Profile`, `ProfileDeepLink`), DataStore settings, balancer, transport updater |
| `app/src/main/java/org/openflux/app/vpn/` | VPN/SOCKS5 services, connection state machine, health checker, Go bridge callbacks |
| `app/src/main/java/org/openflux/app/ui/` | Jetpack Compose screens (Home, Logs, Profiles/QR, SSH Deploy, Settings/Split-tunnel) |
| `app/src/main/java/org/openflux/app/deploy/` | Client-side SSH VPS deployment orchestrator |
| `app/src/main/assets/transports/` | Bundled signed `dion.flux` package and trusted signing pubkey |
| `app/libs/` | Compiled `openflux.aar` Go bridge library |

## Limitations

- **IPv4-only VPN gateway:** `server/gateway` enables IPv4 TCP/UDP + local DNS interception; IPv6 packets are intentionally dropped (fail-closed) so nothing leaks around the tunnel.
- **Release ABI filter:** `app/build.gradle.kts` sets `ndk.abiFilters` to `arm64-v8a` only.
- **No public exit nodes:** you must operate your own `openflux-server` / `openflux-relay` node or compatible room/document endpoint.

## License and credits

GNU General Public License v3.0 or later ([LICENSE](LICENSE), [COPYRIGHT](COPYRIGHT), [NOTICE](NOTICE)). Repository: [wlruscfd/openflux-app](https://github.com/wlruscfd/openflux-app); inspired by [damnurmum/OpenFlux-Android](https://github.com/damnurmum/OpenFlux-Android) and built on [p1neappleXpress/OpenFlux](https://github.com/p1neappleXpress/OpenFlux).
