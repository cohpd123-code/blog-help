// 블로그도우미 화면 스크립트 (index.html 에서 뗌: 보안 정책 script-src 'self' 를 걸려고, S-01)
// ---------- 상수 ----------
const TYPES = [['체험단', 'exp', '가게·서비스 방문 후기'], ['제품리뷰', 'prod', '받은 제품 사용 후기'], ['쿠팡', 'cp', '쿠팡파트너스 링크 글'],
  ['내돈내산', 'own', '내 돈으로 간 곳·산 것']];
const CHANNELS = [['블로그', 'blog', '네이버 블로그', '블로그 글'], ['인스타', 'ig', '인스타 릴스', '릴스·캡션'], ['둘다', 'both', '둘 다', '블로그 + 릴스 한 번에']];
const both = p => p.info.채널 === '둘다';
const isReels = p => p.info.채널 === '인스타';
const GUIDE = new Set(['체험단', '제품리뷰']);   // 가이드가 있는 글 종류
const TC = Object.fromEntries(TYPES.map(t => [t[0], t[1]]));
const FIELDS = {
  대상: ['가게·제품 이름', '예) 판교 OO파스타'],
  소개: ['가게·제품 소개', '업체 소개·대표 메뉴·꼭 강조할 점. 가이드를 붙여넣으면 채워져요'],
  제공받은것: ['제공받은 것', '예) 2인 식사권 / 원고료도 받았으면 식사권 및 원고료'],
  쿠팡링크: ['쿠팡 링크', '쿠팡파트너스에서 만든 링크'],
  필수키워드: ['필수 키워드', '쉼표로 구분'],
  필수해시태그: ['필수 해시태그', '예) #판교맛집 #파스타'],
  최소사진수: ['최소 사진 수', '숫자만'],
  최소글자수: ['최소 글자 수', '숫자만'],
  지도: ['주소', '글 끝에 위치·네이버 지도 링크로 들어가요'],
  마감일: ['리뷰 마감일', ''],
  키워드횟수: ['키워드 최소 횟수', '본문에 몇 번 이상 (숫자만)'],
  제목키워드: ['제목에 꼭 넣을 키워드', '쉼표로 구분'],
  영상필수: ['영상 필수', '필수면 예'],
  금지사항: ['가이드 금지 사항', '예) 다른 업체 언급 금지'],
  계정태그: ['인스타 계정 태그', '가게·브랜드 계정 예) @pangyo_pasta (가이드에 있으면 채워져요. 내 계정은 넣지 않아도 돼요)'],
  필수첨부: ['가이드 필수 첨부', '예) 지도, 배너 (올리기 창에서 넣었는지 체크해요)'],
  사용기간: ['써 본 기간', '예) 3개월 (알면 제목·소제목에 들어가요)'],
};
const BLOG_ONLY = ['최소글자수', '키워드횟수', '제목키워드'];
const showOf = p => (SHOW[p.info.유형] || []).concat(PLACES.includes(areaOf(p.info)) && p.info.유형 !== '쿠팡' && !(SHOW[p.info.유형] || []).includes('지도') ? ['지도'] : [])
  .filter(k => !(isReels(p) && BLOG_ONLY.includes(k)))
  .concat((isReels(p) || both(p)) && p.info.유형 !== '쿠팡' ? ['계정태그'] : []);
const SHOW = {
  체험단: ['소개', '마감일', '제공받은것', '필수키워드', '키워드횟수', '제목키워드', '필수해시태그', '최소사진수', '최소글자수', '영상필수', '필수첨부', '지도', '금지사항'],
  제품리뷰: ['소개', '마감일', '제공받은것', '필수키워드', '키워드횟수', '제목키워드', '필수해시태그', '최소사진수', '최소글자수', '영상필수', '필수첨부', '금지사항'],
  쿠팡: ['쿠팡링크', '사용기간', '제공받은것'],
  내돈내산: ['지도', '필수키워드', '필수해시태그', '제공받은것'],
};
// 분야 = 내 블로그 카테고리 (카테고리안_V01.md). 서버 blog_draft.AREAS 와 같게
const AREA_IC = { 맛집: 'bowl', '카페·디저트': 'cup', '아기랑 맛집': 'bottle', '아이랑 갈 곳': 'slide', 육아템: 'blocks', '육아 일상': 'book', 제품: 'box', 뷰티: 'drop', 다이빙: 'mask', 골프: 'flag' };   // 목록의 분야 그림
const AREAS = ['맛집', '카페·디저트', '아기랑 맛집', '아이랑 갈 곳', '육아템', '육아 일상', '제품', '뷰티', '다이빙', '골프'];
const PLATFORMS = ['리뷰노트', '레뷰', '디너의여왕', '리뷰플레이스', '서울오빠', '강남맛집', '미블', '링블', '태그바이', '투잡커넥트'];
const FEEL = {
  맛집: ['맛있었어요', '양이 넉넉해요', '가성비 좋아요', '분위기 좋아요', '직원이 친절해요', '재방문 의사 있어요', '웨이팅이 있었어요', '주차가 편해요', '주차가 불편해요', '간이 조금 셌어요'],
  '카페·디저트': ['커피가 맛있어요', '디저트가 맛있어요', '분위기 좋아요', '사진 찍기 좋아요', '오래 있기 좋아요', '좌석이 편해요', '가격이 조금 있어요', '주차가 편해요'],
  '아기랑 맛집': ['아기 의자 있어요', '아이 메뉴 있어요', '유모차 들어가요', '좌석이 넓어요', '직원이 아이에게 친절해요', '맛있었어요', '아이가 잘 먹었어요', '주차가 편해요'],
  '아이랑 갈 곳': ['아이가 정말 좋아했어요', '수유실·기저귀 갈이대 있어요', '유모차 다니기 편해요', '주차가 편해요', '붐볐어요', '입장료 대비 만족해요', '또 오고 싶어요', '그늘·쉴 곳이 부족해요'],
  '육아 일상': ['뭉클했어요', '웃음이 났어요', '힘들었지만 뿌듯해요', '처음 해 본 날', '기록해 두고 싶어요'],
  제품: ['성능 만족해요', '사용법이 쉬워요', '디자인이 예뻐요', '관리가 편해요', '소음이 조금 있어요', '생각보다 커요', '가격 대비 만족해요'],
  뷰티: ['발림성이 좋아요', '촉촉하게 느껴졌어요', '향이 좋아요', '오래 가는 편이에요', '바른 뒤 따갑거나 불편하진 않았어요(제 피부 기준)', '색이 예뻐요', '용량이 조금 적어요'],
  육아템: ['아이가 좋아해요', '세척이 편해요', '만듦새가 단단해 보여요', '가벼워요', '부피가 커요', '가격 대비 만족해요'],
  다이빙: ['시야가 좋았어요', '물이 따뜻했어요', '강사님이 친절해요', '장비 상태 좋아요', '무서웠지만 재밌었어요', '또 가고 싶어요'],
  골프: ['코스 관리가 잘 돼 있어요', '그린이 빨라요', '경치가 좋아요', '캐디님이 친절해요', '가격이 조금 있어요', '또 가고 싶어요'],
  '': ['만족해요', '디자인이 좋아요', '가격 대비 만족해요', '쓰기 편해요', '아쉬운 점도 있어요'],
};
// 분야별 촬영 팁: 찍어 두면 글·릴스에 바로 쓰이는 장면 (사진 칸에 보임)
const SHOTS = {
  맛집: ['간판·입구 1장 (상호가 보이게)', '메뉴판 1장 (가격이 보이게)', '자리·분위기 1~2장', '음식마다 위에서 전체 1장 + 가까이 1장', '한 입 들어 올린 장면 (면·단면)', '영상 3초: 면을 젓가락으로 들어 올리기·국물 뜨기 (릴스 첫 장면에 가장 좋아요)', '영상 3~5초: 김·지글지글·치즈 늘어나는 순간', '주차장·웨이팅 줄 (있으면)'],
  '카페·디저트': ['외관·입구', '메뉴판 (가격이 보이게)', '좌석·창가 뷰 (사람 없을 때)', '음료와 디저트를 함께 위에서', '디저트 단면·크림 가까이', '영상: 라떼 붓는 순간, 포크로 자르는 장면'],
  '아기랑 맛집': ['입구 (턱·경사로가 보이게)', '아기 의자·좌석·룸', '수유실·기저귀 갈이대 (있으면)', '아이 메뉴·아이용 식기', '음식 위에서 전체 + 가까이', '아이는 뒷모습·손만 (얼굴은 가리기)'],
  '아이랑 갈 곳': ['입구·안내판 (이름이 보이게)', '요금표·운영 시간표', '놀이 공간 전체 1장', '아이가 노는 뒷모습·손 (얼굴은 가리기)', '수유실·화장실·유모차 보관소', '주차장·식당·매점', '영상 3~5초: 아이가 노는 장면'],
  육아템: ['상자·구성품을 펼친 모습', '크기 비교 (손·기저귀 가방 옆)', '아이가 쓰는 장면 (얼굴은 가리기)', '분리·세척한 모습', '소재·마감 가까이', '영상: 접고 펴기·조립하는 장면'],
  '육아 일상': ['그날의 장소·풍경', '아이 손·발·뒷모습 (얼굴은 원할 때만)', '함께한 물건 (책·장난감·간식)', '기억하고 싶은 순간 영상 3~5초'],
  제품: ['상자·구성품', '정면·옆·뒷면', '실제로 쓰는 곳에 둔 모습', '크기 비교 (손·컵 옆)', '버튼·화면 가까이', '영상: 작동하는 장면'],
  뷰티: ['패키지 앞면·성분표 뒷면', '손등 발림 (자연광)', '바르기 전·후 (같은 빛·같은 각도)', '용량·크기 비교', '영상: 펌핑·발리는 장면'],
  다이빙: ['장소·포인트 표지판', '장비 (대여·내 장비)', '물속 풍경·만난 생물', '함께한 팀 (얼굴은 동의받고)', '다이브 컴퓨터·로그 화면', '영상 3~5초: 입수·물속 장면'],
  골프: ['클럽하우스·입구', '티잉 그라운드에서 본 코스 전경', '그린·페어웨이 상태 가까이', '카트·그늘집·식당 메뉴', '스코어카드 (원할 때만)', '영상 3~5초: 내 스윙'],
};
const STEPS = ['접수', '사진', '초안', '검사', '복사', '발행'];
const QUICK_REELS = ['자막을 더 짧게', '첫 장면을 더 강하게', '캡션 다시 써 줘', '커버 문구 다시 지어 줘', '전체를 20초 안으로'];
const QUICK = ['더 길게 써 줘', '더 짧게 줄여 줘', '말투를 더 친근하게', '더 담백하게', '제목 다시 지어 줘'];
const JOB = { draft: '초안 쓰는 중', revise: '고치는 중', guide: '가이드 읽는 중' };
const DATA_NOTE = '무료 제미나이로 보내는 사진과 글(느낀 점, 붙여넣은 가이드)은 구글이 서비스 개선에 쓰고 사람이 볼 수도 있어요. 얼굴·영수증·집 안 사진, 연락처·주소 같은 개인정보는 빼 주세요.';
const MAX_B64 = 15_000_000;
const BUSY_OK = new Set(['listTab', 'listChan', 'listAll', 'listArea', 'listNear', 'listMonth', 'moreAreas', 'open', 'back', 'new', 'tab', 'ship', 'copyText', 'copyTitle', 'piece', 'pieceGo', 'savePhotos', 'blk', 'pick', 'msel', 'delete', 'pickMode', 'pickOne', 'pickAll', 'pickTrash', 'untrash', 'purge', 'purgeAll',
  'pasteUrl', 'saveUrl', 'copyUrl', 'backup', 'restore', 'myStyle', 'myStyleSave', 'myStyleOff', 'acct', 'acctMode', 'acctClose', 'acctRe', 'logout', 'syncNow', 'admin']);
const NAVER_URL = /^https?:\/\/((m\.)?blog\.naver\.com|naver\.me)\//;
const INSTA_URL = /^https?:\/\/(www\.)?instagram\.com\//;

// ---------- 작은 도구 ----------
const $ = (s, el = document) => el.querySelector(s);
const h = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const ic = n => `<svg class="i" aria-hidden="true"><use href="#i-${n}"/></svg>`;
const sleep = ms => new Promise(r => setTimeout(r, ms));





const needViews = p => !!(p.url && p.doneAt && Date.now() - p.doneAt > 7 * 864e5 && !p.stats?.views);
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 7);
const mmss = s => `${Math.floor(s / 60)}:${pad(Math.floor(s % 60))}`;
const num = v => +String(v || '').replace(/\D/g, '') || 0;
const touch = matchMedia('(pointer:coarse)').matches;
const wide = matchMedia('(min-width:1440px)');   // 넓은 PC 화면이면 글 화면을 2단으로
wide.addEventListener('change', () => cur && renderMain());
const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
function toast(msg, ms = 2600) {
  const t = $('#toast'); t.textContent = msg;
  if (t.showPopover) { if (t.matches(':popover-open')) t.hidePopover(); t.showPopover(); }   // 다시 띄워야 열려 있는 창(올리기·인스타)보다 앞에 보인다 (평가 V04: 창 뒤에 가려졌음)
  t.classList.add('on');
  clearTimeout(toast.t); toast.t = setTimeout(() => { t.classList.remove('on'); toast.t = setTimeout(() => t.hidePopover?.(), 400); }, ms);
}
// 예상 못 한 화면 오류: 조용히 멈춘 것처럼 보이지 않게 알린다 (한 번만, 평가 V02 2단계). 글은 기기에 저장돼 있어 새로고침해도 남는다.
let oops = false;
function oopsToast(e) {
  console.error(e);
  if (!$('#toast')) return;
  if (e.status !== undefined) return toast(e.message, 6000);   // 서버가 준 안내(api 오류)는 그대로 보여 준다
  if (oops) return;
  oops = true; toast('화면에서 오류가 났어요. 글은 저장돼 있으니 새로고침해 주세요', 8000);
}
addEventListener('error', e => e.error && oopsToast(e.error));
addEventListener('unhandledrejection', e => e.reason instanceof Error && e.reason.name !== 'AbortError' && oopsToast(e.reason));

// ---------- 기기 보관함 (IndexedDB) ----------
const dbp = new Promise((ok, no) => {
  const r = indexedDB.open('blogdoumi', 2);   // 2: 'kv' (인스타 토큰 같은 설정 값, S-01)
  r.onupgradeneeded = () => { const d = r.result; d.objectStoreNames.contains('posts') || d.createObjectStore('posts', { keyPath: 'id' }); d.objectStoreNames.contains('kv') || d.createObjectStore('kv'); };
  r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error);
});
async function store(mode, fn, name = 'posts') {
  const d = await dbp;
  return new Promise((ok, no) => {
    const t = d.transaction(name, mode), req = fn(t.objectStore(name));
    t.oncomplete = () => ok(req && req.result); t.onerror = () => no(t.error);
  });
}
// 인스타 토큰은 localStorage 대신 IndexedDB 에 (S-01). 화면은 메모리의 igTok 만 본다
let igTok = '';
async function igStore(t) { igTok = t || ''; await store('readwrite', s => t ? s.put(t, 'igToken') : s.delete('igToken'), 'kv'); }
async function igLoad() {
  const old = localStorage.getItem('igToken');
  if (old) { await igStore(old); localStorage.removeItem('igToken'); }   // 예전 버전에서 옮겨 오기
  else igTok = (await store('readonly', s => s.get('igToken'), 'kv')) || '';
}
const dbAll = () => store('readonly', s => s.getAll());
const dbPut = p => store('readwrite', s => s.put(p));
const dbDel = id => store('readwrite', s => s.delete(id));
async function save(p) {
  p.updated = Date.now();
  syncMark(p);   // 기기 간 동기화: 내용이 바뀌었으면 3초 뒤 내 계정으로 보낸다 (sync.js)
  const { _t, _reel, _reelOf, _igw, ...rec } = p;   // 타이머 번호·만든 영상은 저장하지 않음
  try { await dbPut(rec); } catch (e) { toast('기기 저장 공간이 부족해요. 끝난 글을 지워 주세요', 5000); }
}
const saveSoon = p => { clearTimeout(p._t); p._t = setTimeout(() => save(p), 400); };

// ---------- 서버 ----------
async function api(url, body) {
  let r;
  const hd = auth ? { Authorization: 'Bearer ' + await sbTok() } : {};   // 수파베이스 로그인(승인 회원)이면 서버 비밀번호 없이 통과 (설계 결정 5)
  try { r = await fetch(url, body ? { method: 'POST', headers: { 'Content-Type': 'application/json', ...hd }, body: JSON.stringify(body) } : { headers: hd }); }
  catch { throw Object.assign(new Error('인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요.'), { status: 0 }); }
  let j = {}; try { j = await r.json(); } catch {}
  if (r.status === 401 && j.error === 'login') {
    if (j.sync) SB = j.sync;
    showLogin(j.reason === 'pending' ? 'wait' : null);
    throw Object.assign(new Error(j.reason === 'pending' ? '관리자가 가입을 승인하면 쓸 수 있어요' : '로그인해 주세요'), { status: 401 });
  }
  if (!r.ok) throw Object.assign(new Error(j.error || `서버 오류(${r.status})예요. 잠시 뒤 다시 눌러 주세요.`), { status: r.status });
  return j;
}

const wake = () => fetch('/api/me').catch(() => {});   // 잠든 서버를 미리 깨워 둔다 (초안 누를 때 1분 덜 기다림)

