// Reddit nests toolbar actions in several groups with invisible placeholders.
// Measure only rendered controls. Shift the hit targets along with their icons.
(() => {
    const compact = matchMedia("(min-width: 280px) and (max-width: 540px)");
    let frame, nav;
    const rendered = new Map();
    const observer = new MutationObserver(schedule);
    function schedule() {
        if (!frame) frame = requestAnimationFrame(layout);
    }
    function layout() {
        frame = 0;
        const bar = document.querySelector("reddit-header-large nav");
        if (bar !== nav) {
            observer.disconnect();
            nav = bar;
            if (nav) observer.observe(nav, {childList:true, subtree:true});
        }
        const shifts = new Map();
        if (compact.matches && nav?.querySelector("#notifications-inbox-button")) {
            const search = nav.querySelector(":scope > div:has(reddit-search-large)");
            if (search && !search.matches(":focus-within")) {
                const targets = [search];
                const mid = nav.getBoundingClientRect().top + nav.clientHeight / 2;
                for (const item of nav.querySelectorAll("button, a[href], [role=button], #create-post, #notifications-inbox-button")) {
                    if (search.contains(item) || targets.some(t => t.contains(item))) continue;
                    const rect = item.getBoundingClientRect();
                    if (rect.width >= 28 && rect.width <= 56 && rect.height >= 28 &&
                        Math.abs(rect.y + rect.height / 2 - mid) < 10 &&
                        item.checkVisibility({visibilityProperty:true, opacityProperty:true})) targets.push(item);
                }
                if (targets.length !== 6) console.warn("Sidefeed toolbar widths", targets.map(t => t.localName + ":" + t.offsetWidth).join(","));
                const boxes = targets.map(el => {
                    const box = el.getBoundingClientRect();
                    return {el, x: box.x + box.width / 2 - (rendered.get(el) || 0)};
                }).sort((a,b) => a.x - b.x);
                if (boxes.length === 6 && boxes[1].el === search) {
                    boxes.forEach(({el,x},i) => shifts.set(el, (i + 0.5) * innerWidth / 6 - x));
                }
            }
        }
        for (const el of rendered.keys()) {
            if (!shifts.has(el)) {
                el.style.removeProperty("translate");
                rendered.delete(el);
            }
        }
        for (const [el, dx] of shifts) {
            if (Math.abs(dx - (rendered.get(el) ?? Infinity)) < 0.1) continue;
            el.style.setProperty("translate", dx + "px 0", "important");
            rendered.set(el, dx);
        }
    }
    window.addEventListener("resize", schedule);
    window.addEventListener("pageshow", schedule);
    document.addEventListener("focusin", schedule);
    document.addEventListener("focusout", schedule);
    document.addEventListener("DOMContentLoaded", schedule, {once:true});
    window.addEventListener("load", schedule, {once:true});
})();