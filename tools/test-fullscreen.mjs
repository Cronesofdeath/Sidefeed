import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import vm from "node:vm";

const source = readFileSync(new URL("../app/src/gecko/assets/post-actions/inline-fullscreen.js", import.meta.url), "utf8");
class Element {
    constructor(tag) { this.tag = tag; }
    matches(query) { return query.split(",").includes(this.tag); }
    getAttribute() { return null; }
    closest() { return null; }
    checkVisibility() { return true; }
    getBoundingClientRect() { return {left:0, top:0, width:300, height:200, right:300, bottom:200}; }
    async requestFullscreen() { document.fullscreenElement = this; }
}
class HTMLVideoElement extends Element {}
class HTMLIFrameElement extends Element {}
class HTMLImageElement extends Element {}
const document = {fullscreenEnabled:true, addEventListener() {}, removeEventListener() {}};
let click;
const window = {addEventListener(name, fn) { if(name==="click" && !click) click=fn; }};
vm.runInNewContext(source, {window, document, HTMLVideoElement, HTMLIFrameElement, HTMLImageElement, Element});
const post = new Element("shreddit-post");
const region = new Element("shreddit-media-lightbox");
const video = Object.assign(new HTMLVideoElement("video"), {readyState:4, paused:false, loop:true});
const frame = Object.assign(new HTMLIFrameElement("iframe"), {src:"https://example.org/player"});
const gif = Object.assign(new HTMLImageElement("img"), {naturalWidth:400, currentSrc:"https://example.net/a.gif?v=2"});
function tap(media, expected, first=media, x=50) {
    document.fullscreenElement=null;
    region.querySelectorAll = () => [media];
    let consumed=false;
    click({isTrusted:true,button:0,clientX:x,clientY:80,composedPath:()=>[first,region,post],
        preventDefault(){consumed=true;},stopImmediatePropagation(){}});
    assert.equal(consumed, expected);
    assert.equal(document.fullscreenElement, expected ? media : null);
}
tap(video,true);
video.loop=false;
const original=region.tag;
region.tag="shreddit-player[gif]";
const match=region.matches.bind(region);
region.matches=q => match(q) || q.split(",").includes("shreddit-player");
tap(video,true);
region.tag=original;
video.loop=true;
tap(frame,true);
tap(gif,true);
tap(video,false,new Element("button"));
tap(video,false,new Element("shreddit-comment-action"));
tap(video,false,video,301);
video.paused=true;
tap(video,false);
video.paused=false;
video.controls=true;
tap(video,false);
post.tag="[spoiler]:not([spoiler=false])";
tap(gif,false);
console.log("PASS in-place video, iframe, GIF, player controls, comments, off-target and paused taps");
