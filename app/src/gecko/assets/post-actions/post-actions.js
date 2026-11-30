document.addEventListener("contextmenu", event => {
    if (!event.isTrusted || event.defaultPrevented) return;
    const path = event.composedPath().filter(node => node instanceof Element);
    const post = path.find(node => node.matches("shreddit-post[permalink], article[data-testid='post-container']"));
    if (!post) return;

    const inside = path.slice(0, path.indexOf(post));
    if (inside.some(node => node.matches("button, [role='button'], input, textarea, video, [contenteditable=true]"))) return;
    const originalLink = inside.find(node => node.matches("a[href]"));
    const fullPostLink = post.querySelector("a[slot='full-post-link'], a[data-testid='post-title']");
    if (originalLink && !originalLink.matches("[slot='full-post-link'], [slot='title'], [data-testid='post-title']")) {
        const path = new URL(originalLink.href, location.href).pathname;
        if (!/^\/r\/[^/]+\/comments\/[a-z0-9]+(?:\/|$)/i.test(path)) return;
    }
    const permalink = originalLink?.href || post.getAttribute("permalink") || fullPostLink?.href;
    if (!permalink) return;
    let target;
    try { target = new URL(permalink, location.href); } catch { return; }
    if (target.origin !== location.origin || !/^\/r\/[^/]+\/comments\/[a-z0-9]+(?:\/|$)/i.test(target.pathname)) return;

    event.preventDefault();
    event.stopImmediatePropagation();
    browser.runtime.sendNativeMessage("sidefeedPostActions", target.origin + target.pathname).catch(() => {});
}, {capture: true});

// Keep the feed's player attached while the native pane opens the ordinary post URL.
function feedVideo(root) {
    if (root instanceof HTMLVideoElement) return root;
    const direct = root.querySelector("video");
    if (direct) return direct;
    for (const node of [root, ...root.querySelectorAll("*")]) {
        if (node.shadowRoot) {
            const nested = feedVideo(node.shadowRoot);
            if (nested) return nested;
        }
    }
    return null;
}

// Keep both native buttons, including their keyboard and accessibility behavior.
// The spacer catches touches before they can bubble to the player's tap-to-pause handler.
function separatePlayerControls(player) {
    const roots = new Set();
    let spacer;
    const identify = (node, pattern) => {
        const attributes = ["aria-label", "title", "data-testid", "icon-name", "id", "class"];
        return [node, ...node.querySelectorAll("[icon-name],svg,title")].some(part =>
            attributes.some(key => pattern.test(part.getAttribute(key) || "")) ||
            (part.localName === "title" && pattern.test(part.textContent)));
    };
    const inspect = () => {
        if (spacer?.isConnected) return;
        const candidates = [];
        function scan(root) {
            if (!roots.has(root)) {
                roots.add(root);
                observer.observe(root, {childList:true, subtree:true});
            }
            candidates.push(...root.querySelectorAll("button,[role=button]"));
            for (const el of root.querySelectorAll("*")) if (el.shadowRoot) scan(el.shadowRoot);
        }
        scan(player);
        if (player.shadowRoot) scan(player.shadowRoot);
        const full = candidates.find(el => identify(el, /full.?screen|expand.video/i));
        if (!full) return;
        spacer = document.createElement("span");
        spacer.setAttribute("aria-hidden", "true");
        spacer.style.cssText = "display:inline-block!important;flex:0 0 20px!important;width:20px!important;align-self:stretch;min-height:32px;pointer-events:auto;touch-action:none";
        const stop = event => { event.preventDefault(); event.stopImmediatePropagation(); };
        for (const name of ["pointerdown","pointerup","click","dblclick","touchstart","touchend"]) {
            spacer.addEventListener(name, stop, {passive:false});
        }
        full.after(spacer);
    };
    const observer = new MutationObserver(inspect);
    inspect();
    return () => { observer.disconnect(); spacer?.remove(); };
}

