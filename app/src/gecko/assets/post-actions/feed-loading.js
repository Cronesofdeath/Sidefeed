// Offscreen feed cards don't need to fetch full media or create embedded players
// immediately. Keep the first cards eager and leave active players alone.
(() => {
    const post = "shreddit-post";
    const media = "img,iframe,video";
    const seen = new WeakSet();
    function defer(element) {
        if (element instanceof HTMLVideoElement) {
            if (element.paused && !element.autoplay && !element.currentSrc) element.preload = "none";
        } else if (!element.hasAttribute("loading") && !element.complete) {
            element.loading = "lazy";
        }
    }
    let count = 0;
    function prepare(card) {
        if (seen.has(card) || !card.closest("shreddit-feed")) return;
        seen.add(card);
        if (++count <= 2) return;
        for (const el of card.querySelectorAll(media)) defer(el);
        for (const player of card.querySelectorAll("shreddit-player,shreddit-player-2")) {
            player.shadowRoot?.querySelectorAll("video").forEach(defer);
        }
    }
    function watch(feed) {
        if (seen.has(feed)) return;
        seen.add(feed);
        feed.querySelectorAll(post).forEach(prepare);
        new MutationObserver(records => {
            for (const record of records) for (const el of record.addedNodes) {
                if (!(el instanceof Element)) continue;
                if (el.matches(post)) prepare(el);
                else if (el.childElementCount && !el.closest(post)) el.querySelectorAll(post).forEach(prepare);
            }
        }).observe(feed, {childList: true, subtree: true});
    }
    function init() { document.querySelectorAll("shreddit-feed").forEach(watch); }
    document.addEventListener("DOMContentLoaded", init, {once: true});
    window.addEventListener("pageshow", init);
})();
