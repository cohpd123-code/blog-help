// 블로그도우미 공통 규칙 (웹규칙공유_설계_V01.md): 웹 화면(app.js)과 두 폰 앱이 같은 파일을 그대로 실행한다.
// 여기에는 화면(DOM)·저장소를 쓰지 않는 함수·표만 둔다. document·window·localStorage·navigator·matchMedia 금지 (make_golden.js 가 검사).
// 바꾸면 tools\golden.bat 를 다시 돌려 정답 파일과 두 앱의 rules.js 사본을 맞춘다.
const ALIAS = { 가전: '제품', 육아: '육아템' };   // 예전 글의 분야
const areaOf = i => { const f = (i.분야 || '').trim(); return ALIAS[f] || f; };
const FOOD = ['맛집', '카페·디저트', '아기랑 맛집'], PLACES = [...FOOD, '아이랑 갈 곳', '다이빙', '골프'];
// 인터뷰 질문: 답한 만큼 글이 길어지고, 내 경험이라 지어낼 필요가 없다 (상용화_부족한점_V01 B1)
const QA = {
  맛집: [['주문한 메뉴와 가격', '예) 크림파스타 18,000원, 마르게리타 피자'], ['가장 맛있던 메뉴와 맛', '예) 크림이 꾸덕하고 면이 쫄깃했어요'],
    ['누구와, 어떤 날', '예) 남편과 금요일 저녁 데이트'], ['웨이팅·예약·주차', '예) 7시에 10분 기다림, 건물 주차 2시간 무료'],
    ['아쉬웠던 점 하나', '예) 피자가 조금 짰어요'], ['다시 갈지, 누구에게 추천할지', '예) 데이트로 또 갈래요']],
  방문: [['받은 서비스·프로그램', '예) 60분 전신 관리'], ['가장 좋았던 순간', '예) 어깨 뭉친 곳을 오래 풀어 주셨어요'],
    ['누구와, 언제', '예) 혼자 토요일 오전'], ['예약·대기·주차', '예) 네이버 예약, 대기 없음'],
    ['아쉬웠던 점 하나', '예) 샤워실이 좁았어요'], ['다시 갈지, 누구에게 추천할지', '예) 거북목 직장인에게 추천']],
  제품: [['쓰게 된 계기·쓰는 상황', '예) 아침마다 바빠서 / 원룸 주방에서'], ['써 본 기간', '예) 2주 동안 매일'],
    ['가장 좋았던 점 (구체적으로)', '예) 5분이면 세척 끝'], ['아쉬웠던 점 하나', '예) 생각보다 무거워요'],
    ['누구에게 추천할지', '예) 1~2인 가구']],
  '아이랑 갈 곳': [['아이 나이와 같이 간 사람', '예) 30개월 아들, 남편과'], ['입장료·예약', '예) 어른 1만 원, 36개월 미만 무료, 네이버 예약'],
    ['아이가 가장 좋아한 것', '예) 모래 놀이터에서 1시간'], ['편의시설 (수유실·유모차·주차·식당)', '예) 수유실 깨끗, 유모차 대여 무료'],
    ['머문 시간·붐빔', '예) 2시간, 주말 오전이라 한산'], ['아쉬웠던 점 하나', '예) 그늘이 부족해요'], ['몇 살에게 추천할지', '예) 3~6세']],
  '육아 일상': [['오늘 있었던 일', '예) 처음으로 혼자 다섯 걸음 걸었어요'], ['아이 나이(개월)', '예) 13개월'],
    ['기억하고 싶은 순간·말', '예) 넘어지고도 웃으며 다시 일어났어요'], ['내 마음·느낀 점', '예) 뭉클하고 대견했어요'],
    ['다른 부모에게 나누고 싶은 팁', '예) 걸음마 신발은 바닥이 얇은 게 좋았어요']],
  다이빙: [['간 곳·포인트', '예) 가평 다이빙풀 / 세부 모알보알'], ['함께한 사람·업체·강사', '예) 동호회 4명, OO다이브'],
    ['비용 (입장·장비 대여·강습)', '예) 입장 4만 원, 장비 대여 2만 원'], ['수심·시야·수온', '예) 최대 15m, 시야 좋음, 26도'],
    ['가장 좋았던 순간', '예) 거북이를 만났어요'], ['아쉬웠던 점·다음 목표', '예) 이퀄라이징이 어려웠어요']],
  골프: [['간 곳 (골프장·연습장·스크린)', '예) OO CC 레이크 코스'], ['함께한 사람·날씨', '예) 회사 동료 4명, 맑고 바람 약간'],
    ['비용 (그린피·카트·캐디)', '예) 주말 그린피 22만 원, 카트 2.5만 원'], ['코스·그린 상태', '예) 페어웨이 넓고 그린 빠른 편'],
    ['내 스코어·잘된 샷 (원할 때만)', '예) 98타, 첫 파'], ['아쉬웠던 점·다음 목표', '예) 100타 깨기']],
};
const QA_MORE = {
  '카페·디저트': [['자리·분위기 (뷰·콘센트·좌석)', '예) 창가 통창 뷰, 콘센트 자리 많음']],
  '아기랑 맛집': [['아기 의자·수유실·기저귀 갈 곳', '예) 아기 의자 2개, 화장실에 기저귀 갈이대'], ['아이가 먹은 메뉴·반응', '예) 맵지 않은 돈가스를 잘 먹었어요'], ['유모차·좌석 (턱·좌식·룸)', '예) 입구 턱 없음, 좌식 룸 있음']],
  육아템: [['아이 나이(개월)·반응', '예) 18개월, 혼자서도 잘 써요'], ['세척·소재·크기', '예) 실리콘이라 열탕 소독 가능, 기저귀 가방에 쏙']],
  제품: [['놓은 곳·크기 느낌', '예) 원룸 주방 선반에 딱 맞아요']],
  뷰티: [['내 피부 타입·고민', '예) 수부지, 볼에 붉은기']],
};
const questions = p => {
  const i = p.info, a = areaOf(i);
  const kind = FOOD.includes(a) ? '맛집' : QA[a] ? a : a !== '육아템' && a !== '제품' && (i.유형 === '체험단' || (i.지도 || '').trim()) ? '방문' : '제품';
  return [...QA[kind], ...(QA_MORE[a] || [])];
};
const answers = p => questions(p).map(([q]) => [q, (p.info.답 || {})[q]]).filter(([, a]) => a);
const pad = n => String(n).padStart(2, '0');
const kst = t => new Date(t + 9 * 36e5).toISOString().slice(0, 10);   // 한국 날짜 'YYYY-MM-DD' (기기 시간대와 상관없이 같게)
const BUY = '👉 가격 확인하기: ';   // 쿠팡 링크 문구 (서버 blog_draft.BUY 와 같게, W-05)
const isHead = s => /^\p{Extended_Pictographic}/u.test(s) && !s.startsWith('✔');
const headOf = t => { const [f, ...r] = t.split('\n'); return isHead(f.trim()) ? [f.trim(), r.join('\n').trim()] : ['', t]; };   // 문단 첫 줄 소제목 → [소제목, 나머지] (W-03: 소제목은 사진 위)
const yesOf = v => !!(v = String(v || '').trim()) && !/^(아니|없|해당\s*없|-|x$)/i.test(v);
function attachList(i) {   // 가이드 필수 첨부 (B-04): '필수첨부' 칸 + 영상 필수
  const a = String(i.필수첨부 || '').split(/\s*[,，、·\/]\s*|\s+및\s+/).map(s => s.trim()).filter(Boolean);
  return [...new Set(yesOf(i.영상필수) ? [...a, '영상'] : a)];
}
function rhythm(list, now) {   // G-02 발행 리듬: 이번 주(월요일부터, 한국 날짜) 발행 수 · 분야별 마지막 발행일 · 마지막 발행 뒤 지난 날 (14일 넘으면 경고)
  const day = t => Math.floor((t + 9 * 36e5) / 864e5), today = day(now), monday = today - (today + 3) % 7;
  const pub = list.filter(p => p.url && p.doneAt), last = {};
  for (const p of pub) { const a = areaOf(p.info) || '기타'; if (!last[a] || p.doneAt > last[a]) last[a] = p.doneAt; }
  const gapOf = l => { const t = l.reduce((m, p) => Math.max(m, p.doneAt), 0); return t ? today - day(t) : null; }, gap = gapOf(pub);
  const week = l => l.filter(p => day(p.doneAt) >= monday).length, b = pub.filter(p => kindOf(p) === 'blog'), r = pub.filter(p => kindOf(p) === 'reels');
  // 평가 V02 3단계: 블로그·릴스를 나눠서 (블로그 14일 공백이 9점 판정 기준이라 경고도 블로그로)
  return { week: week(pub), last: Object.fromEntries(Object.entries(last).map(([a, t]) => [a, kst(t)])), gap, warn: gap !== null && gap >= 14,
    blog: week(b), reels: week(r), gapBlog: gapOf(b), gapReels: gapOf(r), warnBlog: b.length > 0 && gapOf(b) >= 14 };
}
function monthly(list, extra, ym) {   // G-05 월간 돌아보기: 그달 발행 글의 분야별 편수·조회수, 직접 적은 쿠팡 수익·체험단 선정률(진행 ÷ 신청), 다음 달 집중 분야
  const rows = {}, e = extra || {};
  for (const p of list) if (p.url && p.doneAt && kst(p.doneAt).slice(0, 7) === ym) {
    const r = rows[areaOf(p.info) || '기타'] ||= { n: 0, views: 0 }; r.n++; r.views += +(p.stats?.views) || 0;
  }
  const best = Object.entries(rows).filter(([, r]) => r.views).sort((x, y) => y[1].views / y[1].n - x[1].views / x[1].n)[0];
  const n = Object.values(rows).reduce((a, r) => a + r.n, 0), views = Object.values(rows).reduce((a, r) => a + r.views, 0);
  const apply = +e.apply || 0, picked = +e.picked || 0;
  return { rows, n, views, coupang: +e.coupang || 0, apply, picked, rate: apply ? Math.round(picked / apply * 100) : null,
    focus: best ? `다음 달은 글당 조회수가 가장 높은 '${best[0]}' 분야를 한 편 더 써 보세요` : n ? '발행 7일 뒤 조회수를 적으면 잘 되는 분야를 골라 드려요' : '이번 달 발행한 글이 아직 없어요' };
}
const won = n => String(Math.round(n)).replace(/\B(?=(\d{3})+(?!\d))/g, ',');
const kindOf = p => (p.draft && p.draft.kind === 'reels') || (!p.draft && p.info.채널 === '인스타') ? 'reels' : 'blog';
const DAYS = ['일', '월', '화', '수', '목', '금', '토'];
function perf(list, extra, ym, span, kind) {   // 성과 페이지 (네이버 블로그 통계·인스타 인사이트·유튜브 스튜디오 참고). ym 까지 span(기본 6)개월, kind = all·blog·reels
  // 발행·조회수는 발행한 달, 체험단 진행은 체험단·제품리뷰 글을 만든 달로 자동(블로그+릴스 짝 글은 한 번만). 수익·신청은 직접 적은 값(채널 공통)
  span = span || 6; kind = kind || 'all';
  const yms = [...Array(span)].map((_, k) => new Date(Date.UTC(+ym.slice(0, 4), +ym.slice(5, 7) - span + k, 1)).toISOString().slice(0, 7));
  const ex = extra || {}, months = yms.map(m => { const e = ex[m] || {}; return { ym: m, n: 0, blog: 0, reels: 0, views: 0, counted: 0, noViews: 0, picked: 0,
    reach: 0, saved: 0, shares: 0, apply: +e.apply || 0, coupang: +e.coupang || 0, adpost: +e.adpost || 0 }; });
  const at = Object.fromEntries(months.map(r => [r.ym, r])), areas = {}, types = {}, days = {}, kinds = { blog: [0, 0], reels: [0, 0] }, seen = new Set(), posts = [];
  for (const p of list) {
    const k = kindOf(p);
    if (kind !== 'all' && k !== kind) continue;
    const made = p.created && kst(p.created).slice(0, 7), key = made + '|' + [p.info.유형, p.info.대상, p.info.플랫폼].join('|');
    if (at[made] && ['체험단', '제품리뷰'].includes(p.info.유형) && (p.info.대상 || p.draft || (p.media || []).length) && !seen.has(key)) { seen.add(key); at[made].picked++; }
    const r = p.url && p.doneAt && at[kst(p.doneAt).slice(0, 7)];
    if (!r) continue;
    const s = p.stats || {}, v = +s.views || 0, a = areaOf(p.info) || '기타', t = p.info.유형 || '기타', d = DAYS[new Date(p.doneAt + 9 * 36e5).getUTCDay()];
    r.n++; r[k]++; r.views += v; r.reach += +s.reach || 0; r.saved += +s.saved || 0; r.shares += +s.shares || 0;
    const ar = areas[a] = areas[a] || { area: a, n: 0, views: 0, counted: 0 };
    ar.n++; ar.views += v;
    if (v) {
      r.counted++; ar.counted++; kinds[k][0] += v; kinds[k][1]++;
      (types[t] = types[t] || [0, 0])[0] += v; types[t][1]++; (days[d] = days[d] || [0, 0])[0] += v; days[d][1]++;
    } else r.noViews++;
    posts.push({ id: p.id, title: (p.draft && p.draft.title) || p.info.대상 || '이름 없는 글', area: a, type: t, kind: k, date: kst(p.doneAt), url: p.url,
      views: v || null, reach: +s.reach || null, saved: +s.saved || null, shares: +s.shares || null });
  }
  for (const r of months) { r.income = r.coupang + r.adpost; r.avg = r.counted ? Math.round(r.views / r.counted) : 0; r.rate = r.apply ? Math.round(Math.min(r.picked, r.apply) / r.apply * 100) : null; }
  // 글별 순위: 조회수 많은 순. '평소'= 조회수를 적은 글의 가운뎃값 (유튜브 스튜디오의 '평소 성과' 비교)
  const vs = posts.filter(x => x.views).map(x => x.views).sort((x, y) => x - y), mid = vs.length ? (vs.length % 2 ? vs[(vs.length - 1) / 2] : (vs[vs.length / 2 - 1] + vs[vs.length / 2]) / 2) : 0;
  posts.sort((x, y) => (y.views || -1) - (x.views || -1) || (x.date < y.date ? 1 : -1));
  posts.forEach((x, i) => { x.rank = x.views ? i + 1 : null; x.x = x.views && mid && vs.length >= 3 ? Math.round(x.views / mid * 10) / 10 : null; x.hot = x.x !== null && x.x >= 1.5; });
  const byArea = Object.values(areas).map(s => ({ ...s, avg: s.counted ? Math.round(s.views / s.counted) : null })).sort((x, y) => (y.avg || 0) - (x.avg || 0) || y.n - x.n);
  const now = months[span - 1], prev = months[span - 2] || { n: 0, views: 0, avg: 0 }, tips = [], sum = f => months.reduce((t, r) => t + r[f], 0);
  const name = kind === 'reels' ? '릴스' : kind === 'blog' ? '블로그 글' : '글', ga = kind === 'reels' ? '가' : '이', avg = ([v, n]) => won(v / n);
  tips.push(`이번 달 ${name} ${now.n}편 발행 (지난달 ${prev.n}편)` + (kind === 'reels' ? '' : now.n >= 8 ? '. 월 8편(주 2편) 목표를 채웠어요' : `. 월 8편(주 2편) 목표까지 ${8 - now.n}편 남았어요`));
  const best = posts[0] && posts[0].views ? posts[0] : null;
  if (best) tips.push(`가장 잘 된 ${name}: '${best.title}' ${won(best.views)}회${best.x ? ` (평소의 ${best.x}배)` : ''}`);
  const top = posts.filter(x => x.views).slice(0, 3);
  if (top.length === 3) {
    const most = f => Object.entries(top.reduce((c, x) => (c[x[f]] = (c[x[f]] || 0) + 1, c), {})).sort((x, y) => y[1] - x[1])[0];
    const [a, an] = most('area'), [t, tn] = most('type');
    if (an >= 2 || tn >= 2) tips.push(`조회수 상위 3편 중 ${an >= tn ? `${an}편이 '${a}' 분야` : `${tn}편이 '${t}' 글`}예요. 잘 되는 주제를 이어 가세요`);
  }
  const rated = byArea.filter(s => s.avg !== null);
  if (rated.length > 1) tips.push(`'${rated.at(-1).area}' 분야는 글당 ${won(rated.at(-1).avg)}회로 가장 낮아요. 제목에 검색할 말(지역·메뉴·제품명)을 넣어 보세요`);
  if (now.avg && prev.avg) tips.push(`이번 달 글당 조회수 ${won(now.avg)}회 — 지난달(${won(prev.avg)}회)보다 ${now.avg >= prev.avg ? Math.round((now.avg / prev.avg - 1) * 100) + '% 늘었어요' : Math.round((1 - now.avg / prev.avg) * 100) + '% 줄었어요'}`);
  if (kind === 'all' && kinds.blog[1] && kinds.reels[1]) tips.push(`글당 조회수: 블로그 ${avg(kinds.blog)}회 · 릴스 ${avg(kinds.reels)}회`);
  const ty = Object.entries(types).filter(([, c]) => c[1]);
  if (ty.length > 1) tips.push('글 종류별 글당 조회수: ' + ty.sort((x, y) => y[1][0] / y[1][1] - x[1][0] / x[1][1]).map(([t, c]) => `${t} ${avg(c)}회`).join(' · '));
  const dy = Object.entries(days).filter(([, c]) => c[1] >= 2).sort((x, y) => y[1][0] / y[1][1] - x[1][0] / x[1][1]);
  if (vs.length >= 6 && dy.length > 1) tips.push(`${dy[0][0]}요일에 올린 ${name}${ga} 글당 ${avg(dy[0][1])}회로 가장 많이 읽혔어요. 다음 글도 ${dy[0][0]}요일에 올려 보세요`);
  const rs = posts.filter(x => x.kind === 'reels' && x.reach !== null);
  if (kind !== 'blog' && rs.length) tips.push(`릴스 1편당 저장 ${won(rs.reduce((t, x) => t + (x.saved || 0), 0) / rs.length)} · 보내기 ${won(rs.reduce((t, x) => t + (x.shares || 0), 0) / rs.length)}. 저장·보내기가 많을수록 추천에 더 잘 떠요`);
  const ap = months.filter(r => r.apply), apN = ap.reduce((t, r) => t + r.apply, 0), apP = ap.reduce((t, r) => t + r.picked, 0);   // 신청 수를 적은 달만
  if (kind === 'all' && apN) tips.push(`체험단 선정률 ${Math.round(Math.min(apP, apN) / apN * 100)}% (신청 수를 적은 ${ap.length}개월: 신청 ${apN} · 진행 ${apP})${apP / apN < .3 ? '. [포트폴리오 복사]로 신청서에 최근 리뷰를 붙여 보세요' : ''}`);
  else if (kind === 'all' && sum('picked')) tips.push(`체험단 신청 수를 적으면 선정률을 계산해 드려요 (진행한 글 ${sum('picked')}건은 자동으로 셌어요)`);
  if (kind === 'all' && sum('income')) { const b = months.reduce((b, r) => r.income > b.income ? r : b); tips.push(`${span}개월 수익 ${won(sum('income'))}원 · 가장 많이 번 달 ${+b.ym.slice(5)}월 ${won(b.income)}원`); }
  const lateN = list.filter(p => p.url && late(p) && (kind === 'all' || kindOf(p) === kind)).length;
  if (lateN) tips.push(`마감일을 넘겨 발행한 글이 ${lateN}편 있어요. [마감일 달력에 넣기]로 2일 전에 알림을 받아 보세요`);
  if (sum('noViews')) tips.push(`조회수를 안 적은 ${name}${ga} ${sum('noViews')}편 있어요. 발행 7일 뒤 적어 두면 분석이 정확해져요`);
  return { kind, months, areas: byArea, posts, typical: vs.length >= 3 ? mid : 0, tips };
}
const late = p => /^\d{4}-\d{2}-\d{2}$/.test(p.info.마감일 || '') && p.doneAt && kst(p.doneAt) > p.info.마감일;   // 마감일을 넘겨 발행한 글
function portfolio(list, ch) {   // G-03 체험단 신청서에 붙일 내 소개 (평가 V02 3단계 4요소: 채널 체급 · 마감 지킴 · 주력 분야 · 최근 리뷰)
  const all = list.filter(p => p.url).sort((a, b) => (b.doneAt || 0) - (a.doneAt || 0)), pub = all.slice(0, 10), c = ch || {};
  const size = [+c.neighbors && `블로그 이웃 ${won(+c.neighbors)}명`, +c.visitors && `하루 방문자 약 ${won(+c.visitors)}명`, +c.followers && `인스타 팔로워 ${won(+c.followers)}명`].filter(Boolean);
  const due = all.filter(p => /^\d{4}-\d{2}-\d{2}$/.test(p.info.마감일 || '') && p.doneAt), ok = due.filter(p => !late(p)).length;
  const areas = Object.entries(all.reduce((m, p) => (m[areaOf(p.info) || '기타'] = (m[areaOf(p.info) || '기타'] || 0) + 1, m), {})).sort((x, y) => y[1] - x[1]).slice(0, 3);
  return [size.length && '[채널] ' + size.join(' · '),
    due.length && `[마감] 마감일이 있는 리뷰 ${due.length}건 중 ${ok}건을 마감 안에 발행`,
    areas.length && '[주력 분야] ' + areas.map(([a, n]) => `${a} ${n}편`).join(' · '),
    '[최근 리뷰]', ...pub.map(p => `- ${areaOf(p.info) || '기타'} · ${p.draft?.title || p.info.대상 || ''}${p.stats?.views ? ` (조회 ${p.stats.views})` : ''}\n  ${p.url}`)].filter(Boolean).join('\n');
}
function resultReport(p) {   // G-03 업체에 보내는 결과 보고 문구 (보내기는 직접)
  return [`안녕하세요. ${p.info.플랫폼 ? p.info.플랫폼 + ' ' : ''}체험단으로 ${p.info.대상 || ''} 리뷰를 발행했어요.`, `글 주소: ${p.url}`,
    p.doneAt ? `발행일: ${kst(p.doneAt)}` : '', p.stats?.views ? `조회수: ${p.stats.views}${p.stats.at ? ` (${kst(p.stats.at)} 기준)` : ''}` : '', '좋은 기회 주셔서 감사합니다.'].filter(Boolean).join('\n');
}
const feeling = p => [...(p.info.느낌칩 || []).map(c => c + '.'), p.info.느낌 || '', ...answers(p).map(([q, a]) => `\n${q}: ${a}`)].join(' ').trim();
function wrapText(ctx, text, max) {   // 한글은 띄어쓰기가 없어도 글자 단위로 줄을 나눈다
  const lines = [];
  let line = '';
  for (const ch of text) {
    if (ctx.measureText(line + ch).width > max && line) { lines.push(line); line = ch.trimStart(); } else line += ch;
  }
  return line ? [...lines, line] : lines;
}
// 숫자 강조 조각: 숫자(5, 18,000, 7:30) + 단위 2글자까지(단계·원·분). 끝 글자가 조사(라·에·은…)면 뺀다 → '5단계라' 는 '5단계' 만 노랑
function numParts(l) {
  const out = []; let last = 0;
  for (const m of l.matchAll(/\d[\d,.:~]*[가-힣%]{0,2}/g)) {
    let w = m[0];
    if (/[가-힣]{2}$/.test(w) && /[에은는이가을를도라로의만]$/.test(w)) w = w.slice(0, -1);
    if (m.index > last) out.push([l.slice(last, m.index), false]);
    out.push([w, true]); last = m.index + w.length;
  }
  if (last < l.length) out.push([l.slice(last), false]);
  return out;
}
function exportCaption(d, me = '') {   // 인스타 캡션: 표시 문구가 첫 줄 ('더 보기' 전에 보이게). me = 연결한 내 인스타 아이디 (내 계정 태그는 뺀다)
  const [first, ...rest] = String(d.caption ?? '').split('\n'), lead = d.notice.length === 1 && first.trim() ? `${d.notice[0]} · ${first.trim()}` : '';
  const head = lead && lead.length <= 60 ? [lead, rest.join('\n')] : [...d.notice, d.caption];   // [광고] 줄 + 핵심 한 줄을 한 줄로 (T4·R-01)
  const mine = me && String(d.account || '').replace(/^@/, '').trim().toLowerCase() === String(me).replace(/^@/, '').toLowerCase();
  const out = [...head, '', mine ? '' : d.account, d.place && `📍 위치: ${d.place}`, d.link && `구매 링크: ${d.link}`].filter(x => x !== null && x !== undefined && x !== false);
  return (out.join('\n') + '\n\n' + d.hashtags.join(' ')).replace(/\n{3,}/g, '\n\n').trim();
}
// 네이버 블로그 카테고리 추천 = blog.naver.com/cohpd 카테고리 (카테고리안_V01.md, 두 앱 categoryOf 와 같게)
const NEAR = /하남|위례|송파|성남|분당|판교/;
function categoryOf(i) {
  if (i.유형 === '쿠팡') return '추천템';
  const f = areaOf(i), addr = (i.지도 || '').trim();
  if (f === '맛집') return '맛집 기록 → ' + (!addr || NEAR.test(addr) ? '동네 맛집' : /^(서울|경기|인천)/.test(addr) ? '수도권 맛집' : '여행 맛집');
  if (f === '카페·디저트' || f === '아기랑 맛집') return '맛집 기록 → ' + f;
  if (f === '아이랑 갈 곳' || f === '육아 일상') return '육아 → ' + f;
  if (f === '육아템') return '육아 → 육아템 리뷰';
  if (f === '다이빙' || f === '골프') return '취미생활 → ' + f;
  return '제품 리뷰';
}
function exportText(d) {   // 네이버 본문용: 표시 문구가 첫 줄. 제목은 따로 복사한다.
  const out = d.notice.length ? [...d.notice, ''] : [], run = [];
  let n = 0;
  const flush = () => {   // 이어지는 사진은 [사진 03~06] 한 자리로 (네이버에서 한 번에 여러 장 넣기)
    if (!run.length) return;
    const kind = [...new Set(run.map(r => r.kind))].join('·');
    out.push(`[${kind} ${pad(run[0].n)}${run.length > 1 ? '~' + pad(run.at(-1).n) : ''}]`); run.length = 0;
  };
  for (const b of d.blocks) {
    if (b.media) run.push({ n: ++n, kind: d.media[b.media - 1].kind });
    if (b.text) {
      const [hd, rest] = b.media ? headOf(b.text) : ['', b.text];
      if (hd) out.push(hd, '');   // 소제목은 사진 위 (W-03)
      flush(); if (b.media && b.cap) out.push('▲ ' + b.cap);   // 사진 설명은 사진 자리 바로 아래 (네이버 사진 설명 칸으로 옮겨도 돼요)
      if (rest) out.push(rest, '');
      if (d.link && b.text.startsWith('✅')) out.push(BUY + d.link, '');   // 쿠팡 링크: 한눈에 정리 아래 + 글 끝 (W-05)
    }
  }
  flush();
  if (d.link) out.push(BUY + d.link, '');
  if (d.place) out.push(`📍 위치: ${d.place}`, '');
  if (d.map) out.push(`🗺️ ${d.mapName || '네이버 지도'}: ${d.map}`, '');
  out.push(d.hashtags.join(' '));
  return out.join('\n');
}
function pieces(d) {   // P1-4 한 조각씩 붙이기: 제목 / (사진 번호 + ▲설명) + 문단 … / 끝 줄(구매 링크·위치·지도·해시태그). 내용은 exportText 와 같다
  const out = [{ photos: [], cap: '', text: d.title, title: true }], run = [];
  let n = 0, head = d.notice.length ? d.notice.join('\n') + '\n\n' : '';   // 표시 문구는 첫 문단 조각 맨 앞
  for (const b of d.blocks) {
    if (b.media) run.push({ n: ++n, kind: d.media[b.media - 1].kind });
    if (b.text) {
      const [hd, rest] = b.media ? headOf(b.text) : ['', b.text], last = out.at(-1);
      if (hd && !last.title) last.text += '\n\n' + hd;   // 소제목은 사진 위: 앞 조각 끝에 붙여 사진보다 먼저 붙여넣게 (W-03)
      else if (hd) { out.push({ photos: [], cap: '', text: head + hd }); head = ''; }
      out.push({ photos: run.splice(0), cap: b.media && b.cap || '', text: head + rest }); head = '';
      if (d.link && b.text.startsWith('✅')) out.at(-1).text += '\n\n' + BUY + d.link;
    }
  }
  const tail = [d.link && BUY + d.link, d.place && `📍 위치: ${d.place}`, d.map && `🗺️ ${d.mapName || '네이버 지도'}: ${d.map}`, d.hashtags.join(' ')].filter(Boolean);
  out.push({ photos: run.splice(0), cap: '', text: head + tail.join('\n\n'), end: true });
  return out;
}
// 네이버 블로그 동영상 올리기 창의 칸 (사용자 2026-12-20): 제목·정보·태그. 태그는 '#'·특수문자를 못 쓰고 10개까지라 글자만 남겨 쉼표로
function videoMeta(d, cap = '') {
  const tags = [...new Set((d.hashtags || []).map(t => String(t).replace(/[^0-9A-Za-z가-힣]/g, '')).filter(Boolean))].slice(0, 10);
  return { title: String(d.title || '').slice(0, 40), info: String(cap || d.title || '').slice(0, 200), tags: tags.join(', ') };
}
const pieceName = c => c.title ? '제목' : (c.photos.length ? `사진 ${pad(c.photos[0].n)}${c.photos.length > 1 ? '~' + pad(c.photos.at(-1).n) : ''} + ` : '') + (c.end ? '위치·해시태그' : '문단');

