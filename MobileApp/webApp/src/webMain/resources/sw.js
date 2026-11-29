/* Replaced by scripts/prepare-offline.mjs after all distribution resources have been copied. */
const BUILD = /* HUDDLE_OFFLINE_BUILD */ null;
const MAX_RELEASE_CACHES = 3;
const MAX_ASSETS = 512;
const MAX_ASSET_BYTES = 128 * 1024 * 1024;
const MAX_TOTAL_BYTES = 192 * 1024 * 1024;
const scope = new URL(self.registration.scope);
const prefix = `huddle-shell:${encodeURIComponent(scope.pathname)}:`;
const cacheName = `${prefix}${BUILD?.version}`;
const marker = new URL("__huddle_offline_ready__", scope).href;
const assets = new Map((BUILD?.assets || []).map((asset) => [new URL(asset.path, scope).href, asset]));
const shell = new URL("index.html", scope).href;
let announcements = Promise.resolve();
let repair;

async function completeCache(cache) {
    const keys = new Set((await cache.keys()).map((request) => request.url));
    return keys.has(marker) && [...assets.keys()].every((url) => keys.has(url));
}

function validateBuild() {
    if (!BUILD || !/^[a-f0-9]{64}$/.test(BUILD.version) || !Array.isArray(BUILD.assets)) {
        throw new Error("This Huddle distribution has not been prepared for offline loading.");
    }
    let total = 0;
    if (assets.size !== BUILD.assets.length || assets.size < 1 || assets.size > MAX_ASSETS || !assets.has(shell)) {
        throw new Error("Invalid offline asset manifest.");
    }
    for (const [url, asset] of assets) {
        const parsed = new URL(url);
        if (parsed.origin !== scope.origin || !parsed.href.startsWith(scope.href) || parsed.search || parsed.hash ||
            !Number.isSafeInteger(asset.bytes) || asset.bytes < 0 || asset.bytes > MAX_ASSET_BYTES ||
            !/^[a-f0-9]{64}$/.test(asset.sha256)) throw new Error("Invalid offline asset entry.");
        total += asset.bytes;
    }
    if (total !== BUILD.bytes || total > MAX_TOTAL_BYTES) throw new Error("Offline assets exceed their budget.");
}

async function trustedAsset(url, asset, signal = AbortSignal.timeout(30_000)) {
    const response = await fetch(url, {cache: "no-store", credentials: "omit", mode: "same-origin", redirect: "error", signal});
    if (response.status !== 200 || response.type === "opaque") throw new Error("An offline asset is unavailable.");
    if (url === shell && (response.headers.get("Cross-Origin-Opener-Policy") !== "same-origin" ||
        !["credentialless", "require-corp"].includes(response.headers.get("Cross-Origin-Embedder-Policy")))) {
        throw new Error("Offline Huddle requires cross-origin isolation headers.");
    }
    const reader = response.clone().body.getReader();
    try {
        const parts = [];
        let length = 0;
        while (true) {
            const {done, value} = await reader.read();
            if (done) break;
            length += value.byteLength;
            if (length > asset.bytes || length > MAX_ASSET_BYTES) {
                throw new Error("An offline asset exceeded its declared size.");
            }
            parts.push(value);
        }
        if (length !== asset.bytes) throw new Error("An offline asset is incomplete.");
        const bytes = new Uint8Array(length);
        let offset = 0;
        for (const part of parts) {
            bytes.set(part, offset);
            offset += part.byteLength;
        }
        const digest = Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", bytes)),
            (byte) => byte.toString(16).padStart(2, "0")).join("");
        if (digest !== asset.sha256) throw new Error("An offline asset does not match this release.");
        return response;
    } catch (error) {
        // Cancel both tee branches together: cancelling just the verification clone can wait forever.
        await Promise.allSettled([reader.cancel(), response.body.cancel()]);
        throw error;
    } finally {
        reader.releaseLock();
    }
}

