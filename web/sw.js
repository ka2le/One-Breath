// All One Breath Pages share an origin with other projects. Own only this
// scope, the two namespaced caches and notifications carrying our tag.
const shell = "one-breath-shell-20270102-3", audio = "one-breath-audio-v1";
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
async function saveClip(cache, path, hash) {
  const url = new URL(path,self.registration.scope).href;
  if (pending.has(url)) return pending.get(url);
  async function verified(response) {
    if (response?.status !== 200) return false;
    const bytes = await crypto.subtle.digest("SHA-256",await response.arrayBuffer());
    return Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,"0")).join("") === hash;
  }
  const task = (async()=>{
    const saved = await cache.match(url);
    if (await verified(saved)) return;
    if (saved) await cache.delete(url);
    const response = await fetch(url,{cache:"reload"});
    if (!await verified(response.clone())) throw Error("Invalid audio: "+path);
    await cache.put(url,response);
  })();
  pending.set(url,task);
  try { await task; } finally { pending.delete(url); }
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
    let done = 0;
    const total = queue.length;
    port.postMessage({done,total});
    async function download() {
      while (!stopped && queue.length) {
        const path = queue.shift();
        if (!hashes.has(path)) throw Error("Unknown recording");
        await saveClip(cache,path,hashes.get(path));
        if (!stopped) port.postMessage({done:++done,total});
      }
    }
    await Promise.all(Array.from({length:4},download));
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