// ---------- 기기 간 동기화 (동기화설계안_V01.md 4·5장) ----------
// 기기 전용 칸: 서버로 보내지 않고, 이것만 바뀐 저장은 '고친 글'로 치지 않는다 (진행 중 표시가 남의 수정을 덮지 않게)
const SYNC_SKIP = ['_t', '_reel', '_reelOf', '_igw', '_voice', 'job', 'igJob', 'error', 'dirty', 'piece', 'openFields', 'syncRev', 'syncDirty', 'syncSig'];
const MEDIA_KEEP = ['id', 'name', 'kind', 't', 'remote', 'th', 'w', 'h', 'vr', 'vo'];   // 사진은 정보만. remote = 줄인 사진, th = 썸네일을 보관함 <계정>/<사진id>(_t).jpg 에, vr = 영상 720p 사본 <영상id>.mp4 (vo = 원본에서 잘라 낸 앞부분 초, 영상공유설계안_V01)
const canon = v => Array.isArray(v) ? '[' + v.map(canon).join(',') + ']'   // 키 순서와 상관없이 같은 글이면 같은 글자 (서버 jsonb 는 키 순서를 바꾼다)
  : v && typeof v === 'object' ? '{' + Object.keys(v).filter(k => v[k] !== undefined).sort().map(k => JSON.stringify(k) + ':' + canon(v[k])).join(',') + '}'
  : JSON.stringify(v ?? null);
