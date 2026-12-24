// 블로그도우미 기기 간 동기화·회원 (동기화설계안_V01.md). 수파베이스와 SDK 없이 REST 로 직접 주고받는다.
// index.html 에서 app.js 보다 먼저 불러온다: 맨 위에서는 값만 만들고, app.js 의 posts·save·toast·render 등은 함수 안에서만 쓴다.
// 동기화 규칙(무엇을 보내고, 받은 글을 어떻게 합치고, 충돌 때 사본)은 rules.js 의 syncData·syncMerge·syncConflict (두 앱과 같은 코드).
let SB = null;           // {url, key} — 서버 /api/me 가 알려 준다. 없으면 동기화·회원 기능이 조용히 꺼진다
let auth = null;         // 로그인 표 {access_token, refresh_token, expires_at, user:{id,email}} — IndexedDB kv 'sbAuth'
let me = null;           // 내 회원 정보 {status, role, name}
let adopted = false;     // 이 기기 글이 이 계정 것으로 정해졌는지 (kv 'syncUser' = 계정 id)
let syncSt = { at: 0 };  // 상태 줄: busy / at(마지막으로 맞춘 시각) / off(오프라인) / err
let adminN = 0, admin = null, loginForced = false;
const PHOTO_SIDE = 1600, PHOTO_Q = .8;   // 줄인 사진 (장당 약 0.3~0.5MB, 네이버 본문용으로 충분)

const kvGet = k => store('readonly', s => s.get(k), 'kv');
const kvSet = (k, v) => store('readwrite', s => v === undefined || v === null ? s.delete(k) : s.put(v, k), 'kv');
const putLocal = p => { const { _t, _reel, _reelOf, _igw, ...rec } = p; return dbPut(rec).catch(() => toast('기기 저장 공간이 부족해요. 끝난 글을 지워 주세요', 5000)); };
const isAdmin = () => me?.status === 'approved' && me.role === 'admin';
const canSync = () => !!(SB && auth && me?.status === 'approved' && adopted);

// ---------- 수파베이스 부르기 ----------
async function sbRaw(path, { method = 'GET', body, raw, type, head = {}, noAuth } = {}) {
  const hd = { apikey: SB.key, ...head };
  if (!noAuth && auth) hd.Authorization = 'Bearer ' + await sbTok();
  if (body !== undefined) { hd['Content-Type'] = 'application/json'; raw = JSON.stringify(body); }
  else if (raw) hd['Content-Type'] = type;
  try { return await fetch(SB.url + path, { method, headers: hd, body: raw }); }
  catch { throw Object.assign(new Error('인터넷이 끊겼어요. 연결되면 다시 맞춰요'), { status: 0 }); }
}
function sbErr(j, st) {
  const m = String(j?.msg || j?.message || j?.error_description || j?.error || '');
  if (/invalid login|invalid_credentials/i.test(m + (j?.error_code || ''))) return '이메일이나 비밀번호가 맞지 않아요';
  if (/already registered|user_already_exists/i.test(m + (j?.error_code || ''))) return '이미 가입한 이메일이에요. 로그인해 주세요';
  if (/password/i.test(m) && /least|short|weak/i.test(m)) return '비밀번호를 8자 이상으로 해 주세요';
  if (/email/i.test(m) && /invalid|valid/i.test(m)) return '이메일 주소를 확인해 주세요';
  if (/not_approved/.test(m)) return '관리자가 가입을 승인하면 쓸 수 있어요';
  if (/admin_only/.test(m)) return '관리자만 할 수 있어요';
  if (/not_self/.test(m)) return '내 계정은 바꿀 수 없어요';
  if (/quota/.test(m)) return '내 글 보관함(50MB)이 가득 찼어요. 오래된 글을 백업 받고 지워 주세요';
  if (/row-level security|Unauthorized/i.test(m) && st === 403) return '내 사진·영상 보관함(300MB)이 가득 찼어요. 오래된 글을 지우면 비워져요';
  if (/signup.*disabled|signups not allowed/i.test(m)) return '지금은 가입을 받지 않아요';
  if (st === 429) return '요청이 많아요. 잠시 뒤 다시 해 주세요';
  return `동기화 서버 오류(${st})예요. 잠시 뒤 다시 해 주세요`;
}
async function sb(path, opt) {
  const r = await sbRaw(path, opt);
  let j = null; try { j = await r.json(); } catch {}
  if (!r.ok) throw Object.assign(new Error(sbErr(j, r.status)), { status: r.status });
  return j;
}
const rpc = (fn, args = {}) => sb('/rest/v1/rpc/' + fn, { method: 'POST', body: args });

// 로그인 표는 1시간짜리라 만료 1분 전에 새로 받는다. 탭은 하나만 열리게 돼 있어(app.js 의 navigator.locks) 여러 탭이 같은 갱신 표를 쓰는 일은 없다
let refreshing = null;
async function sbTok() {
  if (!auth) return '';
  if (auth.expires_at * 1000 - Date.now() > 60e3) return auth.access_token;
  return refreshing ||= (async () => {
    try {
      const r = await sbRaw('/auth/v1/token?grant_type=refresh_token', { method: 'POST', body: { refresh_token: auth.refresh_token }, noAuth: true });
      const j = await r.json().catch(() => ({}));
      if (r.ok) await setAuth(j);
      else if (r.status === 400 || r.status === 401) { await setAuth(null); toast('로그인이 풀렸어요. ☁️ 로그인을 다시 해 주세요', 6000); renderSide(); }
    } catch {}   // 인터넷이 끊겼으면 지금 표로 두고 다음에 다시
    return auth?.access_token || '';
  })().finally(() => { refreshing = null; });
}
async function setAuth(j) {
  auth = j ? { access_token: j.access_token, refresh_token: j.refresh_token, expires_at: j.expires_at || Math.floor(Date.now() / 1000) + (j.expires_in || 3600),
    user: { id: j.user?.id || auth?.user.id, email: j.user?.email || auth?.user.email } } : null;
  await kvSet('sbAuth', auth);
  if (!auth) { me = null; adopted = false; }
  else if (j.user?.id) coachAcct(j.user);
}