function playbackControl(player, post) {
    const video = feedVideo(player);
    const region = post.querySelector("[slot='post-media-container']");
    if (!video || !region || region.querySelector("[data-sidefeed-play]")) return;
    const button = document.createElement("button");
    button.dataset.sidefeedPlay = "";
    button.type = "button";
    if (getComputedStyle(region).position === "static") region.style.position = "relative";
    button.style.cssText = "position:absolute;bottom:52px;right:10px;z-index:5;border:0;border-radius:20px;padding:8px 14px;background:#151515;color:white;font:600 14px system-ui";
    const sync = () => { button.textContent = video.paused ? "Play video" : "Pause video"; };
    button.onclick = event => {
        event.preventDefault();
        event.stopPropagation();
        if (video.paused) video.play().catch(error => {
            button.textContent = "Retry playback";
            button.title = error.message;
        });
        else video.pause();
    };
    sync();
    video.addEventListener("playing", sync);
    video.addEventListener("pause", sync);
    region.append(button);
}

const players = "shreddit-player, shreddit-player-2";
function enableVisiblePlayer(player) {
    const post = player.closest("shreddit-post");
    if (!post || !player.isConnected || document.hidden) return;
    const bounds = player.getBoundingClientRect();
    const x = bounds.left + bounds.width / 2;
    const y = bounds.top + bounds.height / 2;
    const front = document.elementFromPoint(x, y);
    if (front && (front === player || player.contains(front))) playbackControl(player, post);
}
const visiblePlayers = new IntersectionObserver(entries => {
    for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        enableVisiblePlayer(entry.target);
        for (const delay of [400, 1500, 4000]) setTimeout(() => enableVisiblePlayer(entry.target), delay);
    }
});
function discoverPlayers(node) {
    if (node.nodeType !== 1 && node.nodeType !== 9) return;
    if (node.matches?.(players)) visiblePlayers.observe(node);
    for (const player of node.querySelectorAll(players)) visiblePlayers.observe(player);
}
new MutationObserver(records => {
    for (const record of records) record.addedNodes.forEach(discoverPlayers);
}).observe(document, {childList:true, subtree:true});
discoverPlayers(document);
window.addEventListener("click", event => {
    if (!event.isTrusted || event.defaultPrevented || event.button !== 0 ||
        event.ctrlKey || event.metaKey || event.shiftKey || event.altKey ||
        location.pathname.includes("/comments/")) return;
    const path = event.composedPath().filter(node => node instanceof Element);
    const post = path.find(node => node.matches("shreddit-post"));
    if (!post) return;
    const inside = path.slice(0, path.indexOf(post));
    // Reddit's feed removes the reveal control after accepting the reader's tap.
    const cover = inside.find(node => node.matches("shreddit-blurred-container"));
    if (cover && inside.some(node => node.textContent.trim() === "View NSFW content")) {
        const revealButton = inside.slice(0, inside.indexOf(cover)).find(node => node.textContent.trim() === "View NSFW content");
        if (revealButton) {
            setTimeout(() => {
                if (revealButton.isConnected && revealButton.checkVisibility({visibilityProperty:true, opacityProperty:true})) return;
                const player = post.querySelector("shreddit-player");
                if (player) playbackControl(player, post);
            }, 350);
        }
        return;
    }
    const anchor = inside.find(node => node.matches("a[href]"));
    const permalink = post.getAttribute("permalink") || anchor?.href;
    if (!permalink) return;
    const target = new URL(permalink, location.href);
    const id = url => url.pathname.match(/^\/r\/[^/]+\/comments\/([a-z0-9]+)(?:\/|$)/i)?.[1];
    const actionLink = anchor && new URL(anchor.href, location.href);
    const action = (inside.some(node => node.matches("rpl-action-bar")) && actionLink &&
        actionLink.origin === target.origin && id(target) && id(actionLink) === id(target)) || inside.some(node =>
        node.matches("shreddit-comment-action, [data-testid='comment-button'], [data-click-id='comments'], [slot='comment-button']") ||
        /\b(go to comments|view comments|comments?)\b/i.test(node.getAttribute("aria-label") || "")
    );
    if (!action) return;
    const region = post.querySelector("[slot='post-media-container']");
    const player = post.querySelector("shreddit-player, shreddit-player-2, video") ||
        (region && (["video", "embed", "link"].includes(post.getAttribute("post-type")) ||
        region.querySelector("iframe, shreddit-embed, a[href^='https://']")) && region);
    if (!player || !player.getBoundingClientRect().height) return;
    if (target.origin !== location.origin) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    const media = feedVideo(player);
    const playing = media && !media.paused && !media.ended;
    const tagged = post.hasAttribute("nsfw") && post.getAttribute("nsfw") !== "false";
    const actionName = tagged ? "taggedDiscussion:" : "discussion:";
    browser.runtime.sendNativeMessage("sidefeedPostActions", actionName + target.href).then(opened => {
        if (!opened) return location.assign(target.href);
        // Promote the existing player to Gecko's top layer without detaching its video.
        const surface = region || player;
        const style = document.createElement("style");
        style.textContent = `
            [data-sidefeed-pinned]:popover-open {position:fixed!important;inset:0!important;
                width:100vw!important;height:100dvh!important;max-width:none!important;max-height:none!important;
                padding:0!important;border:0!important;margin:0!important;box-sizing:border-box;
                display:grid!important;place-items:center;background:black!important;overflow:hidden}
            [data-sidefeed-pinned]::backdrop {background:black}
            [data-sidefeed-pinned] :is(shreddit-player,shreddit-player-2,video,iframe) {
                width:100%!important;height:100%!important;max-height:100dvh!important;object-fit:contain}
            [data-sidefeed-pinned] [data-sidefeed-play] {display:none!important}
        `;
        document.documentElement.append(style);
        const previousPopover = surface.getAttribute("popover");
        surface.dataset.sidefeedPinned = "";
        surface.setAttribute("popover", "manual");
        surface.showPopover();
        const restoreControls = separatePlayerControls(player);
        const restorePinned = () => {
            if (!document.fullscreenElement && surface.isConnected && !surface.matches(":popover-open")) surface.showPopover();
        };
        document.addEventListener("fullscreenchange", restorePinned);
        const resume = () => {
            if (playing && !document.hidden && media.paused && !media.ended) media.play().catch(() => {});
        };
        requestAnimationFrame(resume);
        const retry = setTimeout(resume, 350);
        const restore = () => {
            restoreControls();
            clearTimeout(retry);
            document.removeEventListener("fullscreenchange", restorePinned);
            if (surface.matches(":popover-open")) surface.hidePopover();
            if (previousPopover === null) surface.removeAttribute("popover");
            else surface.setAttribute("popover", previousPopover);
            delete surface.dataset.sidefeedPinned;
            style.remove();
        };
        browser.runtime.sendNativeMessage("sidefeedPostActions", "waitForDiscussionClose").then(restore, restore);
    }, () => location.assign(target.href));
}, {capture: true});

