(() => {
    const selector = "shreddit-blurred-container, [data-testid=nsfw-blur], [data-testid=nsfw-overlay]";
    const revealLabel = /^(?:(?:click|tap) to )?(?:view|show|reveal|see|unblur) (?:the )?(?:nsfw(?: content)?|(?:sensitive|mature|nsfw) (?:image|photo|video|media|post|content))$/i;
    const ageOrLogin = /\b(?:verify|verification|confirm your age|over 18|date of birth|log in|sign in)\b/i;
    const handled = new WeakMap();
    const queue = new Set();
    let frame;
    function schedule(host) {
        if (document.hidden) return;
        queue.add(host);
        if (!frame) frame = requestAnimationFrame(() => {
            frame = undefined;
            const batch = [...queue];
            queue.clear();
            for (const host of batch) reveal(host);
        });
    }
    const observed = new WeakSet();

    function reveal(host) {
        if (document.hidden || !host.isConnected || host.closest("[spoiler]:not([spoiler=false])") ||
            host.getAttribute("reason") === "spoiler" || host.matches("[revealed]:not([revealed=false])")) return;
        const roots = [host.shadowRoot, host].filter(Boolean);
        if (host.shadowRoot && !observed.has(host.shadowRoot)) {
            observed.add(host.shadowRoot);
            new MutationObserver(() => schedule(host)).observe(host.shadowRoot, {
                subtree: true, childList: true, characterData: true, attributes: true,
                attributeFilter: ["aria-label", "disabled", "aria-disabled", "hidden"]
            });
        }
        if (roots.some(root => ageOrLogin.test(root.textContent) || root.querySelector("form,input"))) return;
        const nsfw = host.matches('[reason="nsfw" i], [data-testid^="nsfw-"]') ||
            !!host.closest('shreddit-post[nsfw]:not([nsfw=false])');
        for (const root of roots) {
            for (const el of root.querySelectorAll("button,[role=button],span,div")) {
                const label = (el.getAttribute("aria-label") || el.textContent).trim().replace(/\s+/g, " ");
                const show = nsfw && /^(?:(?:click|tap) to )?(?:view|see|show|reveal|unblur)(?: (?:post|photo|image|video|media|content))?$/i.test(label);
                if (handled.get(el) === label || el.matches(":disabled,[aria-disabled=true]") ||
                    !(show || revealLabel.test(label)) ||
                    !el.checkVisibility({visibilityProperty:true, opacityProperty:true})) continue;
                const rect = el.getBoundingClientRect();
                const x = (Math.max(0, rect.left) + Math.min(innerWidth, rect.right)) / 2;
                const y = (Math.max(0, rect.top) + Math.min(innerHeight, rect.bottom)) / 2;
                const hit = el.getRootNode().elementFromPoint(x, y);
                if (!hit || !el.contains(hit) || !(document.elementFromPoint(x, y) === host ||
                    host.contains(document.elementFromPoint(x, y)))) continue;
                handled.set(el, label);
                el.click();
                return;
            }
        }
    }

    const inView = new IntersectionObserver(entries => {
        for (const entry of entries) if (entry.isIntersecting) schedule(entry.target);
    });
    // Search uses a CSS filter on the thumbnail rather than a reveal button.
    const thumbnail = "faceplate-img.thumbnail-blur";
    function markPreview(image) {
        const row = image.closest("search-telemetry-tracker[data-thingid]");
        if (!row) return;
        const tags = row.textContent + " " + Array.from(row.querySelectorAll("[aria-label]"),
            node => node.getAttribute("aria-label")).join(" ");
        image.toggleAttribute("data-sidefeed-preview",
            /\bnsfw\b/i.test(tags) && !/\bspoiler(?:s)?\b/i.test(tags) && !row.querySelector("[spoiler]:not([spoiler=false])"));
    }
    function scan(node) {
        if (!(node instanceof Element || node instanceof Document)) return;
        if (node instanceof Element && node.matches(thumbnail)) markPreview(node);
        for (const image of node.querySelectorAll(thumbnail)) markPreview(image);
        const owner = node instanceof Element && node.closest(selector);
        if (owner) { inView.observe(owner); schedule(owner); }
        for (const host of node.querySelectorAll(selector)) inView.observe(host);
    }
    new MutationObserver(records => {
        for (const record of records) {
            const owner = record.target.parentElement?.closest(selector);
            if (owner) schedule(owner);
            if (record.type === "attributes") {
                if (["aria-label", "disabled"].includes(record.attributeName) && !owner) continue;
                if (record.attributeName === "revealed" && !record.target.hasAttribute("revealed")) {
                    for (const root of [record.target, record.target.shadowRoot]) {
                        root?.querySelectorAll("button,[role=button],span,div").forEach(el => handled.delete(el));
                    }
                }
                scan(record.target);
            } else record.addedNodes.forEach(scan);
        }
    }).observe(document, {childList:true, subtree:true, attributes:true, attributeFilter:["reason", "nsfw", "spoiler", "revealed", "aria-label", "disabled"]});
    function refresh() {
        for (const image of document.querySelectorAll(thumbnail)) markPreview(image);
        for (const host of document.querySelectorAll(selector)) schedule(host);
    }
    window.addEventListener("pageshow", refresh);
    document.addEventListener("fullscreenchange", refresh);
    customElements.whenDefined("shreddit-blurred-container").then(() => requestAnimationFrame(refresh));
    document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
    scan(document);
})();
