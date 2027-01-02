// All One Breath Pages share an origin with other projects. Own only this
// scope, the two namespaced caches and notifications carrying our tag.
const shell = "one-breath-shell-20270102-5", audio = "one-breath-audio-v1";
const files = ["./","index.html","style.css","app.js","audio.js","catalog.js","studio.js",
  "model.js","journal.js","language.js","grass.js","icon.svg","fonts/Roboto.ttf","audio/provenance.json"];
const urls = new Set(files.map(path=>new URL(path,self.registration.scope).href));
self.addEventListener("install", e=>e.waitUntil(
  caches.open(shell).then(cache=>cache.addAll(files.map(path=>new Request(path,{cache:"reload"}))))
    .then(()=>self.skipWaiting())
));
self.addEventListener("activate", e=>e.waitUntil((async()=>{
  for (const key of await caches.keys()) {
    if (key.startsWith("one-breath-shell-") && key!==shell) await caches.delete(key);
  }
  await self.clients.claim();
})()));

// Keep a preparation alive across navigation. A later selection can retire
// the queue without cancelling a file already needed by Play or another tab.
const pending = new Map();
async function saveClip(cache, path, hash, background) {
  const url = new URL(path,self.registration.scope).href;
  if (pending.has(url)) return pending.get(url);
  async function verified(response) {
    if (response?.status !== 200) return false;
    const data = await response.arrayBuffer();
    const bytes = await crypto.subtle.digest("SHA-256",data);
    return Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,"0")).join("") === hash
      ? data.byteLength : 0;
  }
  const task = (async()=>{
    const saved = await cache.match(url);
    const existing = await verified(saved);
    if (existing) return existing;
    if (saved) await cache.delete(url);
    // A single transient response should not strand a 510-file download.
    // Retry just that file. Storage errors still reach the page immediately.
    let response, length;
    for (let attempt = 0; ; attempt++) {
      try {
        response = await fetch(url,{cache:"reload",priority:background ? "low" : "auto"});
        if (response.status !== 200) throw Error("HTTP "+response.status+" · "+path);
        length = await verified(response.clone());
        if (!length) throw Error("Invalid audio: "+path);
        break;
      } catch (error) {
        if (attempt === 2 || !navigator.onLine) throw error;
        const delay = Math.max(1000 * (attempt+1),Number(response?.headers.get("Retry-After"))*1000 || 0);
        if (delay > 15000) throw error;
        await new Promise(resolve=>setTimeout(resolve,delay));
      }
    }
    await cache.put(url,response);
    return length;
  })();
  pending.set(url,task);
  try { return await task; } finally { pending.delete(url); }
}
async function prepare(paths, port) {
  let stopped = false;
  port.onmessage = ()=>{ stopped = true; };
  try {
    const app = await caches.open(shell);
    const missing = [];
    for (const url of urls) if (!await app.match(url)) missing.push(url);
    if (missing.length) await app.addAll(missing);
    const manifest = await (await app.match("audio/provenance.json")).json();
    const hashes = new Map(manifest.files.filter(f=>/\.(wav|flac)$/.test(f.path))
      .map(f=>[f.path,f.sha256]));
    const queue = paths ?? [...hashes.keys()];
    const cache = await caches.open(audio);
    let done = 0, bytes = 0;
    const total = queue.length;
    port.postMessage({done,total});
    async function download() {
      while (!stopped && queue.length) {
        const path = queue.shift();
        if (!hashes.has(path)) throw Error("Unknown recording");
        const size = await saveClip(cache,path,hashes.get(path),paths == null);
        bytes += size;
        if (!stopped && ++done < total) port.postMessage({done,total,bytes});
      }
    }
    await Promise.all(Array.from({length:paths == null ? 2 : 4},download));
    if (stopped) return;
    // On later visits check the inventory without reading 291 MB from disk.
    const saved = new Set((await cache.keys()).map(request=>request.url));
    const all = [...hashes.keys()].every(path=>saved.has(new URL(path,self.registration.scope).href));
    if (paths == null && !all) throw Error("Audio library incomplete");
    port.postMessage({done,total,bytes,all});
  } catch (error) {
    stopped = true;
    port.postMessage({error:error.name,detail:error.message});
  } finally { port.close(); }
}
self.addEventListener("message",e=>{
  if (e.data?.type==="prepare-audio" && e.ports[0] &&
      e.source?.url.startsWith(self.registration.scope))
    e.waitUntil(prepare(e.data.paths,e.ports[0]));
});
self.addEventListener("fetch",e=>{
  const {request} = e;
  if (request.method !== "GET" || !request.url.startsWith(self.registration.scope)) return;
  const url = new URL(request.url);
  url.search = "";
  url.hash = "";
  if (urls.has(url.href)) {
    e.respondWith(caches.open(shell).then(async cache=>(await cache.match(url.href)) || fetch(request)));
  } else if (url.pathname.match(/\/audio\/.+\.(wav|flac)$/)) {
    e.respondWith((async()=>{
      await pending.get(url.href)?.catch(()=>{});
      const cache = await caches.open(audio);
      const saved = await cache.match(request);
      if (saved) return saved;
      const response = await fetch(request);
      if (response.ok && response.status===200) {
        try {await cache.put(request,response.clone());} catch {}
      }
      return response;
    })());
  }
});
self.addEventListener("notificationclick",e=>{
  if (!e.notification.tag.startsWith("one-breath-")) return;
  e.notification.close();
  e.waitUntil((async()=>{
    const tabs = await self.clients.matchAll({type:"window"});
    const tab = tabs.find(t=>t.url.startsWith(self.registration.scope));
    return tab ? tab.focus() : self.clients.openWindow(self.registration.scope);
  })());
});
