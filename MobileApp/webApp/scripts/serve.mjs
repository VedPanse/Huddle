#!/usr/bin/env node
import {createServer} from "node:http";
import {readFile, realpath, stat} from "node:fs/promises";
import {extname, isAbsolute, relative, resolve, sep} from "node:path";
import {fileURLToPath} from "node:url";

const types = {".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8",
    ".mjs": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8", ".wasm": "application/wasm",
    ".json": "application/json", ".webmanifest": "application/manifest+json", ".png": "image/png",
    ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".svg": "image/svg+xml", ".ico": "image/x-icon",
    ".ttf": "font/ttf", ".woff": "font/woff", ".woff2": "font/woff2", ".txt": "text/plain; charset=utf-8"};

/** Serves only built application assets on loopback, with the headers required by Room's OPFS worker. */
export async function serveDistribution(directory, {port = 0, basePath = "/", onRequest = () => {}} = {}) {
    const root = await realpath(resolve(directory));
    if (!basePath.startsWith("/") || !basePath.endsWith("/")) throw new Error("The mount path must start and end with '/'.");
    const server = createServer(async (request, response) => {
        const headers = {"Cross-Origin-Opener-Policy": "same-origin", "Cross-Origin-Embedder-Policy": "credentialless",
            "Cross-Origin-Resource-Policy": "same-origin", "X-Content-Type-Options": "nosniff", "Cache-Control": "no-store"};
        try {
            const url = new URL(request.url, "http://localhost");
            onRequest(url.pathname);
            if (!["GET", "HEAD"].includes(request.method) || !url.pathname.startsWith(basePath)) {
                response.writeHead(404, headers).end("Not found");
                return;
            }
            const name = decodeURIComponent(url.pathname.slice(basePath.length)) || "index.html";
            const path = await realpath(resolve(root, name));
            const inside = relative(root, path);
            if (isAbsolute(inside) || inside.startsWith(`..${sep}`) || inside === ".." || (await stat(path)).isDirectory()) {
                response.writeHead(404, headers).end("Not found");
                return;
            }
            const bytes = await readFile(path);
            response.writeHead(200, {...headers, "Content-Type": types[extname(path)] || "application/octet-stream",
                "Content-Length": bytes.length});
            response.end(request.method === "HEAD" ? undefined : bytes);
        } catch {
            response.writeHead(404, headers).end("Not found");
        }
    });
    await new Promise((accept, reject) => {
        server.once("error", reject);
        server.listen(port, "127.0.0.1", accept);
    });
    return {server, port: server.address().port, url: `http://127.0.0.1:${server.address().port}${basePath}`,
        close: () => new Promise((accept) => { server.close(accept); server.closeAllConnections(); })};
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    if (!process.argv[2]) throw new Error("Usage: node webApp/scripts/serve.mjs <distribution-directory> [port]");
    const host = await serveDistribution(process.argv[2], {port: Number(process.argv[3] || 8080)});
    console.log(`Huddle: ${host.url}`);
}
