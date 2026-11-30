// Regenerate packaged uBlock lists using the bundled extension's own compiler in Firefox.
// Run with Node 22+ and pass the Firefox executable path as the first argument.
import { spawn } from 'node:child_process';
import { randomUUID, createHash } from 'node:crypto';
import { cp, mkdir, mkdtemp, readFile, writeFile, rm } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { setTimeout as wait } from 'node:timers/promises';

const source = fileURLToPath(new URL('../app/src/gecko/assets/ublock/', import.meta.url));
const temp = await mkdtemp(path.join(tmpdir(), 'sidefeed-filter-'));
const extension = path.join(temp, 'extension');
const profile = path.join(temp, 'profile');
const output = path.join(source, 'sidefeed-compiled');
const token = randomUUID();
const index = {};
const registry = JSON.parse(await readFile(path.join(source, 'assets/assets.json')));
const keys = Object.keys(registry).filter(key => registry[key].content === 'filters' && !registry[key].off &&
    registry[key].contentURL.some(url=>url.startsWith('assets/')));
const hash = data => createHash('sha256').update(data).digest('hex');
let resolveDone, rejectDone;
const done = new Promise((resolve,reject) => { resolveDone=resolve; rejectDone=reject; });
done.catch(()=>{});
const server=createServer(async (req,res)=>{
    if (req.method !== 'POST' || req.url !== '/'+token) { res.writeHead(404).end(); return; }
    try {
        const chunks=[]; for await(const chunk of req) chunks.push(chunk);
        const item=JSON.parse(Buffer.concat(chunks));
        if(item.error) throw Error(item.error);
        if(item.done) { res.end(); resolveDone(); return; }
        if(!keys.includes(item.key) || !item.compiled.startsWith(item.magic+'\n')) throw Error('Invalid compiler output');
        const {key,compiled,...metadata}=item;
        index[key]={...metadata, compiledHash:hash(compiled)};
        await writeFile(path.join(temp,key+'.txt'),compiled);
        console.log(key,compiled.length);
        res.end();
    } catch(e) { res.writeHead(500).end(); rejectDone(e); }
});
let firefox, socket;
try {
    await cp(source,extension,{recursive:true,filter:p=>path.basename(p)!=='sidefeed-compiled'});
    await mkdir(profile);
    await writeFile(path.join(profile,'user.js'), 'user_pref("general.useragent.override","Mozilla/5.0 (Android 15; Mobile; rv:161.0) Gecko/161.0 Firefox/161.0");\nuser_pref("browser.shell.checkDefaultBrowser",false);');
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
    const endpoint='http://127.0.0.1:'+server.address().port+'/'+token;
    const bg=path.join(extension,'background.html');
    await writeFile(bg,(await readFile(bg,'utf8')).replace('</body>','<script type="module" src="compiler.js"></script></body>'));
    await writeFile(path.join(extension,'compiler.js'), `
import './js/start.js';
import ub from './js/background.js';
import io from './js/assets.js';
const send = value => fetch(${JSON.stringify(endpoint)},{method:'POST',body:JSON.stringify(value)});
try {
    await ub.isReadyPromise;
    vAPI.webextFlavor.soup.add('mobile');
    const registry = await (await fetch('assets/assets.json')).json();
    for (const key of ${JSON.stringify(keys)}) {
        let content;
        for (const local of registry[key].contentURL.filter(url => url.startsWith('assets/'))) {
            const list = await io.fetchFilterList(local);
            if (list.content) { content = list.content; break; }
        }
        if (!content) throw Error('Missing packaged list '+key);
        const rawHash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(content))), b=>b.toString(16).padStart(2,'0')).join('');
        const trusted = ub.isTrustedList(key);
        const compiled = ub.compileFilters(content,{assetKey:key,trustedSource:trusted});
        const response = await send({ key, rawHash, trusted, magic:ub.systemSettings.compiledMagic,
            env:vAPI.webextFlavor.env.sort().join(','), responseBody:ub.canFilterResponseData, compiled });
        if (!response.ok) throw Error('Could not export '+key);
    }
    await send({done:true});
} catch (e) { await send({error:String(e)+' '+e.stack}); }`);
    firefox=spawn(process.argv[2] || 'firefox',['-headless','-no-remote','-profile',profile,'--remote-debugging-port','0','about:blank'],{windowsHide:true,stdio:['ignore','ignore','pipe']});
    const port=await new Promise((resolve,reject)=>{
        const timer=setTimeout(()=>reject(Error('Firefox startup timed out')),45000);
        firefox.once('error',reject);
        firefox.once('exit',()=>{clearTimeout(timer); reject(Error('Firefox exited'));});
        firefox.stderr.on('data',data=>{
            const match=/WebDriver BiDi listening on ws:\/\/[^:]+:(\d+)/.exec(String(data));
            if(match){clearTimeout(timer); resolve(match[1]);}
        });
    });
    socket=new WebSocket('ws://127.0.0.1:'+port+'/session');
    await new Promise((resolve,reject)=>{socket.onopen=resolve; socket.onerror=reject;});
    let id=0;
    async function command(method,params){
        const requestId=++id;
        const response=new Promise((resolve,reject)=>{
            const listen=event=>{
                const msg=JSON.parse(event.data); if(msg.id!==requestId)return;
                socket.removeEventListener('message',listen);
                if(msg.type==='error')reject(Error(msg.error+' '+msg.message));else resolve(msg.result);
            };
            socket.addEventListener('message',listen);
        });
        socket.send(JSON.stringify({id:requestId,method,params})); return response;
    }
    await command('session.new',{capabilities:{}});
    await command('webExtension.install',{extensionData:{type:'path',path:extension}});
    let timer;
    try { await Promise.race([done,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error('Filter compile timed out')),120000);})]); } finally { clearTimeout(timer); }
    if(Object.keys(index).length!==keys.length || !keys.length)throw Error('Incomplete filter set');
    await mkdir(output,{recursive:true});
    for(const key of keys) await cp(path.join(temp,key+'.txt'),path.join(output,key+'.txt'));
    await writeFile(path.join(output,'index.json'),JSON.stringify(index,null,2)+'\n');
} finally {
    socket?.close(); firefox?.kill(); server.close();
    await wait(800); await rm(temp,{recursive:true,force:true,maxRetries:5,retryDelay:300});
}
