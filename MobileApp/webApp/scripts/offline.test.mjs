import test from "node:test";
import assert from "node:assert/strict";
import {createHash, webcrypto} from "node:crypto";
import {cp, mkdtemp, readFile, rm, symlink, truncate, writeFile} from "node:fs/promises";
import {tmpdir} from "node:os";
import {dirname, join, resolve} from "node:path";
import {fileURLToPath} from "node:url";
import vm from "node:vm";
import {prepareOfflineDistribution} from "./prepare-offline.mjs";

const resources = resolve(dirname(fileURLToPath(import.meta.url)), "../src/webMain/resources");
const base = "https://huddle.test/nested/app/";

async function fixture(action) {
    const directory = await mkdtemp(join(tmpdir(), "huddle-offline-unit-"));
    try {
        await cp(resources, directory, {recursive: true});
        await writeFile(join(directory, "webApp.js"), "console.log('unit fixture');\n");
        await writeFile(join(directory, "engine.wasm"), Uint8Array.of(0, 97, 115, 109));
        await writeFile(join(directory, "webApp.js.map"), "not needed for offline execution");
        await action(directory);
    } finally {
        await rm(directory, {recursive: true, force: true});
    }
}

class MemoryCaches {
    stores = new Map();
    async keys() { return [...this.stores.keys()]; }
    async delete(name) { return this.stores.delete(name); }
    async open(name) {
        if (!this.stores.has(name)) this.stores.set(name, new Map());
        const values = this.stores.get(name);
        return {
            put: async (url, response) => values.set(String(url), response.clone()),
            match: async (url) => values.get(String(url))?.clone(),
            keys: async () => [...values.keys()].map((url) => ({url})),
        };
    }
}

async function worker(directory, {caches = new MemoryCaches(), alter = (response) => response} = {}) {
    const handlers = new Map();
    const fetched = [];
    let claimed = 0;
    const context = {
        URL, Response, Uint8Array, AbortSignal, crypto: webcrypto, caches,
        self: {registration: {scope: base}, clients: {claim: async () => claimed++},
            addEventListener: (name, handler) => handlers.set(name, handler)},
        fetch: async (url, options) => {
            fetched.push({url, options});
            const path = decodeURIComponent(new URL(url).pathname.slice(new URL(base).pathname.length));
            const response = new Response(await readFile(join(directory, path)), {
                headers: {"Cross-Origin-Opener-Policy": "same-origin", "Cross-Origin-Embedder-Policy": "credentialless"},
            });
            return alter(response, path);
        },
    };
    vm.runInNewContext(await readFile(join(directory, "sw.js"), "utf8"), context);
    return {
        caches, fetched,
        claimed: () => claimed,
        async dispatch(name, extra = {}) {
            let pending;
            handlers.get(name)({...extra, waitUntil: (promise) => { pending = promise; }});
            await pending;
        },
        async request(url, mode = "cors", method = "GET") {
            let pending;
            handlers.get("fetch")({request: {url, mode, method}, respondWith: (promise) => { pending = promise; }});
            return await pending;
        },
    };
}

test("final output fingerprints are reproducible and include the engine while excluding source maps", async () => {
    await fixture(async (directory) => {
        const first = await prepareOfflineDistribution(directory);
        const second = await prepareOfflineDistribution(directory);
        assert.deepEqual(first, second);
        assert.ok(first.assets.some((asset) => asset.path === "engine.wasm"));
        assert.ok(!first.assets.some((asset) => asset.path.endsWith(".map")));
        for (const asset of first.assets) {
            const bytes = await readFile(join(directory, decodeURIComponent(asset.path)));
            assert.equal(asset.bytes, bytes.length);
            assert.equal(asset.sha256, createHash("sha256").update(bytes).digest("hex"));
        }
        await writeFile(join(directory, "styles.css"), "body{background:#010101}");
        assert.notEqual((await prepareOfflineDistribution(directory)).version, first.version);
    });
});

test("oversized and linked output is rejected before it can become an offline release", async () => {
    await fixture(async (directory) => {
        const path = join(directory, "oversized.wasm");
        await writeFile(path, "");
        await truncate(path, 129 * 1024 * 1024);
        await assert.rejects(prepareOfflineDistribution(directory), /size budget/);
        await rm(path);
        if (process.platform !== "win32") {
            await symlink(join(directory, "index.html"), join(directory, "linked.html"));
            await assert.rejects(prepareOfflineDistribution(directory), /symlink/);
        }
    });
});

test("verified shell loads under a nested path and retains isolation headers without network reads", async () => {
    await fixture(async (directory) => {
        const build = await prepareOfflineDistribution(directory);
        const service = await worker(directory);
        await service.dispatch("install");
        assert.equal(service.claimed(), 0, "Installation must not take over an open document");
        await service.dispatch("activate");
        assert.equal(service.claimed(), 1);
        const requests = service.fetched.length;
        const shell = await service.request(`${base}?view=private`, "navigate");
        assert.equal(shell.headers.get("Cross-Origin-Opener-Policy"), "same-origin");
        assert.equal(shell.headers.get("Cross-Origin-Embedder-Policy"), "credentialless");
        assert.match(await shell.text(), /Huddle/);
        const wasm = await service.request(`${base}engine.wasm`);
        assert.deepEqual(new Uint8Array(await wasm.arrayBuffer()), Uint8Array.of(0, 97, 115, 109));
        assert.equal(service.fetched.length, requests);
        assert.equal(requests, build.assets.length);
    });
});

