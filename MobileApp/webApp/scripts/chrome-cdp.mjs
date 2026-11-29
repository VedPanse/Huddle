import {spawn} from "node:child_process";
import {mkdir, readFile, rm, writeFile} from "node:fs/promises";
import {join} from "node:path";

export const pause = (milliseconds) => new Promise((accept) => setTimeout(accept, milliseconds));
const disconnected = (message) => Object.assign(new Error(message), {fatal: true});

export async function until(action, description, timeout = 60_000) {
    const end = Date.now() + timeout;
    let last;
    while (Date.now() < end) {
        try {
            const value = await action();
            if (value) return value;
        } catch (error) {
            if (error.fatal) throw error;
            last = error;
        }
        await pause(100);
    }
    throw new Error(`Timed out waiting for ${description}${last ? `: ${last.message}` : ""}`);
}

class Connection {
    nextId = 0;
    closed = false;
    pending = new Map();
    listeners = new Map();
    eventWaiters = new Set();
    constructor(socket) {
        this.socket = socket;
        socket.addEventListener("message", ({data}) => {
            const message = JSON.parse(String(data));
            if (message.id) {
                const pending = this.pending.get(message.id);
                if (!pending) return;
                this.pending.delete(message.id);
                clearTimeout(pending.timer);
                if (message.error) pending.reject(new Error(JSON.stringify(message.error)));
                else pending.accept(message.result);
            } else {
                const key = `${message.sessionId || ""}:${message.method}`;
                for (const listener of this.listeners.get(key) || []) listener(message.params);
            }
        });
        socket.addEventListener("close", (event) => {
            this.closed = true;
            this.closeReason = `${event.code}: ${event.reason}`;
            if (process.env.HUDDLE_CDP_TRACE) console.log(`CDP connection closed: ${this.closeReason}`);
            for (const pending of this.pending.values()) {
                clearTimeout(pending.timer);
                pending.reject(disconnected(`Chrome closed its debugging connection (${event.code}: ${event.reason}).`));
            }
            this.pending.clear();
            for (const reject of this.eventWaiters) reject();
            this.eventWaiters.clear();
        });
    }
    send(method, params = {}, sessionId) {
        if (this.closed || this.socket.readyState !== WebSocket.OPEN) {
            return Promise.reject(disconnected(`Chrome debugging connection is closed (${this.closeReason || "socket unavailable"}).`));
        }
        return new Promise((accept, reject) => {
            const id = ++this.nextId;
            if (process.env.HUDDLE_CDP_TRACE) console.log(`CDP ${id} ${method}`);
            const timer = setTimeout(() => {
                this.pending.delete(id);
                reject(new Error(`Chrome command timed out: ${method}`));
            }, 90_000);
            timer.unref();
            this.pending.set(id, {accept, reject, timer});
            this.socket.send(JSON.stringify({id, method, params, ...(sessionId ? {sessionId} : {})}));
        });
    }
    on(method, listener, sessionId) {
        const key = `${sessionId || ""}:${method}`;
        if (!this.listeners.has(key)) this.listeners.set(key, new Set());
        this.listeners.get(key).add(listener);
        return () => this.listeners.get(key)?.delete(listener);
    }
    once(method, sessionId, predicate = () => true, timeout = 30_000) {
        if (this.closed) return Promise.reject(disconnected("Chrome debugging connection is closed."));
        return new Promise((accept, reject) => {
            const remove = this.on(method, (params) => {
                if (!predicate(params)) return;
                clearTimeout(timer);
                remove();
                this.eventWaiters.delete(closed);
                accept(params);
            }, sessionId);
            const closed = () => {
                clearTimeout(timer);
                remove();
                reject(disconnected(`Chrome closed while waiting for ${method}.`));
            };
            this.eventWaiters.add(closed);
            const timer = setTimeout(() => {
                remove();
                this.eventWaiters.delete(closed);
                reject(new Error(`Chrome event timed out: ${method}`));
            }, timeout);
            timer.unref();
        });
    }
}