// ---------- 사진 처리 (원본은 기기에, AI 에는 작게 줄여서) ----------
async function bitmap(blob) {
  try { return await createImageBitmap(blob, { imageOrientation: 'from-image' }); } catch {}
  const url = URL.createObjectURL(blob);
  try { const img = new Image(); img.src = url; await img.decode(); return img; } finally { URL.revokeObjectURL(url); }
}
function draw(src, w, hgt, side, q) {
  const k = Math.min(1, side / Math.max(w, hgt)), c = document.createElement('canvas');
  c.width = Math.round(w * k); c.height = Math.round(hgt * k);
  c.getContext('2d').drawImage(src, 0, 0, c.width, c.height);
  return c.toDataURL('image/jpeg', q);   // 위치정보(EXIF)는 여기서 빠진다
}
const timeout = (p, ms) => Promise.race([p, sleep(ms).then(() => { throw new Error('timeout'); })]);
async function still(m, side, q) {
  if (!m.blob && m.thumb) { const b = await bitmap(await (await fetch(m.thumb)).blob()); return draw(b, b.width, b.height, side, q); }   // 다른 기기 사진이 지워졌으면 썸네일로
  if (m.kind === '사진') { const b = await bitmap(m.blob); return draw(b, b.width, b.height, side, q); }
  const v = document.createElement('video'), url = URL.createObjectURL(m.blob);
  v.muted = true; v.playsInline = true; v.preload = 'auto'; v.src = url;
  try {
    await timeout(new Promise((ok, no) => { v.onloadeddata = ok; v.onerror = no; }), 10000);
    v.currentTime = Math.min(2, (v.duration || 0) / 2);
    await timeout(new Promise(ok => { v.onseeked = ok; }), 10000);
    return draw(v, v.videoWidth, v.videoHeight, side, q);
  } finally { URL.revokeObjectURL(url); }
}
// 릴스용 영상 장면 모음 (릴스영상고도화_V01): 영상 전체를 최대 12칸에 시간(초)과 함께 한 장으로 → AI 가 좋은 구간을 골라 자른다
const sheetN = dur => dur > 16 ? 24 : 16;   // 4×4 칸: 16초까지는 1초마다. 더 길면 4×6 칸 (릴스구도점검_V01: 30초 영상이 2초 간격이라 컷 고르기가 거칠었음)
async function sheet(m) {
  const v = document.createElement('video'), url = URL.createObjectURL(m.blob);
  v.muted = true; v.playsInline = true; v.preload = 'auto'; v.src = url;
  try {
    await timeout(new Promise((ok, no) => { v.onloadeddata = ok; v.onerror = no; }), 10000);
    const dur = v.duration || 0, N = sheetN(dur), step = Math.max(1, Math.ceil(dur / N)), ts = [], off = m.cp ? m.vo || 0 : 0;   // 받은 사본은 시간을 원본 기준으로 적어 AI 가 고른 시작점이 원래 기기와 같게
    for (let t = 0; t < dur - .3 && ts.length < N; t += step) ts.push(Math.min(t + .3, dur - .1));
    const wide = v.videoWidth >= v.videoHeight, cw = wide ? 256 : 144, ch = Math.round(cw * v.videoHeight / v.videoWidth) || 144;
    const cols = 4, c = document.createElement('canvas'), g = c.getContext('2d');
    c.width = cols * cw; c.height = Math.ceil(ts.length / cols) * ch;
    for (const [k, t] of ts.entries()) {
      await seekTo(v, t);
      const x = k % cols * cw, y = Math.floor(k / cols) * ch;
      g.drawImage(v, x, y, cw, ch);
      g.fillStyle = '#000'; g.fillRect(x, y, 46, 24); g.fillStyle = '#ff0'; g.font = 'bold 18px sans-serif'; g.fillText(`${Math.floor(t + off)}초`, x + 4, y + 18);
    }
    return { b64: c.toDataURL('image/jpeg', .8).split(',')[1], dur: Math.round((dur + off) * 10) / 10, step, lo: Math.min(v.videoWidth, v.videoHeight) < 720 };
  } finally { URL.revokeObjectURL(url); }
}
async function shotTime(f) {
  // ponytail: EXIF 를 다 해석하지 않고 앞부분의 'YYYY:MM:DD HH:MM:SS' 첫 값을 쓴다. 틀리면 손으로 순서 바꾸기.
  if (/jpe?g$/i.test(f.type) || /\.jpe?g$/i.test(f.name)) {
    try {
      const t = new TextDecoder('latin1').decode(await f.slice(0, 131072).arrayBuffer());
      const m = t.match(/(\d{4}):(\d\d):(\d\d) (\d\d):(\d\d):(\d\d)/);
      if (m) return m[0];
    } catch {}
  }
  const d = new Date(f.lastModified);
  return `${d.getFullYear()}:${pad(d.getMonth() + 1)}:${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}
const urls = new Map();
const urlOf = m => { if (!m.blob) return ''; if (!urls.has(m.id)) urls.set(m.id, URL.createObjectURL(m.blob)); return urls.get(m.id); };

// ---------- 상태 ----------
let posts = [], cur = null, tab = 'info', sel = null, mSel = null, view = null, perfYm = null;   // view 'perf' = 성과 페이지
let trash = [], picking = false, picked = new Set();   // 휴지통 (2일 뒤 자동 삭제) · 목록에서 골라 지우기
const TRASH_MS = 2 * 864e5;
// 왼쪽 목록: [진행 중 | 발행 완료] 탭 + 분야 단추 (사용자가 목업 1번을 고름 2026-12-28). 저장하지 않아서 새로 열면 늘 '진행 중 + 전체'
let lTab = 'doing', lChan = '', lArea = '', lMonths = {}, lMoreAreas = false, lKey = '', lScroll = 0;   // lScroll = 목록에서 글을 열 때 보던 높이 (돌아오면 그 자리로)
// 내 말투: 고치기에서 쓴 방향 버튼(길이·말투·자막·첫 장면)을 채널별로 기억해 다음 초안부터 처음부터 반영
const STYLE = { 길이: ['더 길게 써 줘', '더 짧게 줄여 줘'], 말투: ['말투를 더 친근하게', '더 담백하게'], 자막: ['자막을 더 짧게'], 첫장면: ['첫 장면을 더 강하게'] };
const styleKey = p => isReels(p) ? 'reels' : 'blog';
const styles = () => { try { return JSON.parse(localStorage.style || '{}'); } catch { return {}; } };
const styleOf = p => Object.values(styles()[styleKey(p)] || {});
function learnStyle(p, q) {
  const g = Object.keys(STYLE).find(k => STYLE[k].includes(q));
  if (!g) return;
  const all = styles(); (all[styleKey(p)] ||= {})[g] = q; localStorage.style = JSON.stringify(all);
}
const infoFor = p => ({ ...p.info, 한줄평: feeling(p), 말투: styleOf(p).join(', '), 내글말투: localStorage.myStyle || '',
  방문일: p.media.map(m => m.t).filter(Boolean).sort()[0] || '', 내인스타: localStorage.myInsta || '' });   // 방문일: 가장 이른 사진의 촬영 시각 → 가격 'YYYY년 M월 방문 기준' (B-03). 내인스타: 블로그 끝 안내 줄 (G-04)   // 내글말투: 내 예전 블로그 글에서 배운 문장 말투 (서버가 블로그에만 씀)
const titleOf = p => p.draft?.title || p.info.대상 || '이름 없는 글';
const upTo = p => (p.draft?.kind || (isReels(p) ? 'reels' : 'blog')) === 'reels' ? '인스타' : '네이버';   // 올리기 버튼·창 이름 (P1-5: '옮기기' 대신)
const needPhotos = p => Math.max(0, num(p.info.최소사진수) - p.media.length);
function steps(p) {
  const done = p.url ? STEPS.map(() => true)   // 발행했으면 남은 경고와 상관없이 끝
    : [!!(p.info.대상 || feeling(p)), p.media.length > 0, !!p.draft, !!p.draft && !(p.warns || []).length, !!p.copied, false];
  let now = done.indexOf(false);
  if (p.job) now = { guide: 0, draft: 2, revise: 3 }[p.job.kind];
  return { done, now };
}
function track(p) {
  const { done, now } = steps(p);
  return `<ol class="track ${p.job ? 'running' : ''} t-${TC[p.info.유형] || 'exp'}" aria-label="진행 상황">${STEPS.map((s, i) =>
    `<li class="${i === now ? 'now' : done[i] ? 'done' : ''}"${i === now ? ' aria-current="step"' : ''}><i></i>${s}</li>`).join('')}</ol>`;
}
const fixable = w => w.map(s => (s.match(/'([^']+)'라고 요청/) || [])[1]).filter(Boolean);   // [모두 고치기]로 AI 가 고칠 수 있는 요청
const needLabel = p => p.draft?.kind === 'reels' && p.url && !p.labelOk && !p.after?.label && p.draft.notice?.length && p.info.유형 !== '쿠팡';   // 평가 V02 3단계: 광고 릴스는 '유료 파트너십' 레이블을 켰는지 체크할 때까지
function trackNote(p) {
  if (needLabel(p)) return `인스타 앱에서 이 릴스의 <b>유료 파트너십 레이블</b>을 켰나요? 켰으면 [인스타에 올리기] 창 아래에서 체크해 주세요`;
  if ((p.info.대상 || '').endsWith(COPY_MARK)) return '<b>동기화 사본</b> — 다른 기기와 같은 글을 동시에 고쳐서 이 기기 쪽 내용을 따로 남겼어요. 원래 글과 비교해 필요 없는 쪽을 지우세요';   // 평가 V02 2단계
  if (needViews(p)) return `발행 7일이 지났어요 — [${upTo(p)}에 올리기] 창 맨 아래에 <b>조회수</b>를 적어 주세요`;
  if (p.job) return `<b>${JOB[p.job.kind]}</b>${p.job.msg ? ' — ' + h(p.job.msg.replace(/\s*—.*$/, '')) : ''}`;
  const { now } = steps(p), w = (p.warns || []).length, r = fixable(p.warns || []).length;
  return ['느낀 점을 체크해 주세요', '사진을 골라 주세요', '초안을 만들 차례예요',
    `고칠 것 <b>${w}건</b> — ` + (r === w ? '[모두 고치기] 한 번이면 돼요' : r ? `${r}건은 [모두 고치기], ${w - r}건은 직접` : '항목 옆 버튼으로 직접 해 주세요'), `오른쪽 위 [${upTo(p)}에 올리기]를 누를 차례예요`,
    p.draft?.kind === 'reels' ? '게시했으면 [인스타에 올리기] → <b>⑤ 릴스 주소</b>에 넣어 주세요' : '발행했으면 [네이버에 올리기] → <b>④ 글 주소</b>에 넣어 주세요'][now] ?? (GUIDE.has(p.info.유형) ? '<b>발행 완료</b> — 체험단 사이트에 글 주소를 제출하세요' : '<b>발행 완료</b>');
}
function progress(p) {   // 목록 카드: "4/6 검사" 글자 (막대는 card 가 아래에 그린다. 색만으로 알리지 않게)
  const { now } = steps(p), end = now < 0, k = end ? STEPS.length : now + 1;
  return p.igJob ? '인스타에 올리는 중…' : `<b>${k}/${STEPS.length}</b> ${end ? '발행 완료' : STEPS[now]}${p.job ? ' 중' : ''}`;
}
function dday(p) {   // 마감까지 남은 날 (마감일이 없거나 발행했으면 null)
  if (!p.info.마감일 || p.url) return null;
  const t = new Date(); t.setHours(0, 0, 0, 0);
  return Math.round((new Date(p.info.마감일 + 'T00:00') - t) / 864e5);
}
const ddayTag = n => n === null ? '' : `<span class="dday ${n < 0 ? 'late' : ''}">${n < 0 ? '마감 지남' : n === 0 ? 'D-day' : 'D-' + n}</span>`;
function byDeadline(a, b) {   // 마감 가까운 순, 마감일 없는 글은 뒤에 (최근 것 먼저)
  const x = dday(a), y = dday(b);
  return (x ?? 1e9) - (y ?? 1e9) || b.created - a.created;
}

// ---------- 그리기 ----------
function render() {
  document.body.classList.toggle('in-post', !!cur || view === 'perf' || view === 'admin');
  renderSide(); renderMain();
}
// 아이폰 사파리는 7일 넘게 안 열면 사이트 저장분을 지울 수 있어 목록 맨 위에서 알린다 (평가 V02 1단계, 예전엔 맨 아래 작은 글씨)
const iosCard = () => !ios || navigator.standalone || localStorage.iosHintOff ? '' : `<div class="rhythm warn" id="iosCard">
  <b>아이폰 사파리에서는 7일 넘게 안 열면 글이 지워질 수 있어요.</b>
  <p class="hint" style="margin:4px 0 8px">사파리 아래 [공유 ⬆️] → [홈 화면에 추가]로 열어 쓰거나, 아이폰 앱 '먹놀키'를 쓰세요.${typeof canSync === 'function' && canSync() ? ' 글은 내 계정에도 보관돼요. 사진 원본은 이 기기에만 있어요.' : ''}</p>
  <div class="row"><a class="btn small" href="/guide#s0">방법 보기</a><button class="btn small" data-act="iosOff">다시 보지 않기</button></div></div>`;
// 보조 버튼은 [⋯ 더 보기]에 모은다 (평가 V02 2단계 T6: 같은 무게의 버튼 7개가 늘어서 있던 것). 성과 보기는 리듬 카드 한 곳, 인스타 연결은 연결 전에만 밖에
let moreOpen = false;
addEventListener('toggle', e => { if (e.target.matches?.('details.more')) moreOpen = e.target.open; }, true);
function renderSide() {
  followCur(); const ax = $('.areas')?.scrollLeft || 0;   // 폰에서 옆으로 민 분야 단추 자리를 그대로
  $('#side').innerHTML = `
  <header class="bar"><span class="brand">먹놀키 헬퍼<small>리뷰 초안</small></span><button class="help" data-act="tour">따라하기</button><a class="help" href="/guide">사용법</a></header>
  <div class="side-body">
    ${syncLineHtml()}
    <button class="btn primary wide" data-act="new">${ic('plus')}새 글 쓰기</button>
    ${iosCard()}${rhythmHtml()}
    ${posts.length ? listHtml() + pickBar() : `
    <div class="waybill sample" aria-label="견본">
      <span class="band t-sample"><span>견본</span></span>
      <span class="cells"><span class="cell"><span class="k">가게·제품</span><span class="v">사진을 고르면 시작돼요</span></span>
      <span class="cell"><span class="k">사진</span><span class="v">0장</span></span></span>
      <span class="prog" aria-hidden="true"><span>1/${STEPS.length} ${STEPS[0]}</span><i><b style="width:0"></b></i></span>
      <p class="sample-how">사진 고르기 → 느낀 점 체크 → 초안 만들기. ${canSync() ? '글은 내 계정에 보관돼 다른 기기에서도 보여요.' : '글은 이 기기에만 보관돼요.'}</p>
    </div>`}
    ${trashHtml()}
    <div class="backup">
      <div class="row">${localStorage.igUser ? '' : '<button class="btn small" data-act="igSetup">인스타 연결</button>'}${acctBtns()}</div>
      <details class="more" ${moreOpen ? 'open' : ''}><summary class="btn small">⋯ 더 보기</summary><div class="row">
        <button class="btn small" data-act="backup" ${posts.length ? '' : 'disabled'}>${ic('down')}백업 받기</button>
        <button class="btn small" data-act="restore">불러오기</button>
        ${localStorage.igUser ? `<button class="btn small" data-act="igSetup">인스타 @${h(localStorage.igUser)}</button>` : ''}
        <button class="btn small" data-act="myStyle">${localStorage.myStyle ? '내 말투 ✓' : '내 말투 배우기'}</button>
        <button class="btn small" data-act="myInsta">${localStorage.myInsta ? '글 끝 ' + h(localStorage.myInsta) : '글 끝 인스타 안내'}</button></div></details>
      <p class="hint">${storeHint()}</p>
    </div>
  </div>`;
  if ($('.areas')) { $('.areas').scrollLeft = ax; if (!ax) seeArea(); }
}
function seeArea() {   // 폰: 고른 분야 단추가 옆으로 잘려 있으면 보이게 민다
  const box = $('.areas'), on = box?.querySelector('[aria-pressed=true]'); if (!on) return;
  const a = box.getBoundingClientRect(), b = on.getBoundingClientRect();
  if (b.left < a.left || b.right > a.right) box.scrollLeft += b.left - a.left - 16;
}
function rhythmHtml() {   // G-02: 발행한 글이 있을 때만. 한 줄 (분야별 마지막 발행일은 성과 보기로 옮김 2026-12-28)
  if (!posts.some(p => p.url)) return '';
  const r = rhythm(posts, Date.now());
  return `<div class="rhythm ${r.warnBlog ? 'warn' : 'line'}"><div class="row"><span>이번 주 블로그 <b>${r.blog}편</b> · 릴스 <b>${r.reels}편</b></span><button class="btn small" data-act="perf">성과 보기</button></div>
    ${r.warnBlog ? `<p class="dock-need" style="margin-top:6px">블로그를 2주 넘게 쉬었어요. 짧은 글 하나라도 올리면 블로그 지수가 유지돼요</p>` : ''}</div>`;
}
const listArea = p => areaOf(p.info) || '기타';
const nameOf = p => p.info.대상 || titleOf(p);   // 목록에서는 검색용 긴 제목보다 가게 이름을 먼저
const doneTime = p => p.doneAt || p.created;
const tabPosts = t => t === 'done' ? posts.filter(p => p.url).sort((a, b) => doneTime(b) - doneTime(a)) : posts.filter(p => !p.url).sort(byDeadline);
const inChan = (p, c = lChan) => !c || (chanOf(p) === '인스타' ? c === '인스타' : c === '블로그' || both(p));   // 블로그·인스타 나눠 보기 (2026-12-28 요청). 둘 다 만들 글은 양쪽에
const shownPosts = () => tabPosts(lTab).filter(p => inChan(p) && (!lArea || listArea(p) === lArea));   // 지금 목록에 보이는 글. 골라 지우기는 늘 이 안에서만
function followCur() {   // 열어 둔 글이 새로 바뀌거나 발행·분야가 바뀌면 그 글이 보이는 탭·분야로 (새 글이나 발행한 글이 숨지 않게)
  const k = cur ? `${cur.id}|${!!cur.url}|${listArea(cur)}|${chanOf(cur)}` : '';
  if (k && k !== lKey) { const t = cur.url ? 'done' : 'doing'; if (t !== lTab) { lTab = t; picked.clear(); } if (!inChan(cur)) { lChan = ''; picked.clear(); } if (lArea && lArea !== listArea(cur)) { lArea = ''; picked.clear(); } }
  lKey = k;
  if (lChan && !posts.some(p => inChan(p))) lChan = '';
  if (lArea && !posts.some(p => inChan(p) && listArea(p) === lArea)) lArea = '';   // 보던 분야의 글이 모두 없어지면 전체로
}
function areaBtns(src) {
  const n = {}, has = new Set(posts.filter(p => inChan(p)).map(listArea)); for (const p of src) n[listArea(p)] = (n[listArea(p)] || 0) + 1;
  const all = [...AREAS, ...[...has].filter(a => !AREAS.includes(a) && a !== '기타'), '기타'].filter(a => has.has(a));   // 순서는 늘 같게
  if (all.length < 2 && !lArea) return '';
  const few = all.length > 6 && !lMoreAreas, front = all.slice(0, 4);
  if (few && lArea && !front.includes(lArea)) front[3] = lArea;
  const b = (v, t, c, x) => `<button data-act="listArea" data-v="${h(v)}" class="${c ? '' : 'zero'}${x ? ' ex' : ''}" aria-pressed="${lArea === v}">${lArea === v ? ic('check') : ''}${h(t)} <i>${c || 0}</i></button>`;
  return `<div class="areas ${few ? 'few' : ''}" role="group" aria-label="분야 고르기">${b('', '모든 분야', src.length)}${all.map(a => b(a, a, n[a], few && !front.includes(a))).join('')}${few ? `<button class="mo" data-act="moreAreas" aria-label="분야 ${all.length - 4}개 더 보기">+${all.length - 4}개 더</button>` : ''}</div>`;
}
function chanBtns() {   // 블로그·인스타 글이 둘 다 있을 때만
  if (!lChan && !(posts.some(p => inChan(p, '블로그')) && posts.some(p => inChan(p, '인스타')))) return '';
  const all = tabPosts(lTab);
  return `<div class="lchan" role="group" aria-label="블로그·인스타 나눠 보기">${['', '블로그', '인스타'].map(c => `<button data-act="listChan" data-v="${c}" aria-pressed="${lChan === c}">${c || '전체'} <i>${all.filter(p => inChan(p, c)).length}</i></button>`).join('')}</div>`;
}
function listHtml() {
  const src = tabPosts(lTab).filter(p => inChan(p)), list = shownPosts(), done = lTab === 'done', allOn = list.length && list.every(x => picked.has(x.id));
  const tabBtn = (t, name) => `<button data-act="listTab" data-v="${t}" aria-pressed="${lTab === t}">${name} <i>${tabPosts(t).length}</i></button>`;
  const what = [lChan, lArea].filter(Boolean).join(' · '), hid = (done || what) ? tabPosts('doing').filter(p => !list.includes(p) && dday(p) !== null && dday(p) <= 3) : [], near = hid.length, late = hid.some(p => dday(p) < 0);   // 가려진 급한 글
  const pickBtn = !list.length ? '' : picking ? `<button class="btn small" data-act="pickAll" aria-label="보이는 글 ${list.length}개 ${allOn ? '모두 해제' : '모두 선택'}">${allOn ? '모두 해제' : '모두 선택'}</button>`
    : `<button class="btn small" data-act="pickMode">선택</button>`;
  const body = !list.length ? `<div class="lempty">${what ? `<b>${h(what)}</b> ` : ''}${done ? '발행한 글이 없어요' : '진행 중인 글이 없어요'}${what ? '<button class="btn small" data-act="listAll">전체 보기</button>' : ''}</div>`
    : done ? monthsHtml(list) : `<ul class="list">${list.map(card).join('')}</ul>`;
  return `<div class="lnav"><div class="ltabs" role="group" aria-label="글 상태">${tabBtn('doing', '진행 중')}${tabBtn('done', '발행 완료')}</div>${chanBtns()}${areaBtns(src)}</div>
    ${near ? `<button class="lnear" data-act="listNear"><span>${done ? '진행 중' : '안 보이는 글 중'}에 마감이 ${late ? '지났거나 ' : ''}가까운 글 <b>${near}개</b></span><span class="go">보기</span></button>` : ''}
    <div class="lbody"><p class="sec"><span>${what ? `${h(what)} <b>${list.length}</b>` : `글 <b>${list.length}개</b>`}</span>${pickBtn}</p>${body}</div>`;
}
function monthsHtml(list) {   // 발행 완료: 달별 묶음. 가장 최근 달만 펼치고, 20개 이하이거나 고르는 중이면 모두 펼친다 (안 보이는 글이 골라지지 않게)
  const m = {}; for (const p of list) (m[kst(doneTime(p)).slice(0, 7)] ||= []).push(p);
  return Object.entries(m).map(([ym, l], i) => {
    const on = picking || (lMonths[ym] ?? (i === 0 || list.length <= 20));
    return `<section class="mon"><button class="mhead" data-act="listMonth" data-v="${ym}" aria-expanded="${on}" ${picking ? 'disabled' : ''}>${ic('chev')}${ym.slice(0, 4)}년 ${+ym.slice(5)}월 <b>${l.length}</b></button>${on ? `<ul class="rows">${l.map(row).join('')}</ul>` : ''}</section>`;
  }).join('');
}
function pickBar() {   // 디자인 검토 반영: [취소] · 상태 · [휴지통으로] 셋만 (모두 선택은 목록 머리)
  if (!picking) return '';
  const n = shownPosts().filter(x => picked.has(x.id)).length;
  return `<div class="pickbar" role="group" aria-label="고른 글">
    <button class="btn text" data-act="pickMode">취소</button>
    <span class="pb-n">${n ? `<b>${n}개</b> 골랐어요` : '글을 눌러 고르세요'}</span>
    <button class="btn primary" data-act="pickTrash" ${n ? '' : 'disabled'}>휴지통으로</button></div>`;
}
function trashHtml() {
  if (!trash.length) return '';
  const left = p => { const hr = Math.max(1, Math.ceil((p.trashed + TRASH_MS - Date.now()) / 36e5)); return hr > 24 ? `${Math.ceil(hr / 24)}일 뒤` : `${hr}시간 뒤`; };
  return `<details class="trash"><summary class="sec">휴지통 ${trash.length}</summary><div class="tbox">
    <p class="hint">지운 글은 2일 뒤 저절로 사라져요. 그 전엔 되살릴 수 있어요.</p>
    <ul class="tlist">${[...trash].sort((a, b) => b.trashed - a.trashed).map(p => { const t = left(p), name = h(titleOf(p)); return `<li>
      <span class="tt"><b>${name}</b><small class="${t.includes('시간') ? 'soon' : ''}">${h(p.info.유형)} · ${t} 자동 삭제</small></span>
      <button class="btn small danger" data-act="purge" data-id="${h(p.id)}" aria-label="${name} 지금 지우기">지금 지우기</button>
      <button class="btn small" data-act="untrash" data-id="${h(p.id)}" aria-label="${name} 되살리기">되살리기</button></li>`; }).join('')}</ul>
    <div class="tfoot"><button class="btn small danger" data-act="purgeAll">${ic('trash')}휴지통 비우기</button></div></div></details>`;
}
async function toTrash(list) {   // 휴지통으로 (기기에서는 2일 뒤 boot 때 지움)
  const t = Date.now();
  for (const p of list) { clearTimeout(p._t); p.trashed = t; await save(p); }
  posts = posts.filter(x => !list.includes(x)); trash.push(...list);
  if (list.includes(cur)) { cur = null; history.replaceState({ id: null }, ''); }
  toast(`${list.length}개를 휴지통으로 옮겼어요 · 2일 뒤 자동으로 지워져요`, 4000);
}
const chanOf = p => p.draft?.kind === 'reels' || isReels(p) ? '인스타' : both(p) ? '블로그+인스타' : '블로그';
const chTag = p => `<span class="ch ${chanOf(p) === '인스타' ? 'reel' : ''}">${chanOf(p)}</span>`;
const adTag = p => p.info.유형 === '내돈내산' ? '' : `<span class="band t-${TC[p.info.유형] || 'exp'}">${h(p.info.유형)}${p.info.유형 === '체험단' && p.info.플랫폼 ? ' · ' + h(p.info.플랫폼) : ''}</span>`;   // 광고 표시가 필요한 글은 늘 보이게
const areaIc = p => ic(AREA_IC[listArea(p)] || 'tag');
const hasMouse = matchMedia('(hover:hover)');
function sayPost(p) {   // 화면 읽어 주는 기능용 한 문장 ('D-2'·'4/6'·'12/28' 이 빼기·분수로 읽히지 않게)
  const n = dday(p), { now } = steps(p), t = p.info.유형, d = kst(doneTime(p));
  return [nameOf(p), t === '내돈내산' ? '' : t + (t === '체험단' && p.info.플랫폼 ? ' ' + p.info.플랫폼 : ''), n === null ? '' : n < 0 ? '마감 지남' : n ? `마감까지 ${n}일` : '오늘 마감', listArea(p), chanOf(p),
    p.url ? `${+d.slice(5, 7)}월 ${+d.slice(8)}일 발행` : p.igJob ? '인스타에 올리는 중' : `${STEPS.length}단계 중 ${now + 1}단계 ${STEPS[now]}${p.job ? ' 중' : ''}`,
    p.url ? (needViews(p) ? '조회수 적기' : p.stats?.views ? `조회 ${p.stats.views}` : '') : `사진 ${p.media.length}장`].filter(Boolean).join(', ');
}
const pickAttr = (p, cls) => `class="${cls} ${p === cur && !picking ? 'sel' : ''}" data-act="${picking ? 'pickOne' : 'open'}" data-id="${h(p.id)}" aria-label="${h(sayPost(p))}" ${hasMouse.matches ? `title="${h(titleOf(p))}"` : ''} ${picking ? `role="checkbox" aria-checked="${picked.has(p.id)}"` : p === cur ? 'aria-current="true"' : ''}`;
const pickBox = () => picking ? `<span class="pickbox" aria-hidden="true">${ic('check')}</span>` : '';
function card(p) {   // 진행 중: 가게 이름 → 분야·올릴 곳·사진 수 → 단계 막대
  const { now } = steps(p), top = adTag(p) + ddayTag(dday(p));
  return `<li><button ${pickAttr(p, 'lc')}>${pickBox()}${top ? `<span class="c0">${top}</span>` : ''}
    <span class="c1"><b class="nm">${h(nameOf(p))}</b><span class="st">${progress(p)}</span></span>
    <span class="c2"><span class="ar">${areaIc(p)}${h(listArea(p))}</span>${chTag(p)}<span class="pn">사진 ${p.media.length}장</span></span>
    <span class="pbar" aria-hidden="true"><b style="width:${Math.round((now < 0 ? STEPS.length : now) / STEPS.length * 100)}%"></b></span></button></li>`;
}
function row(p) {   // 발행 완료: 한 줄. 광고 표시·조회수가 있으면 아래에 작게
  const sub = adTag(p) + (needViews(p) ? '<b>조회수 적기</b>' : p.stats?.views ? `<span>조회 ${h(p.stats.views)}</span>` : '');
  return `<li><button ${pickAttr(p, 'lr')}>${pickBox()}<span class="ri">${areaIc(p)}<span class="sr">${h(listArea(p))}</span></span>
    <span class="rt"><b class="nm">${h(nameOf(p))}</b>${sub ? `<span class="rs">${sub}</span>` : ''}</span>${chTag(p)}<span class="when">${kst(doneTime(p)).slice(5).replace('-', '/').replace(/^0/, '')}</span></button></li>`;
}
function renderMain() {
  const p = cur;
  if (view === 'perf') return perfPage();
  if (view === 'admin') return adminPage();
  if (!p) { $('#main').innerHTML = `<div class="welcome"><h2>왼쪽에서 글을 고르거나 새 글을 시작하세요</h2>사진을 고르고, 느낀 점을 체크하고, [초안 만들기]만 누르면 돼요. 처음이면 <a href="/guide">사용법</a>을 먼저 보세요.</div>`; return; }
  if (tab === 'draft' && !p.draft) tab = 'info';
  const tc = TC[p.info.유형] || 'exp';
  $('#main').innerHTML = `
  <header class="bar">
    <button class="icon back" data-act="back" aria-label="목록으로">${ic('back')}</button>
    <div class="bar-title">${h(titleOf(p))}<small>${h(p.info.유형)}</small></div>
    ${p.draft ? `<button class="btn ship-btn" data-act="ship">${ic('truck')}${upTo(p)}에 올리기</button>` : ''}
  </header>
  <div class="post-head t-${tc}">
    ${track(p)}
    <p class="track-note" id="note">${trackNote(p)}</p>
    <nav class="tabs" role="tablist">
      <button role="tab" data-act="tab" data-v="info" aria-selected="${tab === 'info'}">정보·사진</button>
      <button role="tab" data-act="tab" data-v="draft" aria-selected="${tab === 'draft'}" ${p.draft ? '' : 'disabled'}>초안${p.draft?.revision ? ` · ${h(p.draft.revision)}번 고침` : ''}</button>
    </nav>
  </div>
  <div class="pane${wide.matches ? ` two ${tab}` : ''}">${p.error ? `<div class="errbox" role="alert">${h(p.error)}</div>` : ''}${tab === 'info' ? infoPane(p) : draftPane(p)}</div>
  <footer class="dock"><div class="dock-in" id="dock">${dock(p)}</div></footer>`;
}
const tick = (type, name, v, on, label = v) => `<label class="tick"><input type="${type}" name="${name}" value="${h(v)}" ${on ? 'checked' : ''}><span class="box"><svg viewBox="0 0 24 24"><path d="M5 12l5 5 9-10"/></svg></span>${h(label)}</label>`;
const field = (p, k) => k === '소개' ? `<div class="field wide"><label for="f-${k}">${FIELDS[k][0]}</label><textarea id="f-${k}" data-f="${k}" placeholder="${h(FIELDS[k][1])}" style="min-height:96px">${h(p.info[k])}</textarea></div>` : `<div class="field"><label for="f-${k}">${FIELDS[k][0]}</label><input id="f-${k}" data-f="${k}" value="${h(p.info[k])}" placeholder="${h(FIELDS[k][1])}" ${k === '마감일' ? 'type="date"' : /최소|횟수/.test(k) ? 'inputmode="numeric"' : ''}></div>`;

function infoPane(p) {
  const t = p.info.유형, chips = FEEL[areaOf(p.info)] || FEEL[''], picked = p.info.느낌칩 || [];
  const extra = picked.filter(c => !chips.includes(c)), show = showOf(p);
  const got = show.filter(k => p.info[k]), filled = got.length, need = needPhotos(p), W = wide.matches;
  const setOpen = p.openFields ?? true;   // 기본 펼침 (사용자 결정 2026-12-19). 접으면 그 글은 접힌 채로 기억
  const sum = [p.info.채널 === '둘다' ? '블로그+인스타' : p.info.채널 || '블로그', t + (t === '체험단' && p.info.플랫폼 ? `(${p.info.플랫폼})` : ''), areaOf(p.info) || '기타'].map(h).join(' · ');
  // 정보 탭 배치 (사용자 지정 2026-12-19): 넓은 화면 왼쪽 = 올릴 곳·글 종류·세부 칸(기본 펼침) → 느낀 점, 오른쪽 = 사진·영상 + 가게·제품(한 카드). 좁은 화면은 설정 → 사진·가게 → 느낀 점
  const setSec = `<section class="sheet" id="settings"><details ${setOpen ? 'open' : ''}><summary><b>올릴 곳·글 종류·세부 칸</b> <small>${sum}${filled ? ` · ${filled}칸 채움` : ''}</small></summary><div class="in">
    <span class="lab">어디에 올릴까요</span>
    <div class="types chans" role="radiogroup" aria-label="올릴 곳">${CHANNELS.map(([v, c, b, d]) =>
      `<label class="type t-${c}"><input type="radio" name="채널" value="${v}" ${(p.info.채널 || '블로그') === v ? 'checked' : ''}><span class="band">${b}</span><span class="d">${d}</span></label>`).join('')}</div>
    ${both(p) ? `<p class="hint">[초안 만들기]를 한 번 누르면 <b>블로그 글과 인스타 릴스가 각각</b> 만들어져요. 목록에 글이 2개 생겨요.</p>` : isReels(p) ? `<p class="hint">사진·영상으로 <b>20~40초 세로 릴스</b>(장면·자막)와 캡션·해시태그 5개를 만들어요. 영상 파일도 이 앱에서 바로 만들 수 있어요.</p>` : ''}

    <span class="lab">글 종류</span>
    <div class="types" role="radiogroup" aria-label="글 종류">${TYPES.map(([v, c, d]) =>
      `<label class="type t-${c}"><input type="radio" name="유형" value="${v}" ${t === v ? 'checked' : ''}><span class="band">${v}</span><span class="d">${d}</span></label>`).join('')}</div>
    <div><span class="lab">분야</span><div class="ticks" style="margin-top:6px">${AREAS.map(a => tick('radio', '분야', a, areaOf(p.info) === a)).join('')}${tick('radio', '분야', '', !p.info.분야, '기타')}</div>
      <p class="hint" style="margin-top:6px">블로그 카테고리에 맞춰 골라 주세요. 질문·촬영 팁·글 구성이 분야에 맞게 바뀌어요.</p></div>
    ${t === '체험단' ? `<div><span class="lab">체험단 사이트</span><div class="ticks" style="margin-top:6px">${PLATFORMS.map(a => tick('radio', '플랫폼', a, p.info.플랫폼 === a)).join('')}</div>
      <div class="field" style="margin-top:8px"><input data-f="플랫폼" aria-label="다른 체험단 사이트" placeholder="다른 곳이면 적어 주세요" value="${PLATFORMS.includes(p.info.플랫폼) ? '' : h(p.info.플랫폼)}"></div></div>` : ''}
    ${show.length ? `<span class="lab">${t === '쿠팡' ? '링크·제공받은 것' : '세부 정보'} <small>${GUIDE.has(t) ? '가이드에서 채워져요' : '비워 둬도 돼요'}</small></span>
    <div class="grid2">${show.map(k => field(p, k)).join('')}</div>
      ${show.includes('지도') && PLACES.includes(areaOf(p.info)) ? `<div style="display:flex;flex-wrap:wrap;gap:8px"><a class="btn small" href="https://map.naver.com/p/search/${encodeURIComponent(p.info.대상 || '')}" target="_blank" rel="noopener">${ic('out')}네이버 지도에서 주소 찾기</a>
        <a class="btn small" href="https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(p.info.대상 || '')}" target="_blank" rel="noopener">${ic('out')}해외면 구글 지도에서</a></div>
        <p class="hint">가게를 눌러 주소를 복사해 '주소' 칸에 붙여넣으세요. 글 끝에 위치와 지도 링크가 들어가요 — 국내는 <b>네이버 지도</b>, 해외 주소(영문·현지 주소, 또는 '일본 …'처럼 나라 이름으로 시작)는 <b>구글 지도</b>.</p>` : ''}` : ''}
    <p class="hint">${DATA_NOTE}</p>
  </div></details></section>
`;
  const photoSec = `<section class="sheet" id="photosheet"><h2>사진·영상 ${need ? `<small class="need">가이드 기준 ${num(p.info.최소사진수)}장 · ${need}장 더 필요</small>` : `<small>${p.media.length ? `${p.media.length}개 · 촬영 순서` : '글 순서대로 들어가요'}</small>`}</h2><div class="in">
    ${p.media.length ? '' : `<button class="drop" data-act="pick">${ic('image')}<b>사진·영상 고르기</b><span>${touch ? '여러 장을 한 번에 골라도 돼요' : '또는 사진 파일을 여기로 끌어다 놓으세요 · 여러 장 한 번에'}</span></button>`}
    <div class="photos" ${p.media.length ? '' : 'style="display:none"'}>${p.media.map((m, i) => `<button class="ph ${mSel === i ? 'sel' : ''}" data-act="msel" data-i="${i}" aria-label="${h(m.kind)} ${i + 1}${mSel === i ? ' 선택됨' : ''}">
      ${m.thumb ? `<img src="${m.thumb}" alt="">` : ''}<span class="n">${i + 1}</span>${m.kind === '영상' ? `<span class="vid">${ic('play')}</span>` : ''}</button>`).join('')}
      <button class="ph add" data-act="pick">${ic('image')}추가</button></div>
    ${mSel !== null && p.media[mSel] ? `<div class="ph-tools"><p class="hint"><b>${mSel + 1}번</b>을 옮기려면 넣을 자리의 사진을 누르세요.</p>
      <button class="btn small" data-act="mdel">${ic('x')}이 ${h(p.media[mSel].kind)} 빼기</button></div>` :
      p.media.length > 1 ? `<p class="hint">순서를 바꾸려면 옮길 사진을 누르고, 넣을 자리의 사진을 누르세요.</p>` : ''}
    ${SHOTS[areaOf(p.info)] ? `<details class="shots" ${p.media.length ? '' : 'open'}><summary>${h(areaOf(p.info))} 촬영 팁 — 이렇게 찍어 두면 글이 쉬워져요</summary>
      <ul>${SHOTS[areaOf(p.info)].map(x => `<li>${h(x)}</li>`).join('')}</ul></details>` : ''}
    <div class="subhead"><b>${GUIDE.has(t) ? '가이드' : t === '쿠팡' ? '제품' : '가게·제품'}</b> <small>${filled ? `자동으로 채운 칸 ${filled}개` : GUIDE.has(t) ? '붙여넣으면 칸이 저절로 채워져요' : '이름만 적어도 돼요'}</small></div>
    <div class="field"><label for="f-대상">${FIELDS.대상[0]}</label><input id="f-대상" data-f="대상" value="${h(p.info.대상)}" placeholder="${GUIDE.has(t) ? '가이드를 붙여넣으면 저절로 채워져요' : FIELDS.대상[1]}"></div>
    ${GUIDE.has(t) ? `<button class="btn wide ${filled ? '' : 'primary'}" data-act="pasteGuide">${ic('paste')}복사해 둔 가이드 붙여넣기</button>
      <p class="hint">체험단 캠페인 화면을 <b>업체 소개부터 가이드까지 통째로</b> 복사한 뒤 누르세요. 버튼이 안 되면 아래 칸에 길게 눌러 붙여넣으세요.</p>
      <textarea data-guide aria-label="가이드 붙여넣기 칸" placeholder="여기에 붙여넣어도 돼요" style="min-height:56px"></textarea>` : ''}
    ${filled ? `<p class="filled">${got.map(k => `${h(FIELDS[k][0])} ✓`).join(' · ')} <button class="btn text" data-act="openSet">고치기</button></p>` : ''}
    ${t === '내돈내산' ? `<p class="hint">내 돈으로 간 곳이라 [협찬] 표시는 넣지 않아요. <b>할인·서비스를 받았다면 아래 세부 칸 '제공받은 것'에 적어 주세요.</b></p>` : ''}
    ${/^\d{4}-\d{2}-\d{2}$/.test(p.info.마감일 || '') ? `<button class="btn" data-act="cal">${ic('cal')}마감일 ${h(p.info.마감일.slice(5).replace('-', '/'))} 달력에 넣기</button>` : ''}
  </div></section>
`;
  const feelSec = `<section class="sheet" id="feel"><h2>느낀 점 <small>체크만 해도 돼요</small></h2><div class="in">
    <div class="ticks">${[...chips, ...extra].map(c => tick('checkbox', '느낌칩', c, picked.includes(c))).join('')}</div>
    <textarea data-f="느낌" aria-label="느낀 점 직접 적기" placeholder="더 하고 싶은 말, 가격·메뉴처럼 아는 사실을 적어 주세요. 키보드의 마이크 버튼을 누르면 말로 적을 수 있어요.">${h(p.info.느낌)}</textarea>
    <p class="hint">AI 는 여기 적은 것과 사진에 보이는 것만 써요. 아쉬운 점도 한 가지 적어 주면 글이 더 믿음직해져요.</p>
  </div></section>
`;
  // 질문 카드 (넓은 화면 오른쪽 두 번째, 팀 회의 → 사용자 결정 2026-12-19): 사진 옆에서 메뉴·가격을 보며 답하게. 내 말투 상태는 이 카드 아래 한 줄
  const qaSec = `<section class="sheet" id="qa"><h2>${isReels(p) ? '질문에 답하면 마지막 표가 채워져요' : '질문에 답하면 글이 길어져요'} <small id="qaN">${answers(p).length}/${questions(p).length} 답함</small></h2><div class="in">
    <p class="hint">아는 것만 짧게 적으세요. 빈칸은 글에 안 들어가요. 키보드 마이크로 말해도 돼요.</p>
    ${questions(p).map(([q, ex], k) => `<div class="field"><label for="qa${k}">${h(q)}</label><input id="qa${k}" data-q="${h(q)}" value="${h((p.info.답 || {})[q])}" placeholder="${h(ex)}" enterkeyhint="next"></div>`).join('')}
    ${localStorage.myStyle && !isReels(p) ? `<p class="hint">내 예전 글에서 배운 말투로 써요. <button class="btn text" data-act="myStyle">보기·바꾸기</button></p>` : ''}
    ${styleOf(p).length ? `<p class="hint">기억한 내 말투: <b>${h(styleOf(p).join(' · '))}</b> — 초안을 처음부터 이렇게 써요. <button class="btn text" data-act="forgetStyle">잊기</button></p>` : ''}
  </div></section>
`;
  const del = `<div style="text-align:center"><button class="btn text" data-act="delete">이 글 휴지통으로</button></div>`;
  return W ? `<div class="col">${setSec}${feelSec}</div><div class="col">${photoSec}${qaSec}</div>${del}` : setSec + photoSec + feelSec + qaSec + del;
}
function draftPane(p) {
  const d = p.draft, w = p.warns || [], reel = d.kind === 'reels';
  const swap = reel !== isReels(p) ? `<div class="notebox">올릴 곳을 ${isReels(p) ? '인스타' : '블로그'}로 바꾸셨어요. 지금 초안은 ${reel ? '인스타 릴스예요' : '블로그 글이에요'}.<button class="btn small" data-act="redraft">${isReels(p) ? '릴스로' : '블로그 글로'} 다시 만들기</button></div>` : '';
  const reqs = fixable(w);
  const asks = [...new Set([...(d.title + ' ' + (d.caption || '') + ' ' + d.blocks.map(b => b.text).join(' ')).matchAll(/\[확인 필요:?\s*([^\]]*)\]/g)].map(m => m[1].trim()))];
  // P1-2 고치는 길 하나로: AI 가 고칠 수 있는 경고는 맨 위 [모두 고치기] 하나로 (경고마다 요청 버튼 없음). 직접 할 일(질문 답·사진·칸)만 경고 옆에
  const warnBox = w.length ? `<section class="sheet warns" role="alert"><div class="band t-warn">올리기 전에 고칠 것 ${w.length}건</div>${reqs.length ? `<div class="all"><button class="btn primary wide" data-act="ask" data-q="${h(reqs.join(' / '))}">${ic('check')}모두 고치기${reqs.length > 1 ? ` (${reqs.length}건)` : ''}</button></div>` : ''}<ul>${w.map(s => {
      const f = (s.match(/'([^']+)'라고 요청/) || [])[1];
      let acts = '';
      if (f || /질문에/.test(s)) acts = /질문에/.test(s) ? `<button class="btn small" data-act="qa">질문에 답하러 가기</button>` : '';
      else if (/\[확인 필요\]/.test(s)) acts = asks.map(a => a ? `<button class="btn small" data-act="prefill" data-q="${h(a)}: ">${h(a)} 알려 주기</button>` : '').join('') +
        `<button class="btn small" data-act="ask" data-q="[확인 필요] 표시된 문장은 빼 줘">모르면 빼기</button>`;
      else if (/사진이|영상을/.test(s)) acts = `<button class="btn small" data-act="pickMore">${ic('image')}사진 더 고르기</button>`;
      else if (/칸/.test(s)) acts = `<button class="btn small" data-act="tab" data-v="info">정보 칸 채우러 가기</button>`;
      return `<li><span class="box" aria-hidden="true"></span><div>${h(s.replace(/\s*—.*$/, ''))}${acts ? `<div class="acts">${acts}</div>` : ''}</div></li>`;
    }).join('')}</ul></section>`
    : `<div class="okbox">${ic('check')}검사 통과 — 표시 문구·필수 항목이 모두 들어 있어요</div>`;
  const media = d.media.map(mm => p.media.find(x => x.id === mm.file));
  const W = wide.matches;
  // 질문 답·느낀 점을 초안 뒤에 바꾸면 알려 준다 (사용자 2026-12-20: 고친 걸 잊고 그대로 올리기 쉬움). 사진도 바뀌었으면 다시 쓰기 안내 하나만
  const feelBox = !p.mediaChanged && p.draftFeel != null && feeling(p) !== p.draftFeel ? `<div class="notebox">질문 답·느낀 점이 바뀌었어요. 초안에는 아직 반영되지 않았어요.<button class="btn small" data-act="feelFix">바뀐 내용 반영하기</button></div>` : '';
  // 메뉴판에서 읽은 가격(작성자가 적지 않은 것)만 보여 주고, [맞아요]를 누르면 표가 바뀔 때까지 숨긴다
  const readBox = reel && d.cardRead && p.cardOk !== d.cardRead ? `<div class="notebox">메뉴판 사진에서 읽은 가격이에요. 사진과 같은지 봐 주세요: ${h(d.cardRead)}<button class="btn small" data-act="cardOk">맞아요</button><button class="btn small" data-act="prefill" data-q="마지막 표 가격을 ">고치기</button></div>` : '';
  // 끝 표가 4줄이 안 되면 (작성자가 말한 사실만 카드에 넣어서. 가격을 확인하라는 안내가 있으면 하나만 보이게 숨긴다) 질문에 더 답하면 채워진다고 알린다 (사용자 2026-12-20 세부 스노쿨링 릴스)
  const cardBox = reel && !feelBox && !p.mediaChanged && !readBox && (d.card || []).length < 4 && answers(p).length < questions(p).length
    ? `<div class="notebox">주차·쉬는 시간·가격을 질문에 적고 다시 만들면 마지막 표에 들어가요.<button class="btn small" data-act="qa">질문에 답하러 가기</button></div>` : '';
  if (reel) return swap + feelBox + readBox + cardBox + (p.mediaChanged ? `<div class="notebox">사진이 바뀌었어요.<button class="btn small" data-act="redraft">바뀐 사진으로 다시 만들기</button></div>` : '') + (W ? '' : warnBox) + reelPaper(p, d, media, W ? warnBox : null);
  const body = d.blocks.map((b, i) => {
    const on = sel === i, m = b.media ? media[b.media - 1] : null, kind = b.media ? h(d.media[b.media - 1].kind) : '';
    const fig = b.media ? `<figure><span class="lbl">${kind} ${h(b.media)}</span>${!m ? `<div class="gone">이 사진은 보관함에서 지워졌어요</div>` : !m.blob ? goneBox(m) :
      m.kind === '영상' ? `<video src="${urlOf(m)}" controls preload="metadata"></video>` : `<img src="${urlOf(m)}" alt="" loading="lazy">`}${b.cap ? `<figcaption>▲ ${h(b.cap)}</figcaption>` : ''}</figure>` : '';
    const [hd, rest] = b.media ? headOf(b.text) : ['', b.text];   // 소제목은 사진 위 (W-03, 복사도 이 순서)
    const txt = (rest ? `<span class="lbl">문단 ${i + 1}</span><p>${h(rest).replace(/\n/g, '<br>').replace(/\[확인 필요[^\]]*\]/g, x => `<mark>${x}</mark>`)}</p>` : '') +
      (d.link && b.text.startsWith('✅') ? `<p class="extra">${BUY}${h(d.link)}</p>` : '');
    const tools = on ? `<div class="blk-tools">${b.text ? `
      <button class="btn small" data-act="ask" data-q="문단 ${i + 1} 더 짧게 줄여 줘">더 짧게</button>
      <button class="btn small" data-act="ask" data-q="문단 ${i + 1} 더 자세히 써 줘. 모르는 사실은 지어내지 말고">더 자세히</button>
      <button class="btn small" data-act="ask" data-q="문단 ${i + 1} 다른 표현으로 다시 써 줘">다르게 쓰기</button>
      <button class="btn small" data-act="prefill" data-q="문단 ${i + 1} ">직접 말하기</button>
      <button class="btn small" data-act="cut" data-k="text" data-i="${i}">${ic('x')}문단 지우기</button>` : ''}
      ${b.media ? `<button class="btn small" data-act="cut" data-k="media" data-i="${i}">${ic('x')}이 ${kind} 빼기</button>` : ''}</div>` : '';
    return `<div class="blk ${on ? 'sel' : ''}" data-act="blk" data-i="${i}" ${on ? '' : 'role="button" tabindex="0"'} aria-label="${b.text ? '문단 ' + (i + 1) : kind + ' ' + b.media} 고치기">${hd ? `<p class="hd">${h(hd)}</p>` : ''}${fig}${txt}${tools}</div>`;
  }).join('');
  return `${swap}${feelBox}${p.mediaChanged ? `<div class="notebox">사진이 바뀌었어요. 초안에는 아직 반영되지 않았어요.<button class="btn small" data-act="redraft">바뀐 사진으로 다시 쓰기</button></div>` : ''}
  ${W ? `<div class="col side">${warnBox}</div><div class="col">` : warnBox}
  <article class="paper">
    <h1>${h(d.title)}</h1>
    <p class="meta">${d.revision ? `${h(d.revision)}번 고친 글` : d.auto ? `첫 초안 · 고칠 것 ${h(d.auto)}건 자동으로 고침` : '첫 초안'} · 문단이나 사진을 누르면 그 부분만 고칠 수 있어요</p>
    ${d.notice.length ? `<div class="notice"><span class="cap">네이버 본문 첫 줄에 들어가는 문구</span>${d.notice.map(t => `<p>${h(t)}</p>`).join('')}</div>` : ''}
    ${body}
    ${d.link ? `<p class="extra">${BUY}${h(d.link)}</p>` : ''}
    ${d.place ? `<p class="extra">📍 위치: ${h(d.place)}</p>` : ''}
    ${d.map ? `<p class="extra">🗺️ ${h(d.mapName || '네이버 지도')}: <a href="${h(d.map)}" target="_blank" rel="noopener">${h(d.map)}</a></p>` : ''}
    <p class="tags">${h(d.hashtags.join(' '))}</p>
  </article>${W ? '</div>' : ''}`;
}

const cardSec = d => Math.min(8, Math.max(1, +d.cardSec || 2.8));   // 마지막 '한 장 정리' 길이: 서버가 줄 수에 맞춰 정한다 (3줄 4초 ~ 5줄 5초), 예전 초안은 2.8초
// 배경 음악 (tools/make_music.py 로 직접 만든 곡 → 저작권 걱정 없음). 글마다 p.music, 새 글은 마지막에 고른 곡(localStorage.music)
const MUSIC = [['', '없음'], ['lofi', '잔잔한 로파이'], ['acoustic', '경쾌한 기타'], ['beat', '신나는 비트'], ['piano', '따뜻한 피아노'], ['cafe', '카페 보사노바'], ['kids', '귀여운 우쿨렐레'], ['summer', '여름 트로피컬'], ['cinema', '감성 시네마틱']];   // 곡: tools/make_music.py (코드로 작곡, 저작권 없음)
// 한 번도 곡을 고르지 않은 글은 분야 기본곡 (사용자 결정 2026-12-20 "음악 없으면 기본곡": 사진 장면이 무음이라). '없음'을 직접 고르면 그대로 — 두 앱 Sound.defaultFor·Music.defaultFor 와 같게
const MUSIC_AREA = { 다이빙: 'summer', 골프: 'summer', '카페·디저트': 'cafe', '아기랑 맛집': 'kids', '아이랑 갈 곳': 'kids', 육아템: 'kids', '육아 일상': 'kids', 맛집: 'acoustic', 제품: 'beat', 뷰티: 'beat' };
const musicOf = p => p.music ?? localStorage.music ?? MUSIC_AREA[areaOf(p.info)] ?? 'lofi';
let reelUrlNow = '';
const reelUrl = f => { if (reelUrlNow) URL.revokeObjectURL(reelUrlNow); return reelUrlNow = URL.createObjectURL(f); };   // 확인 창을 다시 열 때 예전 주소를 풀어 메모리를 돌려준다
let musicEl = null;
function musicPlay(id, sec) {   // 미리 듣기·미리보기 재생 (스피커로)
  musicEl?.pause(); musicEl = null;
  if (!id) return;
  musicEl = new Audio(`/static/music/${id}.m4a`); musicEl.volume = 0.5; musicEl.loop = true; musicEl.play().catch(() => {});
  if (sec) { const me = musicEl; setTimeout(() => me === musicEl && musicPlay(''), sec * 1000); }
}
const hasCard = d => !!(d.card?.length || d.cardShare);   // 끝 카드: 줄이 있거나 보내기 권유가 있으면 (2026-12-20 회의: 줄이 없어도 권유는 남게)
const secs = d => Math.round(d.blocks.reduce((a, b) => a + (b.sec || 2), 0) + (hasCard(d) ? cardSec(d) : 0));

// ---------- 릴스 음성 (릴스음성_조사_V02, 2026-12-29 사용자 요청): 글마다 고른다. 처음엔 없음 ----------
// p.voice = { who, say:[장면별 읽을 문장], of:[그 문장을 쓴 장면 표시] } (기기 간 공유), p._voice = { f|m|me: { key, blob } } (이 기기에만)
const VOICE = [['', '없음'], ['f', '여성'], ['m', '남성'], ['me', '내 목소리']];
const voiceWho = p => p.voice?.who || '';
const voiceName = p => VOICE.find(([id]) => id === voiceWho(p))?.[1] || '없음';
const voiceSpots = d => [...d.blocks.map(b => ({ k: `${b.media}|${b.text || ''}`, sec: b.sec || 2, t: b.text || '' })),
  ...(hasCard(d) ? [{ k: `card|${d.cardHead || ''}`, sec: cardSec(d), t: d.cardHead || '가기 전에 저장해 두세요' }] : [])];
function sayOf(p) {   // 지금 장면에 맞는 읽을 문장. 초안을 고쳐 달라진 장면은 null (서버가 그 장면만 새로 쓴다)
  const old = (p.voice?.of || []).map((k, i) => [k, p.voice.say?.[i] ?? null]);
  return voiceSpots(p.draft).map(x => { const i = old.findIndex(([k]) => k === x.k); return i < 0 ? null : old.splice(i, 1)[0][1]; });
}
const voiceKey = (p, who = voiceWho(p)) => JSON.stringify([who, voiceSpots(p.draft).map(x => x.sec), who === 'me' ? p.draft.blocks.map(b => b.media) : sayOf(p)]);   // 녹음은 문장을 고쳐도 그대로, 장면 길이나 사진 순서가 바뀌면 다시
const voiceBlob = p => { const v = p._voice?.[voiceWho(p)]; return v && v.key === voiceKey(p) ? v.blob : null; };
const sayErr = msg => Object.assign(new Error(msg), { say: true });
let voiceBusy = null, voiceText = false, voiceEl = null;   // 음성을 만드는 중인 글 (voiceText = 문장만), 들어 보는 중인 소리
function voicePlay(blob, end) {
  if (voiceEl) { const el = voiceEl; voiceEl = null; el.pause(); URL.revokeObjectURL(el.src); el.done?.(); }
  if (blob) {
    const el = voiceEl = new Audio(URL.createObjectURL(blob)); el.done = end;
    el.onended = el.onerror = () => { if (voiceEl === el) voicePlay(null); };
    el.play().catch(() => { if (voiceEl === el) voicePlay(null); });
  }
  const b = $('#vc [data-act=voicePlay]'); if (b) b.innerHTML = playLabel();   // 들려 주는 동안은 [멈추기]
}
const playLabel = () => voiceEl ? `${ic('x')}멈추기` : `${ic('play')}들어 보기`;
async function voiceMake(p, who) {   // 읽을 문장(빈 것만 AI 가 씀) + 음성. who 가 ''이면 문장만
  if (voiceBusy) throw sayErr('음성을 만드는 중이에요 · 끝난 뒤 눌러 주세요');
  voiceBusy = p; voiceText = !who; if (cur === p) voiceDraw(p);
  try {
    const mark = () => JSON.stringify(voiceSpots(p.draft).map(x => [x.k, x.sec])), was = mark(), of = voiceSpots(p.draft).map(x => x.k), t0 = Date.now();
    const { job } = await api('/api/voice', { info: infoFor(p), draft: p.draft, who, say: sayOf(p) });
    let r;
    for (;;) {
      await sleep(1000);
      try { r = await api('/api/job/' + job); } catch (e) { if (e.status || Date.now() - t0 > 240e3) throw e; continue; }   // 잠깐 끊긴 것은 기다린다
      if (r.status === 'error') throw new Error(r.error);
      if (r.status !== 'run') break;
      if (Date.now() - t0 > 240e3) throw new Error('음성이 너무 늦어요. 잠시 뒤 다시 눌러 주세요');
    }
    if (![...posts, ...trash].includes(p)) throw new Error('글이 지워졌어요');   // 지운 글을 다시 저장하지 않는다
    if (!p.draft || mark() !== was) throw new Error('그사이 장면이 바뀌었어요. 다시 눌러 주세요');
    r = r.result;
    p.voice = { ...p.voice, say: r.say, of };
    if (r.audio) {
      const blob = await (await fetch('data:audio/mp4;base64,' + r.audio)).blob();
      p._voice = { ...p._voice, [who]: { key: voiceKey(p, who), blob } };
    }
    await save(p);
    if (r.limit) throw new Error('오늘 무료 음성을 다 썼어요 (오후 5시쯤 다시 채워져요). 지금은 [내 목소리]로 녹음하거나 [없음]을 골라 주세요');
    if (r.fail) throw new Error('AI 음성이 응답하지 않아요. 잠시 뒤 다시 눌러 주세요');
    if (r.long) toast('문장이 길어 끝까지 못 읽어요 · 조금 줄여 주세요', 8000);
  } catch (e) { throw e.say ? e : sayErr(e.message); }
  finally { voiceBusy = null; if (cur === p) voiceDraw(p); }
}
const sayMax = sec => Math.max(5, Math.floor(sec * 7.8)) * 1.35;   // 이보다 길면 장면 안에 다 못 읽는다 (서버 voice_max 와 같게)
function voiceActs(p) {
  const who = voiceWho(p), say = sayOf(p), made = voiceBlob(p), busy = voiceBusy === p;
  if (busy) return `<div class="flow"></div><p class="hint" role="status">${voiceText ? '읽을 문장을 쓰는 중이에요 · 보통 10초쯤' : '읽을 문장과 음성을 만드는 중이에요 · 보통 10~30초, 길면 3분'}</p>`;
  const play = made ? `<button class="btn small primary" data-act="voicePlay">${playLabel()}</button>` : '';
  const none = who === 'me' && !made && say.some(t => t === null);   // 읽을 문장을 먼저 보고 고친 뒤 녹음하게
  if (who === 'me') return `${play}${none ? '<button class="btn small primary" data-act="voiceMake">읽을 문장 만들기</button>' : ''}<button class="btn small ${made || none ? '' : 'primary'}" data-act="voiceRec">${p._voice?.me ? '다시 녹음' : '녹음하기'}</button>
    ${p._voice?.me && !made ? '<p class="hint">장면이 바뀌어서 다시 녹음해야 해요.</p>' : ''}`;
  return play || `<button class="btn small primary" data-act="voiceMake">${say.some(t => t !== null) ? '이 문장으로 음성 만들기' : '음성 만들기'}</button>
    ${p._voice?.[who] ? '<p class="hint">문장이나 장면이 바뀌었어요. 다시 만들면 바뀐 대로 읽어요.</p>' : ''}`;
}
function voicePanel(p) {
  const who = voiceWho(p), spots = voiceSpots(p.draft), say = sayOf(p), busy = voiceBusy === p;
  return `<span class="lbl">음성 (넣고 싶을 때만 고르세요)</span>
    <div class="vc-pick">${VOICE.map(([id, name]) => `<button class="btn small ${who === id ? 'primary' : ''}" aria-pressed="${who === id}" data-act="voice" data-v="${id}" ${busy ? 'disabled' : ''}>${name}</button>`).join('')}</div>
    ${!who ? '' : `${say.some(t => t !== null) ? `<p class="hint">읽을 문장이에요. 고칠 수 있고, 비우면 그 장면은 읽지 않아요.</p>
      <ol class="vc-say">${spots.map((x, i) => `<li><label for="say${i}">${x.k.startsWith('card|') ? '마지막 표' : `장면 ${i + 1}`} <span>${x.sec}초</span></label><div><textarea id="say${i}" rows="1" maxlength="120" data-say="${i}" ${busy ? 'disabled' : ''} placeholder="${say[i] === null ? '음성을 만들 때 새로 써 드려요' : '읽지 않음'}">${h(say[i] || '')}</textarea>${sayHint(say[i], x.sec)}</div></li>`).join('')}</ol>` :
      `<p class="hint">${who === 'me' ? '읽을 문장을 써 드려요. 바로 녹음하면 자막을 읽으면 돼요.' : '장면마다 읽을 문장을 쓰고 바로 들려 드려요. 문장은 고칠 수 있어요. 자막을 다 고친 뒤 마지막에 만드세요.'}</p>`}
    <div class="vc-acts" id="vcActs">${voiceActs(p)}</div>`}`;
}
const sayHint = (t, sec) => `<small>${(t || '').replace(/\s/g, '').length > sayMax(sec) ? `${sec}초 안에 읽기엔 길어요 · 조금 줄여 주세요` : ''}</small>`;
const voiceDraw = p => { const el = $('#vc'); if (el && cur === p) el.innerHTML = voicePanel(p); };
async function voicePick(p, who) {
  voicePlay(null); musicPlay('');
  p.voice = { ...p.voice, who }; await save(p); voiceDraw(p);
}
const voiceRun = (p, who) => voiceMake(p, who).then(() => cur === p && who && voicePlay(voiceBlob(p))).catch(e => toast(e.message, 8000));
// 말하는 구간과 소리 크기: 말할 때만 음악·현장음을 줄이고, 작게 녹음된 목소리는 키운다
function voiceTalk(buf) {
  const x = buf.getChannelData(0), w = Math.round(buf.sampleRate / 20), r = [];
  for (let i = 0; i + w <= x.length; i += w) { let e = 0; for (let j = i; j < i + w; j++) e += x[j] * x[j]; r.push(Math.sqrt(e / w)); }
  const cut = Math.max(.004, r.reduce((a, b) => Math.max(a, b), 0) * .12), on = r.filter(v => v > cut), seg = [];
  r.forEach((v, i) => { if (v <= cut) return; const t = i / 20, l = seg.at(-1); if (l && t - l[1] < .8) l[1] = t + .05; else seg.push([t, t + .05]); });
  return { seg, gain: on.length ? Math.min(8, Math.max(.5, .18 / Math.sqrt(on.reduce((a, b) => a + b * b, 0) / on.length))) : 1 };
}
function voiceDuck(g, seg, t0) {   // 말하는 동안 0.22배
  g.setValueAtTime(1, t0);
  for (const [a, b] of seg) { const s = t0 + Math.max(.01, a - .15); g.setValueAtTime(1, s); g.linearRampToValueAtTime(.22, s + .15); g.setValueAtTime(.22, t0 + b + .1); g.linearRampToValueAtTime(1, t0 + b + .4); }
}
// 내 목소리 녹음: 영상을 소리 없이 틀어 놓고 문장을 보며 처음부터 끝까지 한 번에 읽는다 (그대로 영상과 맞는다)
async function voiceRec(p) {
  if (!navigator.mediaDevices?.getUserMedia || !window.MediaRecorder) return toast('이 브라우저는 녹음을 못 해요. 크롬이나 사파리로 열어 주세요', 6000);
  if (reelMissing(p)) return toast(NO_SRC, 8000);
  voicePlay(null); musicPlay('');
  const d = $('#voice'), spots = voiceSpots(p.draft), lines = sayOf(p).map((t, i) => t ?? spots[i].t), key = voiceKey(p, 'me');
  let blob = null, run = 0, srcs = null, mic = null, rec = null, wake = null;
  const quit = () => { run++; reelRun++; if (rec?.state === 'recording') { rec.onstop = null; rec.stop(); } mic?.getTracks().forEach(t => t.stop()); mic = rec = null; };
  d.innerHTML = `<div class="band t-ig">내 목소리 녹음</div><div class="ig-body vc-rec">
    <canvas class="reel-cv" width="360" height="640" aria-label="릴스 화면"></canvas>
    <p class="vc-now"></p><p class="vc-next"></p><p class="hint" role="status"></p></div>
    <div class="dlg-foot"><button type="button" class="btn ghost">닫기</button><button type="button" class="btn" hidden>들어 보기</button><button type="button" class="btn" hidden>다시 녹음</button><button type="button" class="btn primary" autofocus>녹음 시작</button></div>`;
  const cv = $('canvas', d), now = $('.vc-now', d), next = $('.vc-next', d), msg = $('.hint', d), [shut, hear, again, go] = d.querySelectorAll('.dlg-foot button');
  const put = (el, t) => { if (el.textContent !== t) el.textContent = t; };
  const show = i => { put(now, lines[i] || '(쉬어 가요)'); put(next, i < lines.length - 1 ? `다음  ${lines[i + 1] || '(쉬어 가요)'}` : '마지막 문장이에요'); };
  const first = () => { show(0); if (srcs) reelFrame(cv.getContext('2d'), p.draft, 0, srcs[0], 0, 1); };
  const idle = text => { msg.className = 'hint'; msg.setAttribute('role', 'status'); first(); msg.textContent = text; go.textContent = '녹음 시작'; go.disabled = false; hear.hidden = again.hidden = true; blob = null; };
  const stop = () => { quit(); idle('녹음을 멈췄어요. 다시 시작할 수 있어요.'); };
  const leave = () => { if (rec) stop(); else if (!blob || confirm('이 녹음을 쓰지 않고 닫을까요?')) d.close(); };
  idle(`3초를 센 뒤 녹음이 시작돼요. 영상 아래 큰 글씨를 읽고, 글씨가 바뀌면 이어서 읽으세요. 약 ${secs(p.draft)}초예요.`);
  const start = async () => {
    voicePlay(null); quit(); const me = run;
    go.disabled = true; hear.hidden = again.hidden = true; blob = null; go.textContent = '준비하는 중'; msg.textContent = '마이크를 켜는 중이에요'; first();
    try { mic = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true } }); }
    catch (e) { return idle(e.name === 'NotFoundError' ? '마이크를 찾지 못했어요. 마이크를 연결하고 다시 눌러 주세요.' : '마이크가 막혀 있어요. 주소창 왼쪽 아이콘 → 마이크 → 허용으로 바꾼 뒤 다시 눌러 주세요.'); }
    if (me !== run) { mic.getTracks().forEach(t => t.stop()); return; }
    srcs ||= await reelSources(p); first(); msg.textContent = '곧 시작해요. 큰 글씨를 읽을 준비를 하세요.';
    for (let n = 3; n; n--) { if (me !== run) return; go.textContent = `${n}초 뒤 시작`; await sleep(1000); }
    if (me !== run) return;
    const parts = [], type = ['audio/mp4', 'audio/webm;codecs=opus', 'audio/webm'].find(t => MediaRecorder.isTypeSupported(t));
    const r = rec = new MediaRecorder(mic, type ? { mimeType: type, audioBitsPerSecond: 128e3 } : undefined);
    r.ondataavailable = e => e.data.size && parts.push(e.data);
    const began = new Promise(ok => { r.onstart = ok; }), stopped = new Promise(ok => { r.onstop = ok; });
    r.start(); await timeout(began, 2000).catch(() => {});
    if (me !== run) return;
    msg.removeAttribute('role'); msg.className = 'hint vc-live'; go.textContent = '멈추기'; go.disabled = false;   // 화면 읽기 소리가 녹음에 섞이지 않게 알림 끔
    const t0 = performance.now(), tick = setInterval(() => {
      let t = (performance.now() - t0) / 1000, i = 0; while (i < spots.length - 1 && t >= spots[i].sec) t -= spots[i++].sec;
      if (me !== run) return clearInterval(tick);
      show(i); put(msg, `녹음 중 · 장면 ${i + 1}/${spots.length}`);
    }, 100);
    const ok = await runReel(p, cv, srcs, undefined, true); clearInterval(tick);
    if (me !== run) return;
    r.stop(); await timeout(stopped, 5000).catch(() => {});
    const late = performance.now() - t0 > (voiceSpots(p.draft).reduce((a, x) => a + x.sec, 0) + 1.5) * 1000;   // 창이 가려져 영상이 멈췄으면 목소리와 어긋난다
    quit(); msg.className = 'hint'; msg.setAttribute('role', 'status');
    if (!ok || late || !parts.length) return idle('화면이 가려져서 멈췄어요. 이 창을 띄워 둔 채 다시 녹음해 주세요.');
    const got = new Blob(parts, { type: (type || r.mimeType || 'audio/webm').split(';')[0] });
    const quiet = await (async () => { const ac = reelAc ||= new AudioContext(); return !voiceTalk(await ac.decodeAudioData(await got.arrayBuffer())).seg.length; })().catch(() => true);
    if (quiet) return idle('목소리가 들리지 않았어요. 마이크를 확인하고 다시 녹음해 주세요.');
    blob = got; now.textContent = '녹음이 끝났어요'; next.textContent = ''; msg.textContent = '들어 보고 마음에 들면 [이 녹음 쓰기]를 누르세요.';
    go.textContent = '이 녹음 쓰기'; go.disabled = hear.hidden = again.hidden = false;
  };
  d.onclose = () => { quit(); wake?.release?.(); wake = 0; voicePlay(null); d.innerHTML = ''; if (cur === p) voiceDraw(p); };
  const hearing = () => { hear.textContent = voiceEl ? '멈추기' : '들어 보기'; };
  d.oncancel = e => { e.preventDefault(); leave(); };
  shut.onclick = leave; again.onclick = start; hear.onclick = () => { voicePlay(voiceEl ? null : blob, hearing); hearing(); };
  go.onclick = async () => {
    if (rec) return stop();
    if (!blob) return start();
    p._voice = { ...p._voice, me: { key, blob } }; await save(p); d.close(); toast('녹음을 넣었어요 · 영상을 만들면 함께 들어가요', 5000);
  };
  d.showModal();
  navigator.wakeLock?.request('screen').then(w => { if (wake === 0) w.release(); else wake = w; }).catch(() => {});   // 읽는 동안 폰 화면이 꺼지지 않게
  srcs = await reelSources(p).catch(() => null); if (srcs && d.open && !run) reelFrame(cv.getContext('2d'), p.draft, 0, srcs[0], 0, 1);
}
function reelPaper(p, d, media, side = null) {   // side: 넓은 화면이면 오른쪽 칸에 둘 고칠 것 목록 (미리보기도 오른쪽으로)
  queueMicrotask(() => { const c = $('#reelCv'); c && reelSources(p, 1).then(src => reelFrame(c.getContext('2d'), d, 0, src[0], 0, 1)); });
  const scenes = d.blocks.map((b, i) => {
    const on = sel === i, m = media[b.media - 1], kind = h(d.media[b.media - 1]?.kind || '');
    const fig = !m ? `<div class="gone">지워진 사진</div>` : !m.blob ? goneBox(m) : m.kind === '영상' ? `<video src="${urlOf(m)}" muted preload="metadata"></video>` : `<img src="${urlOf(m)}" alt="" loading="lazy">`;
    const tools = on ? `<div class="blk-tools">
      <button class="btn small" data-act="ask" data-q="장면 ${i + 1} 자막 더 짧게">자막 짧게</button>
      <button class="btn small" data-act="ask" data-q="장면 ${i + 1} 자막 다른 표현으로">다르게 쓰기</button>
      <button class="btn small" data-act="ask" data-q="장면 ${i + 1} 1초 더 길게">더 길게 보여 주기</button>
      ${m?.kind === '영상' ? `<span class="clip">시작 ${b.start || 0}초 <button class="btn small" data-act="clip" data-i="${i}" data-v="-1">−1초</button><button class="btn small" data-act="clip" data-i="${i}" data-v="1">+1초</button></span>` : ''}
      <button class="btn small" data-act="prefill" data-q="장면 ${i + 1} ">직접 말하기</button>
      <button class="btn small" data-act="cut" data-k="media" data-i="${i}">${ic('x')}이 장면 빼기</button></div>` : '';
    return `<div class="blk ${on ? 'sel' : ''}" data-act="blk" data-i="${i}" ${on ? '' : 'role="button" tabindex="0"'} aria-label="장면 ${i + 1} 고치기">
      <div class="scene"><figure>${fig}</figure><div><span class="lbl">장면 ${i + 1} · ${kind} ${h(b.media)} · ${h(b.sec || 2)}초${b.start ? ` · ${h(b.start)}초부터` : ''}${b.step ? ` · 번호 「${h(b.step)}」` : ''}${b.stop ? ' · 흑백 잠깐' : ''}${b.whole ? ' · 액자' : ''}</span><p class="sub">${h(b.text || '(자막 없음)').replace(/\[확인 필요[^\]]*\]/g, x => `<mark>${x}</mark>`)}</p></div></div>${tools}</div>`;
  }).join('');
  const stage = `<div class="reel-stage"><canvas id="reelCv" class="reel-cv" width="720" height="1280" aria-label="릴스 미리보기"></canvas>
      <div><p class="meta" style="margin:0 0 8px">세로 릴스 · ${d.blocks.length}장면 · 약 ${secs(d)}초${d.ad ? '<br>영상 왼쪽 위에 [광고] 표시가 계속 보여요' : ''}</p>
      <button class="btn" data-act="reelPlay">${ic('play')}미리보기 재생</button></div></div>`;
  return `${side !== null ? `<div class="col side">${side}<section class="sheet stage-card"><h2>릴스 미리보기</h2>${stage}</section></div><div class="col">` : ''}<article class="paper">
    ${side !== null ? '' : stage}
    <h1><small class="lbl">커버 문구</small>${h(d.title)}</h1>
    ${d.see?.length ? `<details class="caption" style="margin-bottom:14px"><summary class="lbl">AI 가 본 사진·영상 (자막이 사진과 어긋나면 여기를 보고 고쳐 달라고 하세요)</summary><ul style="margin:6px 0 0;padding-left:18px">${d.see.map(x => `<li>${h(x)}</li>`).join('')}</ul></details>` : ''}
    ${d.hooks?.length ? `<div class="caption" style="margin-bottom:14px"><span class="lbl">첫 장면 훅 고르기 (영상 첫 1~2초에 크게)</span><div style="display:flex;flex-wrap:wrap;gap:8px">${d.hooks.map(x => `<button class="btn small ${d.blocks[0]?.text === x ? 'primary' : ''}" data-act="hook" data-v="${h(x)}">${h(x)}</button>`).join('')}</div></div>` : ''}
    <div class="caption vc" id="vc" style="margin-bottom:14px">${voicePanel(p)}</div>
    <div class="caption" style="margin-bottom:14px"><span class="lbl">배경 음악 · 누르면 5초 미리 듣기</span><div style="display:flex;flex-wrap:wrap;gap:8px">${MUSIC.map(([id, name]) => `<button class="btn small ${musicOf(p) === id ? 'primary' : ''}" data-act="music" data-v="${id}">${name}</button>`).join('')}</div></div>
    <p class="meta">${d.revision ? `${h(d.revision)}번 고친 릴스` : d.auto ? `첫 초안 · 고칠 것 ${h(d.auto)}건 자동으로 고침` : '첫 초안'} · 장면을 누르면 그 장면만 고칠 수 있어요</p>
    ${scenes}
    ${d.notice.length ? `<div class="notice" style="margin-top:18px"><span class="cap">캡션 첫 줄에 들어가는 문구 ('더 보기' 전에 보여야 해요)</span>${d.notice.map(t => `<p>${h(t)}</p>`).join('')}</div>` : ''}
    ${d.pin || hasCard(d) ? `<div class="caption"><span class="lbl">영상에 들어가는 정보</span>${d.pin ? `📍 위치 칩 (둘째 장면): ${h(d.pin)}` : ''}${hasCard(d) ? `${d.pin ? '<br>' : ''}마지막 표 (${cardSec(d)}초): 「${h(d.cardHead || '가기 전에 저장해 두세요')}」${(d.card || []).map(([k, v]) => ` · ${h(k)} ${h(v)}`).join('')}${d.cardShare ? ` · 「${h(d.cardShare)}」` : ''}` : ''}${d.badge?.length ? `<br>가격 스티커 (첫 장면): ${h(d.badge.join(' '))}` : ''}${d.tease ? `<br>예고 (셋째 장면): ${h(d.tease)}` : ''}</div>` : ''}
    <div class="caption"><span class="lbl">캡션</span>${h(d.caption).replace(/\[확인 필요[^\]]*\]/g, x => `<mark>${x}</mark>`)}</div>
    ${d.account ? `<p class="extra">계정 태그: ${h(d.account)}</p>` : ''}
    ${d.link ? `<p class="extra">구매 링크: ${h(d.link)}</p>` : ''}
    ${d.place ? `<p class="extra">📍 위치: ${h(d.place)}</p>` : ''}
    <p class="tags">${h(d.hashtags.join(' '))} <small style="color:var(--ink-3)">(인스타는 5개까지)</small></p>
  </article>${side !== null ? '</div>' : ''}`;
}

// ---------- 릴스 영상 (브라우저에서 그려서 녹화, 서버·비용 없음) ----------
async function reelSources(p, only = 99) {   // only = 앞에서 몇 장면만 (초안 화면은 첫 장면만 그린다)
  const d = p.draft; let line = Promise.resolve();
  await reelFont(d);
  return Promise.all(d.blocks.slice(0, only).map(async b => {
    const m = p.media.find(x => x.id === d.media[b.media - 1]?.file);
    if (!m || (!m.blob && !m.thumb)) return null;
    const pic = blob => line = line.then(async () => { const s = await fitPic(await bitmap(blob).catch(() => null)); if (s) { s._aim = await aimFind(s, `${m.id}|${b.x}`, 0, b.x); s._tone = toneSee(s); } return s; });   // 사진은 한 장씩 푼다 (줄이기 전 원본이 한꺼번에 뜨면 폰 메모리가 모자란다)
    if (!m.blob) return pic(await (await fetch(m.thumb)).blob());   // 다른 기기에서만 있는 사진은 썸네일로
    if (m.kind === '사진') return pic(m.blob);
    const v = document.createElement('video'); v.muted = true; v.playsInline = true; v.preload = 'auto'; v.src = urlOf(m);
    await timeout(new Promise((ok, no) => { v.onloadeddata = ok; v.onerror = no; }), 10000).catch(() => {});
    const sec = b.sec || 2;
    v._at = clipStart(v, b, sec, m); v._aim = await aimFind(v, `${m.id}|${v._at}|${sec}|${b.x}`, sec, b.x);
    await seekTo(v, v._at); v._tone = toneSee(v, true);   // 녹화 전에 시작 지점에 미리 가 둔다 (장면이 바뀔 때 화면이 멈칫하지 않게)
    return v;
  }));
}
// 사진은 긴 변 2560 까지만 들고 있는다 (폰 사진 열 장을 원본으로 들면 메모리가 수백 MB). 원본이 몇 배였는지는 _full 에 남겨 다가가는 한도를 원본으로 잰다
async function fitPic(s) {
  const [w, h2] = dimOf(s), k = 2560 / Math.max(w, h2, 1); if (!s || k >= 1) return s;
  const o = await createImageBitmap(s, { resizeWidth: Math.round(w * k), resizeHeight: Math.round(h2 * k), resizeQuality: 'high' }).catch(() => null);
  if (!o) return s;
  o._full = Math.max(w, h2) / Math.max(o.width, o.height); s.close?.(); return o;
}
// 주인공 따라가기 (릴스_reel 점검 2026-12-20): 계산은 rules.js 의 aimCols·aimAt·aimPath, 여기서는 화면을 64칸으로 줄여 픽셀만 넘긴다
const AIM_DT = .2, aimMemo = new Map();
const clipStart = (v, b, sec, m) => Math.max(0, Math.min((b.start || 0) - (m?.cp ? m.vo || 0 : 0), (v.duration || 0) - sec));   // 받은 사본(cp)은 원본에서 vo 초 뒤부터라 그만큼 당김
const seekTo = (v, t) => Math.abs(v.currentTime - t) < .01 ? Promise.resolve() : timeout(new Promise(ok => { v.onseeked = ok; v.currentTime = t; }), 3000).catch(() => {});
const aimFrac = src => { const sw = src.videoWidth || src.width, sh = src.videoHeight || src.height; return sw && sh ? Math.min(1, 9 / 16 * sh / sw) : 1; };
function aimPx(src) {
  const sw = src.videoWidth || src.width, sh = src.videoHeight || src.height, w = 64, h = Math.max(8, Math.round(64 * sh / sw));
  const c = aimPx.cv ||= document.createElement('canvas'); c.width = w; c.height = h;
  const g = c.getContext('2d', { willReadFrequently: true }); g.drawImage(src, 0, 0, w, h);
  return [g.getImageData(0, 0, w, h).data, w, h];
}
const aimSee = (src, frac, near) => aimAt(aimCols(...aimPx(src)), frac, near);
const toneSee = (src, video) => { try { return toneOf(aimPx(src)[0], video); } catch { return null; } };   // 명암 펴기 값 (rules.js)
function toneOn(ctx, src, x = 0, y = 0, w = ctx.canvas.width, h = ctx.canvas.height) {   // 그린 장면 위에 두 번 덧칠해 (x - b) × g 를 만든다: color-burn = 어두운 쪽, color-dodge = 밝은 쪽 (ctx.filter 는 사파리에 없음)
  if (!src?._tone) return;
  const [b, g] = src._tone, c = 1 - b / 255, v = x => { const n = Math.round(x * 255); return `rgb(${n},${n},${n})`; };
  ctx.save();
  ctx.globalCompositeOperation = 'color-burn'; ctx.fillStyle = v(c); ctx.fillRect(x, y, w, h);
  ctx.globalCompositeOperation = 'color-dodge'; ctx.fillStyle = v(Math.max(0, 1 - 1 / (g * c))); ctx.fillRect(x, y, w, h);
  ctx.restore();
}
async function aimFind(src, key, sec, near) {   // 사진: 위치 하나, 영상: 0.2초마다 위치 목록 (같은 장면은 다시 계산 안 함). near = AI 가 본 주인공 가로 위치
  if (aimMemo.has(key)) return aimMemo.get(key);
  const frac = aimFrac(src); let r = null;
  if (frac < .95) try {
    if (!(src instanceof HTMLVideoElement)) r = aimSee(src, frac, near);
    else { const xs = []; for (let t = 0; t <= sec + .01; t += AIM_DT) { await seekTo(src, src._at + t); xs.push(aimSee(src, frac, near)); } r = aimPath(xs); }
  } catch { r = null; }   // 못 읽으면 예전처럼 가운데
  aimMemo.set(key, r); return r;
}
const aimNow = v => { const xs = v._aim, f = Math.max(0, (v.currentTime - v._at) / AIM_DT), j = Math.min(xs.length - 1, Math.floor(f)); return xs[j] + ((xs[j + 1] ?? xs[j]) - xs[j]) * Math.min(1, f - j); };

// 화면 모양 V03 (2026-12-30 사용자가 준 서울닭갈비 릴스 참고, 릴스고도화안_V03): 검은고딕 큰 자막 + 라임 강조, 두 덩어리 자막, 액자, 순서 번호, 흑백 '잠깐', 한 장 정리
const LIME = '#C8FF3D', RED = '#E0392B', HOT = '#FF5A45', INK = '#0B0D12';
const REEL_CAP = `"Black Han Sans",${'"Pretendard Variable",Pretendard,"Apple SD Gothic Neo","Malgun Gothic",sans-serif'}`;
const REEL_FONT = '"Pretendard Variable",Pretendard,"Apple SD Gothic Neo","Malgun Gothic",sans-serif';   // 광고 표시·바닥글
// 글꼴은 글자 묶음별로 나눠 받는데 캔버스는 기다려 주지 않는다 → 이 릴스의 글자를 먼저 받아 둔다. 못 받으면 기기 글꼴로
const reelFont = d => { const t = JSON.stringify(d) + '광고 가기 전에 저장해 두고 확인하세요 한 장 정리 0123456789'; return timeout(Promise.all([document.fonts.load(`400 30px ${REEL_CAP}`, t), document.fonts.load(`900 30px ${REEL_FONT}`, t)]), 5000).catch(() => {}); };
const dimOf = src => [src?.videoWidth || src?.width || 0, src?.videoHeight || src?.height || 0];
function wideOf(src) {   // 가로·정사각(세로 3:4 보다 넓으면)이면 true, 가로 2.2배 넘는 파노라마는 'pano' → 액자
  const [sw, sh] = dimOf(src);
  return !!(sw && sh) && (sw / sh > 2.2 ? 'pano' : sw / sh > .8);
}
const framed = (b, src) => !!src && (wideOf(src) === 'pano' || !!b?.whole && !src.videoWidth);   // 전체가 보여야 하는 장면(메뉴판·간판)은 액자에
function blurBg(ctx, src, dark) {   // 흐린 배경: 아주 작게 줄였다 늘린다 (ctx.filter 는 사파리에 없음)
  const W = ctx.canvas.width, H = ctx.canvas.height, [sw, sh] = dimOf(src), c = blurBg.a ||= document.createElement('canvas'), e = blurBg.b ||= document.createElement('canvas');
  if (blurBg.of !== src) {   // 장면마다 한 번만: 영상 위아래 띠가 움직이면 눈이 그쪽으로 간다
    blurBg.of = src; c.width = 18; c.height = 32; e.width = 72; e.height = 128;
    const s = Math.max(18 / sw, 32 / sh) * 1.1, g = e.getContext('2d'); g.imageSmoothingQuality = 'high';
    c.getContext('2d').drawImage(src, (18 - sw * s) / 2, (32 - sh * s) / 2, sw * s, sh * s);
    [[0, 0], [-3, 0], [3, 0], [0, -3], [0, 3], [-2, -2], [2, 2], [-2, 2], [2, -2]].forEach(([x, y], n) => { g.globalAlpha = 1 / (n + 1); g.drawImage(c, x - 4, y - 4, 80, 136); });   // 조금씩 밀어 겹쳐 네모 자국을 없앤다
  }
  ctx.drawImage(e, -W * .02, -H * .02, W * 1.04, H * 1.04);
  ctx.fillStyle = `rgba(11,13,18,${dark})`; ctx.fillRect(0, 0, W, H);
}
// 전체를 먼저 보여 주고 다가간다 (사용자 2026-12-30 '너무 확대돼서 별로, 큰 화면 보여 줬다가 확대'). at = 다가가기 시작하는 때(둘째 덩어리 자막과 함께), 0.35초
// 가로·정사각은 흐린 배경 위에 전체 → 화면을 채우는 쪽으로 (원본 화소를 1.3배 넘게 늘리지 않고, 처음의 2.2배까지만 = 흐려지지 않게). 세로는 꽉 찬 화면에서 12% 만
// 화면의 85% 넘게 찰 만큼 다가갈 수 있으면 끝까지 채운다(4:3). 짧은 세로 장면은 내내 6% 만 느리게
function reelPic(ctx, src, t, sec, at, short) {
  const W = ctx.canvas.width, H = ctx.canvas.height, [sw, sh] = dimOf(src), cover = Math.max(W / sw, H / sh), fit = Math.min(W / sw, H / sh), wide = wideOf(src);
  const lim = 1.3 * W / 1080 * (src._full || 1), cap = fit * 2.2 >= cover * .85 ? cover : fit * 2.2, calm = !wide && short;
  const z = Math.min(cap, lim), from = wide ? fit : cover, to = wide ? Math.max(fit, z >= cover * .88 ? cover : z) : calm ? cover : cover * 1.12;
  const e = 1 - (1 - Math.min(1, Math.max(0, (t - at) / .35))) ** 3, s = (from + (to - from) * e) * (1 + (calm ? .06 : .03) * t / sec), dw = sw * s, dh = sh * s;
  const aim = src._aim == null ? .5 : typeof src._aim === 'number' ? src._aim : aimNow(src), cx = wide ? .5 + (aim - .5) * e : aim;   // 주인공(사람·음식) 쪽으로
  if (dh < H - 1) blurBg(ctx, src, .45);
  const x = Math.min(0, Math.max(W - dw, W / 2 - cx * dw)), y = dh < H ? Math.min(H * (.39 + .11 * e) - dh / 2, H - dh) : (H - dh) / 2;   // 전체를 보여 줄 때는 조금 위로 (아래 자막이 음식을 덜 가리게)
  ctx.drawImage(src, x, y, dw, dh);
  toneOn(ctx, src, x, y, dw, dh);   // 글자를 얹기 전에
}
function reelBox(ctx, src, i, t, sec) {   // 액자: 전체가 보이게 넣고 흰 테두리·살짝 기울임. 돌려주는 값 = 액자 아랫변
  const W = ctx.canvas.width, H = ctx.canvas.height, u = W / 360, [sw, sh] = dimOf(src);
  blurBg(ctx, src, .62);
  const s = Math.min((W - 28 * u) / sw, H * .31 / sh), w = sw * s, h = sh * s, z = (.985 + .03 * t / sec) * (.94 + .06 * Math.min(1, t / .16));
  ctx.save(); ctx.translate(W / 2, H * .385); ctx.rotate((i % 2 ? 1 : -1) * .022); ctx.scale(z, z);
  ctx.shadowColor = 'rgba(0,0,0,.55)'; ctx.shadowBlur = 14 * u; ctx.shadowOffsetY = 5 * u;
  ctx.fillStyle = '#fff'; ctx.beginPath(); ctx.roundRect(-w / 2 - 3 * u, -h / 2 - 3 * u, w + 6 * u, h + 6 * u, 9 * u); ctx.fill();
  ctx.shadowColor = 'transparent'; ctx.beginPath(); ctx.roundRect(-w / 2, -h / 2, w, h, 7 * u); ctx.clip();
  ctx.drawImage(src, -w / 2, -h / 2, w, h); ctx.restore();
  return H * .385 + h / 2;
}
function reelFrame(ctx, d, i, src, t, sec) {
  const W = ctx.canvas.width, H = ctx.canvas.height, u = W / 360;
  ctx.imageSmoothingQuality = 'high';   // 기본값 low 는 큰 사진·4K 영상을 줄일 때 계단·반짝임 (2026-12-20 화질 회의)
  ctx.fillStyle = '#111'; ctx.fillRect(0, 0, W, H);
  if (i === d.blocks.length) return reelCard(ctx, d, src, t);   // 마지막 '한 장 정리'
  const b = d.blocks[i] || {}, box = framed(b, src);
  // 자막은 두 덩어리로 차례로 뜬다. 앞 덩어리 시간은 글자 수만큼 (35~60%, 0.7초 이상)
  const txt = b.text || (i ? '' : d.title || ''), parts = i ? beatsOf(txt, sec, b.hi) : [txt], long = z => z.replace(/ /g, '').length;
  const cut = Math.max(.7, sec * Math.min(.6, Math.max(.35, long(parts[0]) / (long(txt) || 1)))), n = parts.length > 1 && t >= cut ? 1 : 0;
  let low = 0;
  if (src) { if (box) low = reelBox(ctx, src, i, t, sec); else reelPic(ctx, src, t, sec, parts.length > 1 ? cut : Math.max(.6, sec * .4), parts.length < 2 && sec <= 1.6); }
  if (b.stop) {   // '잠깐!' 장면: 흑백 + 어둡게
    ctx.save(); ctx.globalCompositeOperation = 'saturation'; ctx.fillStyle = '#808080'; ctx.fillRect(0, 0, W, H); ctx.restore();
    ctx.fillStyle = 'rgba(11,13,18,.5)'; ctx.fillRect(0, 0, W, H);
  }
  if (i && t < .1) {   // 장면이 바뀌는 순간 위아래로 휙 지나가는 느낌 (0.1초): 세로를 40줄로 줄였다 늘려 덮는다. 같은 그림을 밀어 겹치면 그물무늬가 남았다 (릴스회의_V05)
    const k = 1 - t / .1, c = reelFrame.cv ||= document.createElement('canvas'), g = c.getContext('2d');
    c.width = 270; c.height = 40; g.imageSmoothingQuality = 'high'; g.drawImage(ctx.canvas, 0, 0, 270, 40);
    ctx.save(); ctx.globalAlpha = .8 * k; ctx.drawImage(c, 0, 0, W, H);
    ctx.globalCompositeOperation = 'screen'; ctx.globalAlpha = .6 * k; ctx.drawImage(c, 0, 0, W, H); ctx.restore();
  }
  // 인스타가 위 14%·아래 35%를 버튼·글로 가리므로 글자는 그 사이에 둔다: 첫 장면 훅은 위(사진의 주인공을 안 가리게), 나머지는 아래 60%
  const stop = b.stop && !n, y = stop ? H * .46 : i || box ? Math.min(H * .62, Math.max(H * .6, low ? low + 42 * u : 0)) : H * (d.ad ? .285 : .25);
  const top = txt ? caption(ctx, parts[n], b.hi, y, stop && parts.length > 1 ? 76 : i ? 50 : 46, i ? (n ? t - cut : t) : 9,
    b.stop ? [stop ? HOT : '#fff', HOT] : [n && !parts.some(z => hiParts(z, b.hi).some(x => x[1])) ? LIME : '#fff', LIME], box ? 30 : 38) : y;   // 뒤 덩어리는 답이라, 앞뒤 어디에도 색 낱말이 없으면 통째로 라임
  if (!i && d.badge?.length === 2 && !box) priceTag(ctx, d.badge, u, d.ad);
  if (b.step) stepChip(ctx, d.blocks.slice(0, i + 1).filter(x => x.step).length, b.step, u, t);
  if (i === 1 && d.pin && !(box && b.step)) chip(ctx, d.pin, box ? H * .165 : top - 22 * u, u, INK, '#fff', Math.min(1, t / .2));
  if (i === 2 && d.tease && !b.stop && !(box && b.step)) chip(ctx, d.tease, box ? H * .165 : top - 22 * u, u, LIME, INK, Math.min(1, Math.max(0, t - .3) / .2));
  adMark(ctx, d, u);
}
// 9자가 넘는 자막은 띄어쓰기에서 두 덩어리로 나눠 차례로 (말소리와 박자가 맞고, 글자를 크게 쓸 수 있다). 8~9자는 색 낱말이 뒤에 있을 때만 (답이 뒤에 있어야 나눌 맛이 난다). '잠깐!' 은 따로
function beatsOf(txt, sec, hi) {   // 색 낱말이 뒤에 있으면 그 앞에서 끊는다: '태백에만 있는' → '물닭갈비'
  const w = txt.split(' ').filter(Boolean), len = a => a.join('').length;
  const at = hi ? w.findIndex(x => x.startsWith(hi.split(' ')[0])) : -1;
  if (sec < 1.5 || w.length < 2 || w[0] !== '잠깐!' && len(w) <= (at > 0 ? 7 : 9)) return [txt];
  let k = 1;
  if (w[0] !== '잠깐!') { if (at > 0 && len(w.slice(0, at)) <= 9) k = at; else for (let j = 2; j < w.length; j++) if (Math.abs(len(w.slice(0, j)) - len(w.slice(j))) < Math.abs(len(w.slice(0, k)) - len(w.slice(k)))) k = j; }
  if (k > 1 && w[k - 1] === '각') k--;   // '각 3,000원'은 붙여서
  return [w.slice(0, k).join(' '), w.slice(k).join(' ')];
}
const hiParts = (l, hi) => { const at = hi ? l.indexOf(hi) : -1; return at < 0 ? (hi ? [[l, false]] : numParts(l)) : [[l.slice(0, at), false], [hi, true], [l.slice(at + hi.length), false]].filter(x => x[0]); };
const SIDE = (ctx, y, u) => y > ctx.canvas.height * .45 ? 44 * u : 0;   // 오른쪽 버튼 줄 폭 (R-03)
function caption(ctx, txt, hi, y, big, t, [base, mark], least = 38) {   // 자막: 검은 테두리를 두른 큰 글씨가 톡 튀어나온다. 한 줄에 안 들어가면 줄이고, 그래도 길면 두 줄. 돌려주는 값 = 실제로 놓인 자막의 윗변
  const u = ctx.canvas.width / 360, max = ctx.canvas.width - SIDE(ctx, y, u) - 48 * u, wide = z => ctx.measureText(z).width;
  ctx.save(); ctx.textAlign = 'left'; ctx.textBaseline = 'middle'; ctx.lineJoin = 'round';
  let size = big * u, lines = [txt];
  const font = () => { ctx.font = `400 ${size}px ${REEL_CAP}`; }, floor = (big > 40 ? least : 31) * u;
  font();
  while (wide(txt) > max && size > floor) { size -= u; font(); }
  if (wide(txt) > max) {
    size = big * u; font();
    const w = txt.split(' '), cut = w.slice(1).map((_, k) => [w.slice(0, k + 1).join(' '), w.slice(k + 1).join(' ')]).sort((a, b) => Math.max(...a.map(wide)) - Math.max(...b.map(wide)))[0];
    if (cut) { while (Math.max(...cut.map(wide)) > max && size > 26 * u) { size -= u; font(); } lines = cut; }
    if (Math.max(...lines.map(wide)) > max) { size = 28 * u; font(); lines = wrapText(ctx, txt, max); }
  }
  const W = Math.max(...lines.map(wide)) > 268 * u ? ctx.canvas.width - SIDE(ctx, y, u) : ctx.canvas.width;   // 오른쪽 버튼 줄에 닿을 만큼 길 때만 왼쪽으로
  y = big > 45 && lines.length < 2 ? y : Math.min(y, ctx.canvas.height * .64 - lines.length * size * .61);   // 아래 35%는 인스타 글이 가린다
  const lh = size * 1.22, k = Math.min(1, t / .16), z = .8 + .2 * k + .07 * Math.sin(Math.PI * k);
  ctx.translate(W / 2, y); ctx.scale(z, z); ctx.globalAlpha = Math.min(1, .75 + k);
  for (const pass of [0, 1]) lines.forEach((l, j) => {   // 테두리를 먼저 다 그려야 옆 글자를 덮지 않는다
    const yy = (j - (lines.length - 1) / 2) * lh; let x = -wide(l) / 2;
    if (!pass) { ctx.shadowColor = 'rgba(0,0,0,.5)'; ctx.shadowOffsetY = 3 * u; ctx.shadowBlur = 3 * u; ctx.lineWidth = size * .24; ctx.strokeStyle = INK; ctx.strokeText(l, x, yy); ctx.shadowColor = 'transparent'; return; }
    for (const [part, on] of hiParts(l, hi)) { ctx.fillStyle = on ? mark : base; ctx.fillText(part, x, yy); x += wide(part); }
  });
  ctx.restore();
  return y - lines.length * lh / 2;
}
function chip(ctx, txt, y, u, bg, fg, a = 1, icon) {   // 알약 칩 한 줄. icon: save(책갈피)·send(종이비행기)
  const W = ctx.canvas.width, ic = icon ? 24 * u : 0;
  ctx.save(); ctx.globalAlpha = Math.min(1, a); ctx.textAlign = 'left'; ctx.textBaseline = 'middle';
  let fs = icon ? 19 : 15; const font = () => { ctx.font = `400 ${fs * u}px ${REEL_CAP}`; return ctx.measureText(txt).width + ic; };
  let tw = font(); while (tw > 262 * u && fs > 12) { fs--; tw = font(); }
  const h = (icon ? 34 : 28) * u, w = tw + (icon ? 32 : 24) * u, z = .85 + .15 * Math.min(1, a) + .06 * Math.sin(Math.PI * Math.min(1, a));
  ctx.translate(icon ? 176 * u : W / 2, y); ctx.scale(z, z);   // 끝 카드의 알약은 흰 표 한가운데 (표 26~326u)
  ctx.shadowColor = 'rgba(0,0,0,.35)'; ctx.shadowBlur = 6 * u; ctx.shadowOffsetY = 2 * u;
  ctx.fillStyle = bg; ctx.beginPath(); ctx.roundRect(-w / 2, -h / 2, w, h, h / 2); ctx.fill(); ctx.shadowColor = 'transparent';
  ctx.fillStyle = fg; const x = -tw / 2;
  if (icon) {
    const p = icon === 'save' ? [[1, -9], [14, -9], [14, 9], [7.5, 3.5], [1, 9]] : [[0, -4], [17, -9], [10, 9], [6.5, 1.5]];
    ctx.beginPath(); p.forEach(([a, b], j) => ctx[j ? 'lineTo' : 'moveTo'](x + a * u, b * u)); ctx.fill();
  }
  ctx.fillText(txt, x + ic, u); ctx.restore();
}
function stepChip(ctx, n, name, u, t) {   // 위 가운데 ① 채소
  const y = ctx.canvas.height * .185, a = Math.min(1, t / .2);
  ctx.save(); ctx.globalAlpha = a; ctx.textBaseline = 'middle'; ctx.font = `400 ${17 * u}px ${REEL_CAP}`;
  const tw = ctx.measureText(name).width, w = tw + 52 * u, x = (ctx.canvas.width - w) / 2;
  ctx.fillStyle = INK; ctx.beginPath(); ctx.roundRect(x, y - 16 * u, w, 32 * u, 16 * u); ctx.fill();
  ctx.fillStyle = LIME; ctx.beginPath(); ctx.arc(x + 17 * u, y, 12 * u, 0, 7); ctx.fill();
  ctx.fillStyle = INK; ctx.textAlign = 'center'; ctx.fillText(n, x + 17 * u, y + u);
  ctx.fillStyle = '#fff'; ctx.textAlign = 'left'; ctx.fillText(name, x + 36 * u, y + u); ctx.restore();
}
function priceTag(ctx, [small, big], u, ad) {   // 첫 장면 가격 스티커: 톱니 원
  ctx.save(); ctx.translate(288 * u, (ad ? 300 : 288) * u); ctx.rotate(-.12);   // 광고 글은 훅이 아래로 내려와 있어 조금 더 아래에
  ctx.fillStyle = RED; ctx.shadowColor = 'rgba(0,0,0,.4)'; ctx.shadowBlur = 8 * u; ctx.shadowOffsetY = 3 * u;
  ctx.beginPath(); for (let k = 0; k < 40; k++) { const r = (k % 2 ? 47 : 53) * u, a = k * Math.PI / 20; ctx[k ? 'lineTo' : 'moveTo'](Math.cos(a) * r, Math.sin(a) * r); } ctx.fill();
  ctx.shadowColor = 'transparent'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
  ctx.fillStyle = '#fff'; ctx.font = `400 ${15 * u}px ${REEL_CAP}`; ctx.fillText(small, 0, -15 * u, 78 * u);
  ctx.fillStyle = LIME; ctx.font = `400 ${24 * u}px ${REEL_CAP}`; ctx.font = `400 ${24 * u * Math.min(1, 76 * u / ctx.measureText(big).width)}px ${REEL_CAP}`; ctx.fillText(big, 0, 9 * u); ctx.restore();
}
function adMark(ctx, d, u) {
  if (!d.ad) return;   // 공정위: 동영상은 처음과 끝, 중간에도 반복 표시 → 마지막 카드까지 처음부터 끝까지 계속 보이게
  ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
  ctx.font = `800 ${13 * u}px ${REEL_FONT}`; ctx.fillStyle = '#fff'; ctx.beginPath(); ctx.roundRect(14 * u, 93 * u, 44 * u, 24 * u, 5 * u); ctx.fill();
  ctx.fillStyle = '#111'; ctx.fillText('광고', 36 * u, 105.5 * u);
}
// 마지막 '한 장 정리': 흰 표(검은 머리 + [이름표, 값] 줄 + 방문 기준·계정) 아래에 저장 권유 → 보내기 권유가 차례로. 줄이 없으면 권유만
function reelCard(ctx, d, src, t) {
  const W = ctx.canvas.width, H = ctx.canvas.height, u = W / 360, rows = (d.card || []).slice(0, 6), k = Math.min(1, t / .22), sec = cardSec(d);
  if (src) blurBg(ctx, src, .42);
  const head = d.cardHead || (d.ad ? '저장해 두고 확인하세요' : '가기 전에 저장해 두세요'), turn = d.cardShare ? sec * .55 : 99;
  let bottom = H * .44;
  if (!rows.length) caption(ctx, d.cardName || d.title || '', '', H * .34, 34, t, ['#fff', LIME]);
  else {
    const x = 26 * u, w = W - 60 * u, top = 122 * u, hh = 46 * u, foot = d.cardFoot ? 20 * u : 8 * u, vx = x + 70 * u, vw = w - 82 * u, big = (rows.length < 4 ? 21 : rows.length < 5 ? 19 : 17) * u;   // 줄이 적으면 크게
    ctx.save(); ctx.textBaseline = 'middle';
    const vals = rows.map(([, v]) => {   // 값은 두 줄까지. 가격(각 3,000원)은 갈라지지 않게 띄어쓰기에서 나눈다
      ctx.font = `400 ${big}px ${REEL_CAP}`; if (ctx.measureText(v).width <= vw) return [v];
      const q = v.split(' '); let j = q.length - 1; while (j > 1 && ctx.measureText(q.slice(0, j).join(' ')).width > vw) j--; if (j > 1 && q[j - 1] === '각') j--;
      return q.length > 1 ? [q.slice(0, j).join(' '), q.slice(j).join(' ')] : [v];
    });
    const units = vals.reduce((a, v) => a + (v.length > 1 ? 1.55 : 1), 0), rh = Math.min(big * 2.18, (H * .585 - top - hh - foot - 8 * u) / units), fs = Math.min(big, rh * .5), h = hh + 8 * u + units * rh + foot;
    bottom = top + h;
    ctx.globalAlpha = k; ctx.translate(0, (1 - k) * 26 * u);
    ctx.fillStyle = 'rgba(0,0,0,.45)'; ctx.beginPath(); ctx.roundRect(x + 4 * u, top + 5 * u, w, h, 16 * u); ctx.fill();
    ctx.fillStyle = '#fff'; ctx.beginPath(); ctx.roundRect(x, top, w, h, 16 * u); ctx.fill();
    ctx.fillStyle = INK; ctx.beginPath(); ctx.roundRect(x, top, w, hh, [16 * u, 16 * u, 0, 0]); ctx.fill();
    ctx.textAlign = 'center'; const name = d.cardName || d.title || '';
    ctx.fillStyle = '#fff'; ctx.font = `400 ${14 * u}px ${REEL_CAP}`; ctx.fillText(name, x + w / 2, top + 14 * u, w - 30 * u);
    ctx.fillStyle = LIME; ctx.font = `400 ${21 * u}px ${REEL_CAP}`; ctx.fillText('한 장 정리', x + w / 2, top + 32 * u);
    let y = top + hh + 4 * u;
    rows.forEach(([n, v], j) => {
      const h1 = rh * (vals[j].length > 1 ? 1.55 : 1), m = y + h1 / 2, care = /^(주의|휴무|브레이크)/.test(n), a = Math.min(1, Math.max(0, (t - .18 - .13 * j) / .18));   // 한 줄씩 왼쪽에서 (멈춘 그림처럼 보이지 않게)
      ctx.save(); ctx.globalAlpha = k * a; ctx.translate(-10 * u * (1 - a) ** 2, 0);
      ctx.fillStyle = care ? RED : LIME; ctx.beginPath(); ctx.roundRect(x + 11 * u, m - fs * .75, 50 * u, fs * 1.5, 6 * u); ctx.fill();
      ctx.textAlign = 'center'; ctx.fillStyle = care ? '#fff' : INK; ctx.font = `400 ${fs * .82}px ${REEL_CAP}`; ctx.font = `400 ${fs * .82 * Math.min(1, 44 * u / ctx.measureText(n).width)}px ${REEL_CAP}`; ctx.fillText(n, x + 36 * u, m + u * .6);
      ctx.textAlign = 'left'; ctx.font = `400 ${fs}px ${REEL_CAP}`; ctx.fillStyle = care || j === rows.findIndex(r => /\d\s?[만천]?\s?원/.test(r[1])) ? RED : INK   // 대표 가격 = 첫 가격 줄;
      vals[j].forEach((l, q) => ctx.fillText(l, vx, m + (q - (vals[j].length - 1) / 2) * fs * 1.22 + u * .6, vw)); ctx.restore();
      y += h1;
      if (j < rows.length - 1) { ctx.fillStyle = 'rgba(0,0,0,.12)'; ctx.fillRect(x + 11 * u, y, w - 22 * u, Math.max(1, u * .7)); }
    });
    if (d.cardFoot) { ctx.textAlign = 'center'; ctx.fillStyle = '#666B73'; ctx.font = `600 ${10.5 * u}px ${REEL_FONT}`; ctx.fillText(d.cardFoot, x + w / 2, top + h - 11 * u, w - 24 * u); }
    ctx.restore();
  }
  const y = Math.min(bottom + 24 * u, H * .62);
  if (t >= turn) chip(ctx, d.cardShare, y, u, RED, '#fff', (t - turn) / .2, 'send');
  else if (t > .3 + .13 * rows.length) chip(ctx, head, y, u, LIME, INK, (t - .3 - .13 * rows.length) / .2, 'save');
  adMark(ctx, d, u);
}
// 효과음 (tools/make_sfx.py 로 직접 만든 소리): 음악이나 음성을 고른 릴스에만, 장면이 바뀌는 순간에
const fxOf = (d, i) => !i ? '' : i === d.blocks.length ? 'ding' : d.blocks[i].stop ? 'thud' : d.blocks[i].step ? 'pop' : 'whoosh';
async function reelFx(ac, d, out) {
  if (!ac) return () => {};
  const names = [...new Set(d.blocks.concat(hasCard(d) ? [{}] : []).map((_, i) => fxOf(d, i)).filter(Boolean))], buf = {};
  await Promise.all(names.map(async n => { try { buf[n] = await ac.decodeAudioData(await (await fetch(`/static/sfx/${n}.m4a`)).arrayBuffer()); } catch { /* 효과음이 없어도 영상은 만든다 */ } }));
  const g = ac.createGain(); g.gain.value = .5; g.connect(out);
  return i => { const b = buf[fxOf(d, i)]; if (b) { const s = ac.createBufferSource(); s.buffer = b; s.connect(g); s.start(); } };
}

let reelRun = 0;
// 창이 가려지거나 다른 탭으로 가면 브라우저가 그리기를 멈춘다 (릴스_reel: 녹화만 계속돼 같은 화면이 38초 찍힘).
// 미리보기는 멈춘 시간을 장면 시계에서 빼서 그 자리부터 이어 그린다. 녹화는 처음부터 다시 (recordReel 의 hide).
const reelHold = { stalls: 0, off: false, hid: false };
// 시계는 영상 전체에 하나(run): 장면마다 새로 재면 컷이 바뀔 때마다 한 프레임씩 밀려 열 번째 컷에서 말과 화면이 0.17초 어긋났다 (릴스회의_V05)
function reelScene(me, draw, sec, run) {
  let last = 0;
  return new Promise(done => {
    const step = () => {
      if (me !== reelRun) return done();
      const now = performance.now();
      if (last && now - last > 400) { if (!reelHold.off && now - last > 1000) reelHold.stalls++; if (!run.live) run.ms += now - last - 1000 / 30; }
      reelHold.off = false; last = now;
      const t = (now - run.t0 - run.ms) / 1000 - run.at;
      draw(Math.max(0, Math.min(t, sec)));
      if (t < sec) requestAnimationFrame(step); else { run.at += sec; done(); }
    };
    step();
  });
}
// hit(i) = 그 장면의 효과음. live = 녹화·녹음: 소리가 계속 가므로 멈칫해도 시계를 멈추지 않는다 (그 장면만 짧아지고 다음 컷부터 다시 맞는다)
async function runReel(p, cv, pre, hit = () => {}, live = false) {
  const d = p.draft, ctx = cv.getContext('2d'), srcs = pre || await reelSources(p), me = ++reelRun, run = { t0: performance.now(), ms: 0, at: 0, live };
  for (const [i, b] of d.blocks.entries()) {
    const src = srcs[i], sec = b.sec || 2, vid = src instanceof HTMLVideoElement;
    const was = performance.now();
    if (vid) { await seekTo(src, src._at ?? clipStart(src, b, sec)); await src.play().catch(() => { src.muted = true; return src.play(); }).catch(() => {}); }   // 소리 있는 재생을 막는 아이폰은 소리만 끄고 움직이게 · 장면마다 고른 시작 지점부터 (R-03)
    if (me !== reelRun) { if (vid) src.pause(); return false; }
    const wait = performance.now() - was; if (wait > 400) { if (!live) run.ms += wait; if (wait > 1000) reelHold.stalls++; }   // 영상이 늦게 준비되면 그만큼 시계를 멈춘다 (안 그러면 다음 장면이 잘린다)
    hit(i); await reelScene(me, t => reelFrame(ctx, d, i, src, t, sec), sec, run);
    if (vid) src.pause();
    if (me !== reelRun) return false;
  }
  if (hasCard(d)) {   // 마지막 정보 카드 (마지막 장면 사진 위)
    const src = srcs[srcs.length - 1];
    hit(d.blocks.length); await reelScene(me, t => reelFrame(ctx, d, d.blocks.length, src, t, cardSec(d)), cardSec(d), run);
    if (me !== reelRun) return false;
  }
  return true;
}
// 다른 기기에서 고른 사진·영상은 이 기기에 작은 미리보기만 있어 크게 늘리면 깨지고 영상은 멈춘다 → 릴스를 만들지 않고 안내 (두 앱 NO_SRC 와 같게)
const NO_SRC = '이 릴스의 영상·사진 원본이 이 기기에 없어요 (다른 기기에서 고른 것). 원본이 있는 기기에서 만들거나, 정보 탭에서 이 기기의 사진·영상으로 다시 골라 주세요';
const reelMissing = p => (p.draft?.blocks || []).some(b => { const m = p.media.find(x => x.id === p.draft.media[b.media - 1]?.file); return m && !m.blob; });
function heal(p, all = [...posts, ...trash]) {   // 받은 글에 없는 원본을 같은 사진 id 를 가진 이 기기의 다른 글([인스타 글 하나 더] 등)에서 같이 쓴다. 바뀌면 true
  if (!(p.media || []).some(m => !m.blob)) return false;
  const have = new Map(); for (const q of all) if (q !== p && q.id !== p.id) for (const m of q.media || []) if (m.blob) have.set(m.id, m);
  let n = 0; for (const m of p.media) if (!m.blob && have.has(m.id)) { const s = have.get(m.id); m.blob = s.blob; if (s.cp) { m.cp = true; m.cpo = s.cpo; } n++; }   // 받은 영상 사본(cp)이면 표시도 같이
  return n > 0;
}
const reelErr = (err, alt) => err.say ? err.message : err.message === 'busy' ? '다른 릴스 영상을 만드는 중이에요 · 끝난 뒤 눌러 주세요' : err.message === 'nosrc' ? NO_SRC : err.message === 'fetching' ? '다른 기기에서 올린 영상을 받는 중이에요. 잠시 뒤 다시 눌러 주세요' : err.message === 'nosupport' ? alt : '영상 만들기가 멈췄어요. 화면을 켜 둔 채 다시 눌러 주세요';
let reelAc = null;   // 녹화용 소리 장치 하나를 계속 씀 (아이폰은 여러 개를 못 엶)
async function recordReel(p, cv, tries = 0) {
  if (reelMissing(p)) throw new Error(p.media.some(m => !m.blob && m.vr && !m.gone) ? 'fetching' : 'nosrc');   // 다른 기기 영상 사본을 아직 받는 중
  if (!window.MediaRecorder || !cv.captureStream) throw new Error('nosupport');
  Object.assign(reelHold, { stalls: 0, hid: false });
  // 소리 장치는 버튼을 누른 순간 바로 켠다: 사진을 불러온 뒤에 켜면 아이폰이 막는다
  let ac = null;
  if (window.AudioContext && (musicOf(p) || voiceWho(p) || p.media.some(m => m.kind === '영상'))) { ac = reelAc ||= new AudioContext(); ac.resume().catch(() => {}); }
  // PC 는 인스타 권장 1080×1920. 폰은 넉넉한 폰(메모리 4GB·코어 6개 이상)만 첫 시도를 1080, 멈칫해서 다시 만들 땐 720 (2026-12-20 화질 회의, 예전 점검보고 5번)
  const phone = matchMedia('(pointer: coarse)').matches, strong = navigator.deviceMemory >= 4 && navigator.hardwareConcurrency >= 6;
  const hd = !phone || strong && tries === 0;
  cv.width = hd ? 1080 : 720; cv.height = hd ? 1920 : 1280;
  const srcs = await reelSources(p);   // 먼저 다 불러 둔다: 녹화를 먼저 켜면 첫 0.x초가 검게 찍혀 표지가 검어진다 (B-01)
  const stream = cv.captureStream(30), vids = srcs.filter(x => x instanceof HTMLVideoElement), music = musicOf(p);
  let bed = null;
  if (ac && ac.state !== 'running') await timeout(ac.resume(), 1500).catch(() => {});
  if (ac && ac.state !== 'running') ac = null;   // 소리가 막힌 채 녹화하면 빈 영상이 될 수 있어 소리 없이 만든다
  const said = voiceWho(p) ? voiceBlob(p) : null;
  if (voiceWho(p) && !(ac && said)) throw sayErr('소리 장치가 막혀서 음성을 못 넣었어요 · 한 번 더 눌러 주세요');
  let talk = null, bus = null, hit;
  if (ac) {   // 현장음 (R-02) + 배경 음악 + 음성. 녹화 선으로만 보내 스피커로는 안 나감
    const end = ac.createMediaStreamDestination(), dst = new DynamicsCompressorNode(ac, { threshold: -6, knee: 4, ratio: 20, attack: .002, release: .12 }), trim = new GainNode(ac, { gain: .72 }); dst.connect(trim).connect(end);   // 말+음악+효과음이 겹칠 때 소리가 찌그러지지 않게 누른다 (릴스회의_V05 4차)
    bus = ac.createGain(); bus.connect(dst);   // bus = 음악·현장음 (말할 때 함께 작아짐)
    for (const v of vids) { v.muted = false; ac.createMediaElementSource(v).connect(bus); }
    if (music || said) hit = await reelFx(ac, p.draft, dst);
    if (said) {
      const buf = await ac.decodeAudioData(await said.arrayBuffer()).catch(() => { throw sayErr('음성 파일을 열지 못했어요 · 음성을 다시 만들어 주세요'); });
      const t = voiceTalk(buf), g = ac.createGain(); g.gain.value = t.gain;
      talk = ac.createBufferSource(); talk.buffer = buf; talk.seg = t.seg; talk.connect(g).connect(dst);
    }
    if (music) try {
      const buf = await ac.decodeAudioData(await (await fetch(`/static/music/${music}.m4a`)).arrayBuffer());
      const g = ac.createGain(), len = secs(p.draft), vol = vids.length ? 0.25 : 0.8;   // 현장음이 있으면 그 아래로 작게
      bed = ac.createBufferSource(); bed.buffer = buf; bed.loop = true; bed.connect(g).connect(said && vids.length ? dst : bus);   // 영상+음성이면 음악은 작게(0.25) 끝까지 깔고 현장음만 줄인다 (함께 줄이면 음악이 안 들리고 말 사이가 비었다)
      g.gain.setValueAtTime(0, ac.currentTime); bed.g = g; bed.vol = vol; bed.len = len;
    } catch { bed = null; }   // 음악을 못 불러와도 영상은 만든다
    end.stream.getAudioTracks().forEach(t => stream.addTrack(t));
  }
  const kinds = ac ? ['video/mp4;codecs=avc1.640028,mp4a.40.2', 'video/mp4;codecs=avc1,mp4a.40.2', 'video/webm;codecs=vp9,opus', 'video/webm'] : ['video/mp4;codecs=avc1.640028', 'video/mp4;codecs=avc1', 'video/mp4', 'video/webm;codecs=vp9', 'video/webm'];
  // avc1.640028 = H.264 High: 같은 용량에서 더 또렷함 (예전엔 크롬이 가장 단순한 Baseline 으로 녹화했음, 2026-12-28)
  const type = kinds.find(t => MediaRecorder.isTypeSupported(t));
  if (!type) throw new Error('nosupport');
  const rec = new MediaRecorder(stream, { mimeType: type, videoBitsPerSecond: hd ? (phone ? 10e6 : 16e6) : 6e6 }), parts = [];
  rec.ondataavailable = e => e.data.size && parts.push(e.data);
  const stopped = new Promise(ok => { rec.onstop = ok; });
  reelFrame(cv.getContext('2d'), p.draft, 0, srcs[0], 0, p.draft.blocks[0]?.sec || 2);
  const poster = cv.toDataURL('image/jpeg', .7);   // 아이폰은 재생 전 미리보기가 검게 보여서 첫 장면 그림을 따로 둔다 (가상 아이폰 시험 2026-12-23)
  rec.start(250);
  if (bed) { const t = ac.currentTime, g = bed.g.gain; g.setValueAtTime(0, t); g.linearRampToValueAtTime(bed.vol, t + 0.2); g.setValueAtTime(bed.vol, t + Math.max(0.3, bed.len - 1.2)); g.linearRampToValueAtTime(0, t + bed.len); bed.start(); }
  if (talk) { voiceDuck(bus.gain, talk.seg, ac.currentTime); talk.start(); }
  // 창이 가려지면 브라우저가 그리기를 멈추는데 녹화는 그 시간을 그대로 남긴다(쉬기를 눌러도 크롬은 빈 시간이 남음, 2026-12-20 시험).
  // 그래서 이번 녹화는 버리고, 창이 다시 보이면 처음부터 새로 만든다. 1초 넘게 멈칫한 적이 있어도 한 번 더.
  const hide = () => { if (document.hidden) { reelHold.off = reelHold.hid = true; reelRun++; } };
  document.addEventListener('visibilitychange', hide);
  const ok = await runReel(p, cv, srcs, hit, true).finally(() => document.removeEventListener('visibilitychange', hide));
  rec.stop(); await timeout(stopped, 30000).catch(() => {});   // 끝났다는 신호가 안 오는 기기도 받은 만큼으로 만든다. 바쁜 PC 는 압축이 밀려 10초로는 뒷부분이 잘렸다 (2026-12-30)
  bed?.stop(); talk?.stop();
  srcs.forEach(v => v instanceof HTMLVideoElement && v.pause());
  if (reelHold.hid || reelHold.stalls) {
    if (tries >= 2) { if (reelHold.hid) { ac?.suspend(); throw new Error('stopped'); } }   // 세 번째에도 멈칫하면(느린 PC) 그대로 쓴다
    else {
      if (document.hidden) await new Promise(ok => document.addEventListener('visibilitychange', function back() { if (!document.hidden) { document.removeEventListener('visibilitychange', back); ok(); } }));
      toast('만드는 중에 창이 가려져서 처음부터 다시 만들어요 · 다 될 때까지 이 창을 띄워 두세요', 8000);
      return recordReel(p, cv, tries + 1);
    }
  }
  ac?.suspend();
  if (!ok || !parts.length) throw new Error('stopped');
  const ext = type.includes('mp4') ? 'mp4' : 'webm';
  return Object.assign(new File([new Blob(parts, { type: type.split(';')[0] })], `${fileStem(p)}_릴스.${ext}`, { type: type.split(';')[0] }), { poster });
}
// 저장 파일 이름: 글 제목 + 게시글 순서 번호 (어느 발행물 것인지 알아보게, 두 앱 Rules.fileStem 과 같게)
const fileStem = p => (p.draft?.title || p.info.대상 || '').replace(/[\\/:*?"<>|\x00-\x1f]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 40).replace(/^\.+/, '').trim() || '먹놀키';
async function saveFiles(files) {
  if (ios && navigator.canShare?.({ files })) {
    // 사파리는 버튼을 누른 직후에만 저장 창을 띄워 준다. 영상을 만드는 20~40초 사이에 그 시간이 지나므로 다시 한 번 누르게 한다 (2026-12-23)
    try { return await navigator.share({ files }); } catch (e) { if (e.name !== 'NotAllowedError') throw e; }
    return tapSave(files);
  }
  return download(files);
}
function tapSave(files) {   // 저장 창을 닫기만 하면 AbortError (저장됨으로 표시하지 않음)
  const d = $('#save'), vid = files.length === 1 && files[0].type.startsWith('video/'), url = vid ? URL.createObjectURL(files[0]) : '';
  d.innerHTML = `<div class="band t-ig">${vid ? '영상을 다 만들었어요' : `사진 ${files.length}개 준비가 끝났어요`}</div><div class="ig-body">
    ${vid ? `<video src="${url}" poster="${files[0].poster || ''}" controls playsinline></video>` : ''}
    <p>아래 버튼을 누르고, 열리는 창에서 <b>[${vid ? '비디오 저장' : files.length > 1 ? `${files.length}개의 이미지 저장` : '이미지 저장'}]</b>을 고르면 <b>사진 앱</b>에 저장돼요.</p></div>
    <div class="dlg-foot"><button type="button" class="btn ghost">닫기</button><button type="button" class="btn primary" autofocus>${ic('down')}${vid ? '영상' : '사진'} 저장</button></div>`;
  $('#toast').classList.remove('on');
  return new Promise((ok, no) => {
    d.onclose = () => { if (url) URL.revokeObjectURL(url); d.innerHTML = ''; no(new DOMException('', 'AbortError')); };
    $('.btn.ghost', d).onclick = () => d.close();
    $('.btn.primary', d).onclick = async () => {
      try { await navigator.share({ files }); }
      catch (e) { if (e.name === 'AbortError' || e.name === 'InvalidStateError') return; await download(files); }   // 창만 닫았으면 다시 누를 수 있게 둔다. 공유가 아예 안 되면 내려받기로
      ok(); d.close();
    };
    d.showModal();
  });
}
async function download(files) {
  for (const f of files) {
    const a = document.createElement('a'); a.href = URL.createObjectURL(f); a.download = f.name; a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000); await sleep(350);
  }
}


function dock(p) {
  if (p.job) return `<div class="busy"><b><span>${JOB[p.job.kind]}</span><span data-since="${p.job.at}">${mmss((Date.now() - p.job.at) / 1000)}</span></b><div class="flow"></div>
    <span class="msg">${p.job.kind === 'guide' ? '보통 5~20초' : '보통 20~40초'} 걸려요. 다른 글을 봐도 계속 진행돼요.</span></div>`;
  if (tab === 'draft') return `
    ${(p.warns || []).length ? '' : `<div class="quick">${(p.draft?.kind === 'reels' ? QUICK_REELS : QUICK).map(q => `<button class="btn" data-act="ask" data-q="${q}">${q}</button>`).join('')}</div>`}
    <form class="ask" id="askForm"><button type="button" class="btn ghost undo" data-act="undo" ${p.prevDraft ? '' : 'disabled'}>${p.undone ? '다시 앞으로' : '되돌리기'}</button>
      <input id="askIn" enterkeyhint="send" placeholder="고칠 점을 말해 주세요" aria-label="고칠 점">
      <button class="btn primary" aria-label="보내기">${ic('send')}</button></form>`;
  if (!p.media.length) return `<button class="btn primary wide" data-act="pick">${ic('image')}사진·영상 고르기</button>`;
  if (!feeling(p)) return `<button class="btn primary wide" data-act="feel">느낀 점 체크하기</button>`;
  const need = needPhotos(p);
  const warn = need ? `<p class="dock-need">가이드 기준보다 사진이 ${need}장 적어요 <button class="btn small" data-act="pick">사진 더 고르기</button></p>` : '';
  const few = !isReels(p) && answers(p).length < 3 ? `<p class="dock-need" style="color:var(--ink-2)">질문에 ${3 - answers(p).length}개 더 답하면 글이 길고 생생해져요 <button class="btn small" data-act="qa">질문에 답하기</button></p>` : '';
  if (!p.draft) return `${warn}${few}<button class="btn primary wide" data-act="draft">${both(p) ? '블로그 + 릴스 초안 만들기' : isReels(p) ? '릴스 초안 만들기' : '초안 만들기'}</button>`;
  return `${warn}<div class="row"><button class="btn ghost" data-act="redraft">처음부터 다시 쓰기</button><button class="btn primary" data-act="tab" data-v="draft">초안 보기</button></div>`;
}
function refreshDock() {   // 입력 중에는 화면 전체를 다시 그리지 않고 진행 표시·아래 버튼만 바꾼다 (커서 유지)
  if (!cur) return;
  $('#dock').innerHTML = dock(cur);
  $('.post-head .track').outerHTML = track(cur);
  $('#note').innerHTML = trackNote(cur);
}

// 지어낸 경험이 남은 글: 막지는 않고(실제로 겪은 일일 수 있어서) 따로 강하게 알린다 (평가 V03 토론 T3)
const madeNote = p => { const m = (p.warns || []).map(s => s.match(/^'([^']+)' 은 작성자가 말하지 않은/)).find(Boolean);
  return m ? `'${h(m[1])}'은 내가 말하지 않은 내용이에요 — 겪은 일이 아니면 빼 주세요.` : ''; };
function shipDialog(p) {
  if (p !== cur) return;   // 기다리는 사이 다른 글로 옮겼으면 그 글의 창에 이 글을 그리지 않는다 (평가 V05 P0-1)
  if (p.draft.kind === 'reels') return shipReels(p);
  const used = usedMedia(p.draft).map(mm => p.media.find(x => x.id === mm.file));
  const hard = (p.warns || []).filter(s => /표시 문구|쿠팡 링크|'제공받은 것'/.test(s));
  const w = (p.warns || []).length, vids = used.some(m => m?.kind === '영상');
  const rule = (p.info.금지사항 || '').trim();
  $('#ship').innerHTML = `<form method="dialog">
    <div class="band t-${TC[p.info.유형] || 'exp'}">네이버에 올리기</div>
    ${hard.length ? `<p class="dlg-warn">${h(hard[0].replace(/\s*—.*$/, ''))}. 대가를 받은 글이면 표시 문구가 꼭 있어야 해요.</p>` :
      w ? `<p class="dlg-warn">고칠 것 ${w}건이 남아 있어요. ${madeNote(p) || '그대로 옮겨도 되지만 먼저 고치는 걸 권해요.'}</p>` : ''}
    ${rule ? `<p class="dlg-warn" style="color:var(--ink)">가이드 금지 사항: ${h(rule)}</p>` : ''}
    <ol class="ship">
      <li class="${p.savedPhotos ? 'did' : ''}"><b>사진 ${used.length}개 저장</b>
        <p>파일 이름은 '글 제목_01, 02…'(글 순서)예요.</p>
        <div class="strip">${used.map((m, k) => `<figure><span>${pad(k + 1)}</span>${m?.thumb ? `<img src="${m.thumb}" alt="">` : ''}</figure>`).join('')}</div>
        <div class="acts"><button type="button" class="btn ${p.savedPhotos ? '' : 'primary'}" data-act="savePhotos" ${used.length ? '' : 'disabled'}>${ic('down')}사진 저장</button></div>
        <details><summary>자세히</summary><p>위치정보는 지워져요${vids ? ' (영상은 남을 수 있어요)' : ''}. ${ios ? '공유 창에서 [이미지 저장]을 고르세요.' : touch ? '갤러리의 다운로드(Download) 앨범에 들어가요.' : '여러 파일 다운로드를 물으면 [허용]을 누르세요.'}</p></details></li>
      <li class="${p.titleCopied ? 'did' : ''}"><b>제목 복사하고 네이버 열기</b>
        <p class="title">${h(p.draft.title)}</p>
        <p>네이버 제목 칸에 붙여넣어요. 카테고리: <b>${h(categoryOf(p.info))}</b></p>
        <div class="acts"><a class="btn ${p.savedPhotos && !p.titleCopied ? 'primary' : ''}" data-act="copyTitle" href="https://blog.naver.com/GoBlogWrite.naver" target="_blank" rel="noopener">${ic('out')}제목 복사 + 네이버 열기</a></div></li>
      <li class="${p.copiedText ? 'did' : ''}"><b>본문 붙여넣기</b>
        <p>${touch ? '<b>폰은 [한 조각씩 붙이기]</b>: 사진 넣기 → 문단 붙여넣기를 차례대로 해요.' : '<b>[본문 전체 복사]</b> 뒤 [사진 03] 자리마다 그 번호 사진을 넣어요.'}</p>
        <div class="acts"><button type="button" class="btn ${touch ? 'wide' : ''} ${p.titleCopied && !p.copiedText && touch ? 'primary' : ''}" data-act="piece">${ic('copy')}한 조각씩 붙이기${p.piece ? ` (${p.piece + 1}/${pieces(p.draft).length}부터)` : ''}</button>
          <button type="button" class="btn ${touch ? '' : 'wide'} ${p.titleCopied && !p.copiedText && !touch ? 'primary' : ''}" data-act="copyText">${ic('copy')}${p.copiedText ? '본문 다시 복사' : '본문 전체 복사'}</button></div>
        <details><summary>자세히</summary><p>맨 앞 [협찬]·쿠팡 문구는 지우지 마세요. 첫 사진이 목록에 보이는 대표 사진이 돼요.${p.draft.blocks.some(b => b.cap) ? ' <b>▲ 줄</b>은 사진 설명이에요. 사진을 누르면 나오는 설명 칸에 넣어도 돼요.' : ''}${p.draft.blocks.some(b => b.text.startsWith('[장소 넣기')) ? ' 글 끝 <b>[장소 넣기]</b> 줄은 네이버 위쪽 [장소] 버튼으로 지도 카드를 넣은 뒤 지우세요.' : p.draft.map ? ' 지도 카드도 넣으려면 네이버 위쪽 <b>[장소]</b> 버튼 → 가게 이름 검색 → [추가].' : ''}</p></details></li>
      ${attachLi(p)}
      <li class="${p.url ? 'did' : ''}"><b>${p.url ? '발행 완료' : '글 주소 넣기'}</b>
        <p>발행한 뒤 글 주소를 복사해 와요.${GUIDE.has(p.info.유형) ? ' 체험단 사이트에 낼 주소로 보관돼요.' : ''}</p>
        <div class="url"><input id="urlIn" inputmode="url" placeholder="https://blog.naver.com/…" value="${h(p.url)}" aria-label="발행한 글 주소">
          <button type="button" class="btn small" data-act="${p.url ? 'copyUrl' : 'pasteUrl'}">${p.url ? '주소 복사' : '붙여넣기'}</button></div>
        <div class="acts"><button type="button" class="btn small" data-act="saveUrl">주소 저장</button>${submitBtn(p)}</div>
        ${submitBtn(p) ? `<p class="hint">${h(p.info.플랫폼)}에서 로그인 → 내 캠페인(마이페이지) → 리뷰 등록 칸에 붙여넣으세요.</p>` : ''}${statsBox(p)}</li>
    </ol>
    <div class="dlg-foot"><button type="button" class="btn" data-act="twin">${twinLabel(p)}</button><button class="btn ghost" value="close">닫기</button></div></form>`;
}
function attachLi(p) {   // B-04: 가이드가 꼭 넣으라고 한 첨부를 넣었는지 체크 (가이드에 있을 때만)
  const a = attachList(p.info), on = p.attached || [];
  if (!a.length) return '';
  return `<li class="${a.every(x => on.includes(x)) ? 'did' : ''}"><b>가이드 필수 첨부 확인</b><p>체험단 가이드가 꼭 넣으라고 한 것이에요. 넣었으면 체크하세요.${a.includes('지도') ? ' 지도는 네이버 위쪽 <b>[장소]</b> 버튼으로 넣어요.' : ''}</p>
    <div class="attach">${a.map(x => `<label class="ig-ok"><input type="checkbox" data-act="attach" data-v="${h(x)}" ${on.includes(x) ? 'checked' : ''}>${h(x)} 넣었어요</label>`).join('')}</div></li>`;
}
function statsBox(p) {   // G-01 성과 기록: 발행한 글에 조회수 (릴스는 인스타 성과 불러오기, R-04). 체험단은 업체 결과 보고 문구 (G-03)
  if (!p.url) return '';
  const reel = p.draft?.kind === 'reels', s = p.stats || {};
  return `<div class="stats"><label for="viewsIn">조회수<input id="viewsIn" inputmode="numeric" value="${h(s.views ?? '')}" placeholder="${reel ? '인스타 인사이트' : '블로그 앱 [통계]'}"></label>
      <button type="button" class="btn small" data-act="saveViews">저장</button>
      ${igTok && igHas(p) ? `<button type="button" class="btn small" data-act="igStats">인스타 성과 불러오기</button>` : ''}
      ${GUIDE.has(p.info.유형) ? `<button type="button" class="btn small" data-act="copyReport">${ic('copy')}업체 결과 보고 문구</button>` : ''}</div>
    ${reel && p.url && p.draft.notice?.length && p.info.유형 !== '쿠팡' ? `<label class="ig-ok"><input type="checkbox" data-act="labelOk" ${p.labelOk || p.after?.label ? 'checked' : ''}>인스타 앱에서 유료 파트너십 레이블을 켰어요 (릴스 [⋯] → 수정)</label>` : ''}
    ${s.reach !== undefined ? `<p class="hint">도달 ${h(s.reach ?? '-')} · 저장 ${h(s.saved ?? '-')} · 보내기 ${h(s.shares ?? '-')}${s.watch ? ` · 평균 시청 ${h(s.watch)}초` : ''} (${kst(s.at)} 기준)</p>` : ''}
    <p class="hint">발행 7일 뒤 ${igTok && igHas(p) ? '[인스타 성과 불러오기]를 한 번 더 누르면' : '조회수를 적어 두면'} [성과 보기]가 잘 되는 분야를 알려 줘요.</p>`;
}
// 성과를 불러올 수 있는 글: 앱이 올렸거나(igPosted), 직접 올리고 링크를 넣은 릴스 (2026-12-28 사용자 요청)
const igHas = p => !!p.url && (!!p.igPosted || (p.draft?.kind === 'reels' && INSTA_URL.test(p.url)));
const igCode = u => (/instagram\.com\/(?!share\/)(?:[\w.]+\/)?(?:p|reels?|tv)\/([\w-]{5,40})/.exec(u || '') || [])[1] || '';   // 링크의 게시물 글자 (서버 ig_code 와 같게)
async function igFetch(list) {   // 성과를 20개씩 불러와 글에 적는다. 링크만 있는 글은 서버가 번호를 찾아 준다 → {n: 불러온 수, err: 못 불러온 까닭}
  let n = 0, err = '';
  for (let i = 0; i < list.length; i += 20) {
    const part = list.slice(i, i + 20);
    const r = await api('/api/ig/insights', { token: igTok, ids: part.filter(x => x.igPosted).map(x => x.igPosted), urls: part.filter(x => !x.igPosted).map(x => x.url) });
    for (const x of part) {
      const id = x.igPosted || r.found?.[x.url], s = id && r.insights[id];
      if (!s) { err ||= `@${localStorage.igUser} 계정에서 이 게시물을 못 찾았어요. 릴스의 [⋯] → [링크 복사]로 가져온 주소인지 확인해 주세요`; continue; }
      x.igPosted = id;
      if (s.error) err = s.error + ' (토큰을 만들 때 인사이트 권한도 체크해야 해요)';
      else { n++; x.stats = { ...(x.stats || {}), views: s.views ?? x.stats?.views, reach: s.reach, saved: s.saved, shares: s.shares, watch: s.ig_reels_avg_watch_time ? Math.round(s.ig_reels_avg_watch_time / 100) / 10 : undefined, at: Date.now() }; }
      await save(x);
    }
  }
  return { n, err };
}

// 올리기·확인·저장 창은 '지금 보는 글'의 것. 글을 옮기면 닫아, 창에 보이는 글과 버튼이 하는 일이 갈리지 않게 (평가 V05 P0-1)
let igReady = null;   // 올리기 전 확인 창이 보여 준 것 { p, video, form }. [인스타에 올리기]는 이것만 보낸다
function closeDlgs() { igReady = null; voicePlay(null); for (const id of ['#voice', '#save', '#ig', '#ship']) if ($(id).open) $(id).close(); }
const twinLabel = p => p.draft.kind === 'reels' ? '같은 사진으로 블로그 글도 만들기' : '같은 사진으로 인스타 릴스도 만들기';
function twin(p) {   // 사진·정보를 그대로 가져와 다른 채널 글을 하나 더 만든다 (사진을 다시 고르지 않게)
  const r = newPost();
  r.media = [...p.media];   // 목록은 따로: 한 글에서 사진을 빼도 짝 글에는 남게
  r.info = { ...structuredClone(p.info), 채널: p.draft.kind === 'reels' ? '블로그' : '인스타' };
  save(r); $('#ship').close(); tab = 'info'; open(r);
  toast(`${r.info.채널 === '인스타' ? '인스타 릴스' : '블로그 글'}용 새 글을 만들었어요 · 아래 [${r.info.채널 === '인스타' ? '릴스 초안' : '초안'} 만들기]를 누르세요`, 5000);
}
function shipReels(p) {
  const d = p.draft, w = (p.warns || []).length, rule = (p.info.금지사항 || '').trim();
  const hard = (p.warns || []).filter(s => /표시 문구|쿠팡 링크|'제공받은 것'/.test(s));
  const paid = d.notice.length && p.info.유형 !== '쿠팡';
  $('#ship').innerHTML = `<form method="dialog">
    <div class="band t-ig">인스타에 올리기</div>
    ${hard.length ? `<p class="dlg-warn">${h(hard[0].replace(/\s*—.*$/, ''))}. 대가를 받은 글이면 표시 문구가 꼭 있어야 해요.</p>` :
      w ? `<p class="dlg-warn">고칠 것 ${w}건이 남아 있어요. ${madeNote(p) || '그대로 옮겨도 되지만 먼저 고치는 걸 권해요.'}</p>` : ''}
    ${rule ? `<p class="dlg-warn" style="color:var(--ink)">가이드 금지 사항: ${h(rule)}</p>` : ''}
    <ol class="ship">
      <li class="${p.savedPhotos ? 'did' : ''}"><b>릴스 영상 만들기 (약 ${secs(d)}초)</b>
        <p>자막${d.ad ? '과 [광고] 표시를' : '을'} 넣은 세로 영상을 저장해요. ${voiceWho(p) ? `음성(${voiceName(p)})도 함께 들어가요. ` : ''}<b>영상 길이만큼 걸리니 화면을 켜 두세요.</b></p>
        <canvas id="reelRec" class="reel-cv small" width="720" height="1280" aria-label="릴스 만드는 화면"></canvas>
        <div class="acts"><button type="button" class="btn ${p.savedPhotos ? '' : 'primary'}" data-act="reelSave">${ic('down')}${reelReady(p) ? '영상 저장' : '영상 만들어 저장'}</button>
          ${reelReady(p) ? '<button type="button" class="btn" data-act="reelSave" data-v="new">다시 만들기</button>' : ''}
          <button type="button" class="btn" data-act="savePhotos">사진만 저장</button></div>
        <details><summary>자세히</summary><p>음악은 인스타에서 넣어요. 인스타 편집기에서 직접 만들고 싶으면 [사진만 저장] — 이름은 '글 제목_01, 02…'(장면 순서)예요.</p></details></li>
      <li class="${p.copiedText ? 'did' : ''}"><b>캡션 복사</b>
        ${d.notice?.length ? '<p>맨 앞 [광고] 줄은 지우지 마세요.</p>' : ''}
        <div class="acts"><button type="button" class="btn wide ${p.savedPhotos && !p.copiedText ? 'primary' : ''}" data-act="copyText">${ic('copy')}${p.copiedText ? '캡션 다시 복사' : '캡션 복사'}</button></div></li>
      <li class="${p.url ? 'did' : ''}"><b>인스타에 바로 올리기</b>
        <p>${igTok ? `<b>@${h(localStorage.igUser)}</b> 계정에 영상과 캡션을 한 번에 올려요. 올리기 전에 영상·캡션을 한 번 더 보여 드려요.` : '인스타를 한 번 연결해 두면 확인 뒤 버튼 한 번으로 올라가요.'}</p>
        <div class="acts">${igTok ? `<button type="button" class="btn ${p.url ? '' : 'primary'}" data-act="igReview">${ic('play')}확인하고 바로 올리기</button>` : `<button type="button" class="btn" data-act="igSetup">인스타 연결</button>`}</div>
        <p class="hint">음악을 넣으려면 아래 [인스타에서 직접 올리기]로 (올린 뒤에는 못 넣어요).</p></li>
      <li><b>또는 인스타에서 직접 올리기</b>
        <details><summary>순서 보기</summary><div class="mini"><p>아래 [인스타 열기] → 아래쪽 <b>[+]</b> → <b>릴스</b> → 저장한 영상 고르기</p>
          <p>음악 넣기 (원하면) → <b>다음</b></p>
          <p>커버 수정에서 <b>첫 장면</b>(커버 문구가 보이는 장면) 고르기</p>
          <p>캡션 칸에 <b>붙여넣기</b></p>
          ${d.account ? `<p><b>사람 태그</b>에 ${h(d.account)} 넣기</p>` : ''}
          ${d.place ? `<p><b>위치 추가</b>에서 가게 이름 검색</p>` : ''}
          ${paid ? `<p><b>고급 설정 → 유료 파트너십 레이블 추가</b> 켜기 (업체 계정이 있으면 함께 고르기)</p>` : ''}
          ${d.link ? `<p>캡션 링크는 눌러지지 않아요. 쿠팡 링크는 <b>프로필 링크</b>나 스토리 링크 스티커에도 넣어 두세요</p>` : ''}
          <p><b>공유</b></p></div></details>
        <div class="acts"><a class="btn" href="https://www.instagram.com/" target="_blank" rel="noopener">${ic('out')}인스타 열기</a></div></li>
      ${attachLi(p)}
      <li class="${p.url ? 'did' : ''}"><b>${p.url ? '게시 완료' : '릴스 주소 넣기'}</b>
        <p>릴스의 [⋯] → 링크 복사로 주소를 가져오세요.${GUIDE.has(p.info.유형) ? ' 체험단 사이트에 낼 주소로 보관돼요.' : ''}</p>
        <div class="url"><input id="urlIn" inputmode="url" placeholder="https://www.instagram.com/reel/…" value="${h(p.url)}" aria-label="게시한 릴스 주소">
          <button type="button" class="btn small" data-act="${p.url ? 'copyUrl' : 'pasteUrl'}">${p.url ? '주소 복사' : '붙여넣기'}</button></div>
        <div class="acts"><button type="button" class="btn small" data-act="saveUrl">주소 저장</button>${submitBtn(p)}${!p.url && igTok ? '<button type="button" class="btn small" data-act="igCheck">올라갔는지 확인</button>' : ''}</div>
        ${submitBtn(p) ? `<p class="hint">${h(p.info.플랫폼)}에서 로그인 → 내 캠페인(마이페이지) → 리뷰 등록 칸에 붙여넣으세요.</p>` : ''}
        ${statsBox(p)}</li>
    </ol>
    <div class="dlg-foot"><button type="button" class="btn" data-act="twin">${twinLabel(p)}</button><button class="btn ghost" value="close">닫기</button></div></form>`;
  reelSources(p, 1).then(src => { const c = $('#reelRec'); c && reelFrame(c.getContext('2d'), d, 0, src[0], 0, 1); });
}

// ---------- 인스타 바로 올리기 (공식 API, 인스타자동등록안_V01.md) ----------
// 토큰은 이 기기에만 둔다. 60일짜리라 7일마다 서버를 거쳐 연장한다. 올리기는 사람이 영상·캡션을 확인하고 체크해야 된다.
let igAsked = '';   // 오늘 이미 물어봤으면 그날 (팔로워 권한이 없는 계정에서 화면을 켤 때마다 묻지 않게)
async function igRefresh() {
  const old = Date.now() - (+localStorage.igAt || 0) >= 7 * 864e5, now = kst(Date.now()), tok = igTok;
  if (!tok || igAsked === now || (!old || tok.startsWith('EAA')) && ML.get()[now.slice(0, 7)]?.[followKey(+now.slice(8))]) return;   // 하루 한 번은 팔로워 수를 적는다 (평가 V04: 달마다 하나뿐이라 주별 변화를 못 봤음)
  igAsked = now;
  try {
    const r = await api('/api/ig/me', { token: tok, refresh: old });
    if (igTok !== tok) return;   // 기다리는 동안 연결을 끊었거나 계정을 바꿈
    if (r.token) { await igStore(r.token); localStorage.igAt = Date.now(); }
    localStorage.igUser = r.username; keepFollowers(r.followers);
  } catch { igAsked = ''; }
}
const ML = {   // 달별 숫자 기기 저장 (sync.js syncMonthly 가 쓴다): 값 · 안 보낸 표시(dirty, 시각) · 마지막으로 맞춘 계정
  get: () => JSON.parse(localStorage.monthly || '{}'), put: o => { localStorage.monthly = JSON.stringify(o); },
  dirty: () => localStorage.monthlyDirty || null, undirty: () => localStorage.removeItem('monthlyDirty'),
  uid: v => v === undefined ? localStorage.monthlyUid || null : (localStorage.monthlyUid = v),
  base: v => v === undefined ? (localStorage.monthlyBase ? JSON.parse(localStorage.monthlyBase) : null)   // 마지막으로 계정과 맞춘 값 (평가 V03 P0-4), 없으면 null
    : v === null ? localStorage.removeItem('monthlyBase') : (localStorage.monthlyBase = JSON.stringify(v)),
};
function monthlySet(all) {   // 달별 숫자 저장 + 계정에 보낼 표시
  ML.put(all); localStorage.monthlyDirty = String(Date.now()); typeof pushSoon === 'function' && pushSoon();
}
function keepFollowers(n) {   // 평가 V02 3단계: 인스타 팔로워 수는 토큰으로 자동 → 이달 숫자(monthly.followers)에. 지난 달 숫자는 나중에 채울 수 없어서 볼 때마다 적는다
  if (!Number.isInteger(n)) return;
  const all = JSON.parse(localStorage.monthly || '{}'), now = kst(Date.now()), ym = now.slice(0, 7);
  all[ym] = { ...all[ym], followers: String(n), [followKey(+now.slice(8))]: String(n) }; monthlySet(all);
}
const channel = () => { const all = JSON.parse(localStorage.monthly || '{}'), pick = k => Object.keys(all).sort().reverse().map(m => all[m][k]).find(v => +v) || '';   // 가장 최근에 적은 값
  return { neighbors: pick('neighbors'), visitors: pick('visitors'), followers: pick('followers') }; };
// 내 예전 블로그 글로 말투 배우기: 글을 붙여넣으면 서버가 문장 말투(어미·문장 길이·말버릇)만 뽑아 이 기기에 저장 → 블로그 초안마다 '내글말투'로 보냄
function myStyle() {
  const on = localStorage.myStyle || '';
  $('#ig').innerHTML = `<form method="dialog"><div class="band">내 말투 배우기</div><div class="ig-body">
    <p>내 네이버 블로그 글을 2~3개 붙여넣으면 어미·문장 길이·자주 쓰는 말을 배워, 블로그 초안을 처음부터 내 말투로 써요. 글 내용은 가져오지 않고 말투만 배워요.</p>
    <div class="mini"><p>네이버 블로그 앱에서 내 글을 열고 본문을 길게 눌러 <b>전체 선택 → 복사</b></p><p>아래 칸에 붙여넣기. 다른 글도 이어서 붙여넣으면 더 정확해요</p></div>
    ${on ? `<p class="filled">지금 배운 말투: ${h(on)}</p>` : ''}
    <div class="field"><label for="myIn">내 예전 글</label><textarea id="myIn" rows="6" placeholder="여기에 길게 눌러 붙여넣기"></textarea></div>
    <p class="hint">무료 제미나이로 한 번 읽어요 (5~20초). 얼굴·연락처 같은 개인정보가 든 글은 빼 주세요.</p></div>
    <div class="dlg-foot">${on ? '<button type="button" class="btn text" data-act="myStyleOff">잊기</button>' : ''}<button class="btn ghost" value="close">닫기</button><button type="button" class="btn primary" data-act="myStyleSave">말투 배우기</button></div></form>`;
  $('#ig').showModal();
}
function myInsta() {   // G-04: 블로그 글 끝에 '짧은 영상 후기는 인스타에도 올려요 → @계정' 한 줄 (켜고 끄기)
  const v = localStorage.myInsta || (localStorage.igUser ? '@' + localStorage.igUser : '');
  $('#ig').innerHTML = `<form method="dialog"><div class="band t-ig">블로그 글 끝 인스타 안내</div><div class="ig-body">
    <p>넣으면 새 블로그 초안 끝에 <b>🎬 짧은 영상 후기는 인스타에도 올려요 → @내계정</b> 한 줄이 들어가요. 블로그 독자가 인스타도 팔로우하게 하는 길이에요.</p>
    <div class="field"><label for="myInIn">내 인스타 계정</label><input id="myInIn" value="${h(v)}" placeholder="@내계정" autocomplete="off"></div>
    <p class="hint">인스타 프로필 링크에는 내 블로그 주소를 넣어 두세요 (서로 이어지게).</p></div>
    <div class="dlg-foot">${localStorage.myInsta ? '<button type="button" class="btn text" data-act="myInstaOff">끄기</button>' : ''}<button class="btn ghost" value="close">닫기</button><button type="button" class="btn primary" data-act="myInstaSave">저장</button></div></form>`;
  $('#ig').showModal();
}
const short = n => n >= 1e4 ? (Math.round(n / 1e3) / 10 + '만').replace('.0만', '만') : won(n);
function bars(months, key, unit, label) {   // 달별 막대 하나 (이번 달은 강조색, 값은 막대 위, 손가락·마우스를 대면 정확한 값)
  const W = 336, H = 132, n = months.length, bw = 30, step = W / n, max = Math.max(1, ...months.map(m => m[key]));
  return `<svg class="chart" viewBox="0 0 ${W} ${H + 22}" role="img" aria-label="${label}: ${months.map(m => `${+m.ym.slice(5)}월 ${won(m[key])}${unit}`).join(', ')}">
    <line x1="0" x2="${W}" y1="${H}" y2="${H}" class="base"/>
    ${months.map((m, i) => {
      const v = m[key], hh = v ? Math.max(4, Math.round(v / max * (H - 20))) : 0, x = i * step + (step - bw) / 2, cx = x + bw / 2;
      return `<g><title>${+m.ym.slice(5)}월 ${won(v)}${unit}</title><rect x="${i * step}" y="0" width="${step}" height="${H + 22}" fill="transparent"/>
        ${hh ? `<path class="${i === n - 1 ? 'on' : ''}" d="M${x},${H}v${-(hh - 4)}q0,-4 4,-4h${bw - 8}q4,0 4,4v${hh - 4}z"/>` : ''}
        <text x="${cx}" y="${H - hh - 5}" class="v">${v ? short(v) : ''}</text><text x="${cx}" y="${H + 16}" class="m">${+m.ym.slice(5)}월</text></g>`;
    }).join('')}${months.some(m => m[key]) ? '' : `<text x="${W / 2}" y="${H / 2}" class="m">아직 숫자가 없어요</text>`}</svg>`;
}
const KINDS = [['all', '전체'], ['blog', '블로그'], ['reels', '릴스']];
function postRow(x) {   // 글별 성과 한 줄: 누르면 그 글이 열린다
  const meta = [x.kind === 'reels' ? '릴스' : '블로그', x.area, x.type, x.date.slice(5).replace('-', '/')].map(h).join(' · ');
  const ig = x.kind === 'reels' && x.reach !== null ? `<span class="ig">도달 ${won(x.reach)} · 저장 ${won(x.saved || 0)} · 보내기 ${won(x.shares || 0)}</span>` : '';
  return `<li><button class="prow" data-act="open" data-id="${h(x.id)}"><span class="rk">${x.rank || '-'}</span>
    <span class="tt"><b>${h(x.title)}</b><span class="meta">${meta}</span>${ig}</span>
    <span class="vv">${x.views ? `<b>${won(x.views)}회</b>${x.x ? `<span class="${x.hot ? 'hot' : 'x'}">평소의 ${x.x}배</span>` : ''}` : '<span class="x">조회수 적기</span>'}</span></button></li>`;
}
function perfPage() {   // 성과 보기 (네이버 블로그 통계·인스타 인사이트·유튜브 스튜디오 참고): 채널 고르기 + 최근 6개월 자동 집계 + 글별 순위 + 그래프 + 분석
  const today = kst(Date.now()).slice(0, 7), ym = perfYm ||= today, all = JSON.parse(localStorage.monthly || '{}'), e = all[ym] || {};
  const kind = localStorage.perfKind || 'all', r = perf(posts, all, ym, 6, kind), m = r.months.at(-1), mo = +ym.slice(5), maxAvg = Math.max(1, ...r.areas.map(a => a.avg || 0));
  const shift = k => new Date(Date.UTC(+ym.slice(0, 4), +ym.slice(5, 7) - 1 + k, 1)).toISOString().slice(0, 7);
  const fw = kind === 'blog' ? [] : followWeeks(all, kst(Date.now())), md = s => +s.slice(5, 7) + '/' + +s.slice(8);
  const tile = (k, v, sub) => `<div class="tile"><span class="k">${k}</span><b>${v}</b><span class="sub">${sub}</span></div>`;
  const ranked = r.posts.filter(x => x.views), unrated = r.posts.filter(x => !x.views), name = kind === 'reels' ? '릴스' : kind === 'blog' ? '블로그 글' : '글';
  const fourth = kind === 'all' ? tile('수익', won(m.income) + '원', `쿠팡 ${won(m.coupang)} · 애드포스트 ${won(m.adpost)}`)
    : kind === 'blog' ? tile('글당 조회수', won(m.avg) + '회', `조회수 적은 ${m.counted}편 평균`) : tile('저장 · 보내기', `${won(m.saved)} · ${won(m.shares)}`, `도달 ${won(m.reach)}`);
  $('#main').innerHTML = `
  <header class="bar"><button class="icon back" data-act="back" aria-label="목록으로">${ic('back')}</button>
    <div class="bar-title">성과 보기<small>${r.months[0].ym.replace('-', '.')} ~ ${ym.replace('-', '.')}</small></div></header>
  <div class="pane perf">
    <div class="ptop"><div class="seg" role="radiogroup" aria-label="채널">${KINDS.map(([k, t]) => `<button role="radio" aria-checked="${k === kind}" data-act="perfKind" data-v="${k}">${t}</button>`).join('')}</div>
      <div class="mnav"><button class="btn small" data-act="perfYm" data-v="${shift(-1)}" aria-label="이전 달">◀</button><b>${ym.slice(0, 4)}년 ${mo}월</b>
        <button class="btn small" data-act="perfYm" data-v="${shift(1)}" aria-label="다음 달" ${ym >= today ? 'disabled' : ''}>▶</button></div></div>
    <div class="tiles">${tile('발행', m.n + '편', kind === 'all' ? `블로그 ${m.blog} · 릴스 ${m.reels}` : `지난달 ${r.months.at(-2).n}편`)}
      ${tile('조회수', won(m.views), m.noViews ? `안 적은 ${name} ${m.noViews}편` : '발행한 달 기준')}
      ${tile('체험단 진행', m.picked + '건', kind === 'all' && m.rate !== null ? `선정률 ${m.rate}%` : '자동으로 셈')}${fourth}</div>
    <section class="pcard"><h3>분석</h3>${r.tips.length ? `<ul class="tips">${r.tips.map(t => `<li>${h(t)}</li>`).join('')}</ul>` : '<p class="hint">글을 발행하면 분석이 나와요.</p>'}</section>
    <section class="pcard"><h3>${name}별 성과 <small>6개월 · 조회수 많은 순${r.typical ? ` · 평소 ${won(r.typical)}회` : ''}</small></h3>
      ${ranked.length ? `<ol class="prank">${ranked.slice(0, 5).map(x => postRow(x)).join('')}</ol>
        ${ranked.length > 5 ? `<details><summary>나머지 ${ranked.length - 5}편 보기</summary><ol class="prank">${ranked.slice(5).map(x => postRow(x)).join('')}</ol></details>` : ''}`
        : '<p class="hint">조회수를 적은 글이 아직 없어요. 발행 7일 뒤 글을 열어 [네이버(인스타)에 올리기] 아래 조회수 칸에 적어 주세요.</p>'}
      ${unrated.length ? `<details><summary>조회수를 안 적은 ${name} ${unrated.length}편</summary><ol class="prank">${unrated.map(x => postRow(x)).join('')}</ol></details>` : ''}
      <p class="hint">'평소'는 조회수를 적은 글들의 가운뎃값이에요. 평소의 1.5배가 넘으면 빨간 표시로 알려 드려요. 줄을 누르면 그 글이 열려요.</p></section>
    <div class="charts">
      <section class="pcard"><h3>발행 편수</h3>${bars(r.months, 'n', '편', '달별 발행 편수')}</section>
      <section class="pcard"><h3>조회수</h3>${bars(r.months, 'views', '회', '달별 조회수')}</section>
      <section class="pcard"><h3>글당 조회수</h3>${bars(r.months, 'avg', '회', '달별 글당 조회수')}</section>
      ${kind === 'reels' ? `<section class="pcard"><h3>저장</h3>${bars(r.months, 'saved', '회', '달별 릴스 저장')}</section>`
        : kind === 'blog' ? `<section class="pcard"><h3>체험단 진행</h3>${bars(r.months, 'picked', '건', '달별 체험단 진행')}</section>`
        : `<section class="pcard"><h3>수익 (원)</h3>${bars(r.months, 'income', '원', '달별 수익')}</section>`}
    </div>
    <section class="pcard"><h3>분야별 글당 조회수 <small>6개월</small></h3>${r.areas.length ? `<div class="hbars">${r.areas.map(a => `<div class="hb"><span class="k">${h(a.area)} <small>${a.n}편</small></span>
      <span class="hbt">${a.avg ? `<i style="width:${Math.max(2, a.avg / maxAvg * 100)}%"></i>` : ''}</span><span class="v">${a.avg ? won(a.avg) + '회' : '조회수 미입력'}</span></div>`).join('')}</div>` : '<p class="hint">발행한 글이 아직 없어요.</p>'}</section>
    ${fw.length ? `<section class="pcard"><h3>인스타 팔로워 <small>주별 · 토~금</small></h3><table class="mtable"><tr><th>기간</th><th class="n">팔로워</th><th class="n">지난 기록보다</th></tr>
      ${fw.map(w => `<tr><td>${md(w.from)}~${md(w.to)}</td><td class="n">${won(w.followers)}명</td><td class="n">${w.diff === null ? '첫 기록' : (w.diff > 0 ? '+' : '') + won(w.diff)}</td></tr>`).join('')}</table>
      <p class="hint">먹놀키 헬퍼를 연 날 하루 한 번 자동으로 적어요. 지난 날짜는 나중에 채울 수 없으니 한 주에 한 번은 열어 주세요.</p></section>` : ''}
    <section class="pcard"><h3>${mo}월 숫자 적기 <small>블로그·릴스 공통</small></h3>
      <div class="stats"><label for="mCoup">쿠팡 수익(원)<input id="mCoup" inputmode="numeric" value="${h(e.coupang ?? '')}"></label>
        <label for="mAd">애드포스트 수익(원)<input id="mAd" inputmode="numeric" value="${h(e.adpost ?? '')}"></label>
        <label for="mApply">체험단 신청 수<input id="mApply" inputmode="numeric" value="${h(e.apply ?? '')}" style="width:110px"></label>
        <label for="mNb">블로그 이웃 수<input id="mNb" inputmode="numeric" value="${h(e.neighbors ?? '')}" style="width:110px"></label>
        <label for="mVis">하루 방문자<input id="mVis" inputmode="numeric" value="${h(e.visitors ?? '')}" style="width:110px"></label>
        ${e.followers ? `<span class="hint">인스타 팔로워 ${won(+e.followers)}명 (자동)</span>` : ''}
        <button type="button" class="btn small primary" data-act="perfSave" data-v="${ym}">저장</button></div>
      <details><summary>어디서 보나요?</summary><div class="mini">
        <p><b>쿠팡 수익</b>: 쿠팡 파트너스 로그인 → 위쪽 [리포트] → 그달 합계</p>
        <p><b>애드포스트 수익</b>: 네이버 애드포스트 → [수입 현황] → 그달 수입</p>
        <p><b>체험단 신청 수</b>: 체험단 사이트 로그인 → 오른쪽 위 내 이름 → 마이페이지(내 캠페인) → 신청 내역 개수</p>
        <p><b>이웃 수·하루 방문자</b>: 네이버 블로그 앱 → 내 블로그 → [통계] → 이웃 수, 일간 방문자(지난 7일 평균쯤). 한 달에 한 번이면 돼요. 포트폴리오에 들어가요</p>
        <p><b>인스타 팔로워</b>: 인스타를 연결해 두면 하루 한 번 자동으로 적혀요. 위 '인스타 팔로워' 표에서 주별로 볼 수 있어요</p>
        <p><b>조회수</b>: 글마다 발행 7일 뒤 — 블로그는 네이버 블로그 앱 [통계], 릴스는 [인스타 성과 불러오기]</p>
        <p>발행·조회수·<b>체험단 진행</b>은 앱이 자동으로 세요. 체험단 진행은 그달에 만든 체험단·제품리뷰 글 수예요 (블로그+릴스 짝 글은 한 번만).</p></div></details></section>
    ${posts.some(p => p.url && p.doneAt) ? `<details class="pcard"><summary>분야별 마지막 발행일</summary><table class="mtable">${Object.entries(rhythm(posts, Date.now()).last).sort((a, b) => a[1] < b[1] ? 1 : -1).map(([a, d]) => `<tr><td>${h(a)}</td><td class="n">${d.slice(5).replace('-', '/')}</td></tr>`).join('')}</table></details>` : ''}
    <details class="pcard"><summary>표로 보기</summary><table class="mtable"><tr><th>달</th><th class="n">발행</th><th class="n">조회수</th><th class="n">글당</th><th class="n">진행</th>${kind === 'all' ? '<th class="n">수익(원)</th>' : ''}</tr>
      ${r.months.map(x => `<tr><td>${x.ym.replace('-', '.')}</td><td class="n">${x.n}</td><td class="n">${won(x.views)}</td><td class="n">${won(x.avg)}</td><td class="n">${x.picked}</td>${kind === 'all' ? `<td class="n">${won(x.income)}</td>` : ''}</tr>`).join('')}</table></details>
    <div class="row"><button type="button" class="btn" data-act="copyPortfolio">${ic('copy')}포트폴리오 복사</button>${igTok && posts.some(igHas) ? `<button type="button" class="btn" data-act="igStatsAll">릴스 성과 모두 불러오기</button>` : ''}</div>
  </div>`;
}
async function igCheck(p) {   // B-05: 올리기가 끊겼을 때 정말 올라갔는지 (최근 게시물 캡션 대조)
  try {
    const r = await api('/api/ig/check', { token: igTok, caption: exportCaption(p.draft, localStorage.igUser) });
    if (!r.found) return toast('최근 게시물에 이 릴스가 없어요. 아직 처리 중이면 1~2분 뒤 다시 확인해 주세요', 6000);
    p.url = r.found.url || p.url; p.igPosted = r.found.id; p.doneAt ||= Date.now(); await save(p);
    if (cur === p && $('#ig').open) $('#ig').close();
    shipDialog(p); renderSide(); toast('올라가 있어요 · 게시 완료로 표시했어요', 5000);
  } catch (e) { toast(e.message, 6000); }
}
async function myStyleSave(el) {
  const text = $('#myIn').value.trim();
  if (text.length < 300) return toast('글을 300자 넘게 붙여넣어 주세요 (글 2~3개면 더 정확해요)', 4000);
  el.disabled = true; el.textContent = '배우는 중…';
  try {
    const r = await api('/api/mystyle', { text });
    localStorage.myStyle = r.style; $('#ig').close(); render();
    toast('내 말투를 배웠어요 · 다음 블로그 초안부터 이렇게 써요', 5000);
  } catch (e) { toast(e.message, 6000); el.disabled = false; el.textContent = '말투 배우기'; }
}
function igSetup() {
  const on = !!igTok;
  $('#ig').innerHTML = `<form method="dialog"><div class="band t-ig">인스타 연결</div><div class="ig-body">
    <p>검수한 릴스를 버튼 한 번으로 내 인스타에 올리려면 처음 한 번만 연결하면 돼요. 번호 붙은 화면은 [사용법] → '인스타 연결하기'에 있어요.</p>
    <div class="mini"><p>인스타 앱 → 설정 → 계정 유형 → <b>프로페셔널 계정(크리에이터)</b>으로 바꾸기 (무료)</p>
      <p><b>developers.facebook.com</b> → 앱 만들기 → 이용 사례 <b>Instagram에서 메시지 및 콘텐츠 관리</b> → 비즈니스 포트폴리오 연결(없으면 새로 만들기)</p>
      <p>이용 사례 맞춤 설정 → <b>API setup with Unified login</b> → ① [새로운 구성 만들기] → 앱 역할에서 내 인스타를 <b>Instagram 테스터</b>로 추가(인스타 설정 → 웹사이트 권한에서 수락)</p>
      <p>② [계정 추가] → 내 계정 옆 <b>토큰 생성</b> → 토큰 복사 → 아래 칸에 붙여넣고 [연결 확인]</p></div>
    <div class="field"><label for="igTokIn">토큰</label><input id="igTokIn" type="password" autocomplete="off" placeholder="${on ? '연결됨 · 새 토큰으로 바꿀 때만 넣기' : 'EAA 또는 IG로 시작하는 긴 글자'}"></div>
    <p class="hint">토큰은 이 기기에만 저장돼요. EAA 토큰은 만료되지 않고, IG 토큰은 쓸 때마다 자동으로 연장돼요.</p></div>
    <div class="dlg-foot">${on ? '<button type="button" class="btn text" data-act="igOff">연결 끊기</button>' : ''}<button class="btn ghost" value="close">닫기</button><button type="button" class="btn primary" data-act="igSave">연결 확인</button></div></form>`;
  $('#ig').showModal();
}
async function igSave(el) {
  const token = $('#igTokIn').value.trim();
  if (!token) return toast('토큰을 붙여넣어 주세요');
  el.disabled = true;
  try {
    const r = await api('/api/ig/me', { token });
    if (r.type && !/BUSINESS|CREATOR/i.test(r.type)) throw new Error('개인 계정이에요. 인스타 설정에서 프로페셔널 계정(크리에이터)으로 바꿔 주세요');
    await igStore(token); Object.assign(localStorage, { igUser: r.username, igAt: Date.now() }); keepFollowers(r.followers);
    $('#ig').close(); renderSide(); cur && $('#ship').open && shipDialog(cur);
    toast(`@${r.username} 계정을 연결했어요`, 4000);
  } catch (e) { toast(e.message, 6000); el.disabled = false; }
}
// 만든 영상을 다시 써도 되는지: 초안·음악이 같아야 (음악을 바꾸고 올리면 예전 곡이 나가던 것, 평가 V02 1단계)
const reelKey = p => JSON.stringify([p.draft.blocks, p.draft.notice, p.draft.pin, p.draft.card, p.draft.cardSec, p.draft.cardName, p.draft.cardFoot, p.draft.badge, p.draft.tease, p.draft.outro, p.draft.cardHead, p.draft.cardShare, p.draft.title, p.draft.ad, p.media.map(m => m.id), musicOf(p), voiceWho(p) && voiceKey(p), voiceWho(p) && p._voice?.[voiceWho(p)]?.blob.size]);
const reelReady = p => !!p._reel && p._reelOf === reelKey(p);
// 열쇠는 만들기 '전' 글로 적는다: 만드는 동안 글·음악을 바꾸면 이 영상은 예전 것이다
let reelMaking = false;   // 한 번에 하나만: 둘을 겹쳐 만들면 앞의 것이 멈추고 뒤의 것은 소리가 빠진다
async function makeReel(p) {
  if (reelMaking) throw new Error('busy');
  const who = voiceWho(p), cv = $('#reelRec'); p._reel = null; reelMaking = true;   // 음성을 기다리는 사이 다른 글의 창으로 바뀌어도 처음 창의 것을 쓴다
  try {
    if (who && !voiceBlob(p)) {   // 음성을 골랐는데 아직 없거나 문장이 바뀌었으면 먼저 만든다
      if (who === 'me') throw sayErr('내 목소리를 아직 녹음하지 않았어요 · 초안의 [음성]에서 녹음하거나 [없음]을 골라 주세요');
      if (window.AudioContext) (reelAc ||= new AudioContext()).resume().catch(() => {});   // 누른 순간에 켜 둔다 (아이폰)
      await voiceMake(p, who); if (!p.draft) throw new Error('stopped');
    }
    const key = reelKey(p); p._reel = await recordReel(p, cv); p._reelOf = key;
  } finally { reelMaking = false; }
}
const goneMade = p => `${p.info.대상 ? `'${p.info.대상}' ` : ''}릴스 영상을 만들어 뒀어요 · 그 글의 올리기 창에서 `;
async function igReview(p, el) {
  if (!reelReady(p)) p._reel = null;   // 초안을 고쳤으면 영상을 다시 만든다
  if (!p._reel) {   // 아직 안 만들었으면 이 화면에서 영상을 만든다 (영상 길이만큼 걸림)
    el.disabled = true; toast('올릴 영상을 만드는 중이에요 · 화면을 켜 둔 채 기다려 주세요', 60000);
    const nm = p.info.대상 ? `'${p.info.대상}' ` : '';
    try { await makeReel(p); }
    catch (err) { el.disabled = false; return toast((cur === p ? '' : nm) + reelErr(err, '이 브라우저는 영상 만들기를 못 해요. 크롬이나 사파리로 열어 주세요'), 8000); }
    el.disabled = false;
    // 만드는 동안 다른 글로 옮겼거나 창을 닫았으면 확인 창을 띄우지 않는다 (다른 글 위에 떠서 그 글이 올라가던 것, 평가 V05 P0-1)
    if (cur !== p || !$('#ship').open || $('#ig').open) return toast(goneMade(p) + '[확인하고 바로 올리기]를 누르면 바로 볼 수 있어요', 8000);
    if (!reelReady(p)) return toast('영상을 만드는 동안 글이 바뀌었어요 · 다시 눌러 주세요', 6000);
    toast('영상을 만들었어요 · 확인해 주세요');
  }
  const d = p.draft, caption = exportCaption(d, localStorage.igUser);
  // 표지 = 대표 사진(best) 장면 가운데, 없으면 첫 장면 가운데 (ms). 첫 장면을 영상으로 열어도 표지는 먹음직한 사진 (전문가 검수 2026-12-20)
  const bi = Math.max(0, d.blocks.findIndex(b => b.media === d.best));
  igReady = { p, video: p._reel, form: { caption, ad: d.notice.some(x => x.startsWith('[광고]')) ? '1' : '0',
    thumb: Math.round((d.blocks.slice(0, bi).reduce((a, b) => a + (b.sec || 2), 0) + (d.blocks[bi]?.sec || 2) / 2) * 1000) } };
  const paid = d.notice.length && p.info.유형 !== '쿠팡';
  $('#ig').innerHTML = `<form method="dialog"><div class="band t-ig">올리기 전에 확인</div><div class="ig-body">
    <video src="${reelUrl(p._reel)}" poster="${p._reel.poster || ''}" controls playsinline></video>
    <p class="meta" style="text-align:center"><b>@${h(localStorage.igUser)}</b> · 약 ${secs(d)}초${voiceWho(p) ? ` · 음성 ${voiceName(p)}` : ''} · 음악 ${h(MUSIC.find(([id]) => id === musicOf(p))?.[1] || '없음')} · 피드에도 보임</p>
    <div class="caption"><span class="lbl">캡션</span>${h(caption)}</div>
    ${paid ? `<p class="dlg-warn" style="margin:0">올린 뒤 인스타 앱에서 릴스 [⋯] → 수정 → <b>유료 파트너십 레이블 추가</b>를 켜 주세요. 이 표시는 자동으로 못 켜요.</p>` : ''}
    ${d.place || d.account ? `<p class="hint">${d.place ? '위치' : ''}${d.place && d.account ? '·' : ''}${d.account ? '사람 태그' : ''}는 올린 뒤 수정에서 넣어 주세요.</p>` : ''}
    <p class="hint">고칠 곳이 있으면 닫고 초안에서 고친 뒤 다시 누르세요. 한 번 올리면 여기서 지울 수 없어요(인스타 앱에서 삭제).</p>
    <label class="ig-ok"><input type="checkbox" id="igOk">영상과 캡션을 끝까지 확인했어요</label>
    <p class="hint" id="igMsg" role="status"></p></div>
    <div class="dlg-foot"><button type="button" class="btn text" data-act="igCheck">올라갔는지 확인</button><button class="btn ghost" value="close">닫기</button><button type="button" class="btn primary" data-act="igPost">인스타에 올리기</button></div></form>`;
  $('#ig').showModal();
}
$('#ig').addEventListener('close', () => { igReady = null; });
async function igPost(p, el) {
  const r0 = igReady;   // 창에서 확인한 영상·캡션 그대로 보낸다 (지금 열린 글에서 다시 가져오지 않음)
  if (!r0 || r0.p !== p || !r0.video) { closeDlgs(); return toast('확인한 글이 바뀌었어요 · 올리기 창에서 다시 눌러 주세요', 6000); }
  if (!$('#igOk').checked) return toast('영상과 캡션을 확인했으면 체크해 주세요', 4000);
  if (p.igJob) return toast('이 릴스는 지금 올리는 중이에요 · 끝나면 알려 드릴게요', 5000);
  const fd = new FormData(), msg = t => { const m = $('#igMsg'); if (m && igReady === r0) m.textContent = t; };
  fd.append('video', r0.video); fd.append('token', igTok);
  for (const [k, v] of Object.entries(r0.form)) fd.append(k, v);
  el.disabled = true; msg('영상을 서버로 보내는 중이에요…');
  try {
    const hd = auth ? { Authorization: 'Bearer ' + await sbTok() } : {};   // 회원 로그인만 한 사람도 통과 (api() 와 같게, 2026-12-20 앱 세션 지적)
    let r = await fetch('/api/ig/reel', { method: 'POST', headers: hd, body: fd }).catch(() => { throw new Error('인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요.'); });
    const j = await r.json().catch(() => ({}));
    if (r.status === 401) { if (j.sync) SB = j.sync; showLogin(j.reason === 'pending' ? 'wait' : null); throw new Error(j.reason === 'pending' ? '관리자가 가입을 승인하면 쓸 수 있어요' : '로그인해 주세요'); }
    if (!r.ok) throw new Error(j.error || `서버 오류(${r.status})예요`);
    p.igJob = { id: j.job, at: Date.now() }; await save(p);   // 영상은 서버에 있으니 나머지(1~3분)는 뒤에서 기다린다
    if (igReady === r0) { igReady = null; $('#ig').close(); }   // 보내는 사이 다른 글의 확인 창을 열었으면 그 창은 그대로
    renderSide();
    toast('인스타에 올리는 중이에요 (보통 1~3분) · 다른 글을 써도 돼요. 끝나면 알려 드릴게요', 7000);
    igWatch(p);
  } catch (e) { msg(e.message); toast(e.message, 7000); el.disabled = false; }
}
async function igWatch(p) {   // 올리기 작업이 끝날 때까지 뒤에서 확인 (새로고침해도 이어서)
  if (p._igw) return; p._igw = 1;
  try {
    for (;;) {
      await sleep(3000);
      let s;
      try { s = await api('/api/job/' + p.igJob.id); }
      catch (e) {
        if (e.status === 404 || Date.now() - p.igJob.at > 15 * 60e3) s = { status: 'lost' };
        else continue;   // 잠깐 끊김 → 계속 기다림
      }
      if (s.status === 'run') continue;
      p.igJob = null;
      if (s.status === 'done') { p.url = s.result.url || p.url; p.doneAt ||= Date.now(); p.igPosted = s.result.id; }
      await save(p); renderSide(); if (cur === p && $('#ship').open) shipDialog(p);
      const d = p.draft, name = p.info.대상 ? `'${p.info.대상}' ` : '';
      if (s.status === 'lost') return toast(`${name}릴스 결과를 받지 못했어요 · 올리기 창 ⑤의 [올라갔는지 확인]을 눌러 주세요`, 9000);
      if (s.status === 'error') return toast(`${name}릴스를 올리지 못했어요: ${s.error}`, 9000);
      if (s.result.already) return toast(`${name}릴스는 이미 올라가 있어서 다시 올리지 않았어요 · 게시 완료로 표시했어요`, 6000);
      return toast(`@${s.result.username}에 ${name}릴스를 올렸어요${d.notice.length && p.info.유형 !== '쿠팡' ? ' · 인스타 앱에서 유료 파트너십 레이블을 켜 주세요' : ''}`, 9000);
    }
  } finally { p._igw = 0; }
}

// 마감일을 폰 달력에: 아이폰은 .ics (마감 2일 전 오전 9시 알림), 그 밖은 구글 캘린더 일정 만들기 화면
function calendar(p) {
  const day = p.info.마감일, d = day.replaceAll('-', ''), next = new Date(day + 'T00:00:00');
  next.setDate(next.getDate() + 1);
  const end = `${next.getFullYear()}${pad(next.getMonth() + 1)}${pad(next.getDate())}`;
  const title = `[리뷰 마감] ${p.info.대상 || '체험단'}${p.info.플랫폼 ? ' · ' + p.info.플랫폼 : ''}`;
  if (ios) {
    const ics = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//blogdoumi//KO', 'BEGIN:VEVENT', `UID:${p.id}@blogdoumi`,
      `DTSTAMP:${new Date().toISOString().replace(/[-:]/g, '').slice(0, 15)}Z`, `DTSTART;VALUE=DATE:${d}`, `DTEND;VALUE=DATE:${end}`,
      `SUMMARY:${title}`, 'BEGIN:VALARM', 'ACTION:DISPLAY', `DESCRIPTION:${title}`, 'TRIGGER:-P1DT15H', 'END:VALARM', 'END:VEVENT', 'END:VCALENDAR'].join('\r\n');
    location.href = 'data:text/calendar;charset=utf-8,' + encodeURIComponent(ics);
  } else window.open(`https://calendar.google.com/calendar/render?action=TEMPLATE&text=${encodeURIComponent(title)}&dates=${d}/${end}&details=${encodeURIComponent('먹놀키 헬퍼에서 넣은 리뷰 마감일')}`, '_blank', 'noopener');
}

