# Third-Party Notices

GLWARP incorporates or depends on the following open-source software components.

| Component | Project / Artifact | License |
| --- | --- | --- |
| AmneziaWG Android Tunnel (`:tunnel`) | `org.amnezia.awg` / `amneziawg-android` | Apache License 2.0 |
| AmneziaWG Go backend | `amneziawg-go` (native library bundled with tunnel module) | MIT License |
| WireGuard Go | `wireguard-go` (upstream base of `amneziawg-go`) | MIT License |
| sing-box | `github.com/sagernet/sing-box` (bundled via `libglbox.so` and `tunnel/tools/libglbox/`) | GNU General Public License v3.0 (GPLv3) |
| OkHttp | `com.squareup.okhttp3:okhttp` | Apache License 2.0 |
| Kotlin & kotlinx.coroutines | `org.jetbrains.kotlin`, `org.jetbrains.kotlinx:kotlinx-coroutines-android` | Apache License 2.0 |
| AndroidX Core / Lifecycle / Activity / Annotation / Collection | `androidx.*` | Apache License 2.0 |
| Jetpack Compose & Material 3 | `androidx.compose.*` | Apache License 2.0 |
| JUnit (tests only) | `junit:junit` | Eclipse Public License 1.0 |
| JSON-java (tests only) | `org.json:json` | Public Domain / JSON License |

## Clean-Room Implementations in GLWARP

The following modules in `com.glwarp.app` are implemented from scratch based solely on public specifications (RFCs and Android API documentation):

- `TlsSplitSocketFactory` — TLS Handshake `ClientHello` SNI record splitting (RFC 5246 / RFC 8446).
- `ProtocolMaskGenerator` — STUN Binding Request with `MESSAGE-INTEGRITY` (HMAC-SHA1) and `FINGERPRINT` (CRC-32) (RFC 5389 / RFC 8445), DNS queries with EDNS0 OPT (RFC 1035 / RFC 6891), and dynamic SIP `OPTIONS` requests (RFC 3261).
- `BackgroundWorkHelper` & `GlwarpBootReceiver` — Android battery optimization and OEM autostart integration via documented Android SDK APIs.
