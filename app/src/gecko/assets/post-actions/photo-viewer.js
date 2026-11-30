(() => {
    const postSelector = "shreddit-post, article[data-testid='post-container']";
    const mediaSelector = "[slot='post-media-container'], shreddit-media-lightbox, gallery-carousel, [data-testid='post-media-container']";
    const controls = "input, textarea, select, video, [contenteditable=true]";
    let viewer;

    function isPostPhoto(image) {
        if (!(image instanceof HTMLImageElement) || !image.complete || !image.naturalWidth) return false;
        const url = new URL(image.currentSrc || image.src, location.href);
        return url.protocol === "https:" && ["i.redd.it", "preview.redd.it", "external-preview.redd.it"].includes(url.hostname);
    }

    function tappedPhoto(event) {
        const path = event.composedPath().filter(node => node instanceof Element);
        const post = path.find(node => node.matches(postSelector));
        if (!post) return;
        const inside = path.slice(0, path.indexOf(post));
        if (inside.some(node => node.matches(controls + ", shreddit-player, shreddit-blurred-container:not([revealed])"))) return;
        const direct = inside.find(isPostPhoto);
        const region = inside.find(node => node.matches(mediaSelector));
        if (!direct && !region) return;
        if (inside.some(node => node.matches("[slot='title'], [slot='full-post-link'], [data-click-id='comments'], [data-testid='comment-button'], shreddit-comment-action, a[href*='/comments/']:not([href*='lightbox'])"))) return;
        for (const node of inside) {
            if (node.matches("button, [role='button']") && !node.contains(direct || region) &&
                !node.matches(mediaSelector)) return;
            if (node.matches("a[href]") && !/^(?:www\.|old\.|new\.|sh\.)?reddit\.com$|^(?:i|preview|external-preview)\.redd\.it$/.test(node.hostname)) return;
        }
        if (direct && (region || direct.getBoundingClientRect().width >= 96)) return direct;
        if (!region) return;
        // Some mobile layouts put a transparent tap target over the actual image.
        const images = region.querySelectorAll("img");
        return Array.from(images).find(image => {
            if (!isPostPhoto(image)) return false;
            const r = image.getBoundingClientRect();
            return r.width >= 96 && r.height > 0 && event.clientX >= r.left && event.clientX < r.right &&
                event.clientY >= r.top && event.clientY < r.bottom;
        });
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
          img { display: block; width: 100%; height: 100%; min-width: 0; min-height: 0; object-fit: contain; }
          button { position: absolute; top: max(12px, env(safe-area-inset-top)); right: max(12px, env(safe-area-inset-right));
            width: 48px; height: 48px; border: 1px solid #ffffff70; border-radius: 50%; background: #171717da;
            color: white; font: 30px/1 sans-serif; display: grid; place-items: center; cursor: pointer; }
          button:focus-visible { outline: 2px solid white; outline-offset: 2px; }`;
        const image = document.createElement("img");
        image.alt = photo.alt;
        image.src = photo.currentSrc || photo.src;
        const close = document.createElement("button");
        close.type = "button";
        close.setAttribute("aria-label", "Close photo");
        close.textContent = "×";
        root.append(style, image, close);
        const previousFocus = document.activeElement;
        const cleanup = () => {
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
