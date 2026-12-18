// 블로그도우미 서비스워커: 폰 갤러리 [공유] → 블로그도우미 로 온 사진·영상을 받아 앱에 넘긴다.
// 다른 요청은 손대지 않는다 (화면은 늘 서버의 최신 것을 쓴다).
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', e => {
  if (e.request.method !== 'POST' || new URL(e.request.url).pathname !== '/share-target') return;
  e.respondWith((async () => {
    const files = (await e.request.formData()).getAll('media').filter(f => f && f.size);
    await caches.delete('share');
    const c = await caches.open('share');
    await Promise.all(files.map((f, i) => c.put(`/shared/${i}`,
      new Response(f, { headers: { 'content-type': f.type || 'application/octet-stream', 'x-name': encodeURIComponent(f.name || `photo${i}.jpg`) } }))));
    return Response.redirect('/?share=' + files.length, 303);
  })());
});