// ---------- 가입·로그인 ----------
async function signIn(email, pw) {
  await setAuth(await sb('/auth/v1/token?grant_type=password', { method: 'POST', body: { email, password: pw }, noAuth: true }));
  return afterLogin();
}
async function signUp(email, pw, name, code) {
  const j = await sb('/auth/v1/signup', { method: 'POST', body: { email, password: pw, data: { name } }, noAuth: true });
  if (!j?.access_token) throw new Error('가입은 됐어요. 로그인해 주세요');
  await setAuth(j);
  const msg = code ? await redeem(code) : '';
  await afterLogin();
  return msg;
}
async function redeem(code) {   // 초대 코드: 맞으면 바로 승인. 5번 틀리면 막히고 관리자 승인을 기다린다
  const r = await rpc('redeem_invite', { p_code: code });
  return r.ok ? '' : r.locked ? '코드를 5번 틀려 코드 넣기가 막혔어요. 관리자 승인을 기다려 주세요' : r.blocked ? '쓸 수 없는 계정이에요. 관리자에게 물어봐 주세요'
    : `초대 코드가 맞지 않아요 (남은 횟수 ${Math.max(0, r.left)}번)`;
}
async function signOut() {
  try { await sbRaw('/auth/v1/logout?scope=local', { method: 'POST' }); } catch {}   // scope=local: 이 기기만 (다른 기기 로그인은 그대로)
  await setAuth(null); syncSt = { at: 0 }; adminN = 0; admin = null;
  if (view === 'admin') { view = null; }
  render();
}
async function loadMe() {
  const rows = auth ? await sb(`/rest/v1/profiles?select=status,role,name&id=eq.${auth.user.id}`) : [];
  return me = rows[0] || null;
}
async function afterLogin() {
  await loadMe();
  if (me?.status === 'approved') {
    if (!(await adoptUser())) return;
    $('#login').hidden = true; loginForced = false;
    posts.forEach(poll); sync(true); adminCount();
  } else acctView('wait');
  render();
}
// 처음 로그인: 이 기기 글을 내 계정에 올릴지 묻는다. 다른 계정 글이 있는 기기면 섞이지 않게 백업 받고 비운다 (설계 5장)
async function adoptUser() {
  const prev = await kvGet('syncUser'), id = auth.user.id, mine = posts.filter(p => !isEmpty(p)), all = posts.length + trash.length;   // 휴지통 글도 다른 계정에 섞이지 않게
  if (prev === id) return adopted = true;
  if (prev && all) {
    if (!confirm(`이 기기에는 다른 계정의 글이 ${all}개 있어요 (휴지통 포함).\n\n[확인]: 그 글을 백업 파일로 받은 뒤 이 기기에서 비우고, 이 계정 글을 받아요.\n[취소]: 로그아웃해요.`)) { await signOut(); return false; }
    backupFile();
    for (const p of [...posts, ...trash]) await dbDel(p.id);
    posts = []; trash = []; cur = null; closeDlgs();
  } else if (mine.length) {
    if (!confirm(`이 기기에 있는 글 ${mine.length}개를 내 계정에 올릴까요?\n올리면 다른 기기에서도 보여요. (원본은 이 기기에 두고, 줄인 사진과 720p 영상 사본만 올려요)\n\n[취소]하면 로그아웃해요.`)) { await signOut(); return false; }
    for (const p of [...posts, ...trash]) { p.syncDirty = true; p.syncRev = 0; await putLocal(p); }
  }
  await kvSet('syncUser', id); await kvSet('syncSince', ''); await kvSet('syncTomb', {});
  return adopted = true;
}

