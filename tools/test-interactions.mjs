import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import vm from "node:vm";

const run = (file, context) => vm.runInNewContext(
    readFileSync(new URL("../app/src/gecko/assets/" + file, import.meta.url), "utf8"), context);

const events = {};
const window = {addEventListener: (name, cb) => {
    const previous = events[name];
    events[name] = previous ? (e) => { previous(e); cb(e); } : cb;
}};
let count = 0;
const document = {
    createElement: () => ({style: {}, setAttribute() {}, remove() {}}),
    documentElement: {append() {}}, querySelector: () => null,
};
const context = {document, window, scrollY: 0, visualViewport: {scale: 1, offsetTop: 0},
    requestAnimationFrame: () => 1, cancelAnimationFrame() {},
    browser: {runtime: {sendNativeMessage: async (channel, action) => {
        assert.equal(channel, "sidefeedPostActions");
        assert.equal(action, "top");
    }}}};
run("post-actions/pull-refresh.js", context);
context.installFeedGestures((name, state) => {
    assert.equal(name, "pull");
    if (state.release && state.distance >= 96) count++;
});
function pull(x, y, fingers = 1, cancel = false) {
    function emit(name, n, clientX, clientY) {
        events[name]({isTrusted: true, composedPath: () => [], touches: Array(n).fill({clientX, clientY})});
    }
    emit("touchstart", 1, 0, 0);
    emit("touchmove", fingers, x, y);
    if (cancel) events.touchcancel();
    emit("touchend", 0);
}
pull(0, 87);
pull(120, 100);
pull(0, 100, 2);
pull(0, 100, 1, true);
context.scrollY = 20;
pull(0, 120);
context.scrollY = 0;
context.visualViewport.scale = 2;
pull(0, 120);
context.visualViewport.scale = 1;
document.fullscreenElement = {};
pull(0, 120);
delete document.fullscreenElement;
assert.equal(count, 0);
pull(0, 110);
assert.equal(count, 1);

let clicks = 0;
const button = {
    textContent: "View", getAttribute: () => null, matches: () => false,
    checkVisibility: () => true, getBoundingClientRect: () => ({top: 0, left: 0, bottom: 40, right: 80}),
    getRootNode: () => document, contains: el => el === button, click: () => clicks++,
};
const host = {
    isConnected: true, closest: () => null, matches: sel => sel.includes("nsfw"),
    getAttribute: () => null, querySelector: () => null, querySelectorAll: () => [button],
    contains: el => el === button, textContent: "",
};
document.elementFromPoint = () => button;
let preview;
const row = {textContent: "NSFW", querySelectorAll: () => [], querySelector: () => null};
const thumbnail = {closest: () => row, toggleAttribute: (_, value) => { preview = value; }};
document.querySelectorAll = selector => selector.includes("thumbnail-blur") ? [thumbnail] : [host];
document.addEventListener = (name, cb) => { events[name] = cb; };
const frames = [];
run("reveal-photos/reveal.js", {
    document, window, innerWidth: 360, innerHeight: 720,
    Element: class {}, Document: class {}, customElements: {whenDefined: () => new Promise(() => {})},
    MutationObserver: class {observe() {}}, IntersectionObserver: class {observe() {}},
    requestAnimationFrame: cb => frames.push(cb),
});
function show(name) { events[name](); frames.shift()(); }
for (const label of ["Log in", "Confirm your age", "Verify your age"]) {
    host.textContent = label;
    show("pageshow");
}
host.textContent = "";
host.getAttribute = () => "spoiler";
show("pageshow");
assert.equal(clicks, 0);
host.getAttribute = () => "nsfw";
show("pageshow");
show("pageshow");
assert.equal(clicks, 1);
button.textContent = "Show sensitive media";
show("fullscreenchange");
assert.equal(clicks, 2);
assert.equal(preview, true);
row.textContent = "NSFW Spoiler";
show("pageshow");
assert.equal(preview, false);
console.log("PASS pull gesture, accidental pulls, tagged reveal, duplicate suppression, fullscreen, spoilers and gates");