function syncData(p) {   // 서버로 보내는 글 = 백업 파일의 글 + 사진 정보
  const d = {};
  for (const k of Object.keys(p)) if (!SYNC_SKIP.includes(k) && k !== 'media') d[k] = p[k];
  d.media = (p.media || []).map(m => { const o = {}; for (const k of MEDIA_KEEP) if (m[k] !== undefined) o[k] = m[k]; return o; });
  return d;
}
const syncSig = p => { const { updated, ...d } = syncData(p); return canon(d); };   // 고친 시각은 빼고 내용만
function syncTake(local, row) {   // 서버 글로 바꾸기: 사진 목록·순서는 서버 것, 같은 id 사진만 기기 파일을 붙이고 기기 전용 칸은 지킨다
  const keep = {}, old = {};
  if (local) { for (const k of SYNC_SKIP) if (local[k] !== undefined) keep[k] = local[k]; for (const m of local.media || []) old[m.id] = m; }
  const post = { ...row.data, ...keep, id: row.id, syncRev: row.rev, syncDirty: false };
  const pick = m => Object.fromEntries(MEDIA_KEEP.filter(k => m[k] !== undefined).map(k => [k, m[k]]));   // 받은 사진 칸은 정해진 것만 (보안 점검 7)
  post.media = (Array.isArray(row.data.media) ? row.data.media : []).filter(m => m && /^[\w-]{1,64}$/.test(m.id)).map(m => ({ ...(old[m.id] || {}), ...pick(m) }));
  post.syncSig = syncSig(post);
  return post;
}
function syncMerge(local, row) {   // 받은 줄 하나를 어떻게 할지: skip | put(post) | del | push(이 기기 수정을 먼저 보내 본다)
  if (local && local.syncDirty) return { op: 'push' };
  if (row.deleted) return { op: local ? 'del' : 'skip' };
  if (local && local.syncRev === row.rev) return { op: 'skip' };
  return { op: 'put', post: syncTake(local, row) };
}
const COPY_MARK = ' (이 기기 사본)';
function syncConflict(local, row, newId) {   // 보낸 수정이 거절됨: 서버 것이 이기고, 이 기기 것은 사본 새 글로 남긴다. 내용이 같으면 판 번호만 맞춘다
  if (!row.deleted && syncSig(local) === syncSig({ ...row.data, id: local.id })) return { keep: syncTake(local, row), copy: null };
  const copy = { ...local, id: newId, syncRev: 0, syncDirty: true, syncSig: '', info: { ...local.info, 대상: (local.info?.대상 || '') + COPY_MARK } };   // 사진 파일은 사진 id 로 보관해 그대로 같이 쓴다
  if (local.draft) copy.draft = { ...local.draft, title: (local.draft.title || '') + COPY_MARK };
  return { keep: row.deleted ? null : syncTake(local, row), copy };
}