// ---------- 맞추기 (받기 → 보내기) ----------
let syncing = null, again = false, pushT = 0, curHit = false, runUid = null;
// 2026-12-20 보안 점검: 맞추는 도중 로그아웃·다른 계정 로그인이면 바로 멈춤 (예전 계정 글이 새 계정으로 올라가지 않게)
const alive = () => { if (!auth || auth.user.id !== runUid) throw Object.assign(new Error('계정이 바뀌어 멈췄어요'), { status: -1 }); };
const pushSoon = () => { clearTimeout(pushT); pushT = setTimeout(() => sync(), 3000); };   // 연속 타이핑은 묶어서 한 번
function syncMark(p) {   // save() 가 부른다: 기기 전용 칸(SYNC_SKIP)이 아닌 내용이 바뀌었으면 '안 보낸 수정'
  if (!p.syncDirty && syncSig(p) !== p.syncSig) p.syncDirty = true;
  if (p.syncDirty) pushSoon();
}
function sync(full) {
  if (!canSync()) return Promise.resolve();
  if (syncing) { again = true; return syncing; }
  syncing = (async () => {
    syncSt = { ...syncSt, busy: true }; syncLine(); runUid = auth.user.id;
    try {
      do { again = false; curHit = false; await pushTombs(); await pull(full); full = false; await pushAll(); await syncMonthly(); } while (again);   // 지운 글 알리기를 먼저 (받기가 지운 글을 되살리지 않게)
      syncSt = { at: Date.now() };
      vidRun();   // 영상 사본은 글 맞추기와 따로, 뒤에서 (큰 영상 때문에 글 맞추기가 멈추지 않게)
    } catch (e) {
      if (e.status === -1) { syncSt = { at: 0 }; return; }
      syncSt = { at: syncSt.at, off: e.status === 0, err: e.status ? e.message : '' };
      if (e.status === 401 || e.status === 403 || /승인/.test(e.message)) loadMe().then(() => renderSide()).catch(() => {});   // 정지·승인 취소면 상태 줄에 바로
    } finally { syncing = null; syncLine(); }
  })();
  return syncing;
}
// 달별 숫자 (평가 V02 3단계, tools/supabase_setup_v5.sql): 고친 게 있으면 push_kv 로 보내고(칸마다 합침), 없으면 받아서 합친다.
// 표가 아직 없거나 실패해도 글 동기화는 그대로 (조용히 다음 번에)
async function syncMonthly() {   // 기기 저장(읽기·쓰기·표시)은 app.js 의 ML 이 맡는다 (이 파일은 기기 저장소를 직접 쓰지 않음)
  try {
    const was = ML.uid(), other = was && was !== runUid;   // 다른 계정이 쓰던 기기면 그 숫자를 이 계정에 올리지 않고 이 계정 것으로 바꾼다 (보안 점검 원칙)
    if (other) { ML.undirty(); ML.put({}); ML.base(null); }
    let mine = ML.get(), base = ML.base();
    const stamp = ML.dirty();
    if (stamp || !was && Object.keys(mine).length) {   // 로그인 전에 적은 숫자는 처음 한 번 올린다
      if (!base) {   // 맞춘 적이 없는 기기(처음 로그인·4.7 이전에서 올라옴): 계정 값을 먼저 받고, 계정에 비어 있는 칸만 채운다 (묵은 값이 다른 기기 숫자를 덮지 않게, 앱 세션과 맞춤)
        const [row] = await sb(`/rest/v1/user_kv?select=data&key=eq.monthly&user_id=eq.${runUid}`); alive();
        base = monthlyClean(row?.data || {});
        const full = Object.fromEntries(Object.entries(base).map(([ym, v]) => [ym, Object.fromEntries(Object.entries(v).filter(([, x]) => x))]));
        mine = monthlyMerge(mine, full);   // 계정의 빈칸('')은 이 기기 숫자를 덮지 않는다 (평가 V04 P0-4)
      }
      const out = await rpc('push_kv', { p_key: 'monthly', p_data: monthlyDiff(mine, base) }); alive();
      if (ML.dirty() === stamp) { ML.put(monthlyMerge(ML.get(), out)); ML.base(out); ML.undirty(); }
    } else {
      const [row] = await sb(`/rest/v1/user_kv?select=data&key=eq.monthly&user_id=eq.${runUid}`); alive();
      if (row && !ML.dirty()) { ML.put(monthlyMerge(mine, row.data)); ML.base(row.data); }
    }
    ML.uid(runUid);
  } catch (e) { if (e.status === -1) throw e; }
}
// 보낼 칸: 마지막으로 계정과 맞춘 값(base)과 달라진 칸만. 기기 사본 전체를 보내면 빈 칸('')이나 묵은 값이 다른 기기 숫자를 지운다 (평가 V03 P0-4).
// 있던 값을 지운 칸만 ''로 보낸다 (처음부터 비어 있던 칸은 보내지 않음)
function monthlyDiff(mine, base) {
  const m = monthlyClean(mine), b = monthlyClean(base), out = {};
  for (const [ym, v] of Object.entries(m)) for (const [f, x] of Object.entries(v)) if (x !== (b[ym]?.[f] ?? '')) (out[ym] ||= {})[f] = x;
  return out;
}
function replaceIn(local, post) { for (const k of Object.keys(local)) if (!(k in post)) delete local[k]; return Object.assign(local, post); }
async function takeRow(row) {   // 받은 줄 하나 (rules.js syncMerge 가 정한 대로). 받은 글은 save() 가 아니라 그대로 저장 — 다시 '고친 글'이 되지 않게
  if (!/^[\w-]{1,64}$/.test(row?.id || '')) return false;   // 2026-12-20 보안 점검: 화면·저장소에 들어가는 글 번호는 글자·숫자·-_ 만
  if (row.data && (typeof row.data.info !== 'object' || !row.data.info || Array.isArray(row.data.info))) row.data = { ...row.data, info: {} };   // 깨진 글로 목록이 멈추지 않게
  const local = posts.find(p => p.id === row.id) || trash.find(p => p.id === row.id), r = syncMerge(local || null, row);
  if (r.op === 'put') {
    const p = local ? replaceIn(local, r.post) : r.post;
    heal(p);   // 원본 없이 받은 글도 이 기기의 같은 사진·영상을 쓰게 (app.js)
    await putLocal(p); curHit ||= p === cur;
    posts = posts.filter(x => x !== p); trash = trash.filter(x => x !== p);   // 휴지통 글(trashed)은 휴지통으로
    (p.trashed ? trash : posts).push(p);
    if (p.trashed && p === cur) { cur = null; closeDlgs(); history.replaceState({ id: null }, ''); }
    return true;
  }
  if (r.op === 'del') {
    posts = posts.filter(p => p !== local); trash = trash.filter(p => p !== local); await dbDel(local.id);
    if (local === cur) { cur = null; closeDlgs(); curHit = true; history.replaceState({ id: null }, ''); }
    return true;
  }
  return false;
}
async function pull(full) {
  const since = full ? '' : (await kvGet('syncSince')) || '';
  // 서버 시각 기준, 2분 겹쳐 받는다 (경계에서 빠지는 글이 없게. 겹친 것은 판 번호가 같아 그냥 넘어감)
  const from = since ? new Date(Date.parse(since.replace(/(\.\d{3})\d+/, '$1')) - 120e3).toISOString() : '';
  let max = since, off = 0, changed = false;
  for (;;) {
    alive();
    const rows = await sb(`/rest/v1/posts?select=id,data,rev,deleted,synced_at&user_id=eq.${runUid}${from ? '&synced_at=gte.' + encodeURIComponent(from) : ''}&order=synced_at.asc,id.asc&limit=100&offset=${off}`);
    alive();
    for (const row of rows) { changed = (await takeRow(row)) || changed; if (row.synced_at > max) max = row.synced_at; }
    if (rows.length < 100) break;
    off += 100;
  }
  alive(); await kvSet('syncSince', max);
  if (changed) { posts.sort((a, b) => b.created - a.created); curHit ? render() : renderSide(); }
  if (curHit) fetchMedia(cur);   // 보고 있는 글의 사진이 새것으로 바뀌었으면(폰에서 얼굴 흐리게) 바로 받는다 (평가 V05 P0-3)
}
async function pushTombs() {
  const tomb = (await kvGet('syncTomb')) || {};
  for (const [id, rev] of Object.entries(tomb)) {   // 지운 글: 지움 표시도 판 번호 검사를 받는다
    alive();
    const r = await rpc('push_post', { p_id: id, p_data: { id }, p_updated: Date.now(), p_deleted: true, p_base_rev: rev });
    if (r.conflict && !r.deleted && await takeRow({ id, data: r.data, rev: r.rev, deleted: false })) {
      posts.sort((a, b) => b.created - a.created); renderSide();
      toast('다른 기기에서 고친 글이라 지우지 않고 다시 가져왔어요', 6000);
    }
    delete tomb[id]; await kvSet('syncTomb', tomb);
  }
}
async function pushAll() {
  for (const p of [...posts, ...trash].filter(p => p.syncDirty && !isEmpty(p))) await pushOne(p);
}
async function pushOne(p) {
  alive(); await upMedia(p);   // 사진 먼저: 다른 기기가 글을 받았을 때 사진이 이미 있게
  alive(); const sig = syncSig(p);
  const r = await rpc('push_post', { p_id: p.id, p_data: syncData(p), p_updated: p.updated || 0, p_deleted: false, p_base_rev: p.syncRev || 0 });
  if (r.ok) {
    p.syncRev = r.rev;
    if (syncSig(p) === sig) { p.syncDirty = false; p.syncSig = sig; }   // 보내는 사이에 또 고쳤으면 다음에 한 번 더
    return putLocal(p);
  }
  // 그사이 다른 기기가 먼저 고침 → 서버 것이 이기고, 이 기기 것은 '(이 기기 사본)' 새 글로 (아무것도 사라지지 않게)
  const c = syncConflict(p, { id: p.id, data: r.data, rev: r.rev, deleted: r.deleted }, uid());
  if (c.copy) { delete c.copy.job; delete c.copy._t; delete c.copy.trashed; posts.unshift(c.copy); await putLocal(c.copy); again = true; }
  posts = posts.filter(x => x !== p); trash = trash.filter(x => x !== p);
  if (c.keep) { replaceIn(p, c.keep); await putLocal(p); (p.trashed ? trash : posts).push(p); posts.sort((a, b) => b.created - a.created); }
  else { await dbDel(p.id); if (cur === p) { cur = null; closeDlgs(); history.replaceState({ id: null }, ''); } }
  if (c.copy) toast('다른 기기에서 먼저 고친 글이 있어서, 이 기기에서 고친 내용은 "(이 기기 사본)" 새 글로 남겼어요. 필요 없는 쪽을 지워 주세요', 9000);
  if (cur === p || c.copy) render(); else renderSide();
}
async function syncDrop(p) {   // 글 지우기 (app.js 가 부른다): 서버에 있던 글이면 다른 기기에도 지우라고 알린다
  if (!p?.syncRev) return;
  const t = (await kvGet('syncTomb')) || {};
  t[p.id] = p.syncRev; await kvSet('syncTomb', t); pushSoon();
}

