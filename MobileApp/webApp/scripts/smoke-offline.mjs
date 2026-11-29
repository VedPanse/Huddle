#!/usr/bin/env node
import assert from "node:assert/strict";
import {createHash} from "node:crypto";
import {cp, mkdir, mkdtemp, readFile, readdir, rm, writeFile} from "node:fs/promises";
import {tmpdir} from "node:os";
import {dirname, join, resolve} from "node:path";
import {fileURLToPath} from "node:url";
import {launchChrome, pause, until} from "./chrome-cdp.mjs";
import {readRoomDatabase, sqliteWorkerPath, summarizeDatabase} from "./read-room-database.mjs";
import {serveDistribution} from "./serve.mjs";

const scriptDirectory = dirname(fileURLToPath(import.meta.url));

// Main-canvas semantics are missing in the pinned Compose browser runtime after the profile dialog
// closes. These fixed-viewport fallbacks come from inspected real screenshots, not internal state.
const controls = {
    privateCanvas: [640, 580], leave: [257, 39], photoToolbar: [894, 39], photoPicker: [958, 166],
    fileActionClose: [1008, 764], note: [750, 39], pen: [702, 39], export: [1187, 39], wholeCanvas: [980, 270],
    exportClose: [977, 764],
    pastHuddles: [640, 852],
    savedDraft: [205, 686],
};

async function mainControl(page, name, point) {
    const available = (await page.nodes()).some((node) => node.name?.value === name && node.role?.value === "button");
    if (available) await page.click(name, {role: "button", last: true});
    else await page.clickAt(...point);
    await pause(500);
}

async function offlineStatus(page) {
    return await page.evaluate(`(async () => {
        const registration = await navigator.serviceWorker.ready;
        return await new Promise((accept, reject) => {
            const channel = new MessageChannel();
            const timer = setTimeout(() => reject(new Error("Offline status timed out")), 15000);
            channel.port1.onmessage = ({data}) => { clearTimeout(timer); channel.port1.close(); accept(data); };
            registration.active.postMessage({type: "HUDDLE_OFFLINE_STATUS"}, [channel.port2]);
        });
    })()`);
}

async function verifyReadyCache(page, build) {
    const state = await page.evaluate(`(async () => {
        const names = await caches.keys();
        const name = names.find(value => value.startsWith("huddle-shell:") && value.endsWith(${JSON.stringify(build.version)}));
        if (!name) throw new Error("The ready release cache is missing");
        const cache = await caches.open(name);
        return {urls: (await cache.keys()).map(request => request.url),
            notice: document.getElementById("huddle-offline-notice")?.textContent || ""};
    })()`);
    const expected = build.assets.map((asset) => new URL(asset.path, page.appUrl).href);
    for (const url of expected) assert.ok(state.urls.includes(url), `Ready must include ${url}`);
    assert.equal(state.urls.length, expected.length + 1, "Only this release's assets and readiness marker may be cached");
    return {assets: expected.length, entries: state.urls.length};
}

async function startup(page) {
    assert.equal(await page.evaluate("crossOriginIsolated"), true, "Room must be cross-origin isolated");
    await page.named("Save profile", {role: "button"});
}

async function chooseImage(page, button, imagePath, fallback) {
    await page.send("Page.setInterceptFileChooserDialog", {enabled: true});
    const [choice] = await Promise.all([
        page.once("Page.fileChooserOpened"),
        fallback ? mainControl(page, button, fallback) : page.click(button, {role: "button", last: true}),
    ]);
    await page.send("DOM.setFileInputFiles", {files: [imagePath], backendNodeId: choice.backendNodeId});
    await page.send("Page.setInterceptFileChooserDialog", {enabled: false});
}

async function drawStroke(page) {
    await page.send("Input.dispatchMouseEvent", {type: "mousePressed", x: 500, y: 470, button: "left", buttons: 1, clickCount: 1});
    for (let i = 1; i <= 20; i++) {
        await page.send("Input.dispatchMouseEvent", {type: "mouseMoved", x: 500 + i * 12, y: 470 - Math.sin(i / 5) * 45,
            button: "left", buttons: 1});
        await pause(12);
    }
    await page.send("Input.dispatchMouseEvent", {type: "mouseReleased", x: 740, y: 470 - Math.sin(4) * 45,
        button: "left", buttons: 0, clickCount: 1});
}