export async function launchChrome(profileDirectory, executable = process.env.CHROME_BIN) {
    if (!executable) {
        if (process.platform === "darwin") executable = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
        else throw new Error("Set CHROME_BIN to a Chrome/Chromium executable.");
    }
    await mkdir(profileDirectory, {recursive: true});
    await rm(join(profileDirectory, "DevToolsActivePort"), {force: true});
    let diagnostics = "";
    let startupError;
    const processHandle = spawn(executable, ["--headless=new", "--remote-debugging-port=0", `--user-data-dir=${profileDirectory}`,
        "--no-first-run", "--no-default-browser-check", "--disable-background-networking", "--disable-component-update",
        "--disable-extensions", "--disable-sync", "--lang=en-US", "--window-size=1280,900", "--use-gl=angle",
        "--use-angle=swiftshader", "--enable-unsafe-swiftshader", "--enable-automation", "--no-service-autorun",
        "--disable-background-timer-throttling", "--disable-renderer-backgrounding", "--password-store=basic",
        "--use-mock-keychain", "about:blank"], {stdio: ["ignore", "ignore", "pipe"]});
    processHandle.stderr.on("data", (bytes) => { diagnostics = (diagnostics + bytes).slice(-16_384); });
    processHandle.once("error", (error) => { startupError = error; });
    processHandle.once("exit", (code, signal) => { diagnostics += `\nOwned Chrome exited: ${code}, ${signal}.\n`; });
    const endpoint = await until(async () => {
        if (startupError) throw startupError;
        if (processHandle.exitCode !== null) throw new Error(`Chrome exited: ${diagnostics}`);
        const [port, path] = (await readFile(join(profileDirectory, "DevToolsActivePort"), "utf8")).trim().split("\n");
        return `ws://127.0.0.1:${port}${path}`;
    }, "Chrome debugging endpoint", 20_000);
    const socket = new WebSocket(endpoint);
    await new Promise((accept, reject) => {
        socket.addEventListener("open", accept, {once: true});
        socket.addEventListener("error", reject, {once: true});
    });
    const connection = new Connection(socket);
    // Keep an inert target alive while app tabs are closed to release their OPFS handles.
    // Headless Chrome can otherwise quit between closing the last app and opening its replacement.
    const {targetId: anchorId} = await connection.send("Target.createTarget", {
        url: "data:text/html,<title>Huddle browser test</title>", newWindow: true, background: true,
    });
    const {sessionId: anchorSession} = await connection.send("Target.attachToTarget", {targetId: anchorId, flatten: true});
    await connection.send("Page.enable", {}, anchorSession);
    return {
        connection,
        async page(url) {
            const {targetId} = await connection.send("Target.createTarget", {url: "about:blank"});
            const {sessionId} = await connection.send("Target.attachToTarget", {targetId, flatten: true});
            const page = new Page(connection, targetId, sessionId);
            for (const domain of ["Page", "Runtime", "Network", "DOM", "Accessibility"]) await page.send(`${domain}.enable`);
            await page.send("Emulation.setDeviceMetricsOverride", {width: 1280, height: 900, deviceScaleFactor: 1, mobile: false});
            await page.send("Network.setCacheDisabled", {cacheDisabled: true});
            if (url) await page.navigate(url);
            return page;
        },
        async close() {
            await Promise.race([connection.send("Browser.close").catch(() => {}), pause(3_000)]);
            if (processHandle.exitCode === null) {
                await Promise.race([new Promise((accept) => processHandle.once("exit", accept)), pause(3_000)]);
                if (processHandle.exitCode === null) processHandle.kill("SIGKILL");
            }
            // macOS updater descendants may inherit the pipe after this owned Chrome has exited.
            processHandle.stderr.destroy();
            processHandle.unref();
        },
        diagnostics: () => diagnostics,
    };
}