// ---------- 사진 (보관함 media, 비공개: <계정 id>/<사진 id>.jpg 와 _t.jpg) ----------
const mediaPath = name => `/storage/v1/object/${'media'}/${auth.user.id}/${name}`;
async function upFile(name, blob, type = 'image/jpeg') {
  alive();
  const r = await sbRaw(mediaPath(name), { method: 'POST', raw: blob, type, head: { 'x-upsert': 'true' } });
  if (!r.ok) { let j = null; try { j = await r.json(); } catch {}   // 403 = 내 사진 보관함 150MB 초과 (media_room)
    throw Object.assign(new Error(r.status === 403 ? sbErr({ message: 'row-level security' }, 403) : `사진을 올리지 못했어요 (${r.status})`), { status: r.status, j }); }
}
async function getFile(name) {   // 없으면 null (없는 파일은 400 안에 404 가 온다, 2026-12-20 실측)
  const r = await sbRaw(mediaPath(name).replace('/object/media/', '/object/authenticated/media/'));
  if (r.ok) return r.blob();
  if (r.status === 400 || r.status === 404) return null;
  throw Object.assign(new Error(`사진을 받지 못했어요 (${r.status})`), { status: r.status });
}
const dataUrl = b => new Promise(ok => { const f = new FileReader(); f.onload = () => ok(f.result); f.onerror = () => ok(''); f.readAsDataURL(b); });
async function upMedia(p) {
  for (const m of p.media) {
    alive();
    if (m.kind === '사진' && m.blob && !m.remote && !m.noUp) {
      let b = null;
      try { b = await (await fetch(await still(m, PHOTO_SIDE, PHOTO_Q))).blob(); } catch { m.noUp = true; }   // 못 읽는 사진(HEIC 등)은 이 기기에만
      if (b) { await upFile(m.id + '.jpg', b); m.remote = true; }
    }
    if (m.thumb && !m.th) { await upFile(m.id + '_t.jpg', await (await fetch(m.thumb)).blob()); m.th = true; }
  }
}
const fetching = new Set();
async function fetchMedia(p) {   // 글을 열 때만: 이 기기에 없는 사진을 받아 둔다 (목록에서는 안 받아 전송량 절약)
  if (!canSync() || !p || fetching.has(p.id)) return;
  const need = p.media.filter(m => !m.gone && (!m.blob && (m.remote || m.vr || (m.th && !m.thumb)) || m.cp && m.vr && (m.cpo || 0) !== (m.vo || 0)));   // cp 사본은 원래 기기가 구간을 바꿔 다시 올렸으면 새로 받음
  if (!need.length) return;
  fetching.add(p.id);
  try {
    for (const m of need) {
      if (m.kind === '영상' && m.vr && (!m.blob || m.cp)) {   // 영상 720p 사본 (영상공유설계안_V01). 사본이 없는 영상도 썸네일은 아래에서 받음
        const b = await getFile(m.id + '.mp4');
        if (b) { m.blob = b; m.cp = true; m.cpo = m.vo || 0; } else m.gone = true;   // 없으면 30일 지나 지워졌다
      }
      if (m.remote && !m.blob) {
        const b = await getFile(m.id + '.jpg');
        if (b) { m.blob = b; if (!m.thumb) m.thumb = await still(m, 360, .72).catch(() => ''); continue; }
        m.gone = true;   // 봇이 30일 뒤 지웠다 → 썸네일만 보여 준다
      }
      if (m.th && !m.thumb) { const b = await getFile(m.id + '_t.jpg'); if (b) m.thumb = await dataUrl(b); }
    }
  } catch {} finally { fetching.delete(p.id); }
  await putLocal(p);
  if (cur === p) renderMain();
}
const goneMsg = m => m.kind === '영상' ? (m.vr && !m.gone && canSync() ? '영상을 받는 중…' : '영상은 처음 넣은 기기에 있어요') : m.remote && !m.gone && canSync() ? '사진을 받는 중…' : '사진은 처음 넣은 기기에 있어요';
// ---------- 영상 사본 (영상공유설계안_V01): 다른 기기에서도 릴스를 만들 수 있게 720p·60초 사본을 <계정>/<영상id>.mp4 에 ----------
// 웹은 브라우저에서 다시 압축하기 어려워 서버(/api/media/shrink)가 줄여 돌려주고, 올리기는 이 브라우저가 자기 로그인으로 한다.
const VID_MAX = 60, VID_IN = 80e6;   // 사본 최대 길이(초), 서버로 보낼 수 있는 원본 크기 (server.py MAX_CONTENT_LENGTH)
const vidDur = m => new Promise(ok => { const v = document.createElement('video'), u = URL.createObjectURL(m.blob); v.preload = 'metadata';
  v.onloadedmetadata = () => { URL.revokeObjectURL(u); ok(v.duration || 0); }; v.onerror = () => { URL.revokeObjectURL(u); ok(0); }; v.src = u; });
