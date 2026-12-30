<p align="center">
  <img src="macos/Resources/icon.png" width="128" alt="Agent Usage Bar Orbit Meter app icon">
</p>

# Agent Usage Bar

Keep Claude, OpenAI/Codex, Grok Build, Antigravity, ElevenLabs, and Venice AI usage visible from one small macOS menu-bar app.

Now it's just a glimpse away — always sitting at the top of your screen.

The Orbit Meter app icon mirrors the paired usage windows shown in the popover.

<p align="center">
  <img src="macos/Resources/usage-demo--claude.png" width="32%" align="top" alt="Claude usage demo">
  <img src="macos/Resources/usage-demo--codex.png" width="32%" align="top" alt="OpenAI Codex usage demo">
  <img src="macos/Resources/usage-demo--antigravity.png" width="32%" align="top" alt="Antigravity usage demo">
</p>

## MacOS Widgets

<p align="center">
  <img src="docs/images/desktop-widgets-preview.png" width="100%" alt="Agent Usage Bar macOS desktop widget layouts">
</p>

![macOS 14+](https://img.shields.io/badge/macOS-14%2B-blue)
![Swift 5.9](https://img.shields.io/badge/Swift-5.9-orange)
![License](https://img.shields.io/badge/license-BSD--2--Clause-green)

## What it does

A tiny macOS menu bar app that shows your AI subscription usage at a glance. Click it for the full picture:

- Menu bar icon with a mini dual-bar showing 5-hour and 7-day utilization
- Claude 5-hour, 7-day, extra usage, and dynamic per-model limits such as Fable
- OpenAI/Codex usage windows, reset timers, and available reset-credit announcements
- Grok Build weekly limit and Google Antigravity 5-hour and 7-day limits, read from [T3 Code](https://t3.codes)
- ElevenLabs credit balance, plan details, and next billing reset
- Venice AI balance in dollars, plus this month's spend with an Admin key
- Four native macOS desktop widgets for provider details, snapshots, and grids
- Extra usage tracking with USD currency display
- Usage history chart — see how your usage evolves over time (1h / 6h / 1d / 7d / 30d)
- Hover over the chart to see exact values at any point
- Configurable polling interval (5m / 15m / 30m / 1h)
- Built-in update checks via Sparkle
- Claude OAuth via browser; local credential configuration for OpenAI, ElevenLabs, and Venice
- Authenticated local-device pairing and selective encrypted sync from macOS to Android
- Minimal dependencies — SwiftUI, Swift Charts, Foundation, and Sparkle for updates

## Install

### Download

1. Download `AgentUsageBar.dmg` from the [latest release](https://github.com/dougiefresh49/agent-usage-bar/releases/latest)
2. Open the disk image and drag `AgentUsageBar.app` into `Applications`
3. Launch the app from `/Applications`

#### "Apple could not verify…" (Gatekeeper)

Release builds are ad-hoc signed, not notarized, so macOS 15+ blocks apps
downloaded through a browser with a "Move to Trash / Done" dialog. Two ways
around it, no Settings trip required:

- **Strip the quarantine flag** after a browser download:

  ```sh
  xattr -dr com.apple.quarantine /Applications/AgentUsageBar.app
  ```

- **Or download via the CLI instead** — `gh`/`curl` never apply the quarantine
  flag, so the dialog never appears:

  ```sh
  gh release download --repo dougiefresh49/agent-usage-bar \
    --pattern AgentUsageBar.zip -O /tmp/AgentUsageBar.zip --clobber
  ditto -xk /tmp/AgentUsageBar.zip /Applications/
  ```

Gatekeeper only checks the quarantine attribute browsers set on download;
apps built locally or updated in-place by Sparkle never have it, so this is a
first-install-only concern.

### Build from source

Requires Xcode 15+ / Swift 5.9+ and macOS 14 (Sonoma) or later.

```sh
git clone https://github.com/dougiefresh49/agent-usage-bar.git
cd agent-usage-bar
make app            # build .app bundle
make dmg            # build drag-to-Applications disk image
make install        # copy to /Applications
```

## Usage

1. Launch the app — a menu bar icon appears
2. Click the icon → **Sign in with Claude** → authorize in your browser
3. Paste the code back into the app
4. The icon updates automatically (default: every 30 minutes)
5. Release builds show **Check for Updates…** in the popover so you can pull newer versions without re-downloading manually

### Connect OpenAI, ElevenLabs, and Venice

Open **Settings…** from the popover:

- **OpenAI / Codex:** paste the bearer token from the `Authorization` header of the
  ChatGPT `backend-api/wham/usage` request.
- **ElevenLabs:** paste an API key that can access the user subscription endpoint.
- **Venice AI:** paste an API key from [venice.ai/settings/api](https://venice.ai/settings/api).
  Which key you use decides what you see:

  | Key | Balance | Spent this month |
  | --- | --- | --- |
  | Inference | Yes | "Needs Admin key" |
  | Admin | Yes | Yes |

  The balance is your plan credits plus your USD balance. DIEM is listed separately
  if you have any. The month runs on UTC. An Admin key has full access to
  Venice's API and can create more keys, so use one only if you want the spend figure.

The OpenAI endpoint uses a browser session. An OpenAI platform API key does not
expose the subscription limits shown on the account dashboard. Tokens are saved
only to the local credentials file with `0600` permissions. For development,
`OPENAI_SESSION_TOKEN`, `ELEVENLABS_API_KEY`, and `VENICE_API_KEY` environment
variables are also supported.

### Grok Build and Antigravity

There is nothing to connect. If you use T3 Code on this Mac with either provider
signed in, the app reads the usage T3 Code saves in `~/.t3/caches/`. Those numbers
only change while T3 Code is running, so each card says how long ago T3 Code
checked. If T3 Code has saved nothing for a provider, its card is hidden. If the
saved file has no usage in it, the card reads "Unknown".

Click the icon anytime to see:

- 5-hour and 7-day usage with progress bars and reset timers
- Per-model breakdown (Opus / Sonnet) when available
- Extra usage credits and limits
- Usage history chart with adjustable time range and hover details

### Desktop widgets

Install Agent Usage Bar in `/Applications` and launch it once, then right-click
the desktop and choose **Edit Widgets**. Search for **Agent Usage Bar** to add:

- **Provider Details** — the preferred provider's detail visualization plus
  additional stats, without the usage-history chart
- **Provider Snapshot** — a small widget with only the top two provider stats
- **Provider Detail Grid** — a large grid of every provider in the selected
  detail visualization
- **Usage Overview** — the compact provider overview from the menu

The **Preferred Provider** and **Provider Details** choices in Settings control
the single-provider widgets and visualization style. Widgets update after each
provider refresh and otherwise ask WidgetKit to revisit the cached data every
15 minutes.

## Data storage

All data is stored locally in `~/.config/claude-usage-bar/`:

| File                       | Purpose                                             |
| -------------------------- | --------------------------------------------------- |
| `credentials.json`         | Claude OAuth credentials (permissions: `0600`)      |
| `service-credentials.json` | OpenAI, ElevenLabs, and Venice credentials (`0600`) |
| `history.json`             | Usage history for the chart (30-day retention)      |

History is buffered in memory and flushed to disk every 5 minutes and on app quit.
Usage requests go directly to Anthropic, OpenAI, ElevenLabs, and Venice. Grok Build and
Antigravity usage is read from T3 Code's files on this Mac, with no network call
and no credentials. A paired phone can pull the usage numbers from the Mac.
Nothing is sent anywhere else.

## Agent skill

The app writes a usage snapshot to
`~/Library/Application Support/AgentUsageBar/usage-snapshot.json` after every
refresh, so coding agents can check remaining quota (e.g. to pick which model to
route subagent work to) without touching provider APIs or credentials.

The app also mirrors this credential-free snapshot into the sandboxed widget
extension's Application Support container. Credentials are never copied into
the widget container.

Install the bundled Claude Code skill with:

```bash
make install-skill   # copies skills/ai-usage to ~/.claude/skills/
```

Agents read the snapshot directly when it is fresh. When it is older than
2 minutes, the skill's `get-usage.sh` posts a Darwin notification
(`notifyutil -p com.agentusagebar.refresh`) that asks the running app to
refresh; the app honors at most one such request per 2 minutes, so scripted
callers cannot cause API spam.

## Development

```sh
make build          # release build only (SwiftPM Keychain access disabled)
make app            # build + create .app bundle
make zip            # build + bundle + zip + verify distribution artifact
make dmg            # build + bundle + DMG + verify distribution artifact
make release-artifacts  # build once, then create and verify both ZIP and DMG
make verify-release # inspect the packaged ZIP and DMG artifacts
make install        # build + install to /Applications
make clean          # remove build artifacts
```

## Publishing updates

This repo now uses a tag-driven release flow. Pushing a `v*` tag will:

- build the `.app` bundle once
- produce `AgentUsageBar.zip` for Sparkle and `AgentUsageBar.dmg` for manual installs
- verify the packaged artifacts contain the expected app bundle resources and updater framework
- create the GitHub Release
- reuse GitHub-generated release notes for both the GitHub Release and the Sparkle update entry
- generate a signed Sparkle `appcast.xml` from that exact zip
- deploy the appcast to GitHub Pages

Publishing a release is just:

```sh
git tag v0.0.5
git push origin v0.0.5
```

One-time repo setup:

1. Enable GitHub Pages and set the source to `GitHub Actions`.
2. Add a repository Actions secret named `SPARKLE_PRIVATE_KEY`.
3. Set the repository Actions variable `ENABLE_SPARKLE_UPDATES` to `true`
   (`gh variable set ENABLE_SPARKLE_UPDATES --body true`). When unset, releases
   still publish but skip the appcast, and the app ships without update checks.

Local source builds intentionally ship with Sparkle disabled unless `SU_FEED_URL` is injected during packaging. This prevents forks and local builds from auto-updating to upstream binaries.

Manual installs should prefer the DMG. The ZIP remains the source of truth for Sparkle updates and appcast generation.

Generate a signing key pair (first time only) with
`macos/.build/artifacts/sparkle/Sparkle/bin/generate_keys --account agent-usage-bar`
— it stores the private key in your login Keychain and prints the public key,
which must match `SUPublicEDKey` in `macos/Resources/Info.plist`.

You can export the current Sparkle private key from your local Keychain with:

```sh
macos/.build/artifacts/sparkle/Sparkle/bin/generate_keys --account agent-usage-bar -x /tmp/sparkle.key
gh secret set SPARKLE_PRIVATE_KEY < /tmp/sparkle.key
rm /tmp/sparkle.key
```

The appcast feed URL is derived from the repository, so for this repo release
builds use:

```text
https://dougiefresh49.github.io/agent-usage-bar/appcast.xml
```

### Project structure

```
macos/                           # macOS menu bar app (Swift/SwiftUI)
├── Sources/ClaudeUsageBar/
│   ├── AgentUsageBarApp.swift       # App entry point, menu bar setup
│   ├── UsageService.swift           # OAuth, polling, API calls
│   ├── UsageModel.swift             # API response types
│   ├── UsageHistoryModel.swift      # History data types, time ranges
│   ├── UsageHistoryService.swift    # Persistence, downsampling
│   ├── UsageChartView.swift         # Swift Charts trajectory view
│   ├── PopoverView.swift            # Main popover UI
│   ├── SettingsView.swift           # Settings window
│   ├── NotificationService.swift    # Usage threshold notifications
│   ├── MenuBarIconRenderer.swift    # Menu bar icon drawing
│   ├── PollingOptionFormatter.swift # Polling interval display labels
│   ├── AppUpdater.swift             # Sparkle update integration
│   └── Resources/
│       ├── claude-logo.png          # Pre-rendered menu bar logo (512px)
│       └── en.lproj/Localizable.strings
├── Sources/AgentUsageWidget/
│   └── AgentUsageWidget.swift        # Four WidgetKit desktop layouts
├── AgentUsageWidget.xcodeproj/        # Widget app-extension build target
├── Tests/ClaudeUsageBarTests/
├── Resources/                       # App bundle resources (not SwiftPM)
│   ├── Info.plist
│   ├── WidgetInfo.plist              # Widget extension metadata
│   ├── Widget.entitlements           # Widget sandbox entitlement
│   ├── Assets.xcassets/             # App icon
│   └── claude-logo.svg             # Source SVG for menu bar logo
├── scripts/
│   ├── build.sh                     # Build + bundle + codesign
│   └── generate-logo-png.swift      # Regenerate logo PNG from SVG
└── Package.swift

scripts/                         # Shared tooling
└── mock-server.py               # Local mock API for development
```

## Android (Pixel sideload)

See [`android/README.md`](android/README.md) for the full Pixel install guide.

```sh
make android-apk       # builds android/AgentUsageBar-debug.apk
make android-install   # adb install to a connected phone
```

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for development setup, testing with the mock server, and submission guidelines.

## License

[BSD 2-Clause](LICENSE)
