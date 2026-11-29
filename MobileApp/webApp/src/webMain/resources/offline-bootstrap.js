/* Installation metadata belongs to the shell cache, separate from the user's Room/OPFS documents. */
(() => {
    const script = document.currentScript;
    const prepared = document.querySelector('meta[name="huddle-offline-build"]')?.content === "ready";
    if (!prepared || !script || !isSecureContext || !("serviceWorker" in navigator)) return;
    const base = new URL("./", script.src);
    let banner;
    let dismissTimer;
    let retrying = false;
    let stopObservingUpdate = () => {};
    let stopObservingWorker = () => {};

    function dismiss() {
        clearTimeout(dismissTimer);
        banner?.remove();
        banner = null;
    }
    function show(message, {retry = false, expires = false} = {}) {
        dismiss();
        banner = document.createElement("aside");
        banner.id = "huddle-offline-notice";
        banner.setAttribute("role", "status");
        banner.setAttribute("aria-live", "polite");
        const text = document.createElement("span");
        text.textContent = message;
        banner.append(text);
        if (retry) {
            const button = document.createElement("button");
            button.textContent = "Try again";
            button.addEventListener("click", () => { if (!retrying) start(true); });
            banner.append(button);
        }
        const close = document.createElement("button");
        close.textContent = "Close";
        close.setAttribute("aria-label", "Close offline setup message");
        close.addEventListener("click", dismiss);
        banner.append(close);
        document.body.append(banner);
        if (expires) dismissTimer = setTimeout(dismiss, 8_000);
    }
    function message(worker, type, timeout = 3_000) {
        if (!worker) return Promise.resolve(null);
        return new Promise((accept) => {
            const channel = new MessageChannel();
            const timer = setTimeout(() => { channel.port1.close(); accept(null); }, timeout);
            channel.port1.onmessage = ({data}) => { clearTimeout(timer); channel.port1.close(); accept(data); };
            worker.postMessage({type}, [channel.port2]);
        });
    }
    async function announceReady(worker, waiting = false) {
        const status = await message(worker, "HUDDLE_OFFLINE_READY_NOTICE");
        if (!status?.ready) throw new Error("Offline installation is incomplete.");
        if (status.announce) show(waiting ? "An update is ready. Close Huddle to use it." : "Huddle is ready offline.", {expires: true});
        else dismiss();
    }
    function observe(worker, registration, hadReady) {
        stopObservingWorker();
        show(hadReady ? "Preparing a Huddle update…" : "Preparing Huddle for offline use…");
        const changed = async () => {
            if (worker.state === "installed" && registration.waiting) await announceReady(worker, true);
            if (worker.state === "activated") await announceReady(worker);
            if (worker.state === "redundant") show(hadReady ? "The update couldn't be prepared. You can keep using Huddle." :
                "Offline setup didn't finish. Try again.", {retry: true});
        };
        const listener = () => changed().catch(() => show("Offline setup didn't finish. Try again.", {retry: true}));
        worker.addEventListener("statechange", listener);
        stopObservingWorker = () => worker.removeEventListener("statechange", listener);
        listener();
    }
    async function start(retry = false) {
        retrying = true;
        let hadReady = false;
        try {
            const existing = await navigator.serviceWorker.getRegistration(base.href);
            hadReady = Boolean((await message(existing?.active, "HUDDLE_OFFLINE_STATUS"))?.ready);
            if (!hadReady || retry) show("Preparing Huddle for offline use…");
            const registration = await navigator.serviceWorker.register(new URL("sw.js", base), {
                scope: base.pathname, updateViaCache: "none",
            });
            stopObservingUpdate();
            const found = () => {
                if (registration.installing) observe(registration.installing, registration, hadReady);
            };
            registration.addEventListener("updatefound", found);
            stopObservingUpdate = () => registration.removeEventListener("updatefound", found);
            if (registration.installing) observe(registration.installing, registration, hadReady);
            else if (registration.waiting) await announceReady(registration.waiting, true);
            else if (registration.active) {
                if (!hadReady) {
                    const repaired = await message(registration.active, "HUDDLE_OFFLINE_REPAIR", 180_000);
                    if (!repaired?.ready) throw new Error("Offline repair could not finish.");
                    await message(registration.active, "HUDDLE_OFFLINE_READY_NOTICE");
                    show("Huddle is ready offline.", {expires: true});
                } else await announceReady(registration.active);
            }
        } catch (error) {
            if (!hadReady) show("Offline setup didn't finish. Try again.", {retry: true});
            else dismiss();
            console.warn("Huddle could not prepare offline loading.", error);
        } finally { retrying = false; }
    }
    if (document.readyState === "complete") start();
    else window.addEventListener("load", () => start(), {once: true});
})();
