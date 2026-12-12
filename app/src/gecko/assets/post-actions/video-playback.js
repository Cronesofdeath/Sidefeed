(() => {
    const players = "shreddit-player, shreddit-player-2, [slot='post-media-container']";
    const events = ["play", "pause", "volumechange", "ended", "emptied"];
    const port = browser.runtime.connectNative("sidefeedPostActions");
    const observed = new Map();
    let pinned, originalLoop, source;
    let background = false;
    let connected = true;

    function addRoot(root, roots, videos) {
        if (roots.has(root)) return;
        roots.add(root);
        for (const video of root.querySelectorAll("video")) videos.add(video);
        for (const element of root.querySelectorAll("*")) {
            if (element.shadowRoot) addRoot(element.shadowRoot, roots, videos);
        }
    }

    function scan() {
        const roots = new Set([document]);
        const videos = new Set(document.querySelectorAll("video"));
        for (const player of document.querySelectorAll(players)) {
            addRoot(player, roots, videos);
            if (player.shadowRoot) addRoot(player.shadowRoot, roots, videos);
        }
        return {roots, videos};
    }

    function send(event, fields = {}) {
        if (connected) port.postMessage({event, ...fields});
    }

    function state() {
        return {playing: Boolean(pinned && !pinned.paused && !pinned.ended),
            muted: Boolean(pinned && pinned.muted)};
    }

    function release(pause) {
        if (!pinned) return;
        const video = pinned;
        pinned = undefined;
        for (const event of events) video.removeEventListener(event, mediaEvent);
        video.loop = originalLoop;
        if (pause) video.pause();
    }

    function checkPinned() {
        if (pinned && (!pinned.isConnected || pinned.ended || pinned.currentSrc !== source)) {
            release(background);
            send("ended");
        }
    }

    function mediaEvent(event) {
        if (background && event.target instanceof HTMLMediaElement && event.target !== pinned) {
            if (event.type === "play") event.target.pause();
            return;
        }
        checkPinned();
        if (event.target === pinned) send("state", state());
    }

    let scanTimer;
    function scheduleEnforcement() {
        if (background && !scanTimer) scanTimer = setTimeout(() => {
            scanTimer = undefined;
            if (background) enforce();
        }, 120);
    }

    function enforce() {
        checkPinned();
        const {roots, videos} = scan();
        for (const [root, observer] of observed) {
            if (roots.has(root)) continue;
            observer.disconnect();
            root.removeEventListener("play", mediaEvent, true);
            observed.delete(root);
        }
        for (const root of roots) {
            if (observed.has(root)) continue;
            root.addEventListener("play", mediaEvent, true);
            const observer = new MutationObserver(scheduleEnforcement);
            observer.observe(root, {childList: true, subtree: true});
            observed.set(root, observer);
        }
        for (const element of [...document.querySelectorAll("audio"), ...videos]) {
            if (element !== pinned && !element.paused) element.pause();
        }
    }

    function visibleArea(video) {
        if (!video.checkVisibility({visibilityProperty: true, opacityProperty: true})) return 0;
        const rect = video.getBoundingClientRect();
        return Math.max(0, Math.min(rect.right, innerWidth) - Math.max(0, rect.left)) *
            Math.max(0, Math.min(rect.bottom, innerHeight) - Math.max(0, rect.top));
    }

    port.onMessage.addListener(({command, request}) => {
        switch (command) {
            case "choose": {
                release(false);
                const candidates = [...scan().videos].filter(video => !video.paused && !video.ended)
                    .map(video => ({video, area: visibleArea(video)}))
                    .filter(candidate => candidate.area > 0)
                    .sort((a, b) => b.area - a.area);
                pinned = candidates[0]?.video;
                if (pinned) {
                    source = pinned.currentSrc;
                    originalLoop = pinned.loop;
                    for (const event of events) pinned.addEventListener(event, mediaEvent);
                }
                send("chosen", {request, ...state()});
                break;
            }
            case "foreground":
                background = false;
                clearTimeout(scanTimer);
                scanTimer = undefined;
                for (const [root, observer] of observed) {
                    observer.disconnect();
                    root.removeEventListener("play", mediaEvent, true);
                }
                observed.clear();
                if (pinned) pinned.loop = originalLoop;
                break;
            case "background":
                background = true;
                if (pinned) pinned.loop = false;
                enforce();
                break;
            case "release": release(false); break;
            case "stop": release(true); break;
            case "play": pinned?.play().catch(() => send("state", state())); break;
            case "pause": pinned?.pause(); break;
            case "mute": if (pinned) pinned.muted = !pinned.muted; break;
        }
    });
    installFeedGestures(send);
    port.onDisconnect.addListener(() => {
        connected = false;
        release(background);
    });
    window.addEventListener("pagehide", () => {
        release(true);
        send("ended");
    });
})();
