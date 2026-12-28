# exchord

**Discord on your terms — the website (and its app) is the endpoint.**

One Android app, three lanes into Discord, zero servers in between. Same
philosophy as [exwa](https://github.com/orubus-dev/exwhatsapp): the client
is yours, the session is yours, nothing rides through somebody's relay.

```
CHATS lane → a REAL native client: log in with Discord remote-auth —
             tap "Open Discord", accept in your own Discord app, done.
             The password never touches exchord. Live gateway + REST.
WEB lane   → discord.com IS the endpoint: the real web client in a WebView,
             servers · DMs · voice · everything the browser shows.
BOT lane   → the developer-portal route: your bot token rides the official
             REST API natively.
```

No protocol spaghetti of our own invention, no self-token extraction, no
third party in the middle. The CHATS lane is the same handshake Discord's
own desktop client uses to log you in from a QR — exchord is simply the
phone-side of it, and the approval happens inside your official app.

## Install

Grab the signed APK from **Releases** — every `v*` tag runs the crypto
unit tests, builds the APK, verifies the v1+v2 signature and publishes it
with its changelog section. Direct APK download, no unzipping, updates
install cleanly over the last release. (Actions artifacts still exist as
an unsigned smoke-build.) Build it yourself:

```bash
gradle test assembleRelease    # signed with temp release/ — exchord-0.3.0.apk
```

```bash
gradle test assembleDebug
```

Requires Android 7.0+ (minSdk 24). Permissions: INTERNET, plus RECORD_AUDIO
and CAMERA asked only when a web-lane call actually wants them.

## The CHATS lane — remote-auth login

The flow you already know from other clients, done properly:

1. **exchord connects** to Discord's remote-auth gateway
   (`wss://remote-auth-gateway.discord.gg/?v=2`) and handshakes with an
   RSA-2048 OAEP-SHA256 keypair it generates on the spot.
2. **Tap "Open Discord"** — exchord fires the login deep-link
   (`https://discord.com/ra/<fingerprint>`) straight into your installed
   Discord app: "Do you want to log in to this device?" → **accept**.
   No Discord app on this phone? Scan the QR from any logged-in device.
3. The Discord app **approves**; exchord receives the encrypted user
   hint, then the ticket, exchanges it (`POST /users/@me/remote-auth/login`)
   and decrypts your token — all inside your phone, with keys that never
   left it.
4. The gateway connects, your servers load, chat is live.

Why it doesn't show "Can't find that device!" like other clients:
exchord answers the gateway's heartbeats for the whole session and drops
zombie connections immediately — the approval always lands on a live
handshake.

Protocol verified against the live gateway (`tools/raq-proto.mjs` — the
`hello` op observed live), docs.discord.food's Remote Authentication
reference, and working third-party clients.

## The lanes in short

### CHATS — native client
- servers → `#channels` → message history → composer, live via the
  gateway (`MESSAGE_CREATE` lands as it happens)
- token stays in app-private storage; "log out" wipes it
- paste-a-token mode kept for advanced users (same as other clients)

### WEB — discord.com as the endpoint
- your login survives (cookies + DOM storage persist); "wipe session" in
  the ⋮ menu logs the lane out cleanly
- voice AND video calls work — the page asks, the OS dialog asks you, the
  lane grants exactly what was asked
- uploads via the real file picker; desktop UA toggle for laptop-only
  surfaces; external links hand off to your browser

### BOT — the developer portal, natively
- paste a bot token (discord.com/developers) → verify → servers →
  channels → read history → send, all over official v10 REST
- rate-limit messages surfaced, token stored app-privately, "forget
  token" erases it

## Scope honesty

- The CHATS lane rides the same API the web client uses, with your token,
  at your pace. Discord's ToS frowns on third-party clients — the login
  handshake itself is official and app-approved, but after that you are
  riding the user API like every other client of this kind. Risk is yours;
  exchord adds no automation, no bulk actions, nothing a human finger
  wouldn't do.
- The WEB lane shows whatever discord.com serves a browser.
- The BOT lane can only do what a bot can.
- No telemetry, no analytics, no network call that is not Discord's.

## Repo layout

```
app/src/main/java/com/orubus/exchord/
  MainActivity.kt   shell: three lanes, network banner, back handling
  ChatLane.kt       native client UI: remote-auth login screen + chat
  ExRemoteAuth.kt   the login protocol: RSA handshake, QR/deep-link,
                    heartbeats, ticket → token exchange
  ExGateway.kt      wss gateway: identify, heartbeats, live events
  ExApi.kt          user-token REST (guilds, channels, messages, send)
  ExCrypto.kt       RSA-2048 OAEP-SHA256 + fingerprint + base64url
  WebLane.kt        the web client (cookies, picker, mic/cam grant, UA worm)
  BotLane.kt        native bot UI over the official API
  BotApi.kt         Discord REST v10 client for the bot lane
  Store.kt          app-private persistence + session wipes
tools/
  raq-proto.mjs     protocol proof: crypto self-checks + live gateway probe
  extract-changelog.py  release job: tag → changelog section → release body
  verify-signed-apk.py  release gate: proves v1+v2 signature before publishing
temp release/
  exchord-release.keystore  the release signing key (PKCS12, RSA-2048)
  CREDENTIALS.txt           passwords, alias, fingerprints — the whole identity
CHANGELOG.md       one section per release; the release job posts it verbatim
app/src/test/
  ExCryptoTest.kt   CI crypto self-checks (OAEP roundtrip, fingerprint, b64url)
```

MIT license. Not affiliated with Discord. Use your own account.
