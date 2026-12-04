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
