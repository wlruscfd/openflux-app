# OpenFlux Android app

**English** | [Русский](README.ru.md)

For DION or Kontur.Talk, update the node and app together. Choose the transport when creating a key or a manual profile and paste a guest-enabled event or room link. Use a dedicated room. DION requires a WebRTC DataChannel. Chat carries signaling only. With dynamic transports enabled, the app installs the bundled signed DION module once. Disable it for native Go. Add a trusted update index and its public key for independent updates. Neither transport supports optional OpenFlux E2E.

A fork of [p1neappleXpress/OpenFlux](https://github.com/p1neappleXpress/OpenFlux). A standalone
Android client with multiple switchable profiles, built on top of the same Go core
(`transport`, `tunnel`) as the desktop client/exit-node — via [`gomobile bind`](https://pkg.go.dev/golang.org/x/mobile/cmd/gomobile)
instead of shelling out to the CLI binary. See [openflux-server](https://github.com/wlruscfd/openflux-server)'s
`bridge/` (the gomobile entry point) and `gateway/` (turns the Android `VpnService` TUN file
descriptor into TCP connections dialed through the tunnel — the system-wide-capture counterpart to
that repo's `socks5/` on desktop).

## One-time setup

You need an Android SDK + NDK (NDK version 27.x; see
[openflux-server](https://github.com/wlruscfd/openflux-server)'s README for the exact version).

```bash
export ANDROID_HOME="/path/to/your/Android/sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/<version>"
```

## Build

From the Android repository root, set the path to the Go repository. In the shared workspace use `../server`. The script builds `bridge/` into `app/libs/openflux.aar`.

```bash
SERVER_DIR=../server
LIBS_DIR="$PWD/app/libs"
(cd "$SERVER_DIR" && bash build_android_aar.sh "$LIBS_DIR") && ./gradlew :app:assembleDebug
```

The debug APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

## What's not supported yet

- Removed transports: Yandex Docs, Volga, Yandex Boards, MAX/"oneme", Yandex Docs multi-stream
  and Direct are no longer built in. Old profiles that still reference them open with a legacy
  warning and cannot connect until a supported transport is selected.
- Generic UDP/QUIC passthrough — only TCP and DNS-over-TCP (for UDP/53) are relayed. Most
  software still works because it falls back to TCP, but HTTP/3 and UDP-only apps/games won't
  connect over the tunnel yet.
- IPv6 data path — IPv6 traffic is routed into the tunnel (so it doesn't leak outside it) but is
  then simply dropped rather than relayed.

## Connection modes

The Home screen offers two ways to route traffic through the active profile:

- **VPN (default)** — `OpenFluxVpnService` captures the whole device via Android's `VpnService`,
  same as before. Needs the system VPN consent prompt once.
- **Local SOCKS5 proxy** — `OpenFluxSocks5Service` runs a plain TCP CONNECT SOCKS5 proxy (no auth)
  on `127.0.0.1` (port configurable in Settings, default 1080) through the same transport, with no
  VpnService/TUN/consent prompt at all - only whatever app you explicitly point at that address is
  routed through it, everything else on the device keeps its normal route. The counterpart to the
  desktop client's `--socks5` mode - see [openflux-server](https://github.com/wlruscfd/openflux-server)'s
  `socks5/` package. A SOCKS5 CONNECT target's hostname is resolved by the device's normal DNS
  resolver before the connection reaches the tunnel - only the resulting IP traffic is tunneled, not
  the DNS lookup itself. Mutually exclusive with VPN mode: starting one while the other is active
  fails outright.

## Split tunneling

Both kinds are configured globally (Settings) and apply to every profile:

- **Per-app** — the system VPN filters whole apps (Android's `VpnService` per-app routing).
- **Per-site** — the gateway routes by website instead: exclude a domain from the tunnel, or tunnel
  only the listed domains. Sites are identified by their TLS SNI, with the gateway's DNS cache
  covering SNI-less connections.

## Profiles

Each profile is either:
- **Access key** — a [controlplane](https://github.com/wlruscfd/openflux-server/tree/main/controlplane)
  base URL + key token. The app resolves this to a document or room URL and transport via
  `POST /v1/resolve` (through `mobile.Mobile.resolveKey`) each time it connects, so the actual doc
  URL is never stored on-device.
- **Manual** — a raw document or room URL for a supported transport, for testing against your own
  exit node the way the desktop CLI's `--url` flag works. New profiles default to DION; choose
  another supported transport in the editor.

Only one profile can be connected at a time (matches how a device has one active VPN connection).
Secrets (key token / doc URL) are stored in `EncryptedSharedPreferences`, backed by the Android
Keystore — never in the plain Room database alongside the rest of a profile's settings.

## Importing a profile from a link

`ProfileDeepLink.kt` implements `openflux://import?data=<base64url-json>` — tapping such a link
(from a browser, another app, or a QR code that encodes it) opens the app straight to the profile
editor, pre-filled from the link, for the user to review and save. Nothing is saved or connected
automatically, since the link is BROWSABLE and could come from an untrusted source. The JSON
payload (before base64url-encoding, no padding):

```json
{
  "name": "My profile",
  "mode": "key",
  "control_url": "https://control.example.com",
  "key_token": "key_...",
  "transport": "dion",
  "doc_url": "",
  "mtu": 1400,
  "dns_upstream": "77.88.8.8",
  "auto_reconnect": true
}
```

`transport` only matters when `mode` is `"manual"` - see `ManualTransport` in `data/Profile.kt`.
Supported wire names are `dion`, `ktalk`, `telemost`, `mailru`, `mts`, `cupsonline`, `avito`,
`bitrix`, `pruffme`, `ok`, `script`, plus custom catalog ids; links that still name a removed
transport (`yandex`, `volga`, `boards`, `max`, `oneme`, `direct`, `yandex_multistream`) are
rejected on import, other catalog ids are treated as dynamic transports, and an empty or invalid
name falls back to `dion`. A `"key"`-mode profile's transport comes from controlplane itself, not
the link.

`ProfileDeepLink.buildUri(profile)` builds the matching URI from a `Profile`, for whatever
generates these links (e.g. the controlplane admin panel or the ingest API's response).

## Contributors

- [FLAT447](https://github.com/FLAT447) — fixed split tunneling only listing system apps
  ([#1](https://github.com/wlruscfd/openflux-app/pull/1)); added Material You dynamic color and
  reworked the home screen UI ([#2](https://github.com/wlruscfd/openflux-app/pull/2)).
