(() => {
    const postSelector = "shreddit-post, article[data-testid='post-container']";
    const mediaSelector = "[slot='post-media-container'], shreddit-media-lightbox, gallery-carousel, shreddit-gallery-carousel, [data-testid='post-media-container']";
    const controls = "input, textarea, select, video, [contenteditable=true]";
    const photoHosts = ["i.redd.it", "preview.redd.it", "external-preview.redd.it"];
    let viewer;

    function photoUrl(source) {
        if (!source) return null;
        try {
            const url = new URL(source, location.href);
            return url.protocol === "https:" && photoHosts.includes(url.hostname) ? url : null;
        } catch {
            return null;
        }
    }

    function isPostPhoto(image) {
        return image instanceof HTMLImageElement && image.naturalWidth > 0 &&
            photoUrl(image.currentSrc || image.src) !== null;
    }

    function tappedPhoto(event) {
        const path = event.composedPath().filter(node => node instanceof Element);
        const post = path.find(node => node.matches(postSelector));
        if (!post) return;
        const inside = path.slice(0, path.indexOf(post));
        if (inside.some(node => node.matches(controls + ", shreddit-player, shreddit-player-2, shreddit-blurred-container:not([revealed])"))) return;
        const direct = inside.find(isPostPhoto);
        const region = inside.find(node => node.matches(mediaSelector));
        if (!direct && !region) return;
        if (inside.some(node => node.matches("[slot='title'], [data-click-id='comments'], [data-testid='comment-button'], shreddit-comment-action"))) return;
        if (!region && inside.some(node => node.matches("[slot='full-post-link'], a[href*='/comments/']:not([href*='lightbox'])"))) return;
        for (const node of inside) {
            if (node.matches("button, [role='button']") && !node.contains(direct || region) &&
                !node.matches(mediaSelector)) return;
            if (node.matches("a[href]") && !/^(?:www\.|old\.|new\.|sh\.)?reddit\.com$|^(?:i|preview|external-preview)\.redd\.it$/.test(node.hostname)) return;
        }
        if (direct && (region || direct.getBoundingClientRect().width >= 96)) return direct;
        if (!region) return;
        // Some mobile layouts put a transparent tap target over the actual image.
        const roots = [region];
        for (const root of roots) {
            if (root.shadowRoot) roots.push(root.shadowRoot);
            for (const child of root.querySelectorAll("*")) {
                if (child.shadowRoot) roots.push(child.shadowRoot);
            }
        }
        return roots.flatMap(root => Array.from(root.querySelectorAll("img"))).find(image => {
            if (!isPostPhoto(image)) return false;
            const r = image.getBoundingClientRect();
            return image.checkVisibility({visibilityProperty: true, opacityProperty: true}) &&
                r.width >= 96 && r.height > 0 && event.clientX >= r.left && event.clientX < r.right &&
                event.clientY >= r.top && event.clientY < r.bottom;
        });
    }

    function sharperSources(photo, current) {
        const candidates = new Set();
        const url = photoUrl(current);
        // An internal preview can share its filename with the original Reddit upload.
        // External previews are proxy IDs and must keep their signed URLs.
        if (url?.hostname === "preview.redd.it" && /^\/[\w-]+\.(?:avif|gif|jpe?g|png|webp)$/i.test(url.pathname)) {
            candidates.add("https://i.redd.it" + url.pathname);
        }
        const picture = photo.closest("picture");
        const sets = picture ? [...picture.querySelectorAll("source[srcset]"), photo] : [photo];
        const variants = sets.flatMap(element => (element.getAttribute("srcset") || "")
            .split(/,\s*(?=https:\/\/|\/)/).map(candidate => candidate.trim().split(/\s+/)));
        for (const [source, descriptor = "1x"] of variants.sort((a, b) => pixels(b[1]) - pixels(a[1]))) {
            const candidate = photoUrl(source);
            if (candidate) candidates.add(candidate.href);
        }
        const fallback = photoUrl(photo.src);
        if (fallback) candidates.add(fallback.href);
        candidates.delete(url?.href);
        return candidates;

        function pixels(descriptor = "1x") {
            return (parseFloat(descriptor) || 1) * (descriptor.endsWith("x") ? photo.naturalWidth : 1);
        }
    }

    function zoomPhoto(stage, image) {
        const pointers = new Map();
        let scale = 1, x = 0, y = 0;
        let width = 0, height = 0;
        const clamp = (value, limit) => Math.max(-limit, Math.min(limit, value));
        function draw() {
            x = clamp(x, Math.max(0, (width * scale - stage.clientWidth) / 2));
            y = clamp(y, Math.max(0, (height * scale - stage.clientHeight) / 2));
            image.style.transform = `translate(${x}px, ${y}px) scale(${scale})`;
        }
        function fit() {
            if (!image.naturalWidth || !stage.clientWidth || !stage.clientHeight) return;
            const ratio = Math.min(stage.clientWidth / image.naturalWidth, stage.clientHeight / image.naturalHeight);
            width = image.naturalWidth * ratio;
            height = image.naturalHeight * ratio;
            image.style.width = `${width}px`;
            image.style.height = `${height}px`;
            draw();
        }
        const observer = new ResizeObserver(fit);
        observer.observe(stage);
        image.addEventListener("load", fit);
        const point = event => {
            const bounds = stage.getBoundingClientRect();
            return {x: event.clientX - bounds.left - bounds.width / 2,
                y: event.clientY - bounds.top - bounds.height / 2};
        };
        const center = (a, b) => ({x: (a.x + b.x) / 2, y: (a.y + b.y) / 2});
        stage.addEventListener("pointerdown", event => {
            if (event.button !== 0 || pointers.size >= 2) return;
            stage.setPointerCapture(event.pointerId);
            pointers.set(event.pointerId, point(event));
        });
        stage.addEventListener("pointermove", event => {
            const previous = pointers.get(event.pointerId);
            if (!previous) return;
            const next = point(event);
            if (pointers.size === 2) {
                const other = [...pointers].find(([id]) => id !== event.pointerId)[1];
                const before = Math.hypot(previous.x - other.x, previous.y - other.y);
                const after = Math.hypot(next.x - other.x, next.y - other.y);
                const nextScale = Math.min(8, Math.max(1, scale * after / Math.max(1, before)));
                const start = center(previous, other), end = center(next, other);
                x = end.x - (start.x - x) * nextScale / scale;
                y = end.y - (start.y - y) * nextScale / scale;
                scale = nextScale;
            } else {
                x += next.x - previous.x;
                y += next.y - previous.y;
            }
            pointers.set(event.pointerId, next);
            draw();
        });
        for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) {
            stage.addEventListener(type, event => pointers.delete(event.pointerId));
        }
        return () => observer.disconnect();
    }

    function openPhoto(photo) {
        const host = document.createElement("div");
        host.setAttribute("role", "dialog");
        host.setAttribute("aria-modal", "true");
        host.setAttribute("aria-label", "Full-screen photo");
        const root = host.attachShadow({mode: "closed"});
        const style = document.createElement("style");
        style.textContent = `
          :host { all: initial; position: fixed; inset: 0; z-index: 2147483647; display: grid;
            place-items: center; background: #000; color-scheme: dark; }
          .stage { position: absolute; inset: 0; display: grid; place-items: center; overflow: hidden;
            touch-action: none; user-select: none; }
          img { display: block; max-width: none; max-height: none; pointer-events: none; }
          button { position: absolute; top: max(12px, env(safe-area-inset-top)); right: max(12px, env(safe-area-inset-right));
            width: 48px; height: 48px; border: 1px solid #ffffff70; border-radius: 50%; background: #171717da;
            color: white; font: 30px/1 sans-serif; display: grid; place-items: center; cursor: pointer; }
          button:focus-visible { outline: 2px solid white; outline-offset: 2px; }`;
        const image = document.createElement("img");
        const current = photo.currentSrc || photo.src;
        image.alt = photo.alt;
        image.src = current;
        const stage = document.createElement("div");
        stage.className = "stage";
        stage.append(image);
        const disposeZoom = zoomPhoto(stage, image);
        const close = document.createElement("button");
        close.type = "button";
        close.setAttribute("aria-label", "Close photo");
        close.textContent = "×";
        root.append(style, stage, close);
        const previousFocus = document.activeElement;
        const cleanup = () => {
            disposeZoom();
            document.removeEventListener("fullscreenchange", changed);
            window.removeEventListener("pagehide", cleanup);
            host.remove();
            viewer = undefined;
            if (previousFocus?.isConnected) previousFocus.focus({preventScroll: true});
        };
        const changed = () => {
            if (document.fullscreenElement === host) close.focus({preventScroll: true});
            else cleanup();
        };
        close.addEventListener("click", () => {
            if (document.fullscreenElement === host) document.exitFullscreen().catch(cleanup);
        });
        viewer = host;
        document.body.append(host);
        document.addEventListener("fullscreenchange", changed);
        window.addEventListener("pagehide", cleanup, {once: true});
        host.requestFullscreen().catch(cleanup);
        void (async () => {
            const minimumWidth = photo.naturalWidth;
            const minimumHeight = photo.naturalHeight;
            for (const source of sharperSources(photo, current)) {
                if (!host.isConnected) return;
                const upgrade = new Image();
                upgrade.src = source;
                try { await upgrade.decode(); } catch { continue; }
                if (!host.isConnected) return;
                if (upgrade.naturalWidth >= minimumWidth && upgrade.naturalHeight >= minimumHeight &&
                    (upgrade.naturalWidth > minimumWidth || upgrade.naturalHeight > minimumHeight)) {
                    image.src = source;
                    return;
                }
            }
        })();
    }

    window.addEventListener("click", event => {
        if (viewer || !document.fullscreenEnabled || document.fullscreenElement || !event.isTrusted ||
            event.button !== 0 || event.ctrlKey || event.altKey || event.shiftKey || event.metaKey) return;
        const image = tappedPhoto(event);
        if (!image) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        openPhoto(image);
    }, true);
})();