function vidFrom(p, m) {   // 60초 넘는 영상: 초안 장면들이 이 영상에서 쓰는 시작점 1초 앞부터 자른다 (없으면 처음부터)
  const d = p.draft, st = (d?.blocks || []).filter(b => d.media?.[b.media - 1]?.file === m.id).map(b => b.start || 0);
  return st.length ? Math.max(0, Math.min(...st) - 1) : 0;
}
async function shrinkVideo(m, from) {
  const fd = new FormData(); fd.append('video', m.blob, m.name || 'video.mp4'); fd.append('start', from);
  const tok = async () => ({ Authorization: 'Bearer ' + await sbTok() });
  const r = await fetch('/api/media/shrink', { method: 'POST', headers: await tok(), body: fd });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw Object.assign(new Error(j.error || `영상을 줄이지 못했어요 (${r.status})`), { stop: r.status === 413 });
  for (let i = 0; i < 240; i++) {   // 서버가 잠들어 있거나 4K 면 몇 분 (최대 약 12분)
    await sleep(3000); alive();
    const s = await api('/api/job/' + j.job);
    if (s.status === 'error') throw Object.assign(new Error(s.error), { stop: true });
    if (s.status !== 'done') continue;
    const f = await fetch('/api/media/shrunk/' + s.result.file, { headers: await tok() });
    if (!f.ok) throw new Error('줄인 영상을 받지 못했어요');
    return f.blob();
  }
  throw new Error('영상 줄이기가 너무 오래 걸려요');
}
let vidBusy = false;
async function vidRun() {   // 이 기기 원본 영상 중 사본이 없거나 구간이 바뀐 것을 하나씩 올린다. 다 올리면 vr 을 켜 글을 다시 보낸다
  if (vidBusy || !canSync()) return;
  vidBusy = true;
  const uid = auth.user.id;
  try {
    for (const p of [...posts, ...trash]) {
      if (isEmpty(p) || !p.syncRev) continue;   // 글이 먼저 계정에 있어야 (봇이 글에 없는 파일은 하루 뒤 지움)
      for (const m of p.media || []) {
        if (m.kind !== '영상' || !m.blob || m.cp || m.noUpV) continue;
        if (!auth || auth.user.id !== uid) return;
        const dur = m.vr ? 0 : await vidDur(m), want = (m.vr ? m.vdur : dur) > VID_MAX ? vidFrom(p, m) : 0;
        if (m.vr && (m.vo || 0) === want) continue;
        if (m.blob.size > VID_IN) { m.noUpV = true; await putLocal(p); continue; }
        try {
          runUid = uid;
          const b = await shrinkVideo(m, want);
          await upFile(m.id + '.mp4', b, 'video/mp4');
        } catch (e) {
          if (e.status === -1) return;
          if (e.stop || e.status === 403) { m.noUpV = true; await putLocal(p); toast(e.status === 403 ? '내 계정 보관함(300MB)이 차서 영상 사본을 올리지 못했어요. 오래된 글을 지우면 비워져요' : e.message, 7000); }
          continue;   // 잠깐 끊김 등은 다음 맞추기 때 다시
        }
        m.vr = true; if (dur) m.vdur = dur; if (want) m.vo = want; else delete m.vo;
        p.syncDirty = true; await putLocal(p); pushSoon();
      }
    }
  } finally { vidBusy = false; }
}
const goneBox = m => `${m.thumb ? `<img src="${m.thumb}" alt="" style="opacity:.6">` : ''}<div class="gone" ${m.thumb ? 'style="aspect-ratio:auto;padding:8px"' : ''}>${goneMsg(m)}</div>`;

// ---------- 화면: 상태 줄·계정 창 ----------
function ago(t) { const s = (Date.now() - t) / 1000; return s < 60 ? '방금' : s < 3600 ? Math.floor(s / 60) + '분 전' : kst(t).slice(11, 16); }
function syncLineHtml() {
  if (!SB || !auth) return '';
  if (me?.status !== 'approved') return `<p class="sync wait" id="syncLine">☁️ ${me?.status === 'pending' ? '가입 승인을 기다리는 중이에요' : me ? '쓸 수 없는 계정이에요' : '계정 확인 중…'} <button class="btn text" data-act="acct">자세히</button></p>`;
  const t = syncSt.busy ? '맞추는 중…' : syncSt.off ? '오프라인 — 연결되면 맞춰요' : syncSt.err ? '맞추지 못했어요 — ' + syncSt.err : syncSt.at ? '동기화됨 · ' + ago(syncSt.at) : '맞추기 전';
  return `<p class="sync ${syncSt.err ? 'err' : ''}" id="syncLine">☁️ ${h(t)}${adminN ? ` <button class="btn small" data-act="admin">👤 가입 요청 ${adminN}건</button>` : ''}</p>`;
}
function syncLine() { const el = $('#syncLine'); if (el) el.outerHTML = syncLineHtml() || '<span id="syncLine"></span>'; }
setInterval(() => syncSt.at && !syncSt.busy && syncLine(), 60e3);
const acctBtns = () => !SB ? '' : `<button class="btn small" data-act="acct">${auth ? '☁️ 내 계정' : '☁️ 로그인·가입'}</button>${isAdmin() ? '<button class="btn small" data-act="admin">관리</button>' : ''}`;
const storeHint = () => canSync() ? '글과 줄인 사진·720p 영상 사본은 내 계정에도 보관돼 다른 기기(웹·폰 앱)에서도 릴스를 만들 수 있어요. 원본은 이 기기에만 있어요.'
  : `글은 이 기기 브라우저에만 있어요.${SB ? ' ☁️ 로그인하면 다른 기기와 글·사진이 맞춰져요.' : ''} 가끔 백업 파일을 받아 카톡 '나에게 보내기'로 보관하세요. 사진은 백업에 들어가지 않아요.`;

