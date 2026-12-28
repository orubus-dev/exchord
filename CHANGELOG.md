# exchord — changelog

One section per release, newest first. The release workflow reads the
section for the pushed tag and posts it as the GitHub Release body —
so every release ships with its changelog, no exceptions.

## v0.3.0 — "Monochrome" (2026-12-28)

First SIGNED release — everything before this shipped as unsigned CI
debug artifacts, which is exactly what produces the installer error
"App not installed as package appears to be invalid."

### New
- The CHATS native client ships for real: remote-auth login (tap Open
  Discord → accept in your own Discord app → the token arrives
  encrypted — the password never touches exchord), live gateway,
  servers → channels → messages, composer. Built in v0.2.0 but never
  tag-released until now.
- New launcher icon: the monochrome Clyde (white on black, from the
  owner's own artwork) — legacy, adaptive, round, and Android 13
  themed/monochrome variants.
- Signed-release pipeline: tag `vX.Y.Z` → crypto unit tests → signed
  APK (v1 + v2 schemes) → GitHub Release with the changelog section
  and the APK as a direct download.
- `temp release/` — the signing keystore, passwords, alias, cert
  fingerprints and a base64 backup in one folder that lives in the
  repo, so the app's identity can never get lost.

### Fixed
- Install failure "App not installed as package appears to be
  invalid": releases are now real signed APKs downloaded directly from
  the Release page. The old trap was the Actions artifact ZIP (a
  renamed zip is not an APK, and unsigned builds produce the same
  error) — both are gone.
- Crash hardening: OkHttp does NOT catch exceptions thrown from
  `WebSocketListener.onMessage` — any malformed gateway or remote-auth
  frame (empty payload, bad decrypt, unknown shape) could kill the
  whole process. Every frame is now guarded; protocol errors degrade
  to a status note, never a crash.
- Gateway reconnect can no longer double-fire (two sockets racing);
  heartbeat ack counters and lifecycle flags are properly volatile.

### Changed
- versionCode 2 → 3, versionName 0.2.0 → 0.3.0.

## v0.2.0 — "the native client" (never tag-released — folded into v0.3.0)

- ExRemoteAuth: Discord remote-auth v2 over
  wss://remote-auth-gateway.discord.gg/?v=2 — RSA-2048 init,
  nonce_proof, pending_ticket, pending_login, ticket→token exchange
  trying both endpoint spellings in the wild.
- ExCrypto: RSA-OAEP-SHA256 with MGF1-SHA256 pinned explicitly (some
  JCE providers silently pair MGF1-SHA1, which fails the handshake);
  hand-rolled pure-Kotlin base64 so JVM unit tests run headless.
- ExGateway: gateway v10 IDENTIFY (GUILDS | GUILD_MESSAGES |
  MESSAGE_CONTENT), heartbeats, zombie guard, backoff reconnects.
- ExApi + ChatLane: REST history/sends, QR + deep-link login UI,
  token-paste fallback.
- Crypto unit tests run in CI before every build.

## v0.1.0 — "the website is the endpoint" (never tag-released — folded into v0.3.0)

- Three lanes: CHATS · WEB · BOT.
- WEB lane: discord.com in a WebView — desktop UA, session
  persistence, mic/camera runtime-permission bridging for calls, file
  chooser.
- BOT lane: official REST v10 under a bot token, rate-limit surfacing.
- Offline banner, session wipe, per-lane navigation.
