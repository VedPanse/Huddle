#!/usr/bin/env node
import {createHash} from "node:crypto";
import {readFile, readdir, realpath, stat, writeFile} from "node:fs/promises";
import {dirname, join, relative, resolve, sep} from "node:path";
import {fileURLToPath} from "node:url";

if (Number(process.versions.node.split(".")[0]) < 22) {
    throw new Error("Huddle's web distribution scripts require Node.js 22 or newer.");
}

const scriptDirectory = dirname(fileURLToPath(import.meta.url));
const templatePath = resolve(scriptDirectory, "../src/webMain/resources/sw.js");
const marker = "const BUILD = /* HUDDLE_OFFLINE_BUILD */ null;";
const limits = {assets: 512, assetBytes: 128 * 1024 * 1024, totalBytes: 192 * 1024 * 1024};

async function collect(directory, root = directory) {
    const result = [];
    for (const entry of await readdir(directory, {withFileTypes: true})) {
        if (entry.name.startsWith(".")) continue;
        const path = join(directory, entry.name);
        if (entry.isSymbolicLink()) throw new Error(`Offline distribution cannot contain a symlink: ${path}`);
        if (entry.isDirectory()) result.push(...await collect(path, root));
        else if (entry.isFile()) {
            const name = relative(root, path).split(sep).join("/");
            if (["sw.js", "offline-build.json"].includes(name) || /\.(map|gz|br)$/.test(name)) continue;
            result.push({name, path});
        }
    }
    return result.sort((a, b) => a.name < b.name ? -1 : a.name > b.name ? 1 : 0);
}

/** Fingerprint the final copied output, including dependency workers/Wasm and Compose resources. */
export async function prepareOfflineDistribution(directory) {
    const root = await realpath(resolve(directory));
    const indexPath = join(root, "index.html");
    const index = await readFile(indexPath, "utf8");
    const ready = /<meta name="huddle-offline-build" content="(?:ready)?">/;
    if (!ready.test(index)) throw new Error("The distribution does not contain Huddle's offline bootstrap metadata.");
    if (!index.includes('src="webApp.js"')) throw new Error("Check the web application entry bundle before preparing offline loading.");
    await stat(join(root, "webApp.js"));
    const preparedIndex = index.replace(ready, '<meta name="huddle-offline-build" content="ready">');
    await writeFile(indexPath, preparedIndex);
    const files = await collect(root);
    if (files.length > limits.assets) throw new Error("The offline asset count exceeds its budget.");
    let bytes = 0;
    const assets = [];
    for (const file of files) {
        const size = (await stat(file.path)).size;
        if (size > limits.assetBytes) throw new Error(`Offline asset exceeds its size budget: ${file.name}`);
        bytes += size;
        if (bytes > limits.totalBytes) throw new Error("The offline application exceeds its cache budget.");
        const data = await readFile(file.path);
        assets.push({path: file.name.split("/").map(encodeURIComponent).join("/"),
            bytes: data.byteLength, sha256: createHash("sha256").update(data).digest("hex")});
    }
    for (const required of ["index.html", "manifest.webmanifest", "offline-bootstrap.js", "styles.css",
        "icons/huddle-192.png", "icons/huddle-512.png"]) {
        if (!assets.some((asset) => asset.path === required)) throw new Error(`Missing offline application asset: ${required}`);
    }
    const template = await readFile(templatePath, "utf8");
    if (template.split(marker).length !== 2) throw new Error("The service-worker build marker is invalid.");
    const version = createHash("sha256").update(template).update(JSON.stringify(assets)).digest("hex");
    const build = {format: 1, version, bytes, assets};
    await writeFile(join(root, "sw.js"), template.replace(marker, `const BUILD = ${JSON.stringify(build)};`));
    await writeFile(join(root, "offline-build.json"), JSON.stringify(build, null, 2) + "\n");
    return build;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    if (process.argv.length !== 3) {
        console.error("Usage: node webApp/scripts/prepare-offline.mjs <distribution-directory>");
        process.exitCode = 1;
    } else {
        try {
            const build = await prepareOfflineDistribution(process.argv[2]);
            console.log(`Prepared Huddle ${build.version.slice(0, 12)}: ${build.assets.length} assets, ${build.bytes} bytes.`);
        } catch (error) {
            console.error(error.message);
            process.exitCode = 1;
        }
    }
}