function isDiscussionPane() {
    const id = location.pathname.match(/^\/r\/[^/]+\/comments\/([a-z0-9]+)/i)?.[1];
    if (!id) return false;
    if (location.hash === "#sidefeed-discussion") {
        try { sessionStorage.setItem("sidefeed-discussion-post", id); } catch {}
        return true;
    }
    try { return sessionStorage.getItem("sidefeed-discussion-post") === id; } catch { return false; }
}
if (isDiscussionPane()) {
    // Keep Reddit's live comment tree and its event handlers. Collapse only its surrounding
    // layout. Dialogs remain available for sign-in, moderation actions and other account checks.
    const style = document.createElement("style");
    style.textContent = `
        reddit-header-large,reddit-header-small,header:has(a[href="/"]),
        shreddit-post[permalink]:not(:has(shreddit-comment-tree,dialog,[role=dialog])) {display:none!important}
        [data-sidefeed-thread-path] > :not([data-sidefeed-thread-path],[data-sidefeed-thread],dialog,[role=dialog],[aria-modal=true],:has(dialog,[role=dialog],[aria-modal=true])) {display:none!important}
        [data-sidefeed-thread-path]:not(html):not(body) {display:block!important;position:static!important;
            width:100%!important;max-width:none!important;min-width:0!important;margin:0!important;padding:0!important}
        html:has([data-sidefeed-thread]) {
            scroll-padding:0!important; font-size:87.5%!important;
            text-size-adjust:100%; -moz-text-size-adjust:100%; color-scheme:light dark;
        }
        html.theme-dark {color-scheme:dark}
        html.theme-light {color-scheme:light}
        html:has([data-sidefeed-thread]), [data-sidefeed-thread-path], [data-sidefeed-thread] {
            --color-neutral-background:light-dark(#fafafa,#18181b)!important;
            --color-neutral-content:light-dark(#303036,#e4e4e7)!important;
            --color-neutral-content-weak:light-dark(#56565e,#b2b2ba)!important;
            --color-neutral-content-strong:light-dark(#17171a,#fafafa)!important;
            background-color:var(--color-neutral-background)!important;
            color:var(--color-neutral-content)!important;
        }
        [data-sidefeed-thread] {box-sizing:border-box;margin:0!important;width:100%!important;min-width:0!important}
        [data-sidefeed-thread] [slot="comment"] {color:var(--color-neutral-content)!important;line-height:1.45}
        .sidefeed-thread-tools {display:flex;align-items:center;gap:.75rem;padding:.5rem 1rem}
        .sidefeed-thread-tools > * {min-width:0;box-sizing:border-box;height:2.75rem;padding:0 .65rem;
            border:1px solid color-mix(in srgb,currentColor 25%,transparent);border-radius:.7rem;
            font:inherit;background:var(--color-neutral-background);color:var(--color-neutral-content)}
        .sidefeed-thread-tools input {flex:1}
    `;
    function installStyle() {
        if (document.documentElement && !style.isConnected) document.documentElement.append(style);
    }
    installStyle();
    let current;
    let toolbar;
    function ensureControls() {
        if (!current?.isConnected) return;
        const hasSort = current.querySelector('shreddit-sort-dropdown,shreddit-comment-sort,button[aria-label*="comment sort" i],button[aria-label*="sort comments" i]');
        const hasSearch = current.querySelector('shreddit-comment-search,reddit-comment-search,button[aria-label*="search comment" i],input[placeholder*="search comment" i]');
        if (!toolbar) {
            toolbar = document.createElement("form");
            toolbar.className = "sidefeed-thread-tools";
            const sort = document.createElement("select");
            sort.setAttribute("aria-label", "Sort comments");
            const page = new URL(location.href);
            for (const mode of ["best","top","new","controversial","old","qa"]) {
                const option = new Option(mode === "qa" ? "Q&A" : mode[0].toUpperCase() + mode.slice(1), mode);
                sort.add(option);
            }
            sort.value = page.searchParams.get("sort") || "best";
            sort.onchange = () => {
                page.searchParams.set("sort", sort.value);
                page.hash = "sidefeed-discussion";
                location.assign(page.href);
            };
            const search = document.createElement("input");
            search.type = "search";
            search.placeholder = "Find in loaded replies";
            search.setAttribute("aria-label", search.placeholder);
            search.enterKeyHint = "search";
            toolbar.onsubmit = event => {
                event.preventDefault();
                const term = search.value.trim();
                if (!term) return;
                search.blur();
                if (!window.find(term, false, false, true)) {
                    search.setCustomValidity("No match in the loaded replies.");
                    search.reportValidity();
                }
            };
            search.oninput = () => search.setCustomValidity("");
            toolbar.append(sort, search);
        }
        const [sort, search] = toolbar.children;
        sort.hidden = Boolean(hasSort);
        search.hidden = Boolean(hasSearch);
        if (hasSort && hasSearch) { toolbar.remove(); return; }
        if (toolbar.parentElement !== current) current.prepend(toolbar);
    }
    function focusThread() {
        const tree = document.querySelector("shreddit-comment-tree") || document.querySelector("shreddit-comment")?.parentElement;
        if (!tree || tree === current || !document.body?.contains(tree)) return;
        if (!style.isConnected) document.documentElement.append(style);
        document.querySelectorAll("[data-sidefeed-thread-path]").forEach(el => el.removeAttribute("data-sidefeed-thread-path"));
        current?.removeAttribute("data-sidefeed-thread");
        // Reddit mounts sorting and search beside the comment tree, inside its main column.
        current = tree.closest("main, [role=main]") || tree.parentElement;
        let viewport = document.querySelector('meta[name="viewport"]');
        if (!viewport && document.head) {
            viewport = document.createElement("meta");
            viewport.name = "viewport";
            viewport.content = "width=device-width, initial-scale=1";
            document.head.append(viewport);
        }
        current.dataset.sidefeedThread = "";
        for (let el = current.parentElement; el; el = el.parentElement) el.dataset.sidefeedThreadPath = "";
        ensureControls();
        window.scrollTo(0, 0);
    }
    new MutationObserver(() => {
        installStyle();
        if (!current?.isConnected) focusThread();
        else ensureControls();
    }).observe(document, {childList:true, subtree:true});
    focusThread();
}