function showLogin(mode) { loginForced = true; acctView(mode || (auth ? 'wait' : 'in')); }
function acctView(mode) {   // #login 덮개 하나에 로그인·가입·승인 대기·내 계정을 그린다
  const el = $('#login'), close = loginForced ? '' : '<button type="button" class="btn ghost" data-act="acctClose">닫기</button>';
  const fld = (id, label, type = 'text', extra = '') => `<div class="field"><label for="${id}">${label}</label><input id="${id}" type="${type}" ${extra}></div>`;
  const pwBox = PASSWORD_LOGIN() ? `<details style="margin-top:8px"><summary class="hint">서버 비밀번호로 들어가기 (관리자 비상용)</summary>
      <form data-form="pw">${fld('pw', '서버 비밀번호', 'password', 'autocomplete="current-password" required')}<button class="btn wide">들어가기</button></form></details>` : '';
  const body = !SB ? `<form data-form="pw">${fld('pw', '비밀번호', 'password', 'autocomplete="current-password" required')}<p class="hint">처음 한 번만 넣으면 이 기기는 계속 기억해요.</p><button class="btn primary wide">들어가기</button></form>`
    : mode === 'up' ? `<form data-form="up">
        ${fld('suEmail', '이메일 (로그인 아이디)', 'email', 'autocomplete="username" required')}
        ${fld('suPw', '비밀번호 (8자 이상)', 'password', 'autocomplete="new-password" minlength="8" required')}
        ${fld('suPw2', '비밀번호 확인', 'password', 'autocomplete="new-password" required')}
        ${fld('suName', '이름 (관리자에게 보일 이름)', 'text', 'maxlength="30" required')}
        ${fld('suCode', '초대 코드 (있으면)', 'text', 'autocomplete="off" placeholder="예) K7M2-QX9P"')}
        <p class="hint">초대 코드가 있으면 바로 쓸 수 있어요. 없으면 관리자가 승인한 뒤 쓸 수 있어요.<br>메일은 보내지 않아요 — 이메일은 아이디로만 써요. 비밀번호를 잊으면 관리자에게 임시 비밀번호를 받아요.<br>
        글과 줄인 사진은 운영자의 수파베이스에 보관되고, <b>운영자는 수파베이스 관리 화면에서 모든 회원의 글을 볼 수 있어요.</b></p>
        <button class="btn primary wide">가입하기</button></form>
        <p class="hint">이미 가입했으면 <button type="button" class="btn text" data-act="acctMode" data-v="in">로그인</button></p>`
    : mode === 'wait' ? `<p><b>가입 요청을 보냈어요.</b> 관리자가 승인하면 쓸 수 있어요.${me && me.status !== 'pending' && me.status !== 'approved' ? '<br><b>이 계정은 지금 쓸 수 없어요.</b> 관리자에게 물어봐 주세요.' : ''}</p>
        <p class="hint">${h(auth?.user.email || '')}</p>
        <form data-form="code">${fld('cdIn', '초대 코드가 있으면', 'text', 'autocomplete="off" placeholder="예) K7M2-QX9P" required')}<button class="btn wide">코드 넣기</button></form>
        <div class="row" style="display:flex;gap:8px;flex-wrap:wrap"><button type="button" class="btn primary" data-act="acctRe">승인됐는지 다시 확인</button><button type="button" class="btn" data-act="logout">로그아웃</button></div>`
    : mode === 'me' ? `<p><b>${h(me?.name || '')}</b> · ${h(auth?.user.email || '')}${isAdmin() ? ' · 관리자' : ''}</p>
        <p class="hint" style="margin:0">${syncLineHtml().replace(/<[^>]+>/g, '').trim()}</p>
        <div style="display:flex;gap:8px;flex-wrap:wrap"><button type="button" class="btn" data-act="syncNow">지금 맞추기</button><button type="button" class="btn" data-act="logout">로그아웃</button></div>
        <p class="hint">로그아웃해도 이 기기의 글은 그대로 남아요 (서버와 주고받기만 멈춰요).</p>
        <details><summary class="hint">비밀번호 바꾸기</summary><form data-form="chpw">${fld('npw', '새 비밀번호 (8자 이상)', 'password', 'autocomplete="new-password" minlength="8" required')}
          ${fld('npw2', '새 비밀번호 확인', 'password', 'autocomplete="new-password" required')}<button class="btn wide">비밀번호 바꾸기</button></form></details>`
    : `<form data-form="in">${fld('inEmail', '이메일', 'email', 'autocomplete="username" required')}${fld('inPw', '비밀번호', 'password', 'autocomplete="current-password" required')}
        <button class="btn primary wide">로그인</button></form>
        <p class="hint">처음이면 <button type="button" class="btn text" data-act="acctMode" data-v="up">가입하기</button> · 비밀번호를 잊었으면 관리자에게 임시 비밀번호를 받으세요.</p>${loginForced ? pwBox : ''}`;
  el.innerHTML = `<div class="sheet acct"><div class="band t-exp">${!SB ? '먹놀키 헬퍼' : { up: '가입하기', wait: '승인 기다리는 중', me: '내 계정' }[mode] || '먹놀키 헬퍼 로그인'}</div>
    <div class="in">${body}<p class="hint" id="loginErr" role="alert" style="color:var(--warn)"></p>${close ? `<div style="text-align:right">${close}</div>` : ''}</div></div>`;
  el.hidden = false; el.dataset.mode = mode || 'in';
  el.querySelector('input')?.focus();
}
const PASSWORD_LOGIN = () => loginForced;   // 서버가 401 을 줬을 때만 (= 서버 비밀번호가 걸린 Render)
const busyBtn = (f, on) => f?.querySelectorAll('button').forEach(b => b.disabled = on);
document.addEventListener('submit', async e => {
  const f = e.target.closest('#login form'); if (!f) return;
  e.preventDefault();
  const err = $('#loginErr'), v = id => $('#' + id)?.value.trim() || '', kind = f.dataset.form;
  err.textContent = ''; busyBtn(f, true);
  try {
    if (kind === 'pw') { await api('/api/login', { password: $('#pw').value }); $('#login').hidden = true; loginForced = false; posts.forEach(poll); }
    else if (kind === 'in') await signIn(v('inEmail'), $('#inPw').value);
    else if (kind === 'up') {
      if ($('#suPw').value.length < 8) throw new Error('비밀번호를 8자 이상으로 해 주세요');
      if ($('#suPw').value !== $('#suPw2').value) throw new Error('비밀번호 확인이 달라요');
      if (!v('suName')) throw new Error('이름을 적어 주세요');
      const msg = await signUp(v('suEmail'), $('#suPw').value, v('suName'), v('suCode'));
      if (msg) { acctView('wait'); $('#loginErr').textContent = msg; }
      else toast(me?.status === 'approved' ? '가입됐어요 · 이제 글이 다른 기기와 맞춰져요' : '가입 요청을 보냈어요', 5000);
    }
    else if (kind === 'code') {
      const msg = await redeem(v('cdIn'));
      if (msg) err.textContent = msg; else { toast('코드가 맞아요 · 이제 쓸 수 있어요', 4000); await afterLogin(); }
    }
    else if (kind === 'chpw') {
      if ($('#npw').value.length < 8) throw new Error('비밀번호를 8자 이상으로 해 주세요');
      if ($('#npw').value !== $('#npw2').value) throw new Error('비밀번호 확인이 달라요');
      await sb('/auth/v1/user', { method: 'PUT', body: { password: $('#npw').value } });
      toast('비밀번호를 바꿨어요', 4000); $('#login').hidden = true;
    }
  } catch (x) { if ($('#loginErr')) $('#loginErr').textContent = x.message; }
  finally { busyBtn(f, false); }
});
document.addEventListener('click', async e => {
  const el = e.target.closest('[data-act]'); if (!el) return;
  const act = el.dataset.act;
  try {
    if (act === 'acct') { loginForced = false; acctView(!auth ? 'in' : me?.status === 'approved' ? 'me' : 'wait'); }
    else if (act === 'acctMode') acctView(el.dataset.v);
    else if (act === 'acctClose') $('#login').hidden = true;
    else if (act === 'acctRe') { await afterLogin(); if (me?.status !== 'approved') $('#loginErr').textContent = '아직 승인 전이에요'; }
    else if (act === 'logout') { if (confirm('로그아웃할까요? 이 기기의 글은 그대로 남아요.')) { await signOut(); loginForced ? acctView('in') : ($('#login').hidden = true); } }
    else if (act === 'syncNow') { $('#login').hidden = true; await sync(); toast(syncSt.err || (syncSt.off ? '인터넷이 끊겨 있어요' : '맞췄어요')); }
    else if (act === 'admin') { open(null, false); view = 'admin'; history.pushState({ admin: 1 }, ''); render(); scrollTo(0, 0); await adminLoad(); }
    else if (act.startsWith('adm')) await adminAct(act, el);
  } catch (x) { toast(x.message, 6000); }
});