test("private, cross-origin, query and non-GET traffic never enters the application cache", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        const service = await worker(directory);
        await service.dispatch("install");
        const requests = service.fetched.length;
        for (const [url, method] of [
            [`${base}downloads/photo.jpg`, "GET"], ["https://other.test/webApp.js", "GET"],
            [`${base}webApp.js?private=value`, "GET"], [`${base}webApp.js`, "POST"],
        ]) assert.equal(await service.request(url, "cors", method), undefined);
        assert.equal(service.fetched.length, requests);
    });
});

test("a corrupt release is removed without damaging the currently usable cache", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        const caches = new MemoryCaches();
        const original = await worker(directory, {caches});
        await original.dispatch("install");
        await original.dispatch("activate");
        const originalName = (await caches.keys())[0];
        await writeFile(join(directory, "styles.css"), "body{background:#010101}");
        await prepareOfflineDistribution(directory);
        const update = await worker(directory, {caches, alter: (response, path) =>
            path === "styles.css" ? new Response("corrupted bytes") : response});
        await assert.rejects(update.dispatch("install"), /declared size|incomplete|match this release/);
        assert.deepEqual(await caches.keys(), [originalName]);
        assert.match(await (await original.request(base, "navigate")).text(), /Huddle/);
    });
});

test("missing isolation headers fail installation rather than promising broken OPFS reloads", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        const service = await worker(directory, {alter: (response, path) => {
            if (path === "index.html") response.headers.delete("Cross-Origin-Opener-Policy");
            return response;
        }});
        await assert.rejects(service.dispatch("install"), /isolation headers/);
        assert.deepEqual(await service.caches.keys(), []);
    });
});

test("release retention is bounded, and activation only removes this registration's stale shells", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        const caches = new MemoryCaches();
        const prefix = `huddle-shell:${encodeURIComponent(new URL(base).pathname)}:`;
        const unrelated = "another-app:cache";
        await caches.open(unrelated);
        for (let i = 0; i < 3; i++) await caches.open(prefix + i);
        const blocked = await worker(directory, {caches});
        await assert.rejects(blocked.dispatch("install"), /Close existing Huddle tabs/);
        assert.equal((await caches.keys()).length, 4);
        await caches.delete(prefix + 2);
        const accepted = await worker(directory, {caches});
        await accepted.dispatch("install");
        await accepted.dispatch("activate");
        const keys = await caches.keys();
        assert.ok(keys.includes(unrelated));
        assert.equal(keys.filter((key) => key.startsWith(prefix)).length, 1);
    });
});

test("readiness requires every asset, and a release announcement is acknowledged once across concurrent tabs", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        const service = await worker(directory);
        await service.dispatch("install");
        const notices = [];
        await Promise.all(Array.from({length: 4}, () => service.dispatch("message", {
            data: {type: "HUDDLE_OFFLINE_READY_NOTICE"}, ports: [{postMessage: (value) => notices.push(value)}],
        })));
        assert.equal(notices.filter((notice) => notice.announce).length, 1);
        assert.ok(notices.every((notice) => notice.ready));
        const cache = service.caches.stores.get((await service.caches.keys())[0]);
        cache.delete(`${base}engine.wasm`);
        let status;
        await service.dispatch("message", {data: {type: "HUDDLE_OFFLINE_STATUS"},
            ports: [{postMessage: (value) => { status = value; }}]});
        assert.equal(status.ready, false, "A surviving marker cannot hide an evicted asset");
    });
});

test("evicted active assets can be repaired once across concurrent tabs without replacing the usable shell", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        const service = await worker(directory);
        await service.dispatch("install");
        await service.dispatch("activate");
        const names = await service.caches.keys();
        const cache = service.caches.stores.get(names[0]);
        cache.delete(`${base}engine.wasm`);
        const previousFetches = service.fetched.length;
        const results = [];
        await Promise.all(Array.from({length: 4}, () => service.dispatch("message", {
            data: {type: "HUDDLE_OFFLINE_REPAIR"}, ports: [{postMessage: (value) => results.push(value)}],
        })));
        assert.ok(results.every((result) => result.ready));
        assert.equal(service.fetched.length, previousFetches + 1, "Only the one evicted asset needs a new transfer");
        assert.deepEqual(await service.caches.keys(), names);
        assert.equal(service.claimed(), 1, "Repair must not claim or reload an open document");
    });
});

test("failed cache repair stays unready, retains usable entries and can be retried", async () => {
    await fixture(async (directory) => {
        await prepareOfflineDistribution(directory);
        let broken = false;
        const service = await worker(directory, {alter: (response, path) =>
            broken && path === "engine.wasm" ? new Response("corrupt") : response});
        await service.dispatch("install");
        const cache = service.caches.stores.get((await service.caches.keys())[0]);
        cache.delete(`${base}engine.wasm`);
        const repair = async () => {
            let result;
            await service.dispatch("message", {data: {type: "HUDDLE_OFFLINE_REPAIR"},
                ports: [{postMessage: (value) => { result = value; }}]});
            return result;
        };
        broken = true;
        assert.equal((await repair()).ready, false);
        assert.match(await (await service.request(base, "navigate")).text(), /Huddle/);
        broken = false;
        assert.equal((await repair()).ready, true);
    });
});
