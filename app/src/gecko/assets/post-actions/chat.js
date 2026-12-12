// Reddit Chat renders the inbox and conversation side by side in an open shadow root.
// Keep Reddit's controls, draft and scroll position intact when switching panes.
(() => {
    if (location.hostname !== "www.reddit.com" && location.hostname !== "reddit.com") return;
    const phone = matchMedia("(max-width: 640px)");
    const installed = new WeakSet();

    function adapt(app) {
        const root = app.shadowRoot;
        const nav = root?.querySelector("rs-rooms-nav");
        const row = nav?.parentElement;
        if (!row || installed.has(row)) return;
        installed.add(row);
        const back = document.createElement("button");
        back.type = "button";
        back.textContent = "‹  Chats";
        back.className = "sf-inbox";
        const style = document.createElement("style");
        style.textContent = `
            .sf-inbox {display:none}
            @media (max-width:640px) {
                :host, .sf-row {height:var(--sf-height,100dvh) !important; max-height:var(--sf-height,100dvh) !important;min-height:0 !important}
                .sf-row > div > :is(rs-room-creation,rs-room,rs-direct-chat-creation) {height:100% !important; max-height:100% !important; min-height:0 !important}
                .sf-row {display:flex !important; flex-direction:column !important;
                    width:100% !important; min-width:0 !important; overflow:hidden}
                .sf-row > rs-rooms-nav {width:100% !important; flex:1 1 auto !important;
                    min-height:0 !important; max-width:none !important; border:none !important}
                .sf-row:is([data-inbox],:has(>rs-welcome-screen)) > :not(rs-rooms-nav) {display:none !important}
                .sf-row:not([data-inbox]):not(:has(>rs-welcome-screen)) > rs-rooms-nav {display:none !important}
                .sf-row > .sf-inbox {display:block; flex:0 0 42px; text-align:start;
                    background:transparent; color:inherit; border:0; padding:0 16px;
                    border-bottom:1px solid color-mix(in srgb,currentColor 16%,transparent);
                    font:600 16px system-ui}
                .sf-row > :is(div,main,rs-room) {width:100% !important; max-width:none !important;
                    height:calc(var(--sf-height,100dvh) - 42px) !important; max-height:calc(var(--sf-height,100dvh) - 42px) !important; overflow:auto; flex:1 1 0 !important; min-width:0 !important; min-height:0 !important}
            }`;
        root.append(style);
        row.classList.add("sf-row");
        row.prepend(back);
        back.onclick = () => row.setAttribute("data-inbox", "");
        nav.addEventListener("click", e => {
            if (e.composedPath().some(n => n.matches?.("li,rs-room-creation-button,a[href*='/chat/'],rs-room-list-item"))) {
                row.removeAttribute("data-inbox");
            }
        }, true);
    }

    // The desktop popover has a fixed minimum width. Use Reddit's own chat
    // route instead, so the Android Back action can restore the feed.
    window.addEventListener("click", event => {
        if (!phone.matches || !event.isTrusted || event.button !== 0) return;
        const path = event.composedPath();
        if (!path.some(n => n.matches?.("reddit-header-large,reddit-header-small"))) return;
        if (!path.some(n => n.matches?.('[id*="chat" i],[aria-label*="chat" i],[href^="/chat"],[data-testid*="chat" i],[icon-name="chat"],[name="chat"]') ||
            (n.matches?.("button,a,rpl-tooltip") && /^(open )?chat$/i.test(n.textContent.trim())))) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        location.assign("/chat/");
    }, true);

    if (!location.pathname.startsWith("/chat")) return;
    function resize() {
        const app = document.querySelector("reddit-chat-fullscreen rs-app");
        if (!app) return;
        const height = Math.round(window.visualViewport?.height || innerHeight);
        app.style.setProperty("--sf-height", height + "px");
        adapt(app);
    }
    window.visualViewport?.addEventListener("resize", resize);
    window.addEventListener("resize", resize);
    window.addEventListener("pageshow", resize);
    const observer = new MutationObserver(() => {
        const app = document.querySelector("reddit-chat-fullscreen rs-app");
        if (!app) return;
        resize();
        if (app.shadowRoot?.querySelector(".sf-row")) observer.disconnect();
        else if (app.shadowRoot) observer.observe(app.shadowRoot, {childList:true, subtree:true});
    });
    observer.observe(document, {childList:true, subtree:true});
    window.addEventListener("load", resize, {once:true});
    setTimeout(() => { observer.disconnect(); resize(); }, 15000);
})();
