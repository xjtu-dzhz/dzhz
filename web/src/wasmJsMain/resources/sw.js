/*
 * Service Worker：网络优先的离线壳（在线永远拿新产物）、`notificationclick` 拉起窗口、换代清旧缓存。
 * 不缓存 `/api/…`，不碰跨域请求；只在安全上下文里跑。
 */

// Cache Storage 在同源下共享。根部署沿用旧名，子路径按注册范围独立换代。
const SCOPE = self.registration?.scope ? new URL(self.registration.scope).pathname : '/';
const PREFIX = SCOPE === '/' ? 'xjtu-toolbox-shell-v' : 'xjtu-toolbox-shell:' + SCOPE + ':v';
const VERSION = 1;
const CACHE_NAME = PREFIX + VERSION;

function isOlderShell(key) {
  if (!key.startsWith(PREFIX)) return false;
  const suffix = key.slice(PREFIX.length);
  return /^(0|[1-9]\d*)$/.test(suffix) && Number(suffix) < VERSION;
}

/** 首屏那几个文件（少一个不致命：allSettled，抓不到的留着下次在线时再抓）。 */
const SHELL = [
  './',
  'index.html',
  'styles.css',
  'boot.js',
  'toolbox-web.js',
  'canvas-crisp.js',
  'manifest.webmanifest',
];

self.addEventListener('install', (event) => {
  self.skipWaiting();
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => Promise.allSettled(SHELL.map((url) => cache.add(url))))
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter(isOlderShell).map((key) => caches.delete(key)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  let url;
  try {
    url = new URL(request.url);
  } catch (e) {
    return;
  }
  if (url.origin !== self.location.origin) return;
  if (!url.pathname.startsWith(SCOPE) || url.pathname.startsWith(SCOPE + 'api/')) return;

  event.respondWith((async () => {
    try {
      const response = await fetch(request);
      if (response && response.ok && response.type === 'basic') {
        const copy = response.clone();
        caches.open(CACHE_NAME).then((cache) => cache.put(request, copy)).catch(() => {});
      }
      return response;
    } catch (error) {
      const cache = await caches.open(CACHE_NAME);
      const cached = await cache.match(request);
      if (cached) return cached;
      if (request.mode === 'navigate') {
        const shell = await cache.match('index.html');
        if (shell) return shell;
      }
      throw error;
    }
  })());
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil((async () => {
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const client of windows) {
      if ('focus' in client) {
        await client.focus();
        return;
      }
    }
    if (self.clients.openWindow) {
      await self.clients.openWindow('./');
    }
  })());
});