// ---------- 릴스 화면이 주인공을 따라가기 (릴스_reel 점검 2026-12-20) ----------
// 가로 사진·영상을 세로 화면에 담을 때 어디를 보여 줄지. 픽셀은 각 기기가 가로 64칸으로 줄여 넘기고, 여기서는 숫자만 계산한다.
// 줄마다 흔한 색(물·하늘·바닥·벽)을 빼면 사람·물고기처럼 튀는 것만 남는다 → 그 가로 위치를 화면 가운데에 둔다.
function aimCols(px, w, h) {   // px = RGBA 한 줄 (w×h×4) → 열마다 '튀는 정도' 합
  const cols = new Array(w).fill(0), med = a => [...a].sort((x, y) => x - y)[a.length >> 1];
  for (let y = 0; y < h; y++) {
    const r = [], g = [], b = [];
    for (let x = 0; x < w; x++) { const i = (y * w + x) * 4; r.push(px[i]); g.push(px[i + 1]); b.push(px[i + 2]); }
    const mr = med(r), mg = med(g), mb = med(b);
    for (let x = 0; x < w; x++) cols[x] += Math.max(0, Math.abs(r[x] - mr) + Math.abs(g[x] - mg) + Math.abs(b[x] - mb) - 40);
  }
  return cols;
}
const AIM_NEAR = .08;   // AI 위치 ± 이만큼만 화면이 보정 (다이빙 견본: .15 면 막대기·해초 쪽으로 끌려감)
function aimAt(cols, frac, near) {   // 화면 폭(원본의 frac)만한 창을 밀어 가장 튀는 곳 → 그 안의 무게중심(0~1). 고르게 퍼진 풍경이면 null
  // near: AI 가 장면 모음에서 본 주인공 가로 위치(0~1). 있으면 그 ±AIM_NEAR 안에서만 찾고, 못 찾으면 near 그대로 (다이빙 견본: 산호·수면 반짝임을 사람으로 잡던 것)
  const n = cols.length, win = Math.max(1, Math.round(frac * n)), total = cols.reduce((a, c) => a + c, 0), hint = typeof near === 'number' && near >= 0 && near <= 1;
  if (frac >= .95) return null;
  if (total < n * 4) return hint ? near : null;
  const lo = hint ? Math.max(0, Math.round((near - AIM_NEAR) * n - win / 2)) : 0, hi = hint ? Math.max(lo, Math.min(n - win, Math.round((near + AIM_NEAR) * n - win / 2))) : n - win;
  let sum = 0, best = -1, at = lo;
  for (let x = 0; x < n; x++) { sum += cols[x] - (x >= win ? cols[x - win] : 0); const a = x - win + 1; if (a >= lo && a <= hi && sum > best) { best = sum; at = a; } }
  if (!hint && best / total < Math.min(.9, frac * 1.4)) return null;   // 창 안에 고르게 퍼졌을 때보다 1.4배 넘게 몰려 있어야 '주인공'
  if (hint && best <= 0) return near;
  let m = 0, s = 0;
  for (let x = at; x < at + win; x++) { m += (x + .5) * cols[x]; s += cols[x]; }
  return hint ? Math.min(near + AIM_NEAR, Math.max(near - AIM_NEAR, m / s / n)) : m / s / n;
}
function aimPath(xs, r = 3) {   // 영상: 0.2초마다 잡은 위치를 잇는다. 못 잡은 칸은 가까운 값, 앞뒤 같은 칸 수 평균 두 번 → 흔들림·급히 꺾임 없이 따라감
  if (!xs.some(x => x != null)) return null;
  let v = xs.map((x, i) => { if (x != null) return x; for (let d = 1; ; d++) { if (xs[i - d] != null) return xs[i - d]; if (xs[i + d] != null) return xs[i + d]; } });
  // 끝은 끝 값을 이어 붙여 같은 폭으로 평균 (릴스구도점검_V01: 폭을 줄이면 첫·끝 0.2초가 다듬어지지 않아 화면이 휙 움직였음)
  for (let k = 0; k < 2; k++) v = v.map((_, i) => { let s = 0; for (let d = -r; d <= r; d++) s += v[Math.min(v.length - 1, Math.max(0, i + d))]; return s / (2 * r + 1); });
  return v;
}

