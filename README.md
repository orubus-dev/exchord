# exchord

**Discord on your terms — the website itself is the endpoint.**

One Android app, two lanes into Discord, zero servers in between. Same
philosophy as [exwa](https://github.com/orubus-dev/exwhatsapp): the client
is yours, the session is yours, nothing rides through somebody's relay.

```
WEB lane → discord.com IS the endpoint: the real web client in a WebView,
           your own login, servers · DMs · voice · everything the browser
           shows, persisted across restarts (cookies + DOM storage)
BOT lane → the developer-portal route: paste your bot token, ride the
           official REST API natively — servers → channels → messages → send
```

No protocol reversing, no self-token extraction, no third party in the
middle. The web lane is you browsing your own Discord inside your own app;
the bot lane is the official API doing exactly what a bot is allowed to do.

## Install

Grab the APK from **Actions → android → exchord-debug** (every push builds
one), or build it yourself:

```bash
gradle assembleDebug
```

Requires Android 7.0+ (minSdk 24). Permissions: INTERNET, plus RECORD_AUDIO
and CAMERA asked only when a web-lane call actually wants them.

## The two lanes

### WEB — discord.com as the endpoint

The full web client (https://discord.com/channels/@me) rides in a WebView:

- **Your login survives** — cookies + DOM storage persist; open the app and
  you are still you. "Wipe session" in the ⋮ menu logs the lane out cleanly.
- **Voice AND video calls work** — the web client asks for the mic or
  camera, the OS dialog asks you, the lane grants exactly what was asked.
- **Uploads work** — the real file picker is wired into the web client's
  attachment flow.
- **Desktop UA toggle** — some Discord surfaces only serve a laptop. Flip
  the ⋮ menu's UA switch and the lane reloads as desktop Chrome.
- External links (not discord.com) hand off to your normal browser.

### BOT — the developer portal, natively

1. Make an app on **discord.com/developers/applications**, add a bot, copy
   the token.
2. exchord → BOT lane → paste → **Save & verify**.
3. Pick a server → pick a `#channel` → read history → send. All over the
   official v10 REST API (`Authorization: Bot …`), proper bot User-Agent,
   rate-limit messages surfaced instead of swallowed.

The token lives in app-private storage only. "Forget token" erases it.

## Scope honesty

- The web lane shows whatever discord.com serves a browser. If Discord
  changes the page, the lane changes with it — that is the deal when the
  website itself is the endpoint.
- The bot lane can only do what a bot can: no reading DMs it is not in, no
  self-token magic. That line is deliberate.
- No telemetry, no analytics, no network call that is not Discord's.

## Repo layout

```
app/src/main/java/com/orubus/exchord/
  MainActivity.kt   shell: lane switcher, network banner, back handling
  WebLane.kt        the web client (cookies, file chooser, mic grant, UA toggle)
  BotLane.kt        native bot UI (token → servers → channels → messages → send)
  BotApi.kt         Discord REST v10 client (zero dependencies)
  Store.kt          app-private persistence + session wipe
```

MIT license. Not affiliated with Discord. Use your own accounts.
