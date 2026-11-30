(() => {
  if (!(location.hostname === "reddit.com" || location.hostname.endsWith(".reddit.com"))) return;
  if (!globalThis.sidefeedSetFilters) {
    let options = {};
    let timer;
    const gateSelector = [
      "xpromo-nsfw-blocking-modal",
      "xpromo-blocking-modal",
      "shreddit-nsfw-blocking-modal",
      "shreddit-blocking-modal",
      "shreddit-interstitials[interstitial-type*=nsfw i]",
      "shreddit-interstitials[interstitial-type*=mature i]",
      "shreddit-interstitials[interstitial-type*=app i]",
      "shreddit-async-loader[bundlename*=nsfw i]",
      "xpromo-bottom-sheet",
      "shreddit-app-upsell",
      "faceplate-modal",
      "rpl-modal-card",
      "dialog",
      "[role='dialog']",
      "[aria-modal='true']",
    ].join(", ");
    const blurTargetSelector = "body > *, shreddit-app, shreddit-app > *, main, #main-content, #subgrid-container, shreddit-feed, shreddit-post, shreddit-blurred-container, [class*='blur' i], [class*='backdrop' i], [style*='blur' i], [inert], [aria-hidden='true']";
    const accountControls = "form, input[type=password], input[autocomplete=one-time-code], a[href*=login i], a[href*=verify i], a[href*=register i]";
    const accountText = /sign in|log in|password|two-factor|\b2fa\b|verification code|enter code/i;
    const gateText = /get the (?:reddit )?app|(?:view|continue|open) in (?:the )?(?:reddit )?app|get the best of reddit in the app|mature content|not intended for minors|unreviewed content/i;
    const nsfwWallText = /mature content|not intended for minors|unreviewed content|get the reddit app to continue|view in (?:the )?reddit app/i;
    const handled = new WeakSet();
    const hidden = new Map();
    const groups = {
      ads: `shreddit-ad-post, shreddit-async-loader[bundlename='comment_ad'], faceplate-tracker[noun='ad'],
        [data-faceplate-tracking-context*='"promoted":true']`,
      prompts: `xpromo-top-button, xpromo-nsfw-blocking-modal, xpromo-blocking-modal, shreddit-nsfw-blocking-modal,
        shreddit-blocking-modal, [data-sidefeed-app-prompt],
        shreddit-interstitials:is([interstitial-type*=app i], [interstitial-type*=nsfw i], [interstitial-type*=mature i]):not(:has(form, input[type='password'], a[href*='verify'], a[href*='login'])),
        shreddit-async-loader[bundlename*=nsfw i]:not(:has(form, input[type='password'], a[href*='verify'], a[href*='login'])),
        body:has(shreddit-post) :is(xpromo-bottom-sheet, shreddit-app-upsell):not(:has(form, input[type='password'], a[href*='verify'], a[href*='login']))`,
      extras: "shreddit-games, shreddit-devvit-daily-collection, shreddit-trending-carousel",
    };

    function ensureShadowStyle(root) {
      if (!(root instanceof ShadowRoot) || root.querySelector("style[data-sidefeed-unblur]")) return;
      const style = document.createElement("style");
      style.setAttribute("data-sidefeed-unblur", "");
      style.textContent = `
        xpromo-nsfw-blocking-modal, xpromo-blocking-modal, shreddit-nsfw-blocking-modal,
        shreddit-blocking-modal, [data-sidefeed-app-prompt] { display: none !important; }
        :host, :host > *, main, [inert], [class*="blur" i], [style*="blur" i] {
          filter: none !important;
          -webkit-filter: none !important;
          backdrop-filter: none !important;
          -webkit-backdrop-filter: none !important;
          pointer-events: auto !important;
        }
      `;
      root.appendChild(style);
    }

    function collectRoots(host) {
      const roots = [host];
      if (host.shadowRoot) roots.push(host.shadowRoot);
      for (let i = 0; i < roots.length && i < 32; i++) {
        const root = roots[i];
        if (!root.querySelectorAll) continue;
        for (const el of root.querySelectorAll("*")) {
          if (el.shadowRoot && roots.length < 64) roots.push(el.shadowRoot);
        }
      }
      return roots;
    }

    function dismissGates() {
      if (!/(?:^|;\s*)over18=1(?:;|$)/.test(document.cookie)) {
        document.cookie = "over18=1; domain=.reddit.com; path=/; max-age=31536000; SameSite=Lax";
      }
      const roots = [document];
      for (const h of document.querySelectorAll("shreddit-app, shreddit-async-loader, xpromo-nsfw-blocking-modal, shreddit-interstitials, shreddit-blurred-container, faceplate-modal, rpl-modal-card, reddit-header-large, reddit-header-small")) {
        if (h.shadowRoot) roots.push(h.shadowRoot);
      }
      const suppress = (host, subRoots) => {
        if (!handled.has(host)) {
          const controls = subRoots.flatMap(r => Array.from(r.querySelectorAll("button, a[href], [role=button]")));
          const stay = controls.find(control =>
            /^(?:(continue|open|view) (in|on) (the )?(web|browser|reddit website)|stay (in|on) (this browser|the web|the reddit website)|not now|close|dismiss|yes,? i.?m over 18|continue)$/i.test(
              (control.getAttribute("aria-label") || control.textContent || "").trim().replace(/\s+/g, " ")
            )
          );
          if (stay && !stay.matches(":disabled, [aria-disabled=true]")) {
            let safe = true;
            if (stay.matches("a")) {
              const url = new URL(stay.href, location.href);
              if (url.origin !== location.origin || url.pathname === "/" || /^\/(?:login|register|verify)(?:\/|$)/i.test(url.pathname)) safe = false;
            }
            if (safe) {
              handled.add(host);
              stay.click();
            }
          }
        }
        host.setAttribute("data-sidefeed-app-prompt", "");
        host.style.setProperty("display", "none", "important");
      };

      for (const root of roots) {
        for (const host of root.querySelectorAll(gateSelector)) {
          if (host.closest(accountControls)) continue;
          const subRoots = collectRoots(host);
          const text = subRoots.map(r => r.textContent || "").join(" ").trim().replace(/\s+/g, " ");
          if (!gateText.test(text) || accountText.test(text) || subRoots.some(r => r.querySelector(accountControls))) continue;
          suppress(host, subRoots);
        }
        for (const el of root.querySelectorAll("body > div, shreddit-async-loader, faceplate-partial, [class*='modal' i], [class*='overlay' i], [class*='interstitial' i]")) {
          if (el.hasAttribute("data-sidefeed-app-prompt") || el.closest(accountControls)) continue;
          if (el.matches("html, body, shreddit-app, main, #main-content, #subgrid-container, shreddit-feed, shreddit-post")) continue;
          const text = (el.textContent || "").trim().replace(/\s+/g, " ");
          if (!text || text.length > 420 || !nsfwWallText.test(text) || accountText.test(text)) continue;
          if (el.querySelector(accountControls) || el.querySelector("shreddit-post, shreddit-feed")) continue;
          suppress(el, collectRoots(el));
        }
        for (const node of root.querySelectorAll("a, button, [role='button'], [aria-label]")) {
          if (node.closest(gateSelector + ", " + accountControls)) continue;
          const label = (node.getAttribute("aria-label") || node.textContent || "").trim().replace(/\s+/g, " ").toLowerCase();
          if (/^(open app|(open|continue|view) in (the )?(reddit )?app|(get|download|use) (the )?(reddit )?app)$/.test(label)) {
            node.setAttribute("data-sidefeed-app-prompt", "");
            node.style.setProperty("display", "none", "important");
          }
        }
      }

      if (!document.querySelector(accountControls)) {
        for (const target of [document.documentElement, document.body]) {
          if (!target) continue;
          target.removeAttribute("inert");
          target.inert = false;
          const cs = getComputedStyle(target);
          if (cs.overflow === "hidden" || cs.overflowY === "hidden") {
            target.style.setProperty("overflow", "auto", "important");
            target.style.setProperty("overflow-y", "auto", "important");
          }
          if (cs.position === "fixed") target.style.setProperty("position", "static", "important");
          if (cs.filter.includes("blur(")) {
            target.style.setProperty("filter", "none", "important");
            target.style.setProperty("-webkit-filter", "none", "important");
          }
        }
        for (const root of roots) {
          for (const el of root.querySelectorAll(blurTargetSelector)) {
            if (el.hasAttribute("data-sidefeed-app-prompt")) continue;
            if (el.hasAttribute("inert")) { el.removeAttribute("inert"); el.inert = false; }
            if (el.getAttribute("aria-hidden") === "true" && !el.closest("dialog, [role='dialog']")) el.removeAttribute("aria-hidden");
            const cs = getComputedStyle(el);
            const f = cs.filter || "";
            const bf = cs.backdropFilter || cs.webkitBackdropFilter || "";
            if (f.includes("blur(") || bf.includes("blur(")) {
              if (bf.includes("blur(") && (cs.position === "fixed" || cs.position === "absolute") && !el.querySelector("shreddit-post, #main-content")) {
                el.setAttribute("data-sidefeed-app-prompt", "");
                el.style.setProperty("display", "none", "important");
              } else {
                el.style.setProperty("filter", "none", "important");
                el.style.setProperty("-webkit-filter", "none", "important");
                el.style.setProperty("backdrop-filter", "none", "important");
                el.style.setProperty("-webkit-backdrop-filter", "none", "important");
                el.style.setProperty("pointer-events", "auto", "important");
              }
            }
          }
        }
      }
    }

    const apply = () => {
      if (options.prompts) dismissGates();
      for (const [node, previous] of hidden) {
        if (!node.isConnected) hidden.delete(node);
        else if (!Object.entries(groups).some(([key, selector]) => options[key] && node.matches(selector))) {
          if (previous.value) node.style.setProperty("display", previous.value, previous.priority);
          else node.style.removeProperty("display");
          hidden.delete(node);
        }
      }
      for (const [key, selector] of Object.entries(groups)) {
        if (!options[key]) continue;
        for (const node of document.querySelectorAll(selector)) {
          if (hidden.has(node)) continue;
          hidden.set(node, {value: node.style.getPropertyValue("display"), priority: node.style.getPropertyPriority("display")});
          node.style.setProperty("display", "none", "important");
        }
      }
    };
    const observer = new MutationObserver(() => {
      if (timer !== undefined) return;
      timer = setTimeout(() => { timer = undefined; apply(); }, 150);
    });
    observer.observe(document.documentElement, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["class", "style", "inert", "aria-hidden"],
    });
    globalThis.sidefeedSetFilters = value => { options = value; apply(); };
  }
})();
