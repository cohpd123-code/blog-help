// 먹놀키 헬퍼 서비스워커
// 1) 폰 갤러리 [공유] → 먹놀키 헬퍼 로 온 사진·영상을 받아 앱에 넘긴다.
// 2) 무료 서버가 잠들어 있으면 첫 화면이 하얗게 오래 비던 것: 화면 파일 다섯 개를 한 묶음으로 저장해 두고,
//    서버를 먼저 기다리다 3초가 지나면 저장본을 보여 준다 (평가 V02 2단계 T5). AI 요청·영상 주소·로그인은 저장하지 않는다.
//    서버를 깨우는 신호는 따로 보내지 않는다 (무료 750시간을 다른 서버와 나눠 씀).
const SHELL = ['/', '/static/theme.css', '/static/rules.js', '/static/sync.js', '/static/app.js'];
const WAIT = 3000;
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));

async function refresh() {   // 다섯 개를 모두 받았을 때만 바꾼다 (새 화면 + 옛 스크립트가 섞이지 않게)
  try {
    const got = await Promise.all(SHELL.map(u => fetch(u, { cache: 'no-store' }).then(r => r.ok ? r : Promise.reject())));
    const c = await caches.open('shell');
    await Promise.all(got.map((r, i) => c.put(SHELL[i], r)));
  } catch {}
}

async function shell(req, path) {
  const net = fetch(req).then(r => { if (path === '/' && r.ok) refresh(); return r; });
  const late = new Promise(ok => setTimeout(ok, WAIT));
  const first = await Promise.race([net.catch(() => null), late]);
  if (first) return first;
  const saved = await caches.match(path, { cacheName: 'shell' });
  return saved || net;   // 저장본이 없으면(처음) 서버를 끝까지 기다린다
}

self.addEventListener('fetch', e => {
  const url = new URL(e.request.url), path = url.pathname;
  if (e.request.method === 'GET' && url.origin === location.origin && SHELL.includes(path) && !url.search) {
    return e.respondWith(shell(e.request, path));
  }
  if (e.request.method !== 'POST' || path !== '/share-target') return;
  e.respondWith((async () => {
    const files = (await e.request.formData()).getAll('media').filter(f => f && f.size);
    await caches.delete('share');
    const c = await caches.open('share');
    await Promise.all(files.map((f, i) => c.put(`/shared/${i}`,
      new Response(f, { headers: { 'content-type': f.type || 'application/octet-stream', 'x-name': encodeURIComponent(f.name || `photo${i}.jpg`) } }))));
    return Response.redirect('/?share=' + files.length, 303);
  })());
});
