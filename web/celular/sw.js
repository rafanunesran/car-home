// Guarda o site do celular (e o Firebase) para abrir sem internet: usa a copia e atualiza por tras.
const C = 'carhome-celular-v2';
self.addEventListener('install', e => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== C && k.startsWith('carhome-celular')).map(k => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const r = e.request, u = new URL(r.url);
  if (r.method !== 'GET') return;
  const own = u.origin === location.origin, fb = u.hostname === 'www.gstatic.com' && u.pathname.startsWith('/firebasejs/');
  if (!own && !fb) return;
  if (/\.apk$|version\.json$|google\.html$/.test(u.pathname)) return;
  e.respondWith(caches.open(C).then(async c => {
    const hit = await c.match(r, { ignoreSearch: own });
    const net = fetch(r).then(res => { if (res.ok) c.put(r, res.clone()); return res; }).catch(() => hit || Response.error());
    return hit ? (e.waitUntil(net.catch(() => {})), hit) : net;
  }));
});
