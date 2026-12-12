(() => {
  const dialogs = "dialog, [role=dialog], [aria-modal=true], faceplate-dialog, faceplate-modal, rpl-modal-card";
  const promoHosts = "xpromo-nsfw-blocking-modal, xpromo-blocking-modal, shreddit-nsfw-blocking-modal, shreddit-blocking-modal, xpromo-bottom-sheet, shreddit-app-upsell, xpromo-top-button, xpromo-sticky-bottom, shreddit-xpromo-bottom-bar, shreddit-app-banner, xpromo-bottom-bar";
  const loaders = "shreddit-interstitials, shreddit-async-loader:is([bundlename*=xpromo i],[bundlename*=interstitial i],[bundlename*=nsfw i])";
  const promoAction = "a[href],button,[role=button]";
  const candidates = [dialogs, promoHosts, loaders].join(",");
  const shadowHosts = candidates + ",shreddit-app,reddit-header-large,reddit-header-small";
  const protectedControls = "form,input,select,iframe,a[href*='/login' i],a[href*='/register' i],a[href*='verif' i],a[href*='age-check' i]";
  const protectedText = /\b(?:log\s?in|sign\s?in|register|password|passkey|date of birth|birth\s?day|birth year|two.factor|verification code|age check|age assurance)\b|(?:verify|confirm|prove|check|enter) (?:that you are |your |my )?(?:age|birth|over|18)|are you (?:over|at least|18)|(?:yes[, ]+)?i(?: am|'m|’m) (?:over |at least )?18|age verification/i;
  const appCopy = /view in (?:the )?reddit app|get the best of reddit in (?:the )?app|\b(?:get|install|download|use|open|launch|switch to) (?:the )?(?:reddit |mobile )?app\b|\b(?:continue|view|open|read|available) (?:only )?(?:in|on|with) (?:the )?(?:reddit |mobile )?app\b/i;
  const mark = "data-sidefeed-app-prompt";
  const verificationCopy = /\bverify (?:that )?you(?:'re|’re| are) (?:over|at least) 18\b/i;
  const watched = new WeakSet();
  const pending = new Set();
  let timer, dirty = false;
  const webChoiceUsed = new WeakSet();
  const layerMark = "data-sidefeed-promo-layer";
  const pageDialogs = "rpl-modal-card,dialog[open],[aria-modal=true],[role=dialog],:popover-open:not([data-sidefeed-pinned])";
  let promotion;
  let otherDialog;
  function restorePage() {
    if (!promotion) return;
    const { card, layer } = promotion;
    // Reddit slots the card into a host that owns the backdrop in its own shadow tree.
    const active = card.isConnected && card.hasAttribute(mark) &&
      layer.childElementCount === 1 && layer.firstElementChild === card;
    layer.toggleAttribute(layerMark, active);
    otherDialog = active && Array.from(document.querySelectorAll(pageDialogs)).find(
      el => !layer.contains(el) && el.getClientRects().length
    );
    document.body?.toggleAttribute("data-sidefeed-promo-scroll", Boolean(active && !otherDialog));
    if (!active) promotion = undefined;
  }
  function trackPromotion(card) {
    const layer = card.parentElement;
    if (!card.matches("rpl-modal-card") || !layer?.matches("shreddit-app > div[id^='configured-xpromo-']") ||
        layer.childElementCount !== 1 || promotion?.card === card) return;
    promotion?.layer.removeAttribute(layerMark);
    promotion = { card, layer };
    restorePage();
  }
  function fragments(host) {
    const result = [host];
    for (let i = 0; i < result.length; i++) {
      const root = result[i];
      if (root.shadowRoot) result.push(root.shadowRoot);
      // A Reddit interstitial can wrap the whole page. Only inspect its own dialog.
      for (const el of root.querySelectorAll("*")) {
        if (el.shadowRoot) result.push(el.shadowRoot);
      }
    }
    return result;
  }
  function inspect(host) {
    if (!host.isConnected) return;
    if (host.querySelector("main,shreddit-post,shreddit-feed")) {
      host.removeAttribute(mark);
      return;
    }
    // A classified promotion may supply its own button shadow tree, without a modal.
    const roots = fragments(host);
    const text = roots.map(root => root.textContent || "").join(" ").replace(/\s+/g, " ");
    const labels = roots.flatMap(root => Array.from(root.querySelectorAll("[aria-label]"), el => el.getAttribute("aria-label"))).join(" ");
    const words = text + " " + (host.getAttribute("aria-label") || "") + " " + labels;
    const protectedGate = protectedText.test(words) || verificationCopy.test(words) || roots.some(root => root.querySelector(protectedControls));
    if (protectedGate || !appCopy.test(words)) {
      host.removeAttribute(mark);
      return;
    }
    // A dialog nested in a login or age check belongs to that outer flow.
    for (let parent = host; (parent = parent.parentElement || parent.getRootNode().host);) {
      if (!parent.matches(candidates)) continue;
      if (protectedText.test(parent.textContent) || verificationCopy.test(parent.textContent) || parent.querySelector(protectedControls)) {
        host.removeAttribute(mark);
        return;
      }
    }
    for (const root of roots) {
      const stay = Array.from(root.querySelectorAll("button:not(:disabled),a[href]")).find(el => {
        const label = (el.getAttribute("aria-label") || el.textContent || "").trim();
        return /^(?:continue|stay|view|open) (?:in|on) (?:the |this )?(?:browser|web|website)$/i.test(label) &&
          el.getAttribute("aria-disabled") !== "true" && (!el.href || el.href === location.href);
      });
      if (stay && !webChoiceUsed.has(stay)) {
        webChoiceUsed.add(stay);
        stay.click();
      }
      if (root instanceof HTMLDialogElement && root.open) root.close();
      for (const dlg of root.querySelectorAll("dialog[open]")) dlg.close();
      if (root instanceof ShadowRoot) watch(root);
    }
    if (!host.hasAttribute(mark)) host.setAttribute(mark, "");
    trackPromotion(host);
  }
  function queue(host) {
    pending.add(host);
    if (!timer && !document.hidden) timer = setTimeout(() => {
      timer = undefined;
      const batch = Array.from(pending);
      pending.clear();
      batch.forEach(inspect);
      if (promotion) restorePage();
    }, 30);
  }
  function discover(node) {
    if (!(node instanceof Element || node instanceof ShadowRoot || node instanceof Document)) return;
    if (node instanceof Element) markAction(node.closest(promoAction));
    for (const el of node.querySelectorAll(promoAction)) markAction(el);
    if (node instanceof Element && node.matches(candidates)) queue(node);
    for (const el of node.querySelectorAll(candidates)) queue(el);
    if (node.shadowRoot) watch(node.shadowRoot);
    for (const el of node.querySelectorAll(shadowHosts)) if (el.shadowRoot) watch(el.shadowRoot);
  }
  function markAction(el) {
    if (!el || el.closest("shreddit-comment, [slot='text-body'], [slot='title'], [slot='comment'], .md")) return;
    const words = (el.getAttribute("aria-label") || el.textContent || "").trim().replace(/\s+/g, " ");
    const match = /^(?:open|continue|view|read|launch|use|get|download|install|switch to)(?: in| on| with)? (?:the )?(?:reddit |mobile )?app[.!]?$/i.test(words);
    if (match) {
      for (let n = el; n; n = n.parentElement || n.getRootNode().host) {
        if (n.matches("shreddit-blurred-container, form") ||
            (n.matches(dialogs + "," + promoHosts) && (protectedText.test(n.textContent) ||
             verificationCopy.test(n.textContent) || n.querySelector(protectedControls)))) {
          el.removeAttribute("data-sidefeed-install-action");
          return;
        }
      }
    }
    el.toggleAttribute("data-sidefeed-install-action", match);
  }
  function watch(root) {
    if (watched.has(root)) return;
    watched.add(root);
    if (root instanceof ShadowRoot) {
      const style = document.createElement("style");
      style.textContent = "[" + mark + "],[data-sidefeed-install-action]{display:none!important}";
      root.append(style);
    }
    observer.observe(root, { subtree:true, childList:true, characterData:true, attributes:true,
      attributeFilter:["open","role","aria-modal","aria-label","href"] });
    discover(root);
  }
  const observer = new MutationObserver(records => {
    if (document.hidden) { dirty = true; return; }
    if (promotion && (!promotion.card.isConnected || (otherDialog && !otherDialog.isConnected) ||
        records.some(record => record.target === promotion.layer))) restorePage();
    for (const record of records) {
      const el = record.target.nodeType === 1 ? record.target : record.target.parentElement;
      if (record.type !== "childList" || record.addedNodes.length) markAction(el?.closest(promoAction));
      const owner = el?.closest(candidates);
      if (owner) queue(owner);
      const marked = el?.closest("[" + mark + "]");
      if (marked && marked !== owner) queue(marked);
      const shadowHost = record.target.getRootNode().host;
      if (shadowHost?.matches(candidates)) queue(shadowHost);
      for (const node of record.addedNodes) if (node.nodeType === 1 && node.isConnected) discover(node);
    }
  });
  let frame;
  const refresh = () => {
    if (document.hidden || frame) return;
    frame = requestAnimationFrame(() => {
      frame = undefined;
      dirty = false;
      discover(document);
      if (promotion) restorePage();
    });
  };
  watch(document);
  for (const tag of ["faceplate-modal", "shreddit-interstitials", "shreddit-blocking-modal", "shreddit-app"]) {
    customElements.whenDefined(tag).then(refresh);
  }
  document.addEventListener("visibilitychange", () => { if (dirty || pending.size) refresh(); });
  document.addEventListener("toggle", () => { if (promotion) restorePage(); }, true);
  window.addEventListener("pageshow", refresh);
})();
