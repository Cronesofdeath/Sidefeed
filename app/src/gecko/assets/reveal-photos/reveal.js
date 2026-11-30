(() => {
    const selector = "shreddit-blurred-container";
    const revealLabel = /^(?:(?:click|tap) to )?(?:view|show|reveal|see|unblur) (?:the )?(?:nsfw(?: content)?|(?:sensitive|mature|nsfw) (?:image|photo|video|media|post|content))$/i;
    const ageOrLogin = /\b(?:verify|verification|confirm your age|over 18|date of birth|log in|sign in)\b/i;
    const handled = new WeakSet();
    const observed = new WeakSet();

    function reveal(host) {
        if (document.hidden || !host.isConnected || host.closest("[spoiler]:not([spoiler=false])") ||
            host.getAttribute("reason") === "spoiler") return;
        const roots = [host.shadowRoot, host].filter(Boolean);
        if (host.shadowRoot && !observed.has(host.shadowRoot)) {
            observed.add(host.shadowRoot);
            new MutationObserver(() => reveal(host)).observe(host.shadowRoot, {
                subtree: true, childList: true, characterData: true, attributes: true,
                attributeFilter: ["aria-label", "disabled", "aria-disabled", "hidden"]
            });
        }
        if (roots.some(root => ageOrLogin.test(root.textContent) || root.querySelector("form,input"))) return;
        for (const root of roots) {
            for (const el of root.querySelectorAll("button,[role=button],span,div")) {
                if (handled.has(el) || el.matches(":disabled,[aria-disabled=true]") ||
                    !revealLabel.test((el.getAttribute("aria-label") || el.textContent).trim()) ||
                    !el.checkVisibility({visibilityProperty:true, opacityProperty:true})) continue;
                const rect = el.getBoundingClientRect();
                const x = rect.left + rect.width / 2, y = rect.top + rect.height / 2;
                const hit = el.getRootNode().elementFromPoint(x, y);
                if (!hit || !el.contains(hit) || !(document.elementFromPoint(x, y) === host ||
                    host.contains(document.elementFromPoint(x, y)))) continue;
                handled.add(el);
                el.click();
                return;
            }
        }
    }

    const inView = new IntersectionObserver(entries => {
        for (const entry of entries) if (entry.isIntersecting) reveal(entry.target);
    });
    function scan(node) {
        if (!(node instanceof Element || node instanceof Document)) return;
        const owner = node instanceof Element && node.closest(selector);
        if (owner) { inView.observe(owner); reveal(owner); }
        for (const host of node.querySelectorAll(selector)) inView.observe(host);
    }
    new MutationObserver(records => {
        for (const record of records) {
            if (record.type === "attributes") scan(record.target);
            else record.addedNodes.forEach(scan);
        }
    }).observe(document, {childList:true, subtree:true, attributes:true, attributeFilter:["reason", "nsfw", "spoiler"]});
    function refresh() {
        for (const host of document.querySelectorAll(selector)) reveal(host);
    }
    customElements.whenDefined(selector).then(() => requestAnimationFrame(refresh));
    document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
    scan(document);
})();
