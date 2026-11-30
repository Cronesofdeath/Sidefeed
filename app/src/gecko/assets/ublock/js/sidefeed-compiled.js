// A packaged compilation is interchangeable with a local one only for these
// exact input bytes, compiler format, platform features and trust settings.
let index;
export let packagedListHits = 0;

async function digest(text) {
    const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
    return Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2, '0')).join('');
}

export async function packagedCompilation(key, raw, trusted, magic, responseBody) {
    try {
        index ??= fetch(browser.runtime.getURL('sidefeed-compiled/index.json'))
            .then(response => response.ok ? response.json() : {}).catch(() => ({}));
        const entries = await index;
        if (!Object.hasOwn(entries, key)) return;
        const item = entries[key];
        if (item.trusted !== trusted || item.magic !== magic || item.responseBody !== responseBody ||
            item.env !== vAPI.webextFlavor.env.sort().join(',') || item.rawHash !== await digest(raw)) return;
        const response = await fetch(browser.runtime.getURL('sidefeed-compiled/' + key + '.txt'));
        if (!response.ok) return;
        const compiled = await response.text();
        if (compiled.startsWith(magic + '\n') && item.compiledHash === await digest(compiled)) {
            packagedListHits++;
            return compiled;
        }
    } catch {
        // Cache misses and unreadable assets use uBlock's ordinary compiler.
    }
}