// ---------- 릴스 명암 펴기 (사용자 2026-12-28 '영상 퀄리티 높여 줘') ----------
// 뿌옇거나 어두운 장면을 또렷하게: 가장 어두운 곳을 검정 쪽으로, 가장 밝은 곳을 흰색 쪽으로 70%만 당긴다. 색조는 건드리지 않는다 (음식·화장품 색이 달라 보이지 않게).
// px = aimSee 와 같은 가로 64칸 RGBA. 돌려주는 [b, g] → 화소마다 (x - b) × g. 이미 또렷하면 null. 영상은 첫 그림으로 정해 끝까지 같은 값(깜빡임 없음)이라 더 약하게
function toneOf(px, video) {
  const n = px.length >> 2, lo = new Array(256).fill(0), hi = new Array(256).fill(0);
  for (let i = 0; i < n * 4; i += 4) { lo[(px[i] * 77 + px[i + 1] * 150 + px[i + 2] * 29) >> 8]++; hi[Math.max(px[i], px[i + 1], px[i + 2])]++; }
  const at = (h, q) => { let s = 0; for (let v = 0; v < 256; v++) { s += h[v]; if (s >= q * n) return v; } return 255; };
  const b = Math.min(at(lo, .02), 46) * .7, w = 255 - (255 - Math.max(at(hi, .99), 185)) * .7, g = Math.min(video ? 1.25 : 1.35, 255 / (w - b));
  return n && g >= 1.08 ? [b, g] : null;
}