async function exportPng(browser, page, directory) {
    await browser.connection.send("Browser.setDownloadBehavior", {behavior: "allow", downloadPath: directory, eventsEnabled: true});
    await mainControl(page, "Export", controls.export);
    await Promise.all([
        browser.connection.once("Browser.downloadProgress", undefined, (event) => event.state === "completed"),
        mainControl(page, "Whole canvas", controls.wholeCanvas),
    ]);
    const names = await readdir(directory);
    const name = names.find((value) => value.endsWith(".png"));
    assert.ok(name, "A deliberate PNG action must hand a real file to the browser");
    const bytes = await readFile(join(directory, name));
    assert.equal(bytes.subarray(0, 8).toString("hex"), "89504e470d0a1a0a");
    assert.ok(bytes.length > 100 && bytes.length <= 16 * 1024 * 1024);
    await pause(500);
    await mainControl(page, "Close", controls.exportClose);
    return {name, bytes: bytes.length, sha256: createHash("sha256").update(bytes).digest("hex")};
}

async function reopenDraft(page, profileName, output) {
    await page.click("Save profile", {role: "button"});
    await pause(700);
    await mainControl(page, "Past huddles ↓", controls.pastHuddles);
    await page.screenshot(join(output, "offline-history.png"));
    await mainControl(page, profileName, controls.savedDraft);
}