async function repairCache() {
    validateBuild();
    const cache = await caches.open(cacheName);
    const deadline = AbortSignal.timeout(180_000);
    // Repair only this release's missing public assets. Retain usable entries if the network fails.
    for (const [url, asset] of assets) {
        if (!(await cache.match(url))) await cache.put(url, await trustedAsset(url, asset, deadline));
    }
    const previous = await cache.match(marker);
    await cache.put(marker, new Response(JSON.stringify(previous ? await previous.json() : {version: BUILD.version}), {
        headers: {"Content-Type": "application/json"},
    }));
    if (!(await completeCache(cache))) throw new Error("Offline repair is incomplete.");
}

self.addEventListener("install", (event) => {
    event.waitUntil((async () => {
        validateBuild();
        const releases = (await caches.keys()).filter((name) => name.startsWith(prefix));
        if (!releases.includes(cacheName) && releases.length >= MAX_RELEASE_CACHES) {
            throw new Error("Close existing Huddle tabs before preparing another update.");
        }
        const cache = await caches.open(cacheName);
        try {
            for (const [url, asset] of assets) await cache.put(url, await trustedAsset(url, asset));
            await cache.put(marker, new Response(JSON.stringify({version: BUILD.version}), {
                headers: {"Content-Type": "application/json"},
            }));
        } catch (error) {
            await caches.delete(cacheName);
            throw error;
        }
    })());
    // Waiting protects open canvases and their OPFS connections from an unsolicited code reload.
});

self.addEventListener("activate", (event) => {
    event.waitUntil((async () => {
        validateBuild();
        const cache = await caches.open(cacheName);
        if (!(await completeCache(cache))) throw new Error("Offline installation is incomplete.");
        for (const name of await caches.keys()) {
            if (name.startsWith(prefix) && name !== cacheName) await caches.delete(name);
        }
        await self.clients.claim();
    })());
});

self.addEventListener("fetch", (event) => {
    const request = event.request;
    const url = new URL(request.url);
    if (request.method !== "GET" || url.origin !== scope.origin) return;
    const navigation = request.mode === "navigate" &&
        (url.pathname === scope.pathname || url.pathname === new URL(shell).pathname);
    const key = navigation ? shell : (!url.search && !url.hash ? url.href : null);
    const asset = assets.get(key);
    if (!asset) return;
    event.respondWith((async () => {
        const cached = await (await caches.open(cacheName)).match(key);
        return cached || trustedAsset(key, asset);
    })());
    // Unknown requests, profile/media blobs and download destinations never enter this cache.
});

self.addEventListener("message", (event) => {
    if (!event.ports[0]) return;
    const status = async (notice = false) => {
        const cache = await caches.open(cacheName);
        const response = await cache.match(marker);
        const metadata = response ? await response.json() : null;
        const ready = Boolean(metadata) && await completeCache(cache);
        const announce = notice && ready && !metadata.announced;
        if (announce) await cache.put(marker, new Response(JSON.stringify({...metadata, announced: true}), {
            headers: {"Content-Type": "application/json"},
        }));
        event.ports[0].postMessage({type: event.data.type, ready, announce,
            version: BUILD?.version, assets: assets.size, bytes: BUILD?.bytes});
    };
    if (event.data?.type === "HUDDLE_OFFLINE_STATUS") event.waitUntil(status());
    if (event.data?.type === "HUDDLE_OFFLINE_READY_NOTICE") {
        // Serialize acknowledgement of this public release so multiple tabs don't repeat the notice.
        announcements = announcements.catch(() => {}).then(() => status(true));
        event.waitUntil(announcements);
    }
    if (event.data?.type === "HUDDLE_OFFLINE_REPAIR") {
        // Coalesce simultaneous tabs/retries; no reload, activation or private-storage changes.
        if (!repair) repair = repairCache().finally(() => { repair = null; });
        event.waitUntil(repair.then(() => status()).catch(() => {
            event.ports[0].postMessage({type: event.data.type, ready: false, error: "Offline repair failed."});
        }));
    }
});
