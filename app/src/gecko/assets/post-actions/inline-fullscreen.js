// Enlarge the loaded media node. Reparenting an iframe or creating a second
// player would discard its playhead and may trigger Reddit's app interstitial.
(() => {
    const postSelector = "shreddit-post,article[data-testid='post-container']";
    const mediaSlot = "[slot='post-media-container'],[data-testid='post-media-container'],shreddit-media-lightbox,shreddit-player,shreddit-player-2";
    const protectedArea = "shreddit-blurred-container:not([revealed]),[spoiler]:not([spoiler=false]),dialog,[role=dialog],form";
    const otherAction = "input,textarea,select,[contenteditable=true],[slot=title],[slot=text-body],shreddit-comment-action,[data-click-id=comments],[data-testid=comment-button]";

    function mediaAt(root, x, y, gif) {
        const roots = [root];
        for (const node of roots) {
            if (node instanceof Element && node.shadowRoot) roots.push(node.shadowRoot);
            for (const child of node.querySelectorAll("*")) {
                if (child.shadowRoot) roots.push(child.shadowRoot);
                if (!child.matches("video,iframe,img") || child.closest(protectedArea)) continue;
                const rect = child.getBoundingClientRect();
                if (rect.width < 96 || rect.height < 54 || x < rect.left || x >= rect.right ||
                    y < rect.top || y >= rect.bottom || !child.checkVisibility({visibilityProperty:true, opacityProperty:true})) continue;
                if (child instanceof HTMLVideoElement && child.readyState >= 2 && (gif || (!child.paused && !child.ended))) return child;
                if (child instanceof HTMLIFrameElement && child.src.startsWith("https://")) return child;
                if (child instanceof HTMLImageElement && child.naturalWidth && /\.gif(?:[?#]|$)/i.test(child.currentSrc)) return child;
            }
        }
    }

    function expand(media, event, gif) {
        const exit = () => {
            if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
        };
        const close = e => {
            if (e.isTrusted && e.target === media && !(media instanceof HTMLIFrameElement)) {
                e.preventDefault();
                e.stopImmediatePropagation();
                exit();
            }
        };
        const clean = () => {
            window.removeEventListener("click", close, true);
            window.removeEventListener("pagehide", clean);
            document.removeEventListener("fullscreenchange", changed);
        };
        const changed = () => {
            if (!document.fullscreenElement) clean();
        };
        event.preventDefault();
        event.stopImmediatePropagation();
        if (gif && media instanceof HTMLVideoElement && media.paused) media.play().catch(() => {});
        media.requestFullscreen().then(() => {
            if (!document.fullscreenElement) return;
            if (!(media instanceof HTMLVideoElement && media.controls)) window.addEventListener("click", close, true);
            window.addEventListener("pagehide", clean, {once:true});
            document.addEventListener("fullscreenchange", changed);
        }).catch(clean);
    }

    window.addEventListener("click", event => {
        if (!event.isTrusted || event.defaultPrevented || event.button !== 0 || !document.fullscreenEnabled ||
            document.fullscreenElement || event.altKey || event.metaKey || event.shiftKey || event.ctrlKey) return;
        const path = event.composedPath().filter(node => node instanceof Element);
        const post = path.find(node => node.matches(postSelector));
        if (!post || post.matches(protectedArea)) return;
        const inside = path.slice(0, path.indexOf(post));
        // On current Reddit the reveal marker is a slotted child in the shadow
        // tree, while the blur container itself can stay unmarked.
        const revealed = inside.some(node => node.matches("[slot=revealed]"));
        if (inside.some(node => node.matches(otherAction) ||
            (node.matches(protectedArea) && !(revealed && node.matches("shreddit-blurred-container"))))) return;
        const gif = inside.some(node => node.matches("shreddit-player[gif],shreddit-player-2[gif],[post-type=gif]")) ||
            post.getAttribute("post-type") === "gif";
        const slot = inside.find(node => node.matches(mediaSlot));
        const lightbox = inside.some(node => node.matches("shreddit-media-lightbox,a[href*='lightbox'],[data-click-id=media]"));
        const control = inside.find(node => node.matches("button,[role=button]"));
        if (control && !control.matches(mediaSlot) && !/^(?:expand|open|view) (?:image|media|gif|video)(?: in fullscreen)?$/i.test(control.getAttribute("aria-label") || "")) return;
        if (!slot && !lightbox && !inside.some(node => node.matches("video,img"))) return;
        const direct = inside.find(node => node instanceof HTMLVideoElement);
        const rect = direct?.getBoundingClientRect();
        const hit = rect && event.clientX >= rect.left && event.clientX < rect.right &&
            event.clientY >= rect.top && event.clientY < rect.bottom;
        const media = hit && direct.readyState >= 2 && (gif || !direct.paused) ? direct :
            mediaAt(slot || post, event.clientX, event.clientY, gif);
        if (!media) return;
        if (media instanceof HTMLVideoElement && (media.controls || (!gif && !media.loop && !lightbox))) return;
        if (media instanceof HTMLIFrameElement && !lightbox) return;
        expand(media, event, gif);
    }, true);
})();
