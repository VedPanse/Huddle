import {createHash} from "node:crypto";
import {readFile} from "node:fs/promises";
import {join} from "node:path";
import {until} from "./chrome-cdp.mjs";

/** Locate the real bundled Room worker instead of copying a database implementation into the test. */
export async function sqliteWorkerPath(directory, build) {
    const matches = [];
    for (const asset of build.assets) {
        if (!asset.path.endsWith(".js")) continue;
        const source = await readFile(join(directory, decodeURIComponent(asset.path)), "utf8");
        if (source.includes("Invalid database ID:") && source.includes("OpfsDb")) matches.push(asset.path);
    }
    if (matches.length !== 1) throw new Error(`Expected one emitted Room worker, found ${matches.length}.`);
    return matches[0];
}

/** App pages must be closed first so the app and inspection worker never contend for the OPFS handle. */
export async function readRoomDatabase(browser, appUrl, workerPath) {
    // The existing public build manifest is an inert same-origin document, without app startup or a
    // test-only product route. Chrome error pages cannot provide an isolated OPFS inspection context.
    const page = await browser.page(new URL("offline-build.json", appUrl).href);
    try {
        const rows = await until(() => page.evaluate(`(async () => {
            if (!crossOriginIsolated) throw new Error("The storage inspection document is not isolated");
            const worker = new Worker(${JSON.stringify(new URL(workerPath, appUrl).href)});
            const pending = new Map();
            let sequence = 0;
            worker.onmessage = ({data}) => {
                const request = pending.get(data.id);
                if (!request) return;
                pending.delete(data.id);
                clearTimeout(request.timer);
                if (data.error) request.reject(new Error(data.error));
                else request.accept(data.data);
            };
            worker.onerror = (event) => {
                for (const request of pending.values()) {
                    clearTimeout(request.timer);
                    request.reject(new Error(event.message));
                }
                pending.clear();
            };
            function rpc(data) {
                return new Promise((accept, reject) => {
                    const id = ++sequence;
                    const timer = setTimeout(() => { pending.delete(id); reject(new Error("Room worker timeout")); }, 10000);
                    pending.set(id, {accept, reject, timer});
                    worker.postMessage({id, data});
                });
            }
            try {
                const {databaseId} = await rpc({cmd: "open", fileName: "local_storage.db"});
                async function query(sql) {
                    const {statementId} = await rpc({cmd: "prepare", databaseId, sql});
                    return (await rpc({cmd: "step", statementId, bindings: []})).rows;
                }
                await query("PRAGMA query_only = ON");
                return {
                    version: await query("SELECT CAST(user_version AS TEXT) FROM pragma_user_version"),
                    profiles: await query("SELECT id, display_name, orb_color, hex(photo_bytes) FROM peer_profile ORDER BY slot"),
                    canvases: await query("SELECT id, title, kind, document_json, asset_ids_json FROM canvas_saved_work ORDER BY id"),
                    assets: await query("SELECT id, name, mime_type, CAST(width AS TEXT), CAST(height AS TEXT), sha256, hex(bytes), kind " +
                        "FROM canvas_asset ORDER BY id"),
                };
            } finally { worker.terminate(); }
        })()`), "actual Room OPFS rows", 30_000);
        return rows;
    } finally { await page.close().catch(() => {}); }
}

export function summarizeDatabase(rows) {
    return {
        schemaVersion: rows.version[0]?.[0],
        profiles: rows.profiles.map(([id, name, color, photo]) => ({id, name, color,
            photoBytes: photo.length / 2, photoSha256: createHash("sha256").update(Buffer.from(photo, "hex")).digest("hex")})),
        canvases: rows.canvases.map(([id, title, kind, document, assets]) => ({id, title, kind,
            documentSha256: createHash("sha256").update(document).digest("hex"), assets: JSON.parse(assets)})),
        assets: rows.assets.map(([id, name, mime, width, height, digest, bytes, kind]) => ({id, name, mime, width, height, kind,
            bytes: bytes.length / 2, sha256: digest,
            actualSha256: createHash("sha256").update(Buffer.from(bytes, "hex")).digest("hex")})),
    };
}