// ---------- E: 체험단 사이트 바로가기 (로그인 → 내 캠페인 → 리뷰 등록에 주소 붙여넣기) ----------
const SITES = { 리뷰노트: 'https://www.reviewnote.co.kr/', 레뷰: 'https://www.revu.net/', 디너의여왕: 'https://dinnerqueen.net/', 리뷰플레이스: 'https://www.reviewplace.co.kr/',
  서울오빠: 'https://www.seoulouba.co.kr/', 강남맛집: 'https://xn--939au0g4vj8sq.net/', 미블: 'https://www.mrblog.net/', 링블: 'https://www.ringble.co.kr/', 태그바이: 'https://tagby.io/' };
const submitBtn = p => p.url && GUIDE.has(p.info.유형) && SITES[p.info.플랫폼]
  ? `<a class="btn primary" data-act="submit" href="${SITES[p.info.플랫폼]}" target="_blank" rel="noopener">${ic('out')}주소 복사 + ${h(p.info.플랫폼)} 열기</a>` : '';



// ---------- 초안 내보내기 ----------
const usedMedia = d => d.blocks.filter(b => b.media).map(b => d.media[b.media - 1]);


function shipPieces(p) {   // 네이버에 올리기 → [한 조각씩 붙이기]: 폰에서 사진 자리를 찾지 않게 위에서부터 차례대로
  if (p !== cur) return;
  const all = pieces(p.draft), k = Math.min(p.piece || 0, all.length - 1), c = all[k], used = usedMedia(p.draft).map(mm => p.media.find(x => x.id === mm.file));
  const nm = c.photos.map(x => pad(x.n)).join(', ');
  $('#ship').innerHTML = `<form method="dialog">
    <div class="band t-${TC[p.info.유형] || 'exp'}">네이버에 올리기 · 한 조각씩</div>
    <div class="piece"><div class="pc-top"><span>${k + 1} / ${all.length} · ${pieceName(c)}</span><span>${k ? `✓ ${k}조각 붙임` : ''}</span></div>
      <div class="prog" aria-hidden="true"><i><b style="width:${Math.round(k / all.length * 100)}%"></b></i></div>
      ${c.photos.length ? `<div class="pc-ph">${c.photos.map(x => used[x.n - 1]?.thumb ? `<img src="${used[x.n - 1].thumb}" alt="">` : '').join('')}
        <p><b>① 사진 ${nm}번 넣기</b><br>네이버 사진 버튼 → 저장한 사진 ${nm}번${c.cap ? `<br>사진 설명 칸: ▲ ${h(c.cap)}` : ''}</p></div>` : ''}
      ${c.photos.some(x => x.kind === '영상') ? (vm => `<div class="pc-vid"><b>영상 올리기 창 칸 채우기</b>${[['제목', vm.title], ['정보', vm.info], ['태그', vm.tags]].filter(([, v]) => v).map(([k, v]) =>
        `<div><span>${k}</span><em>${h(v)}</em><button type="button" class="btn small" data-act="copyMeta" data-v="${h(v)}">복사</button></div>`).join('')}<small>태그는 # 없이 쉼표로 넣어요 (최대 10개). 내가 찍은 영상이면 'AI 활용'은 꺼 두면 돼요.</small></div>`)(videoMeta(p.draft, c.cap)) : ''}
      <p class="pc-what">${c.photos.length ? '② ' : ''}${c.title ? '네이버 <b>제목 칸</b>에 붙여넣기' : '이 문단 붙여넣기'}</p>
      <div class="pc-txt">${h(c.text).replace(/\n/g, '<br>')}</div>
      <div class="acts"><button type="button" class="btn" data-act="pieceGo" data-v="-1" ${k ? '' : 'disabled'}>이전</button>
        <button type="button" class="btn primary" data-act="pieceGo" data-v="1" style="flex:1">${ic('copy')}${k === all.length - 1 ? '복사하고 끝내기' : '복사하고 다음으로'}</button></div>
      ${all[k + 1] ? `<p class="hint">다음 ${k + 2}/${all.length}: ${pieceName(all[k + 1])}</p>` : '<p class="hint">마지막 조각이에요. 붙여넣고 발행하면 글 주소를 넣어 주세요.</p>'}</div>
    <div class="dlg-foot"><button type="button" class="btn" data-act="ship">전체 단계로</button><button class="btn ghost" value="close">닫기</button></div></form>`;
}
async function copyRich(text) {   // 소제목(첫 줄 다음 빈 줄)은 굵게 넘어가게 서식 포함 복사, 안 되면 글자만
  const html = text.split('\n\n').map((x, i, a) => `<p>${i === 0 && a.length > 1 && x.length <= 30 && !x.includes('\n') ? `<b>${h(x)}</b>` : h(x).replace(/\n/g, '<br>')}</p>`).join('');
  try { await navigator.clipboard.write([new ClipboardItem({ 'text/plain': new Blob([text], { type: 'text/plain' }), 'text/html': new Blob([html], { type: 'text/html' }) })]); return true; } catch {}
  return copy(text);
}
async function copy(text) {
  try { await navigator.clipboard.writeText(text); return true; } catch {}
  const t = document.createElement('textarea'); t.value = text;
  ($('dialog[open]') || document.body).append(t); t.select();   // 대화창이 열려 있으면 그 밖은 선택이 안 된다
  const ok = document.execCommand('copy'); t.remove(); return ok;
}

// ---------- 동작 ----------
function newPost() {
  const last = posts[0]?.info || {}, usual = localStorage.lastChannel || last.채널 || '블로그';   // 늘 '둘 다'로 만들던 사람은 채널을 골라 봐도 그대로 (한쪽이 조용히 빠지지 않게)
  const p = { id: uid(), created: Date.now(), updated: Date.now(), media: [], draft: null, prevDraft: null, warns: [],
    info: { 채널: lChan && usual !== '둘다' ? lChan : usual, 유형: last.유형 || '체험단', 분야: lArea ? (lArea === '기타' ? '' : lArea) : last.분야 || '', 플랫폼: last.플랫폼 || '', 느낌칩: [] } };
  posts.unshift(p); save(p); return p;
}
const isEmpty = p => !p.media.length && !p.draft && !p.info.대상 && !feeling(p);
function open(p, push = true) {
  if (p && !cur && !view) lScroll = scrollY;
  const over = push && history.state?.pick; picking = false; picked.clear(); skipPop = false;   // 고르는 중에 새 글을 열면 고르기를 끝냄
  if (cur !== p) closeDlgs();
  if (cur && cur !== p && isEmpty(cur) && !cur.job) { posts = posts.filter(x => x !== cur); dbDel(cur.id); syncDrop(cur); }
  cur = p; sel = null; mSel = null; view = null; tab = p?.draft ? 'draft' : 'info';
  if (push) history[over ? 'replaceState' : 'pushState']({ id: p?.id }, '');
  render(); scrollTo(0, p ? 0 : lScroll); if (!p) lScroll = 0;
  fetchMedia(p);   // 다른 기기에서 넣은 사진은 글을 열 때 받는다 (sync.js)
  if (p?.draft && p.dirty) recheck(p).then(() => { save(p); if (cur === p) render(); });
}
// 고르기는 방문 기록을 하나 남긴다: 폰에서 뒤로 가기를 누르면 사이트를 나가지 않고 고르기만 끝남
let skipPop = false;
function pickStart() { picking = true; picked.clear(); skipPop = false; history.pushState({ id: cur?.id, pick: 1 }, ''); render(); }
function pickEnd() { picking = false; picked.clear(); if (history.state?.pick) { skipPop = true; history.back(); } render(); }
addEventListener('popstate', e => { if (skipPop) { skipPop = false; return; } if (picking) { picking = false; picked.clear(); render(); return; } open(posts.find(p => p.id === e.state?.id) || null, false); if (e.state?.perf || e.state?.admin) { view = e.state.perf ? 'perf' : 'admin'; render(); } });

async function addFiles(p, files) {
  if (!files.length || !p) return;
  toast(`사진 ${files.length}개 넣는 중…`, 20000);
  const items = [], skipped = [];
  for (const f of files) {
    const kind = f.type.startsWith('video/') ? '영상' : (f.type.startsWith('image/') || /\.(jpe?g|png|webp|heic|heif)$/i.test(f.name)) ? '사진' : null;
    if (!kind) continue;
    const m = { id: uid(), name: f.name, kind, blob: f, t: await shotTime(f) };
    try { m.thumb = await still(m, 360, .72); } catch { if (kind === '사진') { skipped.push(f.name); continue; } }
    items.push(m);
  }
  items.sort((a, b) => a.t.localeCompare(b.t) || a.name.localeCompare(b.name));
  p.media.push(...items);
  if (p.draft && items.length) p.mediaChanged = true;
  await save(p);
  toast(skipped.length ? `${skipped.length}개는 읽지 못했어요 (아이폰 HEIC 는 JPG 로 바꿔 주세요)` : `${items.length}개 넣었어요 · 촬영 순서로 정렬`, 4000);
  if (cur === p) render();
}

// 글 id → 마지막 요청. 기기(IndexedDB kv)에도 적어 둬서, 배포·서버 재시작으로 작업이 사라지면 새로고침한 뒤에도 한 번 다시 요청한다 (평가 V02 2단계)
const reqs = new Map();
const reqKey = id => 'req:' + id;
const reqForget = id => { reqs.delete(id); store('readwrite', s => s.delete(reqKey(id)), 'kv').catch(() => {}); };
async function reqOf(id) {
  if (!reqs.has(id)) { const rq = await store('readonly', s => s.get(reqKey(id)), 'kv').catch(() => null); if (rq) reqs.set(id, rq); }
  return reqs.get(id);
}
async function startJob(p, kind, url, body) {
  p.error = '';
  try {
    const r = await api(url, body); p.job = { id: r.job, kind, at: Date.now(), msg: '', ...(body.info && { feel: body.info.한줄평 }) };
    const rq = { url, body, tried: false }; reqs.set(p.id, rq); store('readwrite', s => s.put(rq, reqKey(p.id)), 'kv').catch(() => {});
  }
  catch (e) { p.error = e.message; }
  await save(p); if (cur === p) render(); else renderSide();
  poll(p);
}
const polling = new Set();
async function poll(p) {
  if (!p.job || polling.has(p.id)) return;
  polling.add(p.id);
  try {
    while (p.job) {
      await sleep(1500);
      let r;
      try { r = await api('/api/job/' + p.job.id); }
      catch (e) {
        if (e.status === 401) return;
        const rq = e.status === 404 && await reqOf(p.id);
        if (rq && !rq.tried) {   // 서버가 잠들었다 깨거나 새로 배포돼 작업이 사라짐 → 한 번만 다시 요청
          rq.tried = true; store('readwrite', s => s.put(rq, reqKey(p.id)), 'kv').catch(() => {});
          try { p.job.id = (await api(rq.url, rq.body)).job; p.job.msg = '서버가 다시 켜져서 처음부터 다시 요청했어요'; if (cur === p) $('#note').innerHTML = trackNote(p); save(p); continue; }
          catch (e2) { r = { status: 'error', error: e2.message }; }
        }
        else if (e.status === 404 || Date.now() - p.job.at > 15 * 60e3) r = { status: 'error', error: e.message };
        else continue;   // 잠깐 끊김·서버 깨는 중 → 계속 기다림
      }
      if (r.status === 'run') {
        if (r.msg !== p.job.msg) { p.job.msg = r.msg; if (cur === p) $('#note').innerHTML = trackNote(p); }
        continue;
      }
      const job = p.job; p.job = null; reqForget(p.id);
      if (r.status === 'error') p.error = r.error; else finish(p, job, r.result);
      await save(p); if (cur === p) render(); else renderSide();
    }
  } finally { polling.delete(p.id); }
}
function finish(p, job, res) {
  const made = new Date().toLocaleString('ko-KR');
  if (job.kind === 'guide') {
    let n = 0;
    for (let [k, v] of Object.entries(res)) {   // 사람이 이미 적은 칸은 덮어쓰지 않는다
      if (!v || p.info[k] || (k === '분야' && !AREAS.includes(v))) continue;
      if (k === '플랫폼') v = PLATFORMS.find(x => x === String(v).replace(/\s/g, '')) || v;   // '디너의 여왕' → '디너의여왕'
      p.info[k] = v; n++;
    }
    if (p.draft && n) p.dirty = true;
    toast(n ? `가이드에서 ${n}칸을 채웠어요` : '새로 채울 칸이 없었어요', 4000);
    return;
  }
  if (res.filled && !(p.info.지도 || '').trim()) p.info.지도 = res.filled;   // 주소 칸이 비어 서버가 네이버에서 찾아 넣은 주소
  p.prevDraft = res.first ? { ...res.first, made, revision: 0 } : p.draft; p.undone = false;
  p.draft = { ...res.draft, made, revision: job.kind === 'revise' ? (p.draft?.revision || 0) + 1 : 0, auto: res.auto || 0 };
  p.warns = res.warns; p.copied = p.copiedText = p.savedPhotos = p.titleCopied = false; p.dirty = false;
  if (job.kind === 'draft') { p.mediaChanged = false; if (p.voice) p.voice = { who: p.voice.who, say: [], of: [] }; }   // 새 초안에 예전 문장(바뀌기 전 가격 등)을 읽지 않게
  if (job.feel != null) p.draftFeel = job.feel;   // 이 초안이 본 질문 답·느낀 점 (바뀌면 feelBox)
  sel = null;
  if (job.kind === 'draft' && cur === p) tab = 'draft';
  if (navigator.vibrate) navigator.vibrate(60);
  toast((job.kind === 'revise' ? '고쳤어요 · 마음에 안 들면 되돌리기' : res.auto ? `초안이 나왔어요 · 고칠 것 ${res.auto}건은 자동으로 고쳤어요 (처음 초안은 되돌리기)` : '초안이 나왔어요') +
    (res.filled ? ` · 주소는 네이버에서 찾아 넣었어요 (${res.filled}) — 다르면 정보 칸에서 고쳐 주세요` : ''), res.filled ? 8000 : 5000);
}
async function recheck(p, d = p.draft) {
  try {
    const r = await api('/api/check', { info: infoFor(p), draft: d });
    p.draft = { ...r.draft, made: d.made, revision: d.revision }; p.warns = [...r.warns, ...(p.warns || []).filter(w => /^(AI 한도나 시간이|지금 글 잘 쓰는)/.test(w))]; p.dirty = false;   // 점검을 못 했다·예비 AI 로 썼다는 안내는 AI 로 고칠 때까지 남긴다
    return true;
  } catch (e) { p.error = e.message; return false; }
}
async function makeDraft(p) {
  p.error = '';
  $('#dock').innerHTML = `<div class="busy"><b>사진을 줄이는 중…</b><div class="flow"></div></div>`;
  const side = p.media.length > 30 ? 640 : 768, media = [];   // 768 이면 글 품질은 같고 LTE 전송이 절반
  let total = 0;
  for (const m of p.media) {
    let b64 = null;
    try { b64 = (await still(m, side, .8)).split(',')[1]; } catch {}
    let cut = null;   // 영상이면 장면 모음도 (릴스는 이걸 보고 좋은 구간을 고른다)
    if (m.kind === '영상' && m.blob && (isReels(p) || both(p))) try { cut = await sheet(m); } catch {}
    total += (b64?.length || 0) + (cut?.b64.length || 0);
    media.push({ name: m.id, kind: m.kind, b64, ...(cut && { sheet: cut.b64, dur: cut.dur, lo: cut.lo }) });
  }
  if (total > MAX_B64) { p.error = '사진이 너무 많아요. 30장 정도로 줄여 주세요.'; render(); return; }
  if (both(p)) {   // 둘 다: 같은 사진으로 인스타 글을 하나 더 만들고 두 초안을 함께 요청 (사진 줄이기는 한 번만)
    p.info.채널 = '블로그';
    const r = newPost(); r.media = [...p.media]; r.info = { ...structuredClone(p.info), 채널: '인스타' }; save(r);
    startJob(r, 'draft', '/api/draft', { info: infoFor(r), media });
    toast('블로그 글과 인스타 릴스를 함께 만들어요 · 목록에 글이 2개 생겨요', 5000);
  }
  startJob(p, 'draft', '/api/draft', { info: infoFor(p), media });
}
// [바뀐 내용 반영하기]: 바뀐 줄만 알려 그 사실이 들어간 곳만 고치게 한다 (고치기는 '요청한 부분만' 고치므로 무엇이 바뀌었는지 적어야 반영됨)
function feelFix(p) {
  const lines = t => (t || '').split('\n').map(x => x.trim()).filter(Boolean), was = lines(p.draftFeel), now = lines(feeling(p));
  const add = now.filter(x => !was.includes(x)), gone = was.filter(x => !now.includes(x));
  const say = (k, xs) => xs.length ? `\n[${k}]\n${xs.join('\n')}` : '';
  startJob(p, 'revise', '/api/revise', { info: infoFor(p), draft: p.draft,
    request: `작성자가 질문 답·느낀 점을 바꿨어. 바뀐 사실이 들어가야 할 ${p.draft.kind === 'reels' ? '장면 자막·캡션' : '문단'}만 고치고 나머지는 그대로 둬. 예전 내용은 이제 맞지 않으니 글에서 지금 내용으로 바꾸거나 빼 줘.${say('지금 내용', add)}${say('예전 내용', gone)}` });
}
const ask = (p, q) => q.trim() && (learnStyle(p, q.trim()), true) && startJob(p, 'revise', '/api/revise', { info: infoFor(p), draft: p.draft, request: q.trim() });
const guide = (p, text) => text.trim().length >= 10 ? startJob(p, 'guide', '/api/guide', { text }) : toast('가이드 글을 먼저 복사해 주세요', 4000);

document.addEventListener('click', async e => {
  const el = e.target.closest('[data-act]');
  if (!el || el.disabled) return;
  const p = cur, act = el.dataset.act, i = +el.dataset.i;
  if (p?.job && !BUSY_OK.has(act)) { e.preventDefault(); return toast('지금 작업이 끝난 뒤 눌러 주세요'); }
  if (/^(new|pick|pickMore)$/.test(act)) wake();
  if (act === 'new') open(newPost());   // 파일 창은 사진 칸의 [사진·영상 고르기]나 끌어다 놓기로 (사용자 요청 2026-12-19)
  else if (act === 'open') open(posts.find(x => x.id === el.dataset.id));
  else if (act === 'back') history.back();
  else if (act === 'delete') { await toTrash([p]); render(); }
  else if (act === 'pickMode') picking ? pickEnd() : pickStart();
  else if (act === 'pickOne') { const id = el.dataset.id; picked.has(id) ? picked.delete(id) : picked.add(id); renderSide(); $(`[data-act=pickOne][data-id="${id}"]`)?.focus({ preventScroll: true }); }
  else if (act === 'pickAll') { const s = shownPosts(), all = s.every(x => picked.has(x.id)); s.forEach(x => all ? picked.delete(x.id) : picked.add(x.id)); renderSide(); $('[data-act=pickAll]')?.focus({ preventScroll: true }); }
  else if (/^(listTab|listChan|listAll|listArea|listNear|listMonth|moreAreas)$/.test(act)) {
    const v = el.dataset.v, n = picked.size;
    if (act === 'listMonth') lMonths[v] = el.getAttribute('aria-expanded') !== 'true';
    else if (act === 'moreAreas') lMoreAreas = true;
    else {
      if (act === 'listTab') lTab = v; else if (act === 'listChan') lChan = v; else if (act === 'listArea') lArea = v; else { if (act === 'listNear') lTab = 'doing'; lChan = lArea = ''; }
      picked.clear(); if (n) toast('보이는 글이 바뀌어서 고른 것을 비웠어요', 4000);
    }
    renderSide(); (act === 'moreAreas' ? $('.areas [aria-pressed=true]') : $(`[data-act=${act}][data-v="${CSS.escape(v || '')}"]`))?.focus({ preventScroll: true });
    if (/^list(Near|All)$/.test(act)) $(`[data-act=listTab][data-v=${lTab}]`)?.focus({ preventScroll: true });
    if (/^list(Tab|Chan|All|Area|Near)$/.test(act)) seeArea();
  }
  else if (act === 'pickTrash') {
    const list = shownPosts().filter(x => picked.has(x.id));
    if (!list.length) return;
    const pub = list.filter(x => x.url).length;   // 많이 고르거나 발행한 글이 들어 있으면 한 번 묻는다
    const why = [list.some(x => x.job) && '초안을 만드는 중인 글이 있어요.', pub && `발행한 글 ${pub}개가 들어 있어요. 네이버·인스타에 올린 글은 그대로 있어요.`,
      lChan && list.some(x => inChan(x, '블로그') && inChan(x, '인스타')) && '블로그와 인스타를 함께 만들 글은 양쪽에서 사라져요.'].filter(Boolean);
    if ((why.length || list.length >= 10) && !confirm([...why, `글 ${list.length}개를 휴지통으로 옮길까요? ${TRASH_MS / 864e5}일 뒤 지워져요.`].join('\n'))) return;
    await toTrash(list); pickEnd();
  }
  else if (act === 'untrash') {
    const q = trash.find(x => x.id === el.dataset.id); if (!q) return;
    delete q.trashed; await save(q); trash = trash.filter(x => x !== q); posts.push(q); posts.sort((a, b) => b.created - a.created);
    toast('되살렸어요'); render();
  }
  else if (act === 'purge' || act === 'purgeAll') {
    const list = act === 'purge' ? trash.filter(x => x.id === el.dataset.id) : trash;
    if (!list.length || !confirm(act === 'purge' ? `'${titleOf(list[0])}' 글을 지금 지울까요? 되살릴 수 없어요.` : `휴지통의 글 ${list.length}개를 모두 지울까요? 되살릴 수 없어요.`)) return;
    for (const q of list) { await dbDel(q.id); syncDrop(q); }   // 다른 기기에서도 지워지게 (sync.js)
    trash = trash.filter(x => !list.includes(x)); render();
  }
  else if (act === 'tab') {
    tab = el.dataset.v; sel = null;
    if (tab === 'draft' && p.dirty) { await recheck(p); save(p); }
    render(); scrollTo(0, 0);
  }
  else if (act === 'pick') $('#picker').click();
  else if (act === 'pickMore') { $('#picker').click(); tab = 'info'; render(); }
  else if (act === 'msel') {
    if (mSel !== null && mSel !== i) {   // 두 번째로 누른 자리로 옮기기
      const [m] = p.media.splice(mSel, 1); p.media.splice(i, 0, m); mSel = null;
      if (p.draft) p.mediaChanged = true;
      save(p);
    } else mSel = mSel === i ? null : i;
    renderMain();
  }
  else if (act === 'mdel') { p.media.splice(mSel, 1); mSel = null; if (p.draft) p.mediaChanged = true; save(p); render(); }
  else if (act === 'qa') {   // 짧다는 경고에서: 정보 탭의 질문으로, 비어 있는 첫 칸에 커서
    tab = 'info'; render();
    const q = $('#qa'); q.scrollIntoView({ behavior: 'smooth', block: 'start' });
    ([...q.querySelectorAll('input')].find(x => !x.value) || q.querySelector('input'))?.focus({ preventScroll: true });
  }
  else if (act === 'feel') { const f = $('#feel'); f.scrollIntoView({ behavior: 'smooth', block: 'center' }); f.querySelector('input')?.focus({ preventScroll: true }); }
  else if (act === 'draft' || act === 'redraft') makeDraft(p);
  else if (act === 'cardOk') { p.cardOk = p.draft.cardRead; save(p); renderMain(); }
  else if (act === 'feelFix') feelFix(p);   // 다시 쓰기 전 초안은 [되돌리기]로 살릴 수 있다
  else if (act === 'pasteGuide') {
    try { const t = await navigator.clipboard.readText(); $('[data-guide]').value = t; guide(p, t); }
    catch { toast('붙여넣기가 막혔어요. 아래 칸을 길게 눌러 붙여넣어 주세요', 5000); $('[data-guide]')?.focus(); }
  }
  else if (act === 'blk') { if (sel !== i) { sel = i; renderMain(); $(`.blk[data-i="${i}"]`)?.scrollIntoView({ block: 'nearest', behavior: 'smooth' }); } }
  else if (act === 'ask') ask(p, el.dataset.q);
  else if (act === 'prefill') { const a = $('#askIn'); a.value = el.dataset.q; a.focus(); }
  else if (act === 'cut') {
    const d = structuredClone(p.draft), b = d.blocks[i];
    if (el.dataset.k === 'text') b.text = ''; else b.media = null;
    if (!b.text && !b.media) d.blocks.splice(i, 1);
    d.revision = (d.revision || 0) + 1;
    const old = p.draft; sel = null;
    if (await recheck(p, d)) { p.prevDraft = old; p.undone = false; p.copied = p.copiedText = p.titleCopied = false; toast('뺐어요 · 되돌리기로 다시 살릴 수 있어요'); }
    await save(p); render();
  }
  else if (act === 'undo') {
    [p.draft, p.prevDraft] = [p.prevDraft, p.draft]; p.undone = !p.undone;
    await recheck(p); await save(p); render(); toast(p.undone ? '한 단계 되돌렸어요' : '다시 앞으로 돌렸어요');
  }
  else if (act === 'ship') {
    if (p.dirty && !(await recheck(p))) return render();
    if (cur !== p) return;
    shipDialog(p); if (!$('#ship').open) $('#ship').showModal();   // [전체 단계로]는 열린 창 안에서
  }
  else if (act === 'copyText') await copyBody(p, p.copiedText);
  else if (act === 'twin') twin(p);
  else if (act === 'forgetStyle') { const all = styles(); delete all[styleKey(p)]; localStorage.style = JSON.stringify(all); render(); toast('기억한 말투를 지웠어요'); }
  else if (act === 'cal') calendar(p);
  else if (act === 'submit') { await copy(p.url); toast('글 주소를 복사했어요 · 체험단 사이트에서 [리뷰 등록]에 붙여넣으세요', 6000); }
  else if (act === 'igSetup') igSetup();
  else if (act === 'igSave') await igSave(el);
  else if (act === 'myStyle') myStyle();
  else if (act === 'myInsta') myInsta();
  else if (act === 'myInstaSave') {
    const v = $('#myInIn').value.trim().replace(/^https?:\/\/(www\.)?instagram\.com\//, '').replace(/[/?].*$/, '').replace(/^@*/, '');
    if (!/^[A-Za-z0-9._]{1,30}$/.test(v)) return toast('인스타 계정 이름을 영문·숫자로 넣어 주세요 (예: @my_food)', 5000);
    localStorage.myInsta = '@' + v; $('#ig').close(); renderSide(); toast('다음 블로그 초안부터 글 끝에 인스타 안내가 들어가요', 5000);
  }
  else if (act === 'myInstaOff') { localStorage.removeItem('myInsta'); $('#ig').close(); renderSide(); toast('글 끝 인스타 안내를 껐어요'); }
  else if (act === 'perf') { open(null, false); view = 'perf'; perfYm = null; history.pushState({ perf: 1 }, ''); render(); scrollTo(0, 0);
    igRefresh().then(() => view === 'perf' && !$('#mCoup')?.closest('.stats').contains(document.activeElement) && ![...document.querySelectorAll('.perf .stats input')].some(i => i.value !== i.defaultValue) && render()); }
  else if (act === 'perfYm') { perfYm = el.dataset.v; render(); }
  else if (act === 'perfKind') { localStorage.perfKind = el.dataset.v; render(); }
  else if (act === 'perfSave') {
    const all = JSON.parse(localStorage.monthly || '{}'), ym = el.dataset.v;   // 고친 칸만 저장: 화면을 열어 둔 사이 다른 기기에서 온 숫자를 예전 값·빈칸으로 덮지 않게 (평가 V04 P0-4)
    for (const [id, k] of [['#mCoup', 'coupang'], ['#mAd', 'adpost'], ['#mApply', 'apply'], ['#mNb', 'neighbors'], ['#mVis', 'visitors']])
      if ($(id).value !== $(id).defaultValue) all[ym] = { ...all[ym], [k]: $(id).value.replace(/[^\d]/g, '') };
    monthlySet(all); render(); toast('이달 숫자를 저장했어요');
  }
  else if (act === 'copyPortfolio') toast(await copy(portfolio(posts, channel())) ? '최근 리뷰 목록을 복사했어요 · 체험단 신청서에 붙여넣으세요' : '복사가 막혔어요', 5000);
  else if (act === 'myStyleSave') await myStyleSave(el);
  else if (act === 'myStyleOff') { localStorage.removeItem('myStyle'); $('#ig').close(); render(); toast('배운 말투를 지웠어요'); }
  else if (act === 'igOff') { igStore(''); ['igUser', 'igAt'].forEach(k => localStorage.removeItem(k)); $('#ig').close(); renderSide(); p && $('#ship').open && shipDialog(p); toast('인스타 연결을 끊었어요'); }
  else if (act === 'igReview') await igReview(p, el);
  else if (act === 'igCheck') await igCheck(p);
  else if (act === 'hook' || act === 'clip') {   // 훅 고르기·클립 시작 지점: AI 없이 바로 (서버 /api/check 로 다시 검사)
    const d = structuredClone(p.draft), old = p.draft;
    if (act === 'hook') d.blocks[0].text = el.dataset.v;
    else { const b = d.blocks[i]; b.start = Math.max(0, (b.start || 0) + +el.dataset.v); if (!b.start) delete b.start; }
    if (await recheck(p, d)) { p.prevDraft = old; p.undone = false; p._reel = null; }
    await save(p); renderMain();
  }
  else if (act === 'after') { p.after = { ...(p.after || {}), [el.dataset.v]: el.checked }; save(p); }
  else if (act === 'attach') {
    const v = el.dataset.v, a = new Set(p.attached || []);
    el.checked ? a.add(v) : a.delete(v); p.attached = [...a]; save(p);
    el.closest('li').classList.toggle('did', attachList(p.info).every(x => a.has(x)));
  }
  else if (act === 'saveViews') {
    const v = $('#viewsIn').value.replace(/[^\d]/g, '');
    p.stats = { ...(p.stats || {}), views: v ? +v : undefined, at: Date.now() }; await save(p);
    toast(v ? '조회수를 적었어요' : '조회수를 지웠어요'); shipDialog(p); renderSide(); $('#note').innerHTML = trackNote(p);
  }
  else if (act === 'igStats') {
    el.disabled = true;
    try {
      const { n, err } = await igFetch([p]);
      if (!n) throw new Error(err);
      if (cur === p && $('#ship').open) shipDialog(p);
      renderSide(); toast('인스타 성과를 불러왔어요');
    } catch (e) { toast(e.message, 7000); } finally { el.disabled = false; }
  }
  else if (act === 'labelOk') { p.labelOk = el.checked ? Date.now() : 0; if (!el.checked && p.after?.label) delete p.after.label;   // 예전 체크(after.label)도 함께 끔 (디자인 재검토: 체크칸 하나로)
    await save(p); renderSide(); $('#note').innerHTML = trackNote(p); }
  else if (act === 'igStatsAll') {   // 평가 V02 3단계: 올린 릴스 성과를 한 번에 (20개씩)
    el.disabled = true;
    try {
      const { n, err } = await igFetch(posts.filter(igHas));
      render(); toast(n ? `릴스 ${n}편의 성과를 불러왔어요${err ? ' (일부는 못 불러왔어요)' : ''}` : err, 6000);
    } catch (e) { toast(e.message, 7000); } finally { el.disabled = false; }
  }
  else if (act === 'copyReport') toast(await copy(resultReport(p)) ? '결과 보고 문구를 복사했어요 · 업체 문자·카톡에 붙여넣어 보내세요' : '복사가 막혔어요', 5000);
  else if (act === 'igPost') await igPost(p, el);
  else if (act === 'reelPlay') {
    reelRun++; const me = reelRun, said = voiceWho(p) && voiceBlob(p), srcs = await reelSources(p); await sleep(50);   // 먼저 다 불러 둬야 소리와 장면이 맞는다
    const cv = $('#reelCv'); if (me !== reelRun || cur !== p || !cv) return;
    musicPlay(musicOf(p)); if (musicEl && said) musicEl.volume = .15;
    voicePlay(said); const mine = musicEl, talk = voiceEl;   // 다시 누르면 새로 튼 소리는 끄지 않는다
    runReel(p, cv, srcs).then(() => { if (musicEl === mine) musicPlay(''); if (voiceEl === talk) voicePlay(null); });
  }
  else if (act === 'voice') await voicePick(p, el.dataset.v);
  else if (act === 'voiceMake') voiceRun(p, voiceWho(p));
  else if (act === 'voicePlay') { musicPlay(''); voicePlay(voiceEl ? null : voiceBlob(p)); }
  else if (act === 'voiceRec') await voiceRec(p);
  else if (act === 'music') { p.music = localStorage.music = el.dataset.v; save(p); renderMain(); musicPlay(p.music, 5); }
  else if (act === 'reelSave') {
    el.disabled = true; toast('릴스 영상을 만드는 중이에요 · 화면을 켜 둔 채 기다려 주세요', 60000);
    try {
      if (el.dataset.v === 'new') p._reel = null;
      if (!reelReady(p)) await makeReel(p);   // 이미 만든 영상은 다시 만들지 않고 바로 저장
      if (cur !== p) return toast(goneMade(p) + '[영상 만들어 저장]을 누르면 바로 저장돼요', 8000);   // 다른 글 위에 이 글의 저장 창을 띄우지 않는다
      const f = p._reel;
      await saveFiles([f]);
      p.savedPhotos = true; save(p); shipDialog(p);
      toast(f.name.endsWith('webm') ? '영상을 저장했어요 (webm). 인스타가 못 읽으면 [사진만 저장]으로 인스타 편집기에서 만드세요' : '릴스 영상을 저장했어요', 6000);
    } catch (err) {
      if (reelReady(p)) { shipDialog(p); toast('영상은 만들어 뒀어요 · [영상 저장]을 누르면 바로 저장돼요', 6000); }
      else { toast(reelErr(err, '이 브라우저는 영상 만들기를 못 해요. [사진만 저장]을 써 주세요'), 8000); el.disabled = false; }
    }
  }
  else if (act === 'piece') { shipPieces(p); }
  else if (act === 'copyMeta') { const ok = await copy(el.dataset.v); toast(ok ? '복사했어요 · 네이버 영상 창의 칸에 붙여넣으세요' : '복사가 막혔어요. 칸의 글을 길게 눌러 복사해 주세요', ok ? 2500 : 5000); }
  else if (act === 'openSet') { p.openFields = true; render(); $('#settings')?.scrollIntoView({ block: 'start' }); }
  else if (act === 'pieceGo') {
    const all = pieces(p.draft), k = Math.min(p.piece || 0, all.length - 1);
    if (el.dataset.v === '-1') { p.piece = Math.max(0, k - 1); save(p); return shipPieces(p); }
    if (!(await copyRich(all[k].text))) return toast('복사가 막혔어요. 아래 글을 길게 눌러 복사해 주세요', 5000);
    if (all[k].title) p.titleCopied = true;
    if (k === all.length - 1) {
      p.piece = 0; p.copiedText = p.copied = true; save(p);
      toast('마지막 조각을 복사했어요 · 붙여넣고 발행한 뒤 글 주소를 넣어 주세요', 5000);
      shipDialog(p); renderSide(); $('#note').innerHTML = trackNote(p); $('.post-head .track').outerHTML = track(p);
      return;
    }
    p.piece = k + 1; save(p); toast(`${all[k].title ? '제목' : '문단'}을 복사했어요 · 네이버에 붙여넣으세요`, 2500); shipPieces(p);
  }
  else if (act === 'copyTitle') {   // 링크는 그대로 새 탭으로 열리고, 그사이 제목을 복사한다
    if (await copy(p.draft.title)) { p.titleCopied = true; save(p); toast('제목을 복사했어요 · 네이버 제목 칸에 붙여넣으세요', 4000); shipDialog(p); }
    else toast('제목 복사가 막혔어요. 네이버에서 직접 적어 주세요', 5000);
  }
  else if (act === 'pasteUrl') {
    try { $('#urlIn').value = (await navigator.clipboard.readText()).trim(); await saveUrl(p); }
    catch { toast('붙여넣기가 막혔어요. 칸을 길게 눌러 붙여넣고 [주소 저장]을 눌러 주세요', 5000); $('#urlIn').focus(); }
  }
  else if (act === 'saveUrl') await saveUrl(p);
  else if (act === 'copyUrl') toast(await copy(p.url) ? '글 주소를 복사했어요' : '복사가 막혔어요. 다시 눌러 주세요', 4000);
  else if (act === 'backup') backupFile();
  else if (act === 'iosOff') { localStorage.iosHintOff = 1; $('#iosCard')?.remove(); }
  else if (act === 'restore') $('#restore').click();
  else if (act === 'savePhotos') {
    toast('사진 위치정보를 지우는 중…', 20000);
    let kept = 0;
    const files = [];
    for (const [k, mm] of usedMedia(p.draft).entries()) {
      const m = p.media.find(x => x.id === mm.file);
      if (!m?.blob) { kept++; continue; }   // 다른 기기에만 있는 사진
      const base = `${fileStem(p)}_${pad(k + 1)}`;
      if (m.kind === '사진') {
        try {   // 다시 그려 저장하면 위치정보(EXIF)가 빠진다. 4096px 넘는 사진만 살짝 줄어듦
          const blob = await (await fetch(await still(m, 4096, .92))).blob();
          files.push(new File([blob], base + '.jpg', { type: 'image/jpeg' })); continue;
        } catch { kept++; }
      }
      files.push(new File([m.blob], `${base}.${m.name.split('.').pop()}`, { type: m.blob.type }));
    }
    toast(kept ? `${kept}장은 원본 그대로 저장돼요 (위치정보가 남을 수 있어요)` : '위치정보를 지웠어요', 4000);
    try {
      if (cur !== p) return toast('다른 글로 옮겨서 사진을 저장하지 않았어요 · 그 글에서 다시 눌러 주세요', 6000);
      await saveFiles(files);
      p.savedPhotos = true; save(p); shipDialog(p);
    } catch (err) { if (err.name !== 'AbortError') toast('사진 저장이 막혔어요. 다시 눌러 주세요'); }
  }
});
async function saveUrl(p) {
  const v = $('#urlIn').value.trim();
  if (p.draft?.kind === 'reels' ? !INSTA_URL.test(v) : !NAVER_URL.test(v)) { toast(p.draft?.kind === 'reels' ? '인스타 릴스 주소를 넣어 주세요 (instagram.com/…)' : '네이버 블로그 글 주소를 넣어 주세요 (blog.naver.com/…)', 5000); return; }
  if (p.url && igCode(p.url) !== igCode(v)) delete p.igPosted;   // 다른 게시물로 바꿨으면 번호도 새로 찾는다
  p.url = v; p.doneAt ||= Date.now(); await save(p);
  const miss = attachList(p.info).filter(x => !(p.attached || []).includes(x));
  const msg = miss.length ? `발행 완료로 표시했어요 · 가이드 필수 첨부(${miss.join(', ')})를 넣었는지 확인해 주세요` : '발행 완료로 표시했어요 · 목록의 [발행 완료]에 모여요', ms = miss.length ? 7000 : 4000;
  toast(msg, ms);
  shipDialog(p); renderSide(); $('#note').innerHTML = trackNote(p); $('.post-head .track').outerHTML = track(p);
  if (!igTok || !igHas(p)) return;
  try {   // 링크를 넣으면 성과도 바로 (2026-12-28 사용자 요청)
    const { n, err } = await igFetch([p]);
    toast(n ? `성과도 불러왔어요 · ${msg}` : `주소는 저장했어요 · ${err}`, n ? ms : 8000);
  } catch (e) { return toast(`주소는 저장했어요 · 성과는 못 불러왔어요: ${e.message}`, 8000); }
  renderSide(); if (cur === p && $('#ship').open && !reelMaking) shipDialog(p);
}
async function copyBody(p, again) {
  const hard = (p.warns || []).some(s => /표시 문구|쿠팡 링크/.test(s));
  if (hard && !confirm('광고 표시 문구나 쿠팡 링크가 빠져 있어요. 대가를 받은 글이면 표시 문구가 꼭 있어야 해요. 그래도 복사할까요?')) return;
  const reel = p.draft.kind === 'reels', what = reel ? '캡션' : '본문';
  if (await copy(reel ? exportCaption(p.draft, localStorage.igUser) : exportText(p.draft))) { p.copiedText = p.copied = true; toast(again ? `${what}을 다시 복사했어요` : reel ? '캡션을 복사했어요 · 인스타 캡션 칸에 붙여넣으세요' : '본문을 복사했어요 · 네이버 본문 칸에 붙여넣으세요', 4000); }
  else toast('복사가 막혔어요. [본문 복사]를 눌러 주세요');
  save(p); shipDialog(p); renderSide(); $('#note').innerHTML = trackNote(p); $('.post-head .track').outerHTML = track(p);
}
document.addEventListener('toggle', e => { if (cur && e.target.parentElement?.id === 'settings') cur.openFields = e.target.open; }, true);   // 다시 그려도 펼친 채로
document.addEventListener('keydown', e => {
  if (e.key === 'Escape' && picking && !document.querySelector('dialog[open]')) pickEnd();
  if ((e.key === 'Enter' || e.key === ' ') && e.target.matches('.blk[role=button]')) { e.preventDefault(); e.target.click(); }
});
document.addEventListener('submit', e => {
  if (e.target.id !== 'askForm') return;
  e.preventDefault();
  if (cur?.job) return toast('지금 작업이 끝난 뒤 눌러 주세요');
  ask(cur, $('#askIn').value);
});
document.addEventListener('input', e => {
  if (cur && e.target.dataset.q) {   // 인터뷰 질문 답
    const p = cur, a = { ...(p.info.답 || {}) }, v = e.target.value.trim();
    v ? a[e.target.dataset.q] = v : delete a[e.target.dataset.q];
    p.info.답 = a;
    if (p.draft) p.dirty = true;
    const n = $('#qaN'); if (n) n.textContent = `${answers(p).length}/${questions(p).length} 답함`;
    return saveSoon(p), refreshDock();
  }
  if (cur?.draft && e.target.dataset.say) {   // 릴스 음성: 읽을 문장 고치기
    const p = cur, i = +e.target.dataset.say, say = sayOf(p), spots = voiceSpots(p.draft); say[i] = e.target.value.replace(/\s+/g, ' ').trim();
    p.voice = { ...p.voice, say, of: spots.map(x => x.k) }; voicePlay(null);
    e.target.nextElementSibling.outerHTML = sayHint(say[i], spots[i].sec); $('#vcActs').innerHTML = voiceActs(p);
    return saveSoon(p);
  }
  const p = cur, k = e.target.dataset.f;
  if (!p || !k) return;
  p.info[k] = e.target.value.trim();
  if (k === '플랫폼') document.querySelectorAll('input[name=플랫폼]').forEach(r => r.checked = false);
  if (p.draft) p.dirty = true;
  saveSoon(p); refreshDock();
  if (k === '대상') { $('.bar-title').firstChild.textContent = titleOf(p); renderSide(); }
});
document.addEventListener('change', e => {
  const p = cur, t = e.target;
  if (!p || !t.name) return;
  if (t.name === '느낌칩') {
    const s = new Set(p.info.느낌칩 || []); t.checked ? s.add(t.value) : s.delete(t.value); p.info.느낌칩 = [...s];
    saveSoon(p); refreshDock(); return;
  }
  p.info[t.name] = t.value;
  if (t.name === '채널') localStorage.lastChannel = t.value;   // 다음 새 글도 같은 곳으로
  if (p.draft) p.dirty = true;
  save(p); render();
});
document.addEventListener('paste', e => {
  if (!e.target.matches('[data-guide]') || cur?.job) return;
  setTimeout(() => guide(cur, e.target.value), 0);
});
$('#restore').addEventListener('change', async e => {
  const f = e.target.files[0]; e.target.value = '';
  if (!f) return;
  try {
    const j = JSON.parse(await f.text());
    if (j.app !== 'blogdoumi' || !Array.isArray(j.posts)) throw 0;
    let n = 0;
    for (const x of j.posts) {
      if (!x?.id || !x.info) continue;
      const old = posts.find(q => q.id === x.id);
      if (old && (old.updated || 0) >= (x.updated || 0)) continue;   // 이 기기 것이 더 새것이면 그대로
      const rec = { ...x, media: old?.media || [], job: null, syncRev: old?.syncRev || 0, syncDirty: true };   // 이 기기에 있던 사진은 지키기, 내 계정에도 다시 보낸다
      await dbPut(rec); posts = posts.filter(q => q.id !== x.id); posts.push(rec); n++;
    }
    let m = 0;   // 달별 숫자: 이 기기에 빈 칸만 채운다 (이 기기에 적은 값이 이김. 이달 칸은 팔로워 때문에 늘 있어 달째로 보면 못 채운다)
    if (j.monthly && typeof j.monthly === 'object' && !Array.isArray(j.monthly)) {
      const mine = JSON.parse(localStorage.monthly || '{}');
      for (const [ym, v] of Object.entries(j.monthly)) if (/^\d{4}-\d{2}$/.test(ym) && v && typeof v === 'object' && !Array.isArray(v)) {
        const add = Object.entries(v).filter(([k, x]) => (x || x === 0) && !mine[ym]?.[k]);
        if (add.length) { mine[ym] = { ...mine[ym], ...Object.fromEntries(add) }; m++; }
      }
      if (m) monthlySet(mine);
    }
    posts.sort((a, b) => b.created - a.created); render(); if (n) sync();
    toast(n || m ? `글 ${n}개${m ? `·달별 숫자 ${m}달` : ''}을 불러왔어요${n ? '. 사진은 다시 골라 주세요' : ''}` : '새로 불러올 글이 없었어요 (이미 같은 글이 있음)', 5000);
  } catch { toast('먹놀키 헬퍼 백업 파일이 아니에요', 5000); }
});
// 사진 끌어다 놓기 (PC): 파일을 끌고 들어오면 사진 칸을 강조, 놓으면 지금 글(목록이면 새 글)에 넣는다
const hasFiles = e => [...(e.dataTransfer?.types || [])].includes('Files');
let dragN = 0;
addEventListener('dragenter', e => { if (hasFiles(e)) { dragN++; document.body.classList.add('dragging'); } });
addEventListener('dragleave', e => { if (hasFiles(e) && --dragN <= 0) { dragN = 0; document.body.classList.remove('dragging'); } });
addEventListener('dragover', e => { if (hasFiles(e)) { e.preventDefault(); e.dataTransfer.dropEffect = 'copy'; } });
addEventListener('drop', e => {
  if (!hasFiles(e)) return;
  e.preventDefault(); dragN = 0; document.body.classList.remove('dragging');
  const files = [...e.dataTransfer.files].filter(f => /^(image|video)\//.test(f.type) || /\.(jpe?g|png|webp|heic|heif|mp4|mov)$/i.test(f.name));
  if (!files.length) return toast('사진·영상 파일만 넣을 수 있어요', 4000);
  if (cur?.job) return toast('지금 작업이 끝난 뒤 넣어 주세요');
  const p = cur || newPost();
  if (cur !== p) open(p); else if (tab !== 'info') { tab = 'info'; render(); }
  addFiles(p, files);
});
$('#picker').addEventListener('change', e => { const f = [...e.target.files]; e.target.value = ''; addFiles(cur, f); });
setInterval(() => document.querySelectorAll('[data-since]').forEach(el => el.textContent = mmss((Date.now() - +el.dataset.since) / 1000)), 1000);
document.addEventListener('visibilitychange', () => { if (!document.hidden) { posts.forEach(poll); igRefresh(); } });   // 폰 화면을 다시 켜면 바로 확인

// ---------- 따라하기 (처음 쓰는 사람에게 실제 화면 위에서 순서대로 안내) ----------
// 사용법 가이드(capture_guide.py)의 단계와 같은 순서. 지금 화면에 보이는 첫 번째 '안 본' 단계를 밝힌다.
const TIPS = [
  { id: 'new', sel: '[data-act="new"]', when: () => !cur, go: 1, t: '여기를 눌러 새 글을 시작하세요. 사진·영상은 다음 화면에서 고르거나, PC 에서는 파일을 끌어다 놓아도 돼요.' },
  { id: 'chan', sel: '.chans', when: () => cur && tab === 'info', t: '어디에 올릴지 바꾸려면 여기서 고르세요. 네이버 블로그, 인스타 릴스, 또는 [둘 다](한 번에 두 개)예요.' },
  { id: 'type', sel: '.types:not(.chans)', when: () => cur && tab === 'info', t: '글 종류를 고르세요. 체험단 · 받은 제품 · 쿠팡 · 내 돈으로 간 곳(내돈내산) 중 하나예요. 그 아래 분야는 내 블로그 카테고리예요 — 고르면 질문·촬영 팁·글 구성이 맞춰져요.' },
  { id: 'drop', sel: '.drop', when: () => cur && !cur.media.length && tab === 'info', go: 1, t: '[사진·영상 고르기]를 눌러 블로그에 올릴 사진·영상을 고르세요. 여러 장을 한 번에 골라도 돼요. PC 에서는 파일을 여기로 끌어다 놓아도 돼요.' },
  { id: 'photos', sel: '.photos', when: () => cur?.media.length && tab === 'info', t: '고른 사진이에요. 사진 하나를 누르고 옮길 자리를 누르면 순서가 바뀌어요. [추가]로 더 넣을 수 있어요.' },
  { id: 'guide', sel: '[data-act="pasteGuide"]', when: () => cur && tab === 'info', t: '체험단 사이트의 가이드 글을 통째로 복사해 왔다면 이 버튼을 누르세요. 키워드·사진 수 칸이 저절로 채워져요. 없으면 [다음].' },
  { id: 'feel', sel: '#feel h2', when: () => cur && tab === 'info' && !feeling(cur), t: '바로 아래에서 느낀 점을 체크하세요. \'질문에 답하면 글이 길어져요\' 카드에 짧게 답하면(메뉴·가격·누구와 등) 글이 길고 생생해져요.' },
  { id: 'cal', sel: '[data-act="cal"]', when: () => cur && tab === 'info', t: '마감일이 있으면 이 버튼으로 폰 달력에 넣어 두세요. 마감을 놓치지 않아요.' },
  { id: 'draft', sel: '[data-act="draft"]', when: () => cur && !cur.draft, go: 1, t: '준비됐으면 [초안 만들기]를 누르세요 (인스타는 [릴스 초안 만들기]). 보통 20~40초 걸리고, 기다리는 동안 다른 앱을 써도 돼요.' },
  { id: 'warns', sel: '.warns, .okbox', when: () => cur?.draft && tab === 'draft', t: '올리기 전에 고칠 것이 여기 나와요. 맨 위 [모두 고치기]를 누르면 AI 가 한 번에 고쳐 줘요.' },
  { id: 'blk', sel: '.paper .blk', when: () => cur?.draft && tab === 'draft', t: '문단이나 사진을 누르면 [더 짧게] [더 자세히] [다르게 쓰기] 버튼이 나와요.' },
  { id: 'ask', sel: '#askForm', when: () => cur?.draft && tab === 'draft', t: '고칠 점을 말로 적어 보내도 돼요. 예: "가격 이야기 빼 줘". 마음에 안 들면 [되돌리기].' },
  { id: 'ship', sel: '[data-act="ship"]', when: () => cur?.draft, go: 1, t: '다 고쳤으면 오른쪽 위 [네이버에 올리기](릴스는 [인스타에 올리기])를 누르세요. 올리는 순서가 나와요.' },
  { id: 'shipSteps', sel: '#ship[open] .ship', when: () => true, t: () => cur?.draft?.kind === 'reels' ? '위에서부터 차례로 하면 끝이에요: 영상 만들어 저장 → 캡션 복사 → [확인하고 바로 올리기](인스타 연결 시) 또는 인스타에서 직접 올리기 → 릴스 주소 넣기.' : '위에서부터 차례로 하면 끝이에요: 사진 저장 → 제목 복사하고 네이버 열기 → 본문 붙여넣기(폰은 [한 조각씩 붙이기]) → 글 주소 넣기.' },
];
const coachDone = new Set(JSON.parse(localStorage.coachDone || '[]'));
let coachTip = null, coachRaf = 0;
let coachShow = false;   // [따라하기]를 눌러 다시 보는 중. 끈 기록은 그대로라 새로 열면 다시 안 나온다
const coachOff = () => localStorage.coach === 'off' && !coachShow;
// 끈 것을 로그인한 계정에 기억한다 (2026-12-24 사용자 요청. 수파베이스 회원 정보의 user_metadata.coach, 두 앱도 같은 칸)
const coachKeep = () => sb('/auth/v1/user', { method: 'PUT', body: { data: { coach: 'off' } } }).catch(() => {});   // 못 적으면 다음 로그인 연장 때 다시
function coachAcct(user) {   // sync.js setAuth 가 로그인·연장 때마다 부른다
  if (localStorage.coachUid && localStorage.coachUid !== user.id) { localStorage.removeItem('coach'); localStorage.removeItem('coachDone'); coachDone.clear(); coachShow = false; }   // 다른 계정
  localStorage.coachUid = user.id;
  if (user.user_metadata?.coach === 'off') localStorage.coach = 'off';
  else if (localStorage.coach === 'off') coachKeep();
  coachSoon();
}
const coachMark = id => { coachDone.add(id); localStorage.coachDone = JSON.stringify([...coachDone]); };
const coachEls = () => [$('.coach-ring') || Object.assign(document.createElement('div'), { className: 'coach-ring' }),
  $('.coach') || Object.assign(document.createElement('div'), { className: 'coach', role: 'dialog', ariaLabel: '따라하기' })];
function coach() {
  coachRaf = 0;
  const [ring, box] = coachEls();
  const visible = el => el && el.getClientRects().length;
  const tip = coachOff() || !$('#login').hidden ? null
    : TIPS.find(x => !coachDone.has(x.id) && x.when() && visible($(x.sel)));
  if (!tip) { ring.remove(); box.remove(); coachTip = null; return; }
  const el = $(tip.sel), host = $('dialog[open]') || document.body;
  if (ring.parentNode !== host) host.append(ring, box);
  if (coachTip !== tip) {
    coachTip = tip;
    const n = TIPS.indexOf(tip) + 1, last = n === TIPS.length;
    box.innerHTML = `<span class="n">따라하기 ${n} / ${TIPS.length}</span><p>${typeof tip.t === 'function' ? tip.t() : tip.t}</p>
      <div class="row"><button class="btn text small" data-coach="off">따라하기 끄기</button>
      <button class="btn small ${tip.go ? '' : 'primary'}" data-coach="next">${last ? '끝' : tip.go ? '건너뛰기' : '다음'}</button></div>`;
    el.scrollIntoView({ block: 'center', behavior: 'smooth' });
  }
  const r = el.getBoundingClientRect(), pad = 6, vw = innerWidth, vh = innerHeight;
  Object.assign(ring.style, { left: r.left - pad + 'px', top: r.top - pad + 'px', width: r.width + pad * 2 + 'px', height: r.height + pad * 2 + 'px' });
  const bh = box.offsetHeight, bw = box.offsetWidth;
  const top = r.bottom + pad + 10 + bh < vh ? r.bottom + pad + 10 : r.top - pad - 10 - bh > 0 ? r.top - pad - 10 - bh : vh - bh - 12;
  Object.assign(box.style, { top: top + 'px', left: Math.max(12, Math.min(vw - bw - 12, r.left + r.width / 2 - bw / 2)) + 'px' });
}
const coachSoon = () => { if (!coachRaf) coachRaf = requestAnimationFrame(coach); };
new MutationObserver(coachSoon).observe(document.body, { childList: true, subtree: true });
addEventListener('resize', coachSoon); addEventListener('scroll', coachSoon, true);
$('#ship').addEventListener('close', coachSoon);
document.addEventListener('click', e => {
  const b = e.target.closest('[data-coach]');
  if (b) { if (b.dataset.coach === 'off') { coachShow = false; localStorage.coach = 'off'; if (auth) coachKeep(); toast('따라하기를 껐어요. 목록 위 [따라하기]로 다시 볼 수 있어요', 4000); } else coachMark(coachTip.id); coach(); return; }
  if (coachTip?.go && e.target.closest(coachTip.sel)) coachMark(coachTip.id);   // 안내한 버튼을 실제로 누르면 다음 단계로
  if (e.target.closest('[data-act="tour"]')) { coachDone.clear(); localStorage.removeItem('coachDone'); coachShow = true; if (cur) history.back(); coachSoon(); }
}, true);

// ---------- 로그인·시작 ----------
// 로그인 창(서버 비밀번호·수파베이스 로그인·가입)은 sync.js 의 showLogin·acctView
function backupFile() {   // 백업 파일: 글마다 기기 전용 칸(진행 중 표시·동기화 표시)은 빼고, 사진은 넣지 않는다
  const data = posts.map(p => ({ ...syncData(p), media: [] }));
  const d = new Date(), a = document.createElement('a');
  const monthly = JSON.parse(localStorage.monthly || '{}');   // 직접 적은 달별 숫자(쿠팡·애드포스트 수익·체험단 신청 수)도 함께 (평가 V02 2단계)
  a.href = URL.createObjectURL(new Blob([JSON.stringify({ app: 'blogdoumi', v: 1, posts: data, monthly })], { type: 'application/json' }));
  a.download = `먹놀키_백업_${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}.json`; a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 4000);
  toast(`글 ${data.length}개를 백업 파일로 받았어요`, 4000);
}
async function takeShared(n) {   // 갤러리 [공유] → 블로그도우미 (sw.js 가 받아 둔 파일)
  if (n === 'nosw') return toast('처음 한 번은 먹놀키 헬퍼를 연 뒤에 공유해 주세요. 이제 다시 공유하면 돼요', 8000);
  if (!('caches' in window)) return;
  const c = await caches.open('share'), files = [];
  for (const k of await c.keys()) {
    const r = await c.match(k);
    files.push(new File([await r.blob()], decodeURIComponent(r.headers.get('x-name') || 'photo.jpg'), { type: r.headers.get('content-type') || '' }));
  }
  await caches.delete('share');
  if (!files.length) return;
  const p = newPost(); open(p); addFiles(p, files);
}
async function boot() {
  const all = (await dbAll()).sort((a, b) => b.created - a.created), now = Date.now();
  for (const p of all.filter(p => p.trashed && now - p.trashed > TRASH_MS)) { await dbDel(p.id).catch(() => {}); await syncDrop(p).catch(() => {}); }   // 2일 지난 휴지통 글 지우기
  posts = all.filter(p => !p.trashed); trash = all.filter(p => p.trashed && now - p.trashed <= TRASH_MS);
  for (const p of posts) if (heal(p)) await dbPut(p).catch(() => {});   // 예전에 원본 없이 받은 글 고치기
  await igLoad().catch(() => {});
  await syncBoot();
  const shared = new URLSearchParams(location.search).get('share');
  navigator.serviceWorker?.register('/sw.js').catch(() => {});
  if (/[?&]tour/.test(location.search)) { localStorage.removeItem('coachDone'); coachShow = true; coachDone.clear(); }
  history.replaceState({ id: null }, '', '/');
  render();
  if (shared) takeShared(shared);
  const slow = setTimeout(() => toast('서버를 깨우는 중이에요. 오래 안 쓰면 처음엔 1분쯤 걸려요', 60000), 8000);   // 8초: 깨어 있어도 2~3초 걸릴 때 헛안내 막기 (두 앱과 같게)
  try {
    const r = await api('/api/me');
    SB = r.sync || null; syncStart();   // 수파베이스 주소·공개 키 (없으면 동기화·회원 기능 꺼짐)
    if (r.naver) FIELDS.지도[1] += '. 비워 두면 초안 만들 때 가게 이름으로 네이버에서 찾아 넣어요';
    if (!r.key) toast('서버에 제미나이 키가 없어요. 배포 안내 3단계를 확인해 주세요', 8000);
    else if ($('#toast').textContent.startsWith('서버를')) $('#toast').classList.remove('on');
    posts.forEach(poll); posts.forEach(p => p.igJob && igWatch(p)); igRefresh();
  } catch (e) { if (e.status !== 401) toast('서버에 연결하지 못했어요. 인터넷을 확인하고 새로고침해 주세요', 8000); }
  finally { clearTimeout(slow); }
  navigator.storage?.persist?.().then(ok => {   // 브라우저가 저장 공간을 지켜 주지 않으면 한 번만 알린다
    if (ok === false && !(typeof canSync === 'function' && canSync()) && !localStorage.persistWarned && posts.length) {
      localStorage.persistWarned = 1; toast('브라우저가 저장 공간을 지켜 주지 않아요. 목록 아래 [⋯ 더 보기] → [백업 받기]를 해 두세요', 8000);
    }
  });
}
// 같은 기기에서 탭을 두 개 열면 서로 덮어써 글이 지워질 수 있어 하나만 쓴다
if (navigator.locks) {   // 다른 탭이 쓰는 중이면 기다렸다가, 그 탭을 닫는 순간 여기서 열린다
  let wait = setTimeout(() => { const m = document.createElement('p'); m.className = 'locked'; m.id = 'locked';
    m.textContent = '먹놀키 헬퍼가 다른 탭에서 열려 있어요. 그 탭에서 계속 쓰거나, 그 탭을 닫으면 여기서 바로 열려요.'; document.body.append(m); document.body.classList.add('waiting'); }, 300);
  navigator.locks.request('blogdoumi', () => { clearTimeout(wait); $('#locked')?.remove(); document.body.classList.remove('waiting'); boot(); return new Promise(() => {}); });
}
else boot();
