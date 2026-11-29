# Browser installation and offline validation

The JS and Wasm distributions run Huddle's local editor, profile, media and Room v4 storage. Nearby communication remains unsupported in browsers. These are two browser backends, not two additional user platforms.

## Prepare and serve

Run from `MobileApp/` with Node.js 22+ on `PATH`:

```sh
./gradlew :webApp:wasmJsBrowserDistribution
node webApp/scripts/serve.mjs webApp/build/dist/wasmJs/productionExecutable 8080
```

For JS, use `:webApp:jsBrowserDistribution` and `webApp/build/dist/js/productionExecutable`. The included server binds only to loopback and sets COOP `same-origin`, COEP `credentialless` and CORP `same-origin`. Equivalent headers are required on a production HTTPS host. Room's SQLite/OPFS worker needs cross-origin isolation; opening `index.html` through `file://` is unsupported.

Wait for **Huddle is ready offline** before disconnecting. Browser-provided install controls can then install the prepared application. A new guest needs a previously available installation or server. Dependencies still require internet during the development build.

## Cache and storage boundaries

The distribution task fingerprints the final copied resources, including the SQLite worker, graphics/SQLite Wasm, fonts and Compose resources. Development output does not register a service worker. The production worker checks each static asset's size and SHA-256 before marking a release complete. The shell budget is 512 assets, 128 MiB per asset and 192 MiB total, with at most three release caches per registration scope.

Only known same-origin static GETs enter the shell cache. Profile photos, canvas documents, imported media, unknown URLs, cross-origin requests and download destinations do not. Private work stays in Room/OPFS. A failed install rolls back its incomplete release. A failed same-version repair retains usable entries and offers retry while the source is reachable. Updates wait for existing clients to close; they do not force-reload an open canvas. Activation removes only this registration's old shells.

Huddle can request a browser download, but cannot confirm the user's final filesystem write or cancellation. Clearing browser site data can remove both installation caches and private work.

## Reproduce the acceptance checks

Set `CHROME_BIN` to a Chrome/Chromium executable. On this Mac the final runs used the existing Chromium headless-shell installation. Run the commands sequentially:

```sh
node --test webApp/scripts/offline.test.mjs
node webApp/scripts/smoke-offline.mjs webApp/build/dist/js/productionExecutable webApp/build/reports/offline-smoke/js
node webApp/scripts/smoke-offline.mjs webApp/build/dist/wasmJs/productionExecutable webApp/build/reports/offline-smoke/wasm
node webApp/scripts/smoke-worker-update.mjs webApp/build/dist/js/productionExecutable webApp/build/reports/offline-smoke/js-update
node webApp/scripts/smoke-worker-update.mjs webApp/build/dist/wasmJs/productionExecutable webApp/build/reports/offline-smoke/wasm-update
```

Each browser run uses temporary hosting and an isolated disposable browser profile. It creates real UI work rather than seeding application data. The storage inspector reads the application's actual Room database through its emitted SQLite worker after the app client closes. It does not ship an application debug route. Reports, screenshots and deliberate PNG downloads are ignored local build artifacts.

November 28, 2026 results:

- Ten Node tests pass: manifest hashing/idempotency, budgets, isolation headers, cache exclusions, install rollback, retention, notice acknowledgement, eviction repair and failed-repair retry.
- Both actual application runs exit successfully. They retain the profile/photo, private draft, note, ink and durable photo hashes after the HTTP server is completely stopped and the application reloads through its service worker.
- The online and reopened offline canvases export byte-identical 81,896-byte PNGs on both backends. Asset bytes match their stored SHA-256 values. Complete cache manifests and partial-eviction repair are checked.
- Separate real-worker runs pass waiting-update, activation and stale-cache retirement checks against each actual distribution. These use an inert controlled document, independently of full application UI acceptance.

## Remaining browser acceptance

The pinned Compose runtime's main-canvas accessibility nodes were absent in these browser runs after dismissing the profile dialog. Modal controls retained semantics; the harness used inspected fixed-size pointer coordinates where the main tree was unavailable. Screen-reader and keyboard acceptance remain open.

Wasm's post-export headless viewport capture sometimes omits static layers while the reopened offline view, history and exported PNG render correctly. The actual phone/desktop previews and browser persistence tests do not establish complete interactive Wasm visual parity. Reproduce this on an interactive browser/GPU before claiming that acceptance. See the remaining tasks in [CONTEST_TODO.md](../CONTEST_TODO.md).
