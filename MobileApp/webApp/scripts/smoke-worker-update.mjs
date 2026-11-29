#!/usr/bin/env node
import assert from "node:assert/strict";
import {cp, mkdir, mkdtemp, readFile, rm, writeFile} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join, resolve} from "node:path";
import {fileURLToPath} from "node:url";
import {launchChrome, until} from "./chrome-cdp.mjs";
import {prepareOfflineDistribution} from "./prepare-offline.mjs";
import {serveDistribution} from "./serve.mjs";

async function status(page) {
    return await page.evaluate(`(async () => {
        const registration = await navigator.serviceWorker.ready;
        return await new Promise((accept, reject) => {
            const channel = new MessageChannel();
            const timer = setTimeout(() => reject(new Error("Worker status timeout")), 10000);
            channel.port1.onmessage = ({data}) => { clearTimeout(timer); channel.port1.close(); accept(data); };
            registration.active.postMessage({type: "HUDDLE_OFFLINE_STATUS"}, [channel.port2]);
        });
    })()`);
}

/** Test the actual prepared worker independently of Compose/OPFS application-page teardown. */
export async function smokeWorkerUpdate(directory, outputDirectory) {
    const temporary = await mkdtemp(join(tmpdir(), "huddle-worker-browser-"));
    const copy = join(temporary, "distribution");
    const profile = join(temporary, "chrome");
    const output = resolve(outputDirectory);
    await mkdir(output, {recursive: true});
    await cp(resolve(directory), copy, {recursive: true});
    const build = JSON.parse(await readFile(join(copy, "offline-build.json"), "utf8"));
    const host = await serveDistribution(copy, {basePath: "/huddle/"});
    const documentUrl = new URL("offline-build.json", host.url).href;
    const report = {scope: "Actual distribution worker with an inert controlled document; application persistence is tested separately.",
        build: build.version, assets: build.assets.length};
    let browser;
    try {
        browser = await launchChrome(profile);
        let page = await browser.page(documentUrl);
        assert.equal(await page.evaluate("crossOriginIsolated"), true);
        await page.evaluate(`navigator.serviceWorker.register(${JSON.stringify(new URL("sw.js", host.url).href)},
            {scope: ${JSON.stringify(new URL(host.url).pathname)}, updateViaCache: "none"}).then(() => true)`);
        await until(async () => (await status(page)).ready, "initial actual worker installation");
        assert.equal((await status(page)).version, build.version);
        await writeFile(join(copy, "styles.css"), (await readFile(join(copy, "styles.css"), "utf8")) + "\n/* update acceptance probe */\n");
        const next = await prepareOfflineDistribution(copy);
        await page.evaluate("navigator.serviceWorker.getRegistration().then(registration => registration.update()).then(() => true)");
        await until(() => page.evaluate("navigator.serviceWorker.getRegistration().then(registration => registration.waiting?.state === 'installed')"),
            "waiting actual update");
        assert.equal((await status(page)).version, build.version, "The existing client must keep its active release");
        report.waited = true;
        await browser.close();
        browser = await launchChrome(profile);
        page = await browser.page(documentUrl);
        await until(async () => (await status(page)).version === next.version, "actual update activation after all clients close");
        const shells = await page.evaluate("caches.keys().then(keys => keys.filter(key => key.startsWith('huddle-shell:'))) ");
        assert.equal(shells.length, 1);
        report.activated = next.version;
        report.remainingShells = shells.length;
        report.passed = true;
        console.log(`Passed actual service-worker update acceptance: ${output}`);
        return report;
    } catch (error) {
        report.passed = false;
        report.error = error.stack || error.message;
        throw error;
    } finally {
        await writeFile(join(output, "report.json"), JSON.stringify(report, null, 2) + "\n");
        if (browser) await browser.close();
        await host.close();
        await rm(temporary, {recursive: true, force: true});
    }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    if (!process.argv[2] || !process.argv[3]) throw new Error("Usage: node webApp/scripts/smoke-worker-update.mjs <distribution> <report-directory>");
    await smokeWorkerUpdate(process.argv[2], process.argv[3]);
}
