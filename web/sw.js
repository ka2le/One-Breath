// All One Breath Pages share an origin with other projects. Own only this
// scope, the two namespaced caches and notifications carrying our tag.
const shell = "one-breath-shell-20261212-1", audio = "one-breath-audio-v1";
const files = ["./","index.html","style.css","app.js","audio.js","catalog.js","studio.js",
  "model.js","journal.js","language.js","grass.js","icon.svg","fonts/Roboto.ttf","audio/provenance.json"];
const urls = new Set(files.map(path=>new URL(path,self.registration.scope).href));
self.addEventListener("install", e=>e.waitUntil(
  caches.open(shell).then(cache=>cache.addAll(files.map(path=>new Request(path,{cache:"reload"}))))
));
self.addEventListener("activate", e=>e.waitUntil((async()=>{
  for (const key of await caches.keys()) {
    if (key.startsWith("one-breath-shell-") && key!==shell) await caches.delete(key);
  }
  await self.clients.claim();
})()));
self.addEventListener("fetch",e=>{
  const {request} = e;
  if (request.method !== "GET" || !request.url.startsWith(self.registration.scope)) return;
  const url = new URL(request.url);
  url.search = "";
  if (urls.has(url.href)) {
    e.respondWith(caches.open(shell).then(async cache=>(await cache.match(url.href)) || fetch(request)));
  } else if (url.pathname.match(/\/audio\/.+\.(wav|flac)$/)) {
    e.respondWith((async()=>{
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