// ---------- 관리 화면 (웹에만, 관리자 계정) ----------
async function adminCount() {
  if (!isAdmin()) return;
  try { adminN = (await rpc('admin_list')).members.filter(m => m.status === 'pending').length; syncLine(); renderSide(); } catch {}
}
async function adminLoad() {
  const [l, u] = await Promise.all([rpc('admin_list'), rpc('admin_usage').catch(() => null)]);
  admin = { ...l, usage: u }; adminN = l.members.filter(m => m.status === 'pending').length;
  if (view === 'admin') { renderMain(); renderSide(); }
}
const MB = b => Math.round(b / 1048576);
const STATUS = { pending: '승인 대기', approved: '사용 중', suspended: '정지', rejected: '거절' };
const codeOf = c => c.slice(0, 4) + '-' + c.slice(4);
const day = t => t ? kst(new Date(t).getTime()).slice(0, 10).replaceAll('-', '.') : '-';
function adminPage() {
  const a = admin, u = a?.usage;
  const bar = (k, used, max, note) => { const pct = Math.min(100, Math.round(used / max * 100)); return `<div class="hb"><span class="k">${k}</span><span class="hbt"><i style="width:${Math.max(2, pct)}%;${pct >= 80 ? 'background:var(--warn)' : ''}"></i></span><span class="v">${MB(used)}MB / ${MB(max)}MB</span></div>${pct >= 80 ? `<p class="dock-need">${note}</p>` : ''}`; };
  const row = (m, acts) => `<li class="adm"><div><b>${h(m.name || '(이름 없음)')}</b> <small>${h(m.email || '')}</small><br><small>${STATUS[m.status] || m.status}${m.role === 'admin' ? ' · 관리자' : ''} · 가입 ${day(m.created_at)} · 마지막 접속 ${day(m.last_sign_in_at)}</small></div><div class="acts">${acts}</div></li>`;
  const self = auth?.user.id, pend = a ? a.members.filter(m => m.status === 'pending') : [], rest = a ? a.members.filter(m => m.status !== 'pending') : [];
  $('#main').innerHTML = `
  <header class="bar"><button class="icon back" data-act="back" aria-label="목록으로">${ic('back')}</button><div class="bar-title">관리<small>가입 요청 · 초대 코드 · 회원 · 용량</small></div></header>
  <div class="pane perf">${!a ? '<p class="hint">불러오는 중…</p>' : `
    <section class="pcard"><h3>가입 요청 <small>${pend.length}건</small></h3>${pend.length ? `<p class="hint">이름·이메일은 가입한 사람이 직접 적은 값이에요. 승인 전에 카톡 등으로 본인인지 확인해 주세요.</p><ul class="admlist">${pend.map(m => row(m, `<button class="btn small primary" data-act="admSet" data-id="${m.id}" data-v="approved">승인</button><button class="btn small" data-act="admSet" data-id="${m.id}" data-v="rejected">거절</button>`)).join('')}</ul>` : '<p class="hint">새 가입 요청이 없어요. 승인하지 않은 요청은 30일 뒤 자동으로 지워져요.</p>'}</section>
    <section class="pcard"><h3>초대 코드 <small>7일 · 한 번만 쓸 수 있어요</small></h3>
      <button class="btn primary" data-act="admMake">코드 만들기</button>
      ${a.invites.length ? `<ul class="admlist">${a.invites.map(c => `<li class="adm"><div><b style="font-size:18px;letter-spacing:1px">${codeOf(c.code)}</b><br><small>${day(c.expires_at)}까지</small></div><div class="acts"><button class="btn small" data-act="admCopy" data-v="${c.code}">${ic('copy')}안내 문구 복사</button></div></li>`).join('')}</ul>` : ''}
      <p class="hint">[안내 문구 복사] → 카톡에 붙여넣어 보내세요. 받은 사람이 가입 화면 '초대 코드' 칸에 넣으면 바로 쓸 수 있어요.</p></section>
    <section class="pcard"><h3>회원 <small>${rest.length}명</small></h3><ul class="admlist">${rest.map(m => row(m, m.id === self ? '<small>나</small>' :
      (m.status === 'approved' ? `<button class="btn small" data-act="admSet" data-id="${m.id}" data-v="suspended">정지</button>` : `<button class="btn small" data-act="admSet" data-id="${m.id}" data-v="approved">다시 승인</button>`) +
      `<button class="btn small" data-act="admTemp" data-id="${m.id}" data-name="${h(m.name)}">임시 비밀번호</button>`)).join('')}</ul>
      <p class="hint">정지하면 그 사람은 바로 글·사진·AI 를 못 써요 (글은 남아요). 비밀번호를 잊었다고 하면 [임시 비밀번호]를 만들어 카톡으로 알려 주세요.</p></section>
    <section class="pcard"><h3>용량 <small>무료 한도</small></h3>${u ? `<div class="hbars">${bar('사진 보관함', u.media, 1073741824, '사진 보관함이 80%를 넘었어요. 매일 새벽 봇이 오래된 사진부터 지워 800MB 아래로 맞춰요 (기기의 원본은 그대로).')}
      ${bar('데이터베이스', u.db, 524288000, '데이터베이스가 80%를 넘었어요. 지운 글은 30일 뒤 봇이 비워요. 오래된 글을 백업 받고 지우면 더 비워져요.')}</div>` : '<p class="hint">용량을 불러오지 못했어요.</p>'}
      <p class="hint">줄인 사진은 올린 지 30일 뒤, 지운 글은 30일 뒤 봇이 자동으로 지워요. 사진 보관함이 800MB 를 넘으면 오래된 사진부터 지우고, 넘을 것 같으면 GitHub 가 메일로 알려 줘요.</p></section>
    <p class="hint" style="text-align:center"><button class="btn small" data-act="admReload">새로 불러오기</button></p>`}</div>`;
}
async function adminAct(act, el) {
  if (act === 'admReload') return adminLoad();
  if (act === 'admSet') {
    const v = el.dataset.v, name = el.closest('li')?.querySelector('b')?.textContent || '';
    if (v !== 'approved' && !confirm(`${name}님을 ${v === 'suspended' ? '정지' : '거절'}할까요? 바로 못 쓰게 돼요.`)) return;
    await rpc('admin_set_status', { p_user: el.dataset.id, p_status: v });
    toast(`${name}님을 ${v === 'approved' ? '승인' : v === 'suspended' ? '정지' : '거절'}했어요`); return adminLoad();
  }
  if (act === 'admMake') { const c = await rpc('admin_make_invite', { p_days: 7 }); await adminLoad(); toast(`초대 코드 ${codeOf(c)} 를 만들었어요 · [안내 문구 복사]로 보내세요`, 6000); return; }
  if (act === 'admCopy') return toast(await copy(`먹놀키 헬퍼 초대 코드: ${codeOf(el.dataset.v)}\n${location.origin} 에서 [☁️ 로그인·가입] → [가입하기] → '초대 코드' 칸에 넣어 주세요. (7일 안에, 한 번만 쓸 수 있어요)`) ? '안내 문구를 복사했어요 · 카톡에 붙여넣으세요' : '복사가 막혔어요', 5000);
  if (act === 'admTemp') {
    const abc = 'abcdefghjkmnpqrstuvwxyz23456789', r = crypto.getRandomValues(new Uint8Array(10)), pw = [...r].map(x => abc[x % abc.length]).join('');
    if (!confirm(`${el.dataset.name}님 비밀번호를 임시 비밀번호로 바꿀까요? 지금 비밀번호로는 더 이상 로그인할 수 없어요.`)) return;
    await rpc('admin_temp_password', { p_user: el.dataset.id, p_pw: pw });
    $('#ig').innerHTML = `<form method="dialog"><div class="band">임시 비밀번호</div><div class="ig-body"><p><b>${h(el.dataset.name)}</b>님 임시 비밀번호</p>
      <p style="font-size:22px;font-weight:700;letter-spacing:1px;user-select:all">${pw}</p><p class="hint">카톡으로 알려 주고, 로그인한 뒤 [☁️ 내 계정 → 비밀번호 바꾸기]로 바꾸라고 해 주세요. 이 창을 닫으면 다시 볼 수 없어요.</p></div>
      <div class="dlg-foot"><button type="button" class="btn" data-act="admCopyPw" data-v="${pw}">${ic('copy')}복사</button><button class="btn ghost" value="close">닫기</button></div></form>`;
    $('#ig').showModal(); return;
  }
  if (act === 'admCopyPw') toast(await copy(el.dataset.v) ? '임시 비밀번호를 복사했어요' : '복사가 막혔어요');
}