// ---------- 앱용 입구: 두 앱은 rulesCall(이름, 인자 JSON 배열) 하나만 부른다 ----------
// 달별 숫자(monthly) 계정 동기화 (평가 V02 3단계, 수파베이스 push_kv 와 같은 규칙): 'YYYY-MM' 달 → {칸: 숫자 글자}. 합칠 때는 over 의 칸이 이김
function monthlyClean(m) {
  const out = {};
  for (const [ym, v] of Object.entries(m && typeof m === 'object' && !Array.isArray(m) ? m : {})) {
    if (!/^\d{4}-\d{2}$/.test(ym) || !v || typeof v !== 'object' || Array.isArray(v)) continue;
    const r = {};
    for (const [k, x] of Object.entries(v)) { const t = typeof x === 'number' && Number.isInteger(x) && x >= 0 ? String(x) : x; if (/^[a-z]{1,20}$/.test(k) && typeof t === 'string' && /^\d{0,12}$/.test(t)) r[k] = t; }
    out[ym] = r;
  }
  return out;
}
function monthlyMerge(base, over) {
  const out = monthlyClean(base);
  for (const [ym, v] of Object.entries(monthlyClean(over))) out[ym] = { ...out[ym], ...v };
  return out;
}
// 인스타 팔로워 날짜별 기록 (평가 V04): 달별 숫자 안에 날마다 한 칸. 계정 저장소(push_kv)가 영문 소문자 칸 이름만 받아서 1일 = followersa … 26일 = followersz, 27일 = followersza … 31일 = followersze
const followKey = day => 'followers' + (day > 26 ? 'z' : '') + String.fromCharCode(96 + (day > 26 ? day - 26 : day));
function followWeeks(all, today, n) {   // 토~금 한 주(인스타 12주 챌린지 표와 같은 기간)마다 마지막으로 적힌 팔로워 수와 늘어난 수. 새 주부터, 적힌 주만
  const out = [], iso = t => new Date(t).toISOString().slice(0, 10), t0 = Date.parse(today + 'T00:00:00Z'), day = 864e5;
  const sat = t0 - (new Date(t0).getUTCDay() + 1) % 7 * day, m = monthlyClean(all);
  for (let w = (n || 12); w >= 0; w--) {   // 하나 더 앞 주는 늘어난 수 계산에만
    const from = sat - w * 7 * day; let v = 0;
    for (let d = 0; d < 7; d++) { const s = iso(from + d * day); v = +(m[s.slice(0, 7)] || {})[followKey(+s.slice(8))] || v; }
    if (v) out.push({ from: iso(from), to: iso(from + 6 * day), followers: v, diff: out.length ? v - out.at(-1).followers : null });
  }
  return out.reverse().slice(0, n || 12);
}
const RULES = { followKey, followWeeks, exportText, videoMeta, monthlyClean, monthlyMerge, exportCaption, categoryOf, resultReport, portfolio, rhythm, monthly, perf, syncData, syncSig, syncMerge, syncConflict, aimCols, aimAt, aimPath, toneOf,
  pieces: d => pieces(d).map(c => ({ ...c, name: pieceName(c) })) };
function rulesCall(name, json) { return JSON.stringify(RULES[name](...JSON.parse(json))); }
