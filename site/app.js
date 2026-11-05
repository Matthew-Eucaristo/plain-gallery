// Plain Gallery site: the hero's tab switcher, the screen index, the live search box,
// the FAQ and the entrance motion. No network requests, no storage.
(() => {
  'use strict';
  const $ = (s, el = document) => el.querySelector(s);
  const $$ = (s, el = document) => [...el.querySelectorAll(s)];
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;

  // ---------- Swapping a screenshot with a short fade ----------
  function swap(img, src, alt) {
    if (img.getAttribute('src') === src) return;
    const ext = img.getAttribute('src').split('.').pop(); // webp, or png when the build had no ffmpeg
    src = src.replace(/\.webp$/, '.' + ext);
    if (reduced) { img.src = src; img.alt = alt; return; }
    img.classList.add('swap');
    const pre = new Image();
    pre.onload = pre.onerror = () => { img.src = src; img.alt = alt; requestAnimationFrame(() => img.classList.remove('swap')); };
    pre.src = src;
  }

  // ---------- Hero: the phone's own tab bar ----------
  const tabs = {
    photos: { shot: 1, name: 'Photos', text: 'Only what your camera took, grouped by day. Pinch to change the size, drag the scrubber to jump through years.', alt: 'The Photos tab: camera photos grouped by Today, Yesterday and earlier days' },
    inbox: { shot: 2, name: 'Inbox', text: 'WhatsApp images, screenshots, downloads and Telegram media land here, not in Photos. Old ones go to the Trash in one tap.', alt: 'The Inbox tab: source filters, a Tidy up card and a card offering to move 5 items older than 60 days to the trash' },
    albums: { shot: 7, name: 'Albums', text: 'Every folder on the phone, plus Favorites, Videos, Screenshots and Trash. Shown here in the dark theme.', alt: 'The Albums tab in dark theme: Favorites, Videos, Screenshots and Trash, then Camera, WhatsApp Images, Screenshots and Download folders' },
    search: { shot: 5, name: 'Search', text: 'Typing “wa october” finds WhatsApp pictures from the latest October. Try it further down this page.', alt: 'The Search tab with the query wa october, showing 8 results and the filters October 2026 and WhatsApp' },
  };
  const tabShot = $('#tab-shot');
  $$('.tabbar button').forEach((btn) => btn.addEventListener('click', () => {
    const t = tabs[btn.dataset.tab];
    $$('.tabbar button').forEach((b) => b.setAttribute('aria-pressed', String(b === btn)));
    swap(tabShot, `shots/${t.shot}.webp`, t.alt);
    $('#tab-name').textContent = t.name;
    $('#tab-text').textContent = t.text;
  }));

  // ---------- Screen index ----------
  const stageAlt = {
    6: 'Tidy up: one WhatsApp image at a time, with Delete, Skip and Keep buttons',
    4: 'The share sheet over a photo: Recommended, Original, Small and Custom',
    3: 'The viewer: a photo full screen with Share, Edit, Favorite, Info and Delete',
    8: 'The Photos tab in the dark theme',
  };
  const stageShot = $('#stage-shot');
  $$('.names button').forEach((btn) => btn.addEventListener('click', () => {
    const n = btn.dataset.shot;
    $$('.names button').forEach((b) => b.setAttribute('aria-pressed', String(b === btn)));
    $$('[data-caption]').forEach((p) => { p.hidden = p.dataset.caption !== n; });
    swap(stageShot, `shots/${n}.webp`, stageAlt[n]);
  }));

  // ---------- Search: a line-for-line port of SearchQueryParser (core/model, SearchQuery.kt) ----------
  const monthNames = [
    ['januari', 'january', 'jan'], ['februari', 'february', 'feb', 'pebruari'], ['maret', 'march', 'mar'],
    ['april', 'apr'], ['mei', 'may'], ['juni', 'june', 'jun'], ['juli', 'july', 'jul'],
    ['agustus', 'august', 'aug', 'agu', 'agt', 'ags'], ['september', 'sep', 'sept'],
    ['oktober', 'october', 'okt', 'oct'], ['november', 'nov', 'nop', 'nopember'], ['desember', 'december', 'des', 'dec'],
  ];
  const months = new Map();
  monthNames.forEach((names, i) => names.forEach((n) => months.set(n, i + 1)));
  const kinds = { video: 'Video', videos: 'Video', foto: 'Photo', photo: 'Photo', photos: 'Photo', gambar: 'Photo', image: 'Photo', images: 'Photo' };
  const sources = {
    wa: 'WhatsApp', whatsapp: 'WhatsApp', ss: 'Screenshot', screenshot: 'Screenshot', screenshots: 'Screenshot', tangkapan: 'Screenshot',
    kamera: 'Camera', camera: 'Camera', download: 'Download', downloads: 'Download', unduhan: 'Download', telegram: 'Telegram', tele: 'Telegram',
  };
  const favoriteWords = new Set(['favorit', 'favorite', 'favorites', 'favourite', 'fav', 'suka', 'disukai']);
  const stopWords = new Set(['di', 'dari', 'pada', 'tanggal', 'yang', 'dan', 'from', 'in', 'on', 'the', 'of', 'and']);
  const eidDates = {
    2012: '2012-08-19', 2013: '2013-08-08', 2014: '2014-07-28', 2015: '2015-07-17', 2016: '2016-07-06', 2017: '2017-06-25',
    2018: '2018-06-15', 2019: '2019-06-05', 2020: '2020-05-24', 2021: '2021-05-13', 2022: '2022-05-02', 2023: '2023-04-22',
    2024: '2024-04-10', 2025: '2025-03-31', 2026: '2026-03-20', 2027: '2027-03-10', 2028: '2028-02-27', 2029: '2029-02-15', 2030: '2030-02-05',
  };

  // Dates are plain calendar days, held as UTC midnights so no time zone shifts them.
  const day = (y, m, d) => new Date(Date.UTC(y, m - 1, d));
  const addDays = (dt, n) => new Date(dt.getTime() + n * 86400000);
  const addMonths = (y, m, n) => { const t = (y * 12 + (m - 1)) + n; return [Math.floor(t / 12), (t % 12) + 1]; };
  const valid = (y, m, d) => { const t = day(y, m, d); return t.getUTCFullYear() === y && t.getUTCMonth() === m - 1 && t.getUTCDate() === d; };
  const after = (a, b) => a.getTime() > b.getTime();
  const toInt = (s) => (s != null && /^[+-]?\d+$/.test(s) ? parseInt(s, 10) : null);
  const toYear = (s) => { const n = toInt(s); return n != null && s.length === 4 && n >= 1970 && n <= 2100 ? n : null; };

  function relativeDate(phrase, now) {
    const monday = addDays(now, -((now.getUTCDay() + 6) % 7));
    const y = now.getUTCFullYear(), m = now.getUTCMonth() + 1;
    const monthStart = (k) => { const [yy, mm] = addMonths(y, m, k); return day(yy, mm, 1); };
    const yearF = (yy, label) => ({ start: day(yy, 1, 1), end: day(yy + 1, 1, 1), label });
    switch (phrase) {
      case 'hari ini': case 'today': return { start: now, end: addDays(now, 1), label: 'Today' };
      case 'kemarin': case 'yesterday': return { start: addDays(now, -1), end: now, label: 'Yesterday' };
      case 'minggu ini': case 'this week': return { start: monday, end: addDays(monday, 7), label: 'This week' };
      case 'minggu lalu': case 'last week': return { start: addDays(monday, -7), end: monday, label: 'Last week' };
      case 'bulan ini': case 'this month': return { start: monthStart(0), end: monthStart(1), label: 'This month' };
      case 'bulan lalu': case 'last month': return { start: monthStart(-1), end: monthStart(0), label: 'Last month' };
      case 'tahun ini': case 'this year': return yearF(y, 'This year');
      case 'tahun lalu': case 'last year': return yearF(y - 1, 'Last year');
      default: return null;
    }
  }
  function holiday(phrase) {
    switch (phrase) {
      case 'lebaran': case 'idulfitri': case 'idul fitri': case 'eid': return 'Eid';
      case 'natal': case 'christmas': case 'xmas': return 'Christmas';
      case 'tahun baru': case 'new year': case 'newyear': return 'New Year';
      case 'agustusan': case '17an': case 'kemerdekaan': return '17 August';
      default: return null;
    }
  }
  function holidayWindow(h, y) {
    if (h === 'Eid') {
      const s = eidDates[y]; if (!s) return null;
      const [yy, mm, dd] = s.split('-').map(Number); const d = day(yy, mm, dd);
      return [addDays(d, -3), addDays(d, 8)];
    }
    if (h === 'Christmas') return [day(y, 12, 24), day(y, 12, 27)];
    if (h === 'New Year') return [day(y - 1, 12, 31), day(y, 1, 2)];
    return [day(y, 8, 16), day(y, 8, 19)];
  }
  function holidayFilter(h, year, now) {
    const ny = now.getUTCFullYear();
    let resolved = year;
    if (resolved == null) {
      resolved = [ny, ny - 1].find((y) => { const w = holidayWindow(h, y); return w ? !after(w[0], now) : false; });
      if (resolved == null) resolved = ny;
    }
    const w = holidayWindow(h, resolved) || [day(resolved, 1, 1), day(resolved + 1, 1, 1)];
    return { start: w[0], end: w[1], label: `${h} ${resolved}` };
  }
  function latestYearFor(month, d, now) {
    const y = now.getUTCFullYear();
    return !valid(y, month, d) || after(day(y, month, d), now) ? y - 1 : y;
  }

  function parse(input, now) {
    const tokens = input.toLowerCase().split(/\s+/).filter(Boolean);
    const q = { terms: [], kind: null, sources: [], favorites: false, date: null };
    const addSource = (s) => { if (!q.sources.includes(s)) q.sources.push(s); };
    let i = 0;
    while (i < tokens.length) {
      const token = tokens[i], next = tokens[i + 1];
      const pair = next != null ? `${token} ${next}` : null;
      let r;
      if ((r = relativeDate(pair, now))) { q.date = r; i += 2; continue; }
      if ((r = holiday(pair))) { const y = toYear(tokens[i + 2]); q.date = holidayFilter(r, y, now); i += y != null ? 3 : 2; continue; }
      if ((r = relativeDate(token, now))) { q.date = r; i++; continue; }
      if ((r = holiday(token))) { const y = toYear(next); q.date = holidayFilter(r, y, now); i += y != null ? 2 : 1; continue; }

      const dd = toInt(token);
      const dm = next != null ? months.get(next) : undefined;
      if (dd != null && dm != null && dd >= 1 && dd <= 31) {
        const y = toYear(tokens[i + 2]);
        const yy = y != null ? y : latestYearFor(dm, dd, now);
        if (valid(yy, dm, dd)) {
          const d = day(yy, dm, dd);
          q.date = { start: d, end: addDays(d, 1), day: true, label: fmtDay(d) };
          i += y != null ? 3 : 2; continue;
        }
      }
      const m = months.get(token);
      if (m != null) {
        const y = toYear(next);
        const yy = y != null ? y : latestYearFor(m, 1, now);
        const [ey, em] = addMonths(yy, m, 1);
        q.date = { start: day(yy, m, 1), end: day(ey, em, 1), label: `${monthLong[m - 1]} ${yy}` };
        i += y != null ? 2 : 1; continue;
      }
      const year = toYear(token);
      if (year != null) { q.date = { start: day(year, 1, 1), end: day(year + 1, 1, 1), label: String(year) }; i++; continue; }

      if (pair === 'tangkapan layar' || pair === 'rekaman layar') { addSource('Screenshot'); i += 2; continue; }
      if (kinds[token]) { q.kind = kinds[token]; i++; continue; }
      if (sources[token]) { addSource(sources[token]); i++; continue; }
      if (favoriteWords.has(token)) { q.favorites = true; i++; continue; }
      if (!stopWords.has(token)) q.terms.push(token);
      i++;
    }
    return q;
  }

  const monthShort = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  const monthLong = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
  function fmtDay(d) { return `${d.getUTCDate()} ${monthShort[d.getUTCMonth()]} ${d.getUTCFullYear()}`; }

  const input = $('#q');
  if (input) {
    const chips = $('#sq-chips'), detail = $('#sq-detail'), text = $('#sq-text');
    const render = () => {
      const t = new Date();
      const now = day(t.getFullYear(), t.getMonth() + 1, t.getDate());
      const q = parse(input.value, now);
      text.textContent = input.value.trim();
      const chipList = [];
      if (q.date) chipList.push([q.date.label, '']);
      q.sources.forEach((s) => chipList.push([s, '']));
      if (q.kind) chipList.push([q.kind, '']);
      if (q.favorites) chipList.push(['Favorites', '']);
      q.terms.forEach((w) => chipList.push([`“${w}”`, 'term']));
      chips.replaceChildren(...chipList.map(([label, cls]) => {
        const li = document.createElement('li'); li.textContent = label; if (cls) li.className = cls; return li;
      }));
      const rows = [];
      if (q.date) {
        const last = addDays(q.date.end, -1);
        rows.push(['When', q.date.start.getTime() === last.getTime() ? fmtDay(last) : `${fmtDay(q.date.start)} to ${fmtDay(last)}`]);
      }
      if (q.sources.length) rows.push(['From', q.sources.join(', ')]);
      if (q.kind) rows.push(['Kind', q.kind === 'Video' ? 'Videos only' : 'Photos only']);
      if (q.favorites) rows.push(['Only', 'Favorites']);
      if (q.terms.length) rows.push(['Name has', q.terms.map((w) => `“${w}”`).join(' and ')]);
      if (!rows.length) rows.push(['', 'Type a month, a source like “wa”, or part of a file name.']);
      detail.replaceChildren(...rows.map(([k, v]) => {
        const div = document.createElement('div');
        const dt = document.createElement('dt'); dt.textContent = k;
        const dd = document.createElement('dd'); dd.textContent = v;
        div.append(dt, dd); return div;
      }));
      $$('.choices button').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.q === input.value)));
    };
    input.addEventListener('input', render);
    $$('.choices button').forEach((b) => b.addEventListener('click', () => { input.value = b.dataset.q; render(); }));
    render();
  }

  // ---------- FAQ: one answer at a time ----------
  const pane = $('.pane-in');
  const qas = $$('.qa');
  function select(qa, toggle) {
    const wasOn = qa.classList.contains('on');
    qas.forEach((x) => { x.classList.remove('on'); $('button', x).setAttribute('aria-expanded', 'false'); });
    if (toggle && wasOn && !matchMedia('(min-width: 900px)').matches) return;
    qa.classList.add('on');
    $('button', qa).setAttribute('aria-expanded', 'true');
    if (pane) {
      pane.innerHTML = $('.a', qa).innerHTML;
      if (!reduced) pane.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 150, easing: 'ease-out' });
    }
  }
  qas.forEach((qa) => {
    const btn = $('button', qa);
    btn.addEventListener('click', () => select(qa, true));
    btn.addEventListener('focus', () => { if (matchMedia('(min-width: 900px)').matches) select(qa, false); });
    btn.addEventListener('mouseenter', () => { if (matchMedia('(hover: hover) and (min-width: 900px)').matches) select(qa, false); });
  });
  if (qas.length) select(qas[0], false);

  // ---------- Entrances: each section's parts rise in turn, once ----------
  if (!reduced && 'IntersectionObserver' in window) {
    const parts = $$('main section h2, main .rise, .perms tbody tr:not(.gap), .names li, .rows tr, .qa, .stage, .board .tile, .table-title');
    document.documentElement.classList.add('motion');
    const io = new IntersectionObserver((entries) => {
      entries.forEach((e) => { if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target); } });
    }, { rootMargin: '0px 0px -8% 0px' });
    const counters = new Map();
    parts.forEach((el) => {
      el.classList.add('rise');
      const group = el.parentElement;
      const n = counters.get(group) || 0;
      counters.set(group, n + 1);
      el.style.setProperty('--d', `${Math.min(n, 8) * 70}ms`);
      io.observe(el);
    });
  }
})();