/** Executes the actual built application with its actual Room worker in a temporary browser profile. */
export async function smokeOffline(directory, outputDirectory) {
    const distribution = resolve(directory);
    const output = resolve(outputDirectory);
    await mkdir(output, {recursive: true});
    const temporary = await mkdtemp(join(tmpdir(), "huddle-offline-browser-"));
    const copy = join(temporary, "distribution");
    const browserProfile = join(temporary, "chrome");
    await cp(distribution, copy, {recursive: true});
    const build = JSON.parse(await readFile(join(copy, "offline-build.json"), "utf8"));
    const worker = await sqliteWorkerPath(copy, build);
    const profileName = "Offline Browser";
    const note = "Saved without the internet";
    const imagePath = resolve(scriptDirectory, "../src/webMain/resources/icons/huddle-192.png");
    const downloads = join(output, "downloads");
    await rm(downloads, {recursive: true, force: true});
    await mkdir(downloads, {recursive: true});
    let host = await serveDistribution(copy, {basePath: "/huddle/"});
    const url = host.url;
    let browser;
    let page;
    const report = {entry: url, build: build.version, assets: build.assets.length, cacheBytes: build.bytes};
    try {
        browser = await launchChrome(browserProfile);
        console.log("Opening the real application and saving a profile/photo.");
        page = await browser.page(url);
        page.appUrl = url;
        await startup(page);
        await page.replaceText(profileName);
        await chooseImage(page, "Choose a photo", imagePath);
        await page.named("Remove photo", {role: "button"});
        await page.click("Save profile", {role: "button"});
        await pause(700);
        const warm = await until(async () => {
            const status = await offlineStatus(page);
            return status.ready && status.version === build.version && status;
        }, "complete integrity-checked offline installation");
        report.warmCache = warm;
        report.cacheContents = await verifyReadyCache(page, build);
        if ((await page.nodes()).some((node) => node.name?.value === "Close offline setup message")) {
            await page.click("Close offline setup message", {role: "button"});
        }
        report.mainCanvasAccessibility = "Pinned Compose runtime exposes no main-canvas AX nodes; inspected 1280×900 pointer fallbacks used.";
        await mainControl(page, "Start a private canvas", controls.privateCanvas);
        console.log("Importing a real photo, adding a note/ink, and explicitly exporting PNG.");
        await mainControl(page, "Photo", controls.photoToolbar);
        await chooseImage(page, "Photo", imagePath, controls.photoPicker);
        await pause(900);
        await mainControl(page, "Close", controls.fileActionClose);
        await mainControl(page, "Note", controls.note);
        await page.replaceText(note);
        await page.click("Save", {role: "button"});
        await pause(500);
        await mainControl(page, "Drawing tools", controls.pen);
        await drawStroke(page);
        await pause(700);
        report.export = await exportPng(browser, page, downloads);
        await page.screenshot(join(output, "online.png"));
        await mainControl(page, "Leave", controls.leave);
        await page.close();
        page = null;
        const before = await readRoomDatabase(browser, url, worker);
        const summary = summarizeDatabase(before);
        assert.equal(summary.schemaVersion, "4");
        assert.equal(summary.profiles.length, 1);
        assert.equal(summary.profiles[0].name, profileName);
        assert.ok(summary.profiles[0].photoBytes > 0);
        assert.equal(summary.canvases.length, 1);
        assert.equal(summary.canvases[0].kind, "DRAFT");
        assert.ok(before.canvases[0][3].includes(note));
        assert.match(before.canvases[0][3], /"kind":"ink"/);
        assert.match(before.canvases[0][3], /"kind":"photo"/);
        assert.ok(summary.assets.length > 0);
        for (const asset of summary.assets) assert.equal(asset.actualSha256, asset.sha256);
        report.storage = summary;
        console.log("Stopping HTTP entirely, then loading the application and saved canvas offline.");
        await host.close();
        host = null;
        page = await browser.page(url);
        await startup(page);
        await reopenDraft(page, profileName, output);
        const offlineDownloads = join(output, "offline-downloads");
        await rm(offlineDownloads, {recursive: true, force: true});
        await mkdir(offlineDownloads, {recursive: true});
        report.offlineExport = await exportPng(browser, page, offlineDownloads);
        assert.equal(report.offlineExport.sha256, report.export.sha256,
            "The reopened offline canvas must export the same real photo, note and full-precision ink");
        await page.screenshot(join(output, "offline.png"));
        assert.ok(page.responses.some((response) => response.url === url && response.fromServiceWorker),
            "Offline navigation must come from the service worker rather than HTTP cache");
        report.offline = {serverStopped: true, documentReopened: true, isolated: await page.evaluate("crossOriginIsolated")};
        await page.close();
        page = null;
        host = await serveDistribution(copy, {basePath: "/huddle/", port: Number(new URL(url).port)});
        const after = await readRoomDatabase(browser, url, worker);
        assert.deepEqual(summarizeDatabase(after), summary, "Profile, document and photo bytes must survive the offline reload");
        console.log("Checking actual partial-cache eviction and same-release repair.");
        page = await browser.page(url);
        await startup(page);
        page.appUrl = url;
        const evicted = build.assets.find((asset) => asset.path === "styles.css");
        await page.evaluate(`(async () => {
            const name = (await caches.keys()).find(value => value.endsWith(${JSON.stringify(build.version)}));
            await (await caches.open(name)).delete(${JSON.stringify(new URL(evicted.path, url).href)});
        })()`);
        assert.equal((await offlineStatus(page)).ready, false, "Eviction must revoke readiness immediately");
        await page.send("Page.reload", {ignoreCache: true});
        await startup(page);
        await until(async () => (await offlineStatus(page)).ready, "same-release cache repair");
        report.repair = await verifyReadyCache(page, build);
        report.passed = true;
        await writeFile(join(output, "report.json"), JSON.stringify(report, null, 2) + "\n");
        console.log(`Passed browser offline/persistence acceptance: ${output}`);
        return report;
    } catch (error) {
        report.passed = false;
        report.error = error.stack || error.message;
        if (page) {
            report.runtimeErrors = page.errors;
            report.accessibility = (await page.nodes().catch(() => [])).map((node) => ({role: node.role?.value,
                name: node.name?.value, value: node.value?.value}));
            await page.screenshot(join(output, "failure.png")).catch(() => {});
        }
        if (browser) report.chrome = browser.diagnostics();
        await writeFile(join(output, "report.json"), JSON.stringify(report, null, 2) + "\n");
        throw error;
    } finally {
        if (browser) await browser.close();
        if (host) await host.close();
        await rm(temporary, {recursive: true, force: true});
    }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    if (!process.argv[2] || !process.argv[3]) throw new Error("Usage: node webApp/scripts/smoke-offline.mjs <distribution> <report-directory>");
    await smokeOffline(process.argv[2], process.argv[3]);
}