export class Page {
    constructor(connection, targetId, sessionId) {
        this.connection = connection;
        this.targetId = targetId;
        this.sessionId = sessionId;
        this.errors = [];
        this.responses = [];
        connection.on("Runtime.exceptionThrown", (event) => this.errors.push(event.exceptionDetails), sessionId);
        connection.on("Network.responseReceived", (event) => this.responses.push(event.response), sessionId);
    }
    send(method, params) { return this.connection.send(method, params, this.sessionId); }
    once(method, predicate, timeout) { return this.connection.once(method, this.sessionId, predicate, timeout); }
    async navigate(url) {
        const {errorText} = await this.send("Page.navigate", {url});
        if (errorText) throw new Error(`Navigation failed: ${errorText}`);
        await until(() => this.evaluate("document.readyState === 'complete'"), "page load");
    }
    async evaluate(expression) {
        const result = await this.send("Runtime.evaluate", {expression, awaitPromise: true, returnByValue: true});
        if (result.exceptionDetails) {
            throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text);
        }
        return result.result.value;
    }
    async nodes() { return (await this.send("Accessibility.getFullAXTree")).nodes.filter((node) => !node.ignored); }
    async named(name, {role, last = false} = {}) {
        const match = typeof name === "string" ? (value) => value === name : (value) => name.test(value);
        return until(async () => {
            const nodes = (await this.nodes()).filter((node) => match(node.name?.value || "") &&
                (!role || node.role?.value?.toLowerCase() === role.toLowerCase()));
            return last ? nodes.at(-1) : nodes[0];
        }, `accessible control ${name}`);
    }
    async click(name, options) {
        const node = await this.named(name, options);
        await this.send("DOM.scrollIntoViewIfNeeded", {backendNodeId: node.backendDOMNodeId}).catch(() => {});
        const {model} = await this.send("DOM.getBoxModel", {backendNodeId: node.backendDOMNodeId});
        const quad = model.border;
        const x = (quad[0] + quad[2] + quad[4] + quad[6]) / 4;
        const y = (quad[1] + quad[3] + quad[5] + quad[7]) / 4;
        await this.clickAt(x, y);
    }
    async clickAt(x, y) {
        // Compose's canvas pointer routing needs the real hover position before a pressed event.
        await this.send("Input.dispatchMouseEvent", {type: "mouseMoved", x, y});
        await this.send("Input.dispatchMouseEvent", {type: "mousePressed", x, y, button: "left", buttons: 1, clickCount: 1});
        await pause(40);
        await this.send("Input.dispatchMouseEvent", {type: "mouseReleased", x, y, button: "left", buttons: 0, clickCount: 1});
        await pause(100);
    }
    async replaceText(value) {
        const field = await until(async () => (await this.nodes()).find((node) =>
            ["textbox", "textfield"].includes(node.role?.value?.toLowerCase())), "editable text field");
        const {model} = await this.send("DOM.getBoxModel", {backendNodeId: field.backendDOMNodeId});
        const [x, y, right, , , bottom] = model.border;
        await this.clickAt((x + right) / 2, (y + bottom) / 2);
        const modifiers = process.platform === "darwin" ? 4 : 2;
        await this.send("Input.dispatchKeyEvent", {type: "keyDown", key: "a", code: "KeyA", windowsVirtualKeyCode: 65, modifiers});
        await this.send("Input.dispatchKeyEvent", {type: "keyUp", key: "a", code: "KeyA", windowsVirtualKeyCode: 65, modifiers});
        await this.send("Input.insertText", {text: value});
    }
    async screenshot(path) {
        await this.send("Page.bringToFront");
        // A viewport resize requests a full Skia frame. A headless compositor snapshot of an idle
        // Wasm WebGL surface can otherwise contain only the last damaged regions.
        await this.send("Emulation.setDeviceMetricsOverride", {width: 1281, height: 900, deviceScaleFactor: 1, mobile: false});
        await pause(100);
        await this.send("Emulation.setDeviceMetricsOverride", {width: 1280, height: 900, deviceScaleFactor: 1, mobile: false});
        await pause(200);
        const {data} = await this.send("Page.captureScreenshot", {format: "png"});
        await writeFile(path, Buffer.from(data, "base64"));
    }
    async close() { await this.connection.send("Target.closeTarget", {targetId: this.targetId}); }
}
