// Guarda as paginas da central para funcionarem sem internet.
// 9.8: rede primeiro (a pagina nova aparece ja na primeira vez depois de publicar); a copia guardada
// so entra sem internet ou se a rede demorar mais de 4 s. Antes a central mostrava a versao anterior
// do menu na primeira abertura depois de cada atualizacao.
const C = 'carhome-central-v2';
self.addEventListener('install', e => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil((async () => {
  for (const k of await caches.keys()) if (k.startsWith('carhome-central-') && k !== C) await caches.delete(k);
  await self.clients.claim();
})()));
self.addEventListener('fetch', e => {
  const r = e.request;
  if (r.method !== 'GET' || new URL(r.url).origin !== location.origin) return;
  e.respondWith((async () => {
    const c = await caches.open(C);
    const net = fetch(r, { cache: 'no-cache' }).then(res => { if (res.ok) c.put(r, res.clone()); return res; });
    const slow = new Promise(ok => setTimeout(ok, 4000));
    try {
      const res = await Promise.race([net, slow.then(() => null)]);
      if (res) return res;
    } catch (err) { /* sem internet: usa a copia */ }
    const hit = await c.match(r, { ignoreSearch: true });
    if (hit) { e.waitUntil(net.catch(() => {})); return hit; }
    return net; // sem copia: espera a rede (ou falha e o app abre o menu nativo)
  })());
});
