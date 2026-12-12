const prefix = "phosphor-studio:" + self.registration.scope + ":";
const version = prefix + "1";
const files = ["./index.html", "./studio.css", "./scenes.js", "./studio.js", "./qrcode.js",
  "./bricolage_grotesque.ttf", "./icon-192.png", "./icon-512.png", "./manifest.webmanifest"];

self.addEventListener("install", event => {
  event.waitUntil(caches.open(version).then(cache => cache.addAll(files)));
});
self.addEventListener("activate", event => {
  event.waitUntil(caches.keys().then(keys => Promise.all(
    keys.filter(key => key.startsWith(prefix) && key !== version).map(key => caches.delete(key))
  )));
});
self.addEventListener("fetch", event => {
  if (event.request.method !== "GET" || !event.request.url.startsWith(self.registration.scope)) return;
  event.respondWith(caches.open(version).then(async cache => {
    const key = event.request.mode === "navigate" ? "./index.html" : event.request;
    return await cache.match(key) || fetch(event.request);
  }));
});
