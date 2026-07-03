# Hubitat — August Home (fork)

A Hubitat app and drivers for controlling **August / Yale Access Wi‑Fi smart locks** (locks on the U.S. August cloud, reached via an August Connect bridge or a lock with Wi‑Fi built in). Lock/unlock, door (DoorSense) contact state, battery level, and read‑only keypad codes.

This is a fork of **[thecloudtaylor/hubitat-augustlock](https://github.com/thecloudtaylor/hubitat-augustlock)** by Taylor Brown, maintained by [classic-dave](https://github.com/classic-dave). Licensed under MIT (see `LICENSE`); original copyright retained.

## What's different in this fork

- **Login fix.** The verification step (`sendVerificationCodeRequest`) was sending the phone/email as a single‑element array — `{"value":["+1..."]}` — which the August API rejects with `body.value must be one of [string]`. It now sends a bare string, so 2‑factor login completes.
- Minor cleanup: removed dead code and stale comments, fixed a `switch` default label and a copy/paste log message, and set the username/password inputs to commit immediately so the Login button always sees what you typed.
- Driver code is **unchanged** from upstream 0.2.0 apart from an added `importUrl`.

## Requirements

- A Hubitat hub (firmware 2.2.4 or newer).
- An August/Yale Access account on the **U.S.** August backend (`api-production.august.com`). The account must already control your lock(s) in the August/Yale Access mobile app.
- An August Connect Wi‑Fi bridge, or a lock with Wi‑Fi built in (cloud polling; there is no local/Bluetooth path here).

## Installation

### Manual (Hubitat UI)

1. **Drivers first.** In **Drivers Code → New Driver**, paste each of the following, one per driver, and **Save**:
   - `drivers/august_lock.groovy`
   - `drivers/august_lock_doorsense.groovy`
   - `drivers/august_keypad.groovy`
2. **App.** In **Apps Code → New App**, paste `augusthomeapp.groovy` and **Save**.
3. In **Apps → Add User App**, choose **August Home**.

### Hubitat Package Manager (optional)

Use HPM's *Install → From a URL* with the raw URL of `packageManifest.json` in your repo. The manifest installs the app (required) and the three drivers.

## Setup & login

1. Open the app and go to **Login Options**.
2. Set **Authentication Method** to match the identifier you'll enter:
   - **phone** — enter your number in E.164 form: `+`, country code, number, no spaces/dashes/parentheses (e.g. `+19195551234`).
   - **email** — enter your account email.
3. Enter your password and tap **Login**. August sends a 6‑digit code to that phone/email.
4. Enter the code in **Two factor auth code** and tap **Verify**.
5. Back on the main page, tap **Discover** to create a device for each lock. Keypads (if present) are added as child devices automatically.

## Configuration

- **Refresh interval** (main page) controls how often the app polls the cloud for lock/door/battery state. This is a cloud, poll‑only integration — state between polls can be stale, and your own lock/unlock commands refresh state immediately regardless. 5 minutes is a reasonable default; shorter intervals increase cloud traffic.
- **Enable Debug Logging** turns on verbose logs, including the exact request bodies — useful for troubleshooting, but it will log sensitive values, so leave it off in normal use.

## Notes & limitations

- **Adding/deleting keypad codes is not implemented** (`setCode`/`deleteCode` are stubs); reading existing codes works. This matches upstream.
- The app talks to August's **unpublished** API using a hardcoded community client key against the U.S. endpoint. August has historically rotated these keys; if login begins failing with a `ForbiddenError`/invalid‑key response, the value in `global_HeaderApiKey` (top of `augusthomeapp.groovy`) may need updating.
- The app's `addChildDevice(...)` calls reference the driver namespace `thecloudtaylor`, which is why the driver files keep that namespace. If you re‑namespace the drivers, update those calls to match or discovery will fail with `UnknownDeviceTypeException`.

## Credits

- Original app & drivers: **Taylor Brown** — https://github.com/thecloudtaylor/hubitat-augustlock
- API groundwork: Nolan Brown's write‑ups and Joe Lu's [py‑august](https://github.com/snjoetw/py-august).

## License

MIT — see [`LICENSE`](LICENSE).