// ---------- 시작 (app.js boot 가 부른다) ----------
async function syncBoot() { auth = (await kvGet('sbAuth').catch(() => null)) || null; adopted = !!auth && (await kvGet('syncUser').catch(() => null)) === auth.user.id; }
async function syncStart() {
  if (!SB || !auth) return renderSide();
  try { await loadMe(); } catch { syncSt = { off: true }; return renderSide(); }
  if (me?.status === 'approved' && !adopted) await adoptUser();
  renderSide();
  if (canSync()) { sync(); adminCount(); }
}
addEventListener('online', () => sync());
document.addEventListener('visibilitychange', () => { if (!document.hidden && canSync()) sync(); });   // 화면으로 돌아올 때 받기 → 보내기
const syncCss = document.createElement('style');
syncCss.textContent = `.sync{margin:0 0 10px;font-size:13px;color:var(--ink-2,#555);display:flex;gap:6px;align-items:center;flex-wrap:wrap}.sync.err,.sync.wait{color:var(--warn)}
#login .acct{width:min(420px,100%);max-height:calc(100vh - 40px);overflow:auto}#login .acct .in{display:grid;gap:10px}#login .acct form{display:grid;gap:10px}
.admlist{list-style:none;padding:0;margin:10px 0 0;display:grid;gap:8px}.adm{display:flex;gap:10px;justify-content:space-between;align-items:center;flex-wrap:wrap;border-top:1px solid var(--line,#ddd);padding-top:8px}.adm .acts{display:flex;gap:6px;flex-wrap:wrap}`;
document.head.append(syncCss);
