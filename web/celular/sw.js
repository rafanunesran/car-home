// Service worker minimo: deixa o site instalavel como app (o conteudo vem sempre da rede).
self.addEventListener('install', e => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', e => {});
