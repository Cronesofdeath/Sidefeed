// Gecko owns scrolling. Only send pull feedback for a single vertical gesture
// that began at the top of the page, outside media and nested scroll areas.
function installFeedGestures(send) {
    const options = {capture: true, passive: true};
    let start, distance = 0, frame = 0, sent = 0;
    function blocked() {
        return scrollY > 0 || document.fullscreenElement || document.hidden ||
            (visualViewport && (visualViewport.scale > 1.01 || visualViewport.offsetTop > 0)) ||
            document.querySelector("dialog[open], [aria-modal=true]:not([hidden])");
    }
    function end(release = false) {
        if (frame) cancelAnimationFrame(frame);
        if (sent || (release && distance)) {
            send("pull", {distance: release ? distance : 0, release});
        }
        frame = distance = sent = 0;
        start = undefined;
    }
    window.addEventListener("touchstart", event => {
        end();
        if (!event.isTrusted || event.touches.length !== 1 || blocked()) return;
        for (const node of event.composedPath()) {
            if (!(node instanceof Element) || node === document.scrollingElement) continue;
            if (node.matches("input,textarea,select,button,[contenteditable=true],video,iframe,shreddit-player,shreddit-player-2,gallery-carousel,shreddit-gallery-carousel") ||
                (node.scrollHeight > node.clientHeight && /^(auto|scroll)$/.test(getComputedStyle(node).overflowY))) return;
        }
        start = event.touches[0];
    }, options);
    window.addEventListener("touchmove", event => {
        if (!start) return;
        if (event.touches.length !== 1 || scrollY > 0) return end();
        const dy = event.touches[0].clientY - start.clientY;
        const dx = Math.abs(event.touches[0].clientX - start.clientX);
        if (dy < -6 || dx > Math.max(12, dy * 0.65)) return end();
        distance = Math.max(0, Math.min(220, Math.round(dy) - 10));
        if (!frame && distance !== sent) frame = requestAnimationFrame(() => {
            frame = 0;
            if (distance !== sent) send("pull", {distance: sent = distance, release: false});
        });
    }, options);
    window.addEventListener("touchend", event => {
        end(Boolean(start && event.isTrusted && !event.touches.length && !blocked()));
    }, options);
    for (const name of ["touchcancel", "pagehide", "blur"]) window.addEventListener(name, () => end(), options);

    // Android owns the status bar. Only blank space in Reddit's own header
    // accepts the shortcut, so Search and other controls still get both taps.
    let last, tap;
    window.addEventListener("touchstart", event => {
        tap = event.touches.length === 1 && event.touches[0].clientY < 92 ? event.touches[0] : null;
        if (!tap) last = null;
    }, options);
    window.addEventListener("touchcancel", () => { tap = last = null; }, options);
    window.addEventListener("touchend", event => {
        if (!tap || !event.isTrusted || event.touches.length || !event.changedTouches?.length ||
            document.fullscreenElement || scrollY < 1) { last = null; return; }
        const path = event.composedPath().filter(node => node instanceof Element);
        if (!path.some(n => n.matches("reddit-header-large,reddit-header-small,header nav")) ||
            path.some(n => n.matches("a,button,input,select,[role=button],[role=link],[contenteditable=true],reddit-search-large"))) {
            last = null;
            return;
        }
        const {clientX:x, clientY:y} = event.changedTouches[0];
        if (Math.hypot(x-tap.clientX, y-tap.clientY) > 10) { last = null; return; }
        if (last && event.timeStamp - last.time < 330 && Math.hypot(x-last.x, y-last.y) < 28) {
            browser.runtime.sendNativeMessage("sidefeedPostActions", "top").catch(() => {});
            last = null;
        } else last = {x,y,time:event.timeStamp};
    }, options);
}
