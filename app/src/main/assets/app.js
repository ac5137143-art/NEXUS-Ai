'use strict';
// Данные приходят только из SQLite через NexusNative.call. DOM строится без innerHTML для данных (они недоверенные).
const $ = id => document.getElementById(id);
const h = (tag, attrs = {}, ...kids) => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') e.className = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (v !== false && v != null) e.setAttribute(k, v);
  }
  for (const c of kids.flat(Infinity)) if (c != null && c !== false) e.append(c.nodeType ? c : document.createTextNode(String(c)));
  return e;
};
// Иконки — статические строки (не данные), поэтому innerHTML здесь безопасен.
const ICONS = {
  home: '<path d="M3 11l9-8 9 8v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',
  worlds: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18"/>',
  chars: '<circle cx="12" cy="8" r="4"/><path d="M4 21c0-4 4-6 8-6s8 2 8 6"/>',
  catalog: '<path d="M4 5h7v14H4zM13 5h7v14h-7z"/>',
  more: '<circle cx="5" cy="12" r="1.5"/><circle cx="12" cy="12" r="1.5"/><circle cx="19" cy="12" r="1.5"/>',
  back: '<path d="M15 5l-7 7 7 7"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  trash: '<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"/>',
  search: '<circle cx="11" cy="11" r="6"/><path d="M20 20l-4-4"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M18.4 5.6l-2.1 2.1M7.7 16.3l-2.1 2.1"/>',
  pin: '<path d="M12 21s-6.5-5.6-6.5-11a6.5 6.5 0 0 1 13 0c0 5.4-6.5 11-6.5 11z"/><circle cx="12" cy="10" r="2.3"/>',
  lock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',
  play: '<path d="M8 5.5v13l10.5-6.5z"/>',
  orbit: '<circle cx="12" cy="12" r="2.6"/><ellipse cx="12" cy="12" rx="9.5" ry="4.2" transform="rotate(-30 12 12)"/><circle cx="19" cy="7.5" r="1.1"/>'
};
function icon(n, s = 22) {
  const e = document.createElement('span');
  e.className = 'ic';
  e.innerHTML = '<svg width="' + s + '" height="' + s + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">' + ICONS[n] + '</svg>';
  return e;
}
const btn = (t, f, c = '', ic) => h('button', { class: 'btn ' + c, onclick: f }, ic ? icon(ic, 18) : null, t);
const chip = (t, c = '') => h('span', { class: 'chip ' + c }, t);
const card = (...k) => h('div', { class: 'card' }, ...k);
const fmt = ts => ts ? new Date(ts).toLocaleString('ru-RU', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : '—';
const hue = s => { let x = 0; for (const c of String(s)) x = (x * 31 + c.charCodeAt(0)) % 360; return x; };
const grad = s => 'linear-gradient(135deg,hsl(' + hue(s) + ' 70% 52%),hsl(' + ((hue(s) + 55) % 360) + ' 70% 38%))';
function avatar(name, size = 44) {
  return h('div', { class: 'av', style: 'width:' + size + 'px;height:' + size + 'px;font-size:' + Math.round(size * 0.42) + 'px;background:' + grad(name || '?') },
    (name || '?').trim().slice(0, 1).toUpperCase());
}
const KINDS = ['Современный', 'Повседневный', 'Школьный', 'Фэнтези', 'Научная фантастика', 'Постапокалипсис', 'Исторический', 'Смешанный', 'Свой'];
const SCALES = {
  trait: { words: ['почти нет', 'слабо', 'умеренно', 'заметно', 'сильно'], lo: 'не проявляется', hi: 'проявляется очень сильно',
    hint: 'Насколько ярко черта выражена. 0 — не проявляется (или выражена противоположная), 50 — как у большинства людей, 100 — определяет характер. Черта лишь повышает или понижает вероятность поступков, а не диктует их.' },
  arch: { words: ['почти нет', 'иногда', 'заметно', 'часто', 'почти всегда'], lo: 'не влияет на поведение', hi: 'определяет поведение',
    hint: 'Как часто и ярко проявляется типичное поведение архетипа. 30 — иногда, 60 — заметно, 100 — почти всегда. Архетипов может быть несколько, и они не отменяют индивидуальность и жёсткие правила.' },
  need: { words: ['острая нехватка', 'нужно закрыть', 'нормально', 'хорошо', 'полностью'], lo: 'острая нехватка', hi: 'полностью удовлетворена',
    hint: 'Насколько потребность удовлетворена СЕЙЧАС. 100 — всё хорошо, 0 — острая нехватка. Со временем значение падает; ниже 15 персонаж займётся этим сам (уснёт, поест). Не заданная потребность в расчётах не участвует.' },
  emotion: { words: ['нет', 'слабо', 'умеренно', 'сильно', 'очень сильно'], lo: 'не чувствует', hi: 'захлёстывает',
    hint: 'Сила переживания прямо сейчас. 0 — нет, 30 — лёгкое, 60 — сильное, 100 — захлёстывает. Эмоции со временем затухают сами; постоянный характер — это черты.' },
  rel: { words: ['нет', 'слабо', 'умеренно', 'сильно', 'очень сильно'], lo: 'совсем нет', hi: 'максимум',
    hint: 'Как этот персонаж относится к другому. 0 — совсем нет, 50 — обычный уровень знакомых, 100 — максимум. Для «раздражения», «ревности» и «страха» большее число — хуже. Значение не заданное = не определено.' }
};
const wordOf = (k, v) => SCALES[k].words[v < 20 ? 0 : v < 40 ? 1 : v < 60 ? 2 : v < 80 ? 3 : 4];
function legend(kind) {
  const sc = SCALES[kind];
  return h('details', { class: 'legend' }, h('summary', {}, 'Как читать шкалу 0–100'),
    h('div', { class: 'scalebar' }, sc.words.map((w, i) => h('span', {}, w, h('i', {}, (i * 20) + '–' + (i === 4 ? 100 : i * 20 + 19))))), h('p', { class: 'dim sm' }, sc.hint));
}
const PRI = { 1: 'высокий', 2: 'средний', 3: 'низкий' };

const LOG = [];
function logErr(m) { LOG.push(new Date().toTimeString().slice(0, 8) + ' ' + m); if (LOG.length > 30) LOG.shift(); }
window.onerror = (msg, src, line) => { logErr('JS: ' + msg + ' (стр. ' + line + ')'); toast('Ошибка: ' + msg); };
function toast(m) {
  const t = $('toast'); t.textContent = m; t.hidden = false;
  clearTimeout(toast.t); toast.t = setTimeout(() => { t.hidden = true; }, 3500);
}
function api(method, args = {}) {
  let r;
  try { r = JSON.parse(NexusNative.call(method, JSON.stringify(args))); }
  catch (e) { toast('Ошибка связи с приложением'); throw e; }
  if (!r.ok) { logErr(method + ': ' + r.error); toast(r.error); throw new Error(r.error); }
  return r.data;
}

// ---------- каталог: встроенный + пользовательский ----------
let CUSTOM = { traits: [], archetypes: [] };
const loadCustom = () => { CUSTOM = api('listCustom'); };
const allTraits = () => TRAITS.concat(CUSTOM.traits.map(t => ({ id: t.id, name: t.name, catName: t.category || 'Свои', desc: t.description, custom: true })));
const allArch = () => ARCHETYPES.concat(CUSTOM.archetypes.map(a => ({ id: a.id, name: a.name, desc: a.description, group: 'Свои', custom: true })));
const traitInfo = id => allTraits().find(t => t.id === id) || { id, name: '(удалённая черта)', catName: '' };
const archInfo = id => allArch().find(a => a.id === id) || { id, name: '(удалённый архетип)', desc: '', group: '' };

// ---------- окна ----------
let onSheetClose = null;
function sheet(...content) {
  const s = $('sheet');
  s.replaceChildren(h('div', { class: 'back', onclick: closeSheet }), h('div', { class: 'pane' }, ...content));
  s.hidden = false;
}
function closeSheet() {
  $('sheet').hidden = true; $('sheet').replaceChildren();
  const f = onSheetClose; onSheetClose = null; if (f) f();
}
function confirmSheet(title, text, onYes) {
  sheet(h('h3', {}, title), h('p', { class: 'dim' }, text),
    h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'),
      btn('Удалить', () => { try { onYes(); } catch (e) { return; } closeSheet(); render(); }, 'danger')));
}
function openForm(title, fields, vals, save) {
  const inputs = {};
  const body = fields.map(f => {
    let el;
    if (f.t === 'area') el = h('textarea', { rows: 4, maxlength: f.max });
    else if (f.t === 'select') {
      const opts = f.o.slice();
      if (vals[f.k] && !opts.includes(vals[f.k])) opts.push(vals[f.k]);
      el = h('select', {}, h('option', { value: '' }, '— не выбрано —'), opts.map(o => h('option', { value: o }, o)));
    } else el = h('input', { type: 'text', maxlength: f.max });
    el.value = vals[f.k] || '';
    inputs[f.k] = el;
    return h('label', { class: 'fld' }, f.l + (f.req ? ' *' : ''), el);
  });
  sheet(h('h3', {}, title), body, h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Сохранить', () => {
    const v = {};
    for (const f of fields) v[f.k] = inputs[f.k].value;
    if (fields.some(f => f.req && !v[f.k].trim())) return toast('Заполните обязательные поля');
    try { save(v); } catch (e) { return; }
    closeSheet(); render();
  })));
}
const empty = (ic, text, ...more) => h('div', { class: 'empty' }, h('div', { class: 'big' }, icon(ic, 30)), h('p', {}, text), ...more);

// ---------- главная ----------
function vHome(root) {
  const d = api('dashboard');
  if (!d.world) {
    root.append(card(empty('worlds', 'Пока нет миров. Создайте первый — затем добавляйте в него персонажей.'),
      btn('Создать мир', () => { go('worlds'); editWorld(); }, 'block', 'plus')));
  } else {
    let st = null, g = { relations: [], characters: [] };
    try { st = api('simState', { worldId: d.world.id }); g = api('graphData', { worldId: d.world.id }); } catch (e) { }
    root.append(h('div', { class: 'hero sky-' + (st ? st.sky : 'day') },
      h('div', { class: 'hero-top' }, h('div', {}, h('div', { class: 'kicker' }, 'Живой мир' + (d.world.kind ? ' · ' + d.world.kind : '')), h('h2', {}, d.world.name)), st ? clockEl(st) : null),
      st ? textMap(st, charSheet) : null,
      h('div', { class: 'stats' }, stat(d.characterCount, 'персонажей'), stat(d.eventCount, 'событий'), stat(st ? (st.locations || []).length : 0, 'локаций')),
      h('div', { class: 'row' }, btn('Войти в мир', () => go('sim'), '', 'play'), btn('Персонажи', () => go('chars'), 'ghost', 'chars'))));
    root.append(card(h('h3', {}, 'Последние события'),
      h('ul', { class: 'ev' }, d.events.map(e => h('li', {}, h('span', {}, e.text), h('span', { class: 'dim sm' }, fmt(e.created_at)))))));
  }
  if (d.world) {
    const steps = [['Создать мир', true], ['Добавить хотя бы двух персонажей', d.characterCount >= 2], ['Выбрать персонажам черты', d.traitLinks > 0],
      ['Задать цели', d.goalCount > 0], ['Связать персонажей отношениями', d.relationCount > 0]];
    if (steps.some(x => !x[1])) root.append(card(h('h3', {}, 'Первые шаги'),
      steps.map(([t, ok]) => h('div', { class: 'goal' + (ok ? ' done' : '') }, h('span', { class: 'tick' }, ok ? icon('check', 16) : null), h('div', { class: 'gt' }, t)))));
  }
  try {
    const cs2 = api('listConnections'), bs = api('budgetStatus');
    if (bs.stopped) root.append(h('div', { class: 'card', style: 'border-color:var(--err)' }, h('b', { class: 'err' }, 'ИИ остановлен'), h('p', { class: 'dim sm' }, bs.stopped),
      h('div', { class: 'row' }, btn('Изменить лимиты', () => go('ai'), 'ghost'), btn('Продолжить', () => { api('resumeBudget'); render(); }))));
    root.append(card(h('h3', {}, 'Состояние систем'),
      h('div', {}, cs2.length ? chip('ИИ: подключений ' + cs2.length, 'on') : chip('ИИ не настроен', 'warn'), chip('запросов сегодня: ' + bs.requestsToday, bs.requestsToday ? 'ac' : ''),
        chip('Симуляция — этап 5', 'warn')),
      cs2.length ? null : btn('Настроить ИИ', () => go('ai'), 'ghost')));
  } catch (e) { }
}
const stat = (n, label) => h('div', { class: 'stat' }, h('b', {}, n), h('span', { class: 'dim sm' }, label));

// ---------- миры ----------
function editWorld(w) {
  openForm(w ? 'Изменить мир' : 'Новый мир', [
    { k: 'name', l: 'Название', req: 1, max: 100 },
    { k: 'kind', l: 'Тип мира', t: 'select', o: KINDS },
    { k: 'description', l: 'Описание', t: 'area', max: 2000 }
  ], w || {}, v => api('saveWorld', { ...v, id: w ? w.id : '' }));
}
function vWorlds(root) {
  const d = api('listWorlds');
  if (!d.worlds.length) root.append(card(empty('worlds', 'Миров пока нет.')));
  for (const w of d.worlds) {
    const active = w.id === d.activeId;
    root.append(card(
      h('div', { class: 'cover', style: 'background:' + grad(w.name) }),
      h('div', {}, active ? chip('активный', 'on') : null, w.kind ? chip(w.kind) : null),
      h('h3', {}, w.name),
      w.description ? h('p', { class: 'dim' }, w.description) : null,
      h('div', { class: 'dim sm' }, 'Персонажей: ' + w.character_count + ' · событий: ' + w.event_count + ' · изменён ' + fmt(w.updated_at)),
      h('div', { class: 'row' },
        active ? null : btn('Сделать активным', () => { api('setActiveWorld', { id: w.id }); render(); }, 'ghost'),
        btn('Правила (' + w.rule_count + ')', () => rulesSheet(w), 'ghost'),
        btn('Локации (' + w.location_count + ')', () => locationsSheet(w), 'ghost'),
        btn('Копия', () => { try { api('copyWorld', { id: w.id }); toast('Мир скопирован'); } catch (e) { return; } render(); }, 'ghost'),
        btn('Изменить', () => editWorld(w), 'ghost'),
        btn('Удалить', () => confirmSheet('Удалить мир «' + w.name + '»?',
          'Будут удалены персонажи (' + w.character_count + ') и все события мира. Это нельзя отменить.',
          () => api('deleteWorld', { id: w.id })), 'danger'))));
  }
  root.append(h('button', { class: 'fab', onclick: () => editWorld() }, icon('plus', 26)));
}

// ---------- персонажи: список ----------
function vChars(root) {
  const d = api('listCharacters');
  if (!d.world) {
    root.append(card(empty('worlds', 'Сначала создайте мир и сделайте его активным.'), btn('К мирам', () => go('worlds'), 'block')));
    return;
  }
  root.append(h('div', { class: 'dim sm' }, 'Мир: ' + d.world.name));
  const list = h('div');
  const draw = (q) => {
    list.replaceChildren();
    const rows = d.characters.filter(c => !q || c.name.toLowerCase().includes(q.toLowerCase()));
    if (!rows.length) list.append(card(empty('chars', d.characters.length ? 'Никого не найдено.' : 'В этом мире пока нет персонажей.')));
    for (const c of rows) {
      list.append(h('div', { class: 'card tap', onclick: () => openEditor(c.id) },
        h('div', { class: 'li' }, avatar(c.name, 48),
          h('div', { class: 'grow' }, h('b', {}, c.name, c.is_player ? chip('вы', 'on') : null),
            h('span', { class: 'dim sm' }, [c.role, c.species, c.age ? c.age + ' лет' : ''].filter(Boolean).join(' · ') || 'Роль не указана')),
          h('span', { class: 'dim' }, '›')),
        h('div', { class: 'sm', style: 'margin-top:8px' }, c.top_goal ? 'Цель: ' + c.top_goal : h('span', { class: 'dim' }, 'Цели не заданы')),
        h('div', {}, c.trait_count ? chip('черт: ' + c.trait_count, 'ac') : null, c.archetype_count ? chip('архетипов: ' + c.archetype_count, 'ac') : null)));
    }
  };
  if (d.characters.length > 5) { const q = h('input', { type: 'text', placeholder: 'Поиск по имени', oninput: () => draw(q.value) }); root.append(q); }
  root.append(list);
  draw('');
  root.append(h('button', { class: 'fab', onclick: () => newChar(d.world.id) }, icon('plus', 26)));
}
function newChar(worldId) {
  const name = h('input', { type: 'text', maxlength: 100, placeholder: 'Например, Лера' });
  const tpl = h('select', {}, h('option', { value: '' }, 'Без шаблона'), TEMPLATES.map((t, i) => h('option', { value: i }, t.name)));
  const desc = h('textarea', { rows: 4, maxlength: 3000, placeholder: 'Лера — любопытная девушка, любит чай, стесняется незнакомцев, хорошо относится к Андрею…' });
  sheet(h('h3', {}, 'Новый персонаж'),
    h('label', { class: 'fld' }, 'Имя *', name),
    h('label', { class: 'fld' }, 'Шаблон', tpl, h('span', { class: 'hint' }, 'Это только стартовый профиль — всё можно изменить.')),
    h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Создать', () => {
      if (!name.value.trim()) return toast('Введите имя');
      let id;
      try {
        id = api('createCharacter', { worldId, name: name.value }).id;
        if (tpl.value !== '') applyTemplate(id, TEMPLATES[+tpl.value]);
      } catch (e) { return; }
      closeSheet(); openEditor(id);
    })),
    h('h4', {}, 'Или по описанию (нужен ИИ)'),
    h('label', { class: 'fld' }, 'Описание персонажа', desc, h('span', { class: 'hint' }, 'ИИ предложит профиль и отметит свои предположения. До сохранения вы всё сможете изменить.')),
    h('div', { class: 'row' }, btn('Составить профиль', () => { if (desc.value.trim().length < 10) return toast('Опишите персонажа подробнее'); profileFromAI(worldId, desc.value.trim()); }, 'ghost')));
}
const NAMED = () => TRAITS.map(t => t.name).join('; ');
function parseJsonLoose(t) {
  t = String(t || '').replace(/<think>[\s\S]*?<\/think>/gi, '').replace(/[\u201C\u201D\u00AB\u00BB]/g, '"').replace(/[\u2018\u2019]/g, "'");
  const a = t.indexOf('{');
  if (a < 0) throw new Error('В ответе нет JSON');
  let depth = 0, str = false, esc = false, end = -1;
  for (let i = a; i < t.length; i++) {
    const c = t[i];
    if (str) { if (esc) esc = false; else if (c === '\\') esc = true; else if (c === '"') str = false; }
    else if (c === '"') str = true;
    else if (c === '{') depth++;
    else if (c === '}' && --depth === 0) { end = i; break; }
  }
  let j = t.slice(a, end < 0 ? t.length : end + 1);
  if (end < 0) { // ответ оборван по длине: закрываем незакрытые скобки
    j = j.replace(/,\s*$/, '');
    const open = []; let s2 = false, e2 = false;
    for (const c of j) { if (s2) { if (e2) e2 = false; else if (c === '\\') e2 = true; else if (c === '"') s2 = false; } else if (c === '"') s2 = true; else if (c === '{' || c === '[') open.push(c); else if (c === '}' || c === ']') open.pop(); }
    if (s2) j += '"';
    j += open.reverse().map(c => c === '{' ? '}' : ']').join('');
  }
  j = j.replace(/,\s*([}\]])/g, '$1');
  return JSON.parse(j);
}
const norm = x => String(x == null ? '' : x).toLowerCase().replace(/ё/g, 'е').replace(/[^a-zа-я0-9]+/g, ' ').trim();
function findTrait(name) {
  const n = norm(name);
  if (!n) return null;
  const exact = TRAITS.find(t => norm(t.name) === n) || TRAITS.find(t => norm(t.name).startsWith(n) || n.startsWith(norm(t.name))) || TRAITS.find(t => norm(t.name).includes(n) || (n.length > 5 && n.includes(norm(t.name))));
  if (exact) return exact;
  const stem = TRAITS.filter(t => n.length >= 6 && norm(t.name).slice(0, 5) === n.slice(0, 5)); // «эрудированность» ~ «Эрудиция», но только если совпадение однозначно
  return stem.length === 1 ? stem[0] : null;
}
function findArch(x) {
  const n = norm(x);
  return ARCHETYPES.find(a => a.id === String(x).trim().toLowerCase()) || ARCHETYPES.find(a => norm(a.name) === n || norm(a.name).replace(/э/g, 'е') === n.replace(/э/g, 'е')) || ARCHETYPES.find(a => n && (norm(a.name).startsWith(n) || n.startsWith(a.id)));
}
// Модели отвечают по-разному: массив объектов, объект «название: число», строки «Название: 70».
function entriesOf(v, keyNames) {
  const out = [];
  if (Array.isArray(v)) {
    for (const e of v) {
      if (typeof e === 'string') { const m = e.match(/^(.*?)[\s:=\-–—(]+(\d{1,3})\)?\s*%?$/); out.push(m ? { name: m[1], value: +m[2] } : { name: e, value: 50 }); }
      else if (e && typeof e === 'object') { let nm = ''; for (const k of keyNames) if (e[k]) { nm = e[k]; break; } out.push({ name: nm, value: e.value != null ? +e.value : e.intensity != null ? +e.intensity : e.level != null ? +e.level : 50 }); }
    }
  } else if (v && typeof v === 'object') for (const [k, val] of Object.entries(v)) out.push({ name: k, value: typeof val === 'number' ? val : +val || 50 });
  return out;
}
function rawSheet(title, text, again) {
  const ta = h('textarea', { rows: 10, readonly: 'readonly' }); ta.value = text || '(пустой ответ)';
  sheet(h('h3', {}, title), h('p', { class: 'dim sm' }, 'Так выглядит ответ модели. Если это не JSON, попробуйте другую модель (в разделе «ИИ и API» можно добавить несколько) или повторите.'), ta,
    h('div', { class: 'row' }, again ? btn('Повторить', again) : null, btn('Закрыть', closeSheet, 'ghost')));
}
async function profileFromAI(worldId, text) {
  let cancelled = false;
  const retry = () => profileFromAI(worldId, text);
  sheet(h('h3', {}, 'Составляю профиль…'), h('p', { class: 'dim' }, 'Один запрос к ИИ. Можно отменить — ответ тогда будет проигнорирован.'), h('div', { class: 'row' }, btn('Отмена', () => { cancelled = true; closeSheet(); }, 'ghost')));
  const system = 'Ты помощник, создающий профили персонажей. Всегда отвечай ТОЛЬКО одним валидным JSON-объектом на русском языке: без markdown, без пояснений, без текста до и после. ' +
    'Первый символ ответа — {, последний — }. Не выдумывай биографию: чего нет в описании — пиши в "assumptions".';
  const example = '{"name":"Лера","role":"студентка","age":"20","gender":"женский","species":"человек","description":"коротко о персонаже","appearance":"","motivation":"",' +
    '"traits":[{"name":"Умение слушать","value":70},{"name":"Тяга к новому","value":60}],"archetypes":[{"id":"dandere","value":50}],"goals":["найти редкую книгу"],"assumptions":["возраст не указан"]}';
  const user = 'Описание персонажа:\n' + text + '\n\nВерни JSON ровно такой структуры (пример значений):\n' + example +
    '\n\nНазвания черт бери ТОЛЬКО из списка: ' + NAMED() + '\nId архетипов бери ТОЛЬКО из списка: ' + ARCHETYPES.map(a => a.id).join(', ') +
    '\nvalue — число 0–100 (0 — не проявляется, 50 — как у большинства, 100 — определяет характер). Выбери 4–8 черт и 1–3 архетипа.';
  const ev = await aiCall('aiRun', { task: 'profile', system, user, maxTokens: 2500, json: true, temperature: 0.4 });
  if (cancelled) return;
  if (!ev.ok) { closeSheet(); return toast(errText(ev)); }
  let j;
  try { j = parseJsonLoose(ev.text); }
  catch (e) { return rawSheet('Не удалось разобрать ответ' + (ev.truncated ? ' (он оборван по длине)' : ''), ev.text, retry); }
  if (!j || typeof j !== 'object' || (!j.name && !j.traits && !j.description)) return rawSheet('Ответ не похож на профиль', ev.text, retry);
  profilePreview(worldId, j);
}
function profilePreview(worldId, j) {
  const f = k => String(j[k] || '').slice(0, k === 'description' || k === 'appearance' ? 4000 : 100);
  const fields = { name: f('name'), role: f('role'), age: f('age'), gender: f('gender'), species: f('species'), description: f('description'), appearance: f('appearance'), motivation: String(j.motivation || '').slice(0, 2000) };
  const traits = [], skipped = [];
  for (const t of entriesOf(j.traits, ['name', 'trait', 'title', 'название'])) {
    const x = findTrait(t.name);
    if (x && !traits.some(q => q.id === x.id)) traits.push({ id: x.id, name: x.name, value: Math.max(0, Math.min(100, Math.round(+t.value || 50))) });
    else if (!x) skipped.push(String(t.name || '?'));
  }
  const archs = [];
  for (const a of entriesOf(j.archetypes, ['id', 'name', 'archetype', 'название'])) {
    const x = findArch(a.name);
    if (x && !archs.some(q => q.id === x.id)) archs.push({ id: x.id, name: x.name, value: Math.max(0, Math.min(100, Math.round(+a.value || 50))) });
  }
  const goals = (Array.isArray(j.goals) ? j.goals : typeof j.goals === 'string' ? [j.goals] : []).map(g => String(typeof g === 'object' && g ? (g.text || g.goal || g.name || '') : g).slice(0, 500)).filter(Boolean).slice(0, 5);
  const assumptions = (Array.isArray(j.assumptions) ? j.assumptions : typeof j.assumptions === 'string' ? [j.assumptions] : []).map(g => String(g).slice(0, 300)).filter(Boolean);
  const inputs = {};
  const fld = (l, k, area) => { const el = area ? h('textarea', { rows: 3 }) : h('input', { type: 'text' }); el.value = fields[k]; inputs[k] = el; return h('label', { class: 'fld' }, l, el); };
  sheet(h('h3', {}, 'Предварительный профиль'), h('p', { class: 'dim sm' }, 'Проверьте и при необходимости измените. Пока вы не нажмёте «Создать», ничего не сохранено.'),
    fld('Имя *', 'name'), fld('Роль', 'role'), fld('Возраст', 'age'), fld('Вид', 'species'), fld('Описание', 'description', 1),
    h('h4', {}, 'Черты'), h('div', {}, traits.length ? traits.map(t => chip(t.name + ' · ' + t.value, 'ac')) : h('span', { class: 'dim sm' }, 'ИИ не предложил подходящих черт')),
    skipped.length ? h('div', { class: 'dim sm' }, 'Не найдено в каталоге и пропущено: ' + skipped.join(', ')) : null,
    h('h4', {}, 'Архетипы'), h('div', {}, archs.map(t => chip(t.name + ' · ' + t.value, 'ac'))),
    goals.length ? [h('h4', {}, 'Цели'), goals.map(g => h('div', { class: 'sm' }, '• ' + g))] : null,
    assumptions.length ? [h('h4', {}, 'Предположения ИИ — проверьте'), assumptions.map(g => h('div', { class: 'sm', style: 'color:var(--warn)' }, '⚠ ' + g))] : null,
    h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Создать', () => {
      const nm = inputs.name.value.trim();
      if (!nm) return toast('Введите имя');
      let id;
      try {
        id = api('createCharacter', { worldId, name: nm }).id;
        api('updateCharacter', { id, fields: { role: inputs.role.value, age: inputs.age.value, species: inputs.species.value, description: inputs.description.value, gender: fields.gender, appearance: fields.appearance, motivation: fields.motivation } });
        for (const t of traits) api('setLink', { kind: 'trait', characterId: id, refId: t.id, intensity: t.value });
        for (const a of archs) api('setLink', { kind: 'archetype', characterId: id, refId: a.id, intensity: a.value });
        for (const g of goals) api('addGoal', { characterId: id, text: g, priority: 2 });
      } catch (e) { return; }
      closeSheet(); openEditor(id);
    })));
}
function applyTemplate(id, t) {
  const f = {};
  if (t.role) f.role = t.role;
  if (t.species) f.species = t.species;
  if (t.description) f.description = t.description;
  if (Object.keys(f).length) api('updateCharacter', { id, fields: f });
  for (const [n, v] of t.traits || []) {
    const x = TRAITS.find(y => y.name === n);
    if (x) api('setLink', { kind: 'trait', characterId: id, refId: x.id, intensity: v });
  }
  for (const [a, v] of t.archetypes || []) api('setLink', { kind: 'archetype', characterId: id, refId: a, intensity: v });
}

// ---------- персонажи: редактор ----------
const TABS = [['main', 'Основное'], ['look', 'Внешность'], ['traits', 'Характер'], ['arch', 'Архетипы'], ['goals', 'Цели'], ['habits', 'Привычки'], ['state', 'Состояние'], ['rel', 'Отношения'], ['memory', 'Память'], ['model', 'Модель ИИ'], ['rules', 'Ограничения']];
const ed = { id: null, tab: 'main', data: null, pending: {}, timer: null };
const SV = { ok: 'Все изменения сохранены', busy: 'Сохранение…', err: 'Не удалось сохранить' };
function setStatus(k) { const e = $('sv'); if (e) { e.textContent = SV[k]; e.className = 'sm ' + (k === 'err' ? 'err' : 'dim'); } }
function queueSave(k, v) {
  if (k === 'name') { if (!v.trim()) return; const n = $('edname'); if (n) n.textContent = v; }
  ed.pending[k] = v; ed.data.ch[k] = v;
  setStatus('busy'); clearTimeout(ed.timer); ed.timer = setTimeout(flush, 700);
}
function flush() {
  clearTimeout(ed.timer);
  if (!ed.id || !Object.keys(ed.pending).length) return;
  const f = ed.pending; ed.pending = {};
  try { api('updateCharacter', { id: ed.id, fields: f }); setStatus('ok'); }
  catch (e) { ed.pending = { ...f, ...ed.pending }; setStatus('err'); }
}
document.addEventListener('visibilitychange', () => { if (document.hidden) flush(); });
function openEditor(id, tab) { ed.id = id; ed.tab = tab || 'main'; ed.pending = {}; go('editor'); }
function leaveEditor() { flush(); ed.id = null; go('chars'); }

function field(label, key, o = {}) {
  const el = o.area ? h('textarea', { rows: o.rows || 5, maxlength: o.max }) : h('input', { type: 'text', maxlength: o.max });
  el.value = ed.data.ch[key] || '';
  el.addEventListener('input', () => queueSave(key, el.value));
  return h('label', { class: 'fld' }, label, el, o.hint ? h('span', { class: 'hint' }, o.hint) : null);
}
function linkList(kind) {
  const isT = kind === 'trait';
  const items = isT ? ed.data.traits : ed.data.archetypes;
  const box = h('div');
  if (!items.length) box.append(h('p', { class: 'dim' }, isT ? 'Черты не выбраны.' : 'Архетипы не выбраны.'));
  for (const it of items) {
    const info = isT ? traitInfo(it.ref) : archInfo(it.ref);
    box.append(sliderRow(info.name, isT ? info.catName : info.desc, it.intensity,
      v => api('setLink', { kind, characterId: ed.id, refId: it.ref, intensity: v }),
      () => { api('removeLink', { kind, characterId: ed.id, refId: it.ref }); render(); }, isT ? 'trait' : 'arch'));
  }
  box.append(h('div', { class: 'row' }, btn(isT ? 'Добавить черты' : 'Добавить архетипы', () => pickLink(kind), '', 'plus')));
  return box;
}
function pickLink(kind) {
  const isT = kind === 'trait';
  const have = new Set((isT ? ed.data.traits : ed.data.archetypes).map(x => x.ref));
  const items = isT ? allTraits() : allArch();
  const groups = [...new Set(items.map(i => isT ? i.catName : i.group))];
  let q = '', cat = '';
  const list = h('div', { class: 'plist' });
  const draw = () => {
    list.replaceChildren();
    const ql = q.toLowerCase();
    const rows = items.filter(i => (!cat || (isT ? i.catName : i.group) === cat) && (!ql || i.name.toLowerCase().includes(ql)));
    if (!rows.length) list.append(h('p', { class: 'dim' }, 'Ничего не найдено'));
    for (const i of rows) {
      const b = h('button', { class: 'pit' + (have.has(i.id) ? ' on' : '') },
        h('span', { class: 'pt' }, h('b', {}, i.name), h('span', { class: 'dim sm' }, isT ? i.catName : i.desc)),
        icon(have.has(i.id) ? 'check' : 'plus', 18));
      b.addEventListener('click', () => {
        try {
          if (have.has(i.id)) { api('removeLink', { kind, characterId: ed.id, refId: i.id }); have.delete(i.id); }
          else { api('setLink', { kind, characterId: ed.id, refId: i.id, intensity: 50 }); have.add(i.id); }
        } catch (e) { return; }
        b.classList.toggle('on', have.has(i.id));
        b.lastChild.replaceWith(icon(have.has(i.id) ? 'check' : 'plus', 18));
      });
      list.append(b);
    }
  };
  const search = h('input', { type: 'text', placeholder: 'Поиск', oninput: () => { q = search.value; draw(); } });
  const sel = h('select', { onchange: () => { cat = sel.value; draw(); } }, h('option', { value: '' }, 'Все категории'), groups.map(g => h('option', { value: g }, g)));
  onSheetClose = render;
  sheet(h('h3', {}, isT ? 'Черты характера' : 'Архетипы'), search, sel, list,
    h('div', { class: 'row' }, btn('Готово', closeSheet)));
  draw();
}
function tGoals() {
  const box = h('div');
  box.append(field('Мотивация', 'motivation', { area: 1, max: 2000, hint: 'Что движет персонажем' }));
  box.append(h('h4', {}, 'Цели'));
  if (!ed.data.goals.length) box.append(h('p', { class: 'dim' }, 'Целей пока нет.'));
  for (const g of ed.data.goals) {
    const done = g.status === 'done';
    box.append(h('div', { class: 'goal' + (done ? ' done' : '') },
      h('button', { class: 'tick', onclick: () => { api('updateGoal', { id: g.id, status: done ? 'active' : 'done' }); render(); } }, done ? icon('check', 16) : null),
      h('div', { class: 'gt' }, g.text, ' ', chip(PRI[g.priority])),
      h('button', { class: 'iconbtn', onclick: () => { api('deleteGoal', { id: g.id }); render(); } }, icon('trash', 18))));
  }
  const inp = h('input', { type: 'text', maxlength: 500, placeholder: 'Новая цель' });
  const pri = h('select', {}, [1, 2, 3].map(p => h('option', { value: p, selected: p === 2 ? 'selected' : null }, 'Приоритет: ' + PRI[p])));
  const add = () => { if (!inp.value.trim()) return toast('Введите цель'); try { api('addGoal', { characterId: ed.id, text: inp.value, priority: +pri.value }); } catch (e) { return; } render(); };
  box.append(h('label', { class: 'fld' }, 'Добавить цель', inp), pri, h('div', { class: 'row' }, btn('Добавить', add, '', 'plus')));
  return box;
}
function vEditor(root) {
  let d;
  try { d = api('getCharacter', { id: ed.id }); } catch (e) { ed.id = null; view = 'chars'; return render(); }
  ed.data = d;
  loadCustom();
  const ch = d.ch;
  root.append(h('div', { class: 'edhead' },
    h('button', { class: 'iconbtn', onclick: leaveEditor }, icon('back')),
    avatar(ch.name, 42),
    h('div', { class: 'edt' }, h('b', { id: 'edname' }, ch.name), h('span', { id: 'sv', class: 'sm dim' }, SV.ok))));
  root.append(h('div', { class: 'tabs' }, TABS.map(([k, l]) => h('button', { class: ed.tab === k ? 'on' : '', onclick: () => { flush(); ed.tab = k; render(); } }, l))));
  const body = h('div', { style: 'padding:0 14px' });
  if (ed.tab === 'main') {
    body.append(field('Имя *', 'name', { max: 100 }), field('Роль в мире', 'role', { max: 100 }), field('Возраст', 'age', { max: 40, hint: 'Можно текстом: «около 300 лет»' }),
      field('Пол (если применимо)', 'gender', { max: 40 }), field('Раса или вид', 'species', { max: 100 }), field('Описание', 'description', { area: 1, max: 4000 }),
      (() => { const cb = h('input', { type: 'checkbox', checked: ch.is_player ? 'checked' : null, onchange: () => { try { api('setPlayer', { characterId: ch.id, value: cb.checked }); } catch (e) { cb.checked = !cb.checked; return; } toast(cb.checked ? 'Теперь вы играете за ' + ch.name : 'Персонаж снова живёт сам'); } });
        return h('div', { class: 'card' }, h('label', { class: 'sw' }, cb, 'Это мой персонаж (игрок)'), h('div', { class: 'dim sm' }, 'Вы управляете им сами: он не живёт по расписанию, а в «Мире» вы ходите, говорите и действуете за него. Остальные персонажи реагируют на ваши слова и действия. В мире может быть один игрок.')); })(),
      h('div', { class: 'row' }, btn('Удалить персонажа', () => confirmSheet('Удалить «' + ch.name + '»?', 'Вместе с чертами, архетипами и целями. Это нельзя отменить.',
        () => { ed.pending = {}; api('deleteCharacter', { id: ch.id }); ed.id = null; view = 'chars'; }), 'danger', 'trash')));
  } else if (ed.tab === 'look') body.append(field('Внешность', 'appearance', { area: 1, rows: 8, max: 4000 }));
  else if (ed.tab === 'traits') body.append(h('p', { class: 'dim sm' }, 'Устойчивые черты (0–100) влияют на вероятности и предпочтения, но не отменяют контекст. Временные эмоции — отдельная система.'), legend('trait'), linkList('trait'));
  else if (ed.tab === 'arch') body.append(h('p', { class: 'dim sm' }, 'Можно сочетать несколько архетипов с разной силой. Они не заменяют индивидуальный характер.'), legend('arch'), linkList('archetype'));
  else if (ed.tab === 'goals') body.append(tGoals());
  else if (ed.tab === 'habits') body.append(field('Привычки', 'habits', { area: 1, max: 2000, hint: 'Свободное описание привычек' }), tSchedule(), field('Заметки о расписании', 'schedule', { area: 1, max: 2000 }));
  else if (ed.tab === 'state') body.append(tState());
  else if (ed.tab === 'memory') body.append(tMemory());
  else if (ed.tab === 'model') body.append(tModel());
  else if (ed.tab === 'rel') body.append(tRel());
  else if (ed.tab === 'rules') body.append(field('Ограничения и правила', 'restrictions', { area: 1, rows: 8, max: 4000, hint: 'Пока это заметка. Проверка кодом (RulesEngine) появится на этапах 5–7, до тех пор правила не принуждаются.' }));
  body.append(h('p', { class: 'dim sm', style: 'margin-top:18px' }, 'Скоро: навыки и способности.'));
  root.append(body);
}

// ---------- каталог ----------
const cs = { seg: 'traits', q: '', cat: '' };
function vCatalog(root) {
  loadCustom();
  const isT = cs.seg === 'traits';
  root.append(h('div', { class: 'seg' },
    h('button', { class: isT ? 'on' : '', onclick: () => { cs.seg = 'traits'; cs.cat = ''; render(); } }, 'Черты (' + allTraits().length + ')'),
    h('button', { class: !isT ? 'on' : '', onclick: () => { cs.seg = 'arch'; cs.cat = ''; render(); } }, 'Архетипы (' + allArch().length + ')')));
  const items = isT ? allTraits() : allArch();
  const groups = [...new Set(items.map(i => isT ? i.catName : i.group))];
  const list = h('div'), count = h('div', { class: 'dim sm' });
  const draw = () => {
    list.replaceChildren();
    const ql = cs.q.toLowerCase();
    const rows = items.filter(i => (!cs.cat || (isT ? i.catName : i.group) === cs.cat) && (!ql || i.name.toLowerCase().includes(ql)));
    count.textContent = 'Показано ' + rows.length + ' из ' + items.length;
    for (const i of rows) {
      list.append(card(h('div', { class: 'li' },
        h('div', { class: 'grow' }, h('b', {}, i.name), isT ? null : h('span', { class: 'dim sm', style: 'white-space:normal' }, i.desc)),
        i.custom ? h('button', { class: 'iconbtn', onclick: () => confirmSheet('Удалить «' + i.name + '»?', 'Эта запись также исчезнет у всех персонажей, которые её используют.',
          () => api('deleteCustom', { kind: isT ? 'trait' : 'archetype', id: i.id })) }, icon('trash', 18)) : null),
        h('div', {}, chip(isT ? i.catName : i.group, 'ac'), i.custom ? chip('своя', 'on') : null)));
    }
  };
  const search = h('input', { type: 'text', placeholder: 'Поиск', value: cs.q, oninput: () => { cs.q = search.value; draw(); } });
  const sel = h('select', { onchange: () => { cs.cat = sel.value; draw(); } }, h('option', { value: '' }, 'Все категории'), groups.map(g => h('option', { value: g }, g)));
  sel.value = cs.cat;
  root.append(search, sel, h('div', { class: 'row' }, btn(isT ? 'Своя черта' : 'Свой архетип', () => addCustom(isT), 'ghost', 'plus')), count);
  if (isT) root.append(h('p', { class: 'dim sm' }, 'У встроенных черт пока нет подробных описаний. Интенсивность 0–100 задаётся в профиле персонажа.'));
  root.append(list);
  draw();
}
function addCustom(isT) {
  openForm(isT ? 'Своя черта' : 'Свой архетип',
    isT ? [{ k: 'name', l: 'Название', req: 1, max: 60 }, { k: 'category', l: 'Категория', max: 60 }, { k: 'description', l: 'Описание', t: 'area', max: 500 }]
      : [{ k: 'name', l: 'Название', req: 1, max: 60 }, { k: 'description', l: 'Описание', t: 'area', max: 500 }],
    {}, v => api('addCustom', { kind: isT ? 'trait' : 'archetype', ...v }));
}

// ---------- ещё / настройки ----------
function vMore(root) {
  const row = (ic, t, sub, f) => h('div', { class: 'card tap', onclick: f }, h('span', { class: 'dim' }, icon(ic, 24)), h('div', { class: 'grow' }, h('b', {}, t), h('div', { class: 'dim sm' }, sub)), h('span', { class: 'dim' }, '›'));
  const soon = (t, st) => h('div', { class: 'card', style: 'opacity:.6' }, h('span', { class: 'dim' }, icon('lock', 24)), h('div', { class: 'grow' }, h('b', {}, t), h('div', { class: 'dim sm' }, 'Не реализовано · ' + st)));
  root.append(h('div', { class: 'menu' },
    row('orbit', 'Связи персонажей', 'Граф отношений мира', () => go('graph')),
    row('catalog', 'События мира', 'Журнал событий и кто о них знает', () => go('events')),
    row('catalog', 'Каталог черт и архетипов', '160 черт, 39 архетипов, свои записи', () => go('catalog')),
    row('gear', 'ИИ и API', 'Подключения, модели, ключи, бюджет, расходы', () => go('ai')),
    row('gear', 'Настройки', 'Вид, экспорт и импорт, диагностика', () => go('settings')),
    soon('Истории и финалы', 'этап 6'), soon('Обновления приложения', 'этап 8')));
}
function applyUi(ui) { document.body.classList.toggle('nomo', ui.reduce_motion === '1'); }
function vSettings(root) {
  const i = api('info'), ui = api('getUi');
  const cb = h('input', { type: 'checkbox', checked: ui.reduce_motion === '1' ? 'checked' : null,
    onchange: () => { const v = cb.checked ? '1' : '0'; api('setUi', { key: 'reduce_motion', value: v }); applyUi({ reduce_motion: v }); } });
  root.append(card(h('h3', {}, 'Вид'), h('label', { class: 'sw' }, cb, 'Отключить декоративные анимации')));
  root.append(card(h('h3', {}, 'Данные'),
    h('p', { class: 'dim sm' }, 'Экспорт сохраняет миры, персонажей, черты, архетипы и цели в JSON. Импорт всегда создаёт копии: существующие данные не меняются. Если файл повреждён, импорт отменяется целиком.'),
    h('div', { class: 'row' }, btn('Экспорт', () => api('startExport'), 'ghost'), btn('Импорт', () => api('startImport'), 'ghost'))));
  root.append(card(h('h3', {}, 'Диагностика'),
    h('p', { class: 'dim sm' }, 'Отчёт без вашего содержимого: версии, счётчики, проверка базы и последние ошибки. Его можно отправить разработчику.'),
    h('div', { class: 'row' }, btn('Открыть отчёт', diagSheet, 'ghost'), btn('Проверить память и правила', selfTestSheet, 'ghost'))));
  root.append(card(h('h3', {}, 'О приложении'), h('div', { class: 'dim sm' }, 'NEXUS ' + i.appVersion + ' · схема БД v' + i.schemaVersion)));
}

// ---------- состояние, отношения, правила мира ----------
const NEED_L = { sleep: 'Сон', rest: 'Отдых', food: 'Еда', water: 'Вода', safety: 'Безопасность', social: 'Общение', privacy: 'Личное пространство', belonging: 'Принадлежность', fulfillment: 'Самореализация', fun: 'Развлечения', goals: 'Выполнение целей' };
const EMO_L = { joy: 'Радость', sadness: 'Грусть', fear: 'Страх', annoyance: 'Раздражение', anger: 'Гнев', calm: 'Спокойствие', embarrassment: 'Смущение', surprise: 'Удивление', loneliness: 'Одиночество', fatigue: 'Усталость', interest: 'Интерес', boredom: 'Скука', disappointment: 'Разочарование', excitement: 'Волнение', gratitude: 'Благодарность' };
const REL_L = { friendship: 'Дружба', trust: 'Доверие', attachment: 'Привязанность', romance: 'Романтические чувства', respect: 'Уважение', irritation: 'Раздражение', jealousy: 'Ревность', closeness: 'Близость', fear: 'Страх' };
const RULE_CATS = { absolute: 'Абсолютные', conditional: 'Условные', preference: 'Предпочтения', soft: 'Мягкие рекомендации', plot: 'Сюжетные ограничения' };
const chipBtn = (t, f) => h('button', { class: 'chip', style: 'background:none;cursor:pointer', onclick: f }, t);
function sliderRow(title, sub, value, onSet, onRemove, scale = 'trait') {
  const sc = SCALES[scale];
  const val = h('span', { class: 'val' }, Math.round(value) + ' · ' + wordOf(scale, value));
  const r = h('input', { type: 'range', min: 0, max: 100, value: Math.round(value),
    oninput: () => { val.textContent = r.value + ' · ' + wordOf(scale, +r.value); },
    onchange: () => { try { onSet(+r.value); setStatus('ok'); } catch (e) { } } });
  return h('div', { class: 'lnk' }, h('div', { class: 'top' }, h('b', {}, title), val, h('button', { class: 'iconbtn', onclick: onRemove }, icon('trash', 18))),
    sub ? h('div', { class: 'dim sm' }, sub) : null, r, h('div', { class: 'cap' }, h('span', {}, '0 — ' + sc.lo), h('span', {}, '100 — ' + sc.hi)));
}
function stateSection(kind, labels, title) {
  const box = h('div');
  box.append(h('h4', {}, title));
  const cur = new Map(ed.data.state.filter(s => s.kind === kind).map(s => [s.key, s.value]));
  for (const [k, l] of Object.entries(labels)) {
    if (cur.has(k)) box.append(sliderRow(l, '', cur.get(k),
      v => api('setState', { characterId: ed.id, kind, key: k, value: v }),
      () => { api('removeState', { characterId: ed.id, kind, key: k }); render(); }, kind));
  }
  const rest = Object.entries(labels).filter(([k]) => !cur.has(k));
  if (rest.length) box.append(h('div', { style: 'margin-top:10px' }, rest.map(([k, l]) =>
    chipBtn('＋ ' + l, () => { api('setState', { characterId: ed.id, kind, key: k, value: 50 }); render(); }))));
  return box;
}
function tState() {
  return h('div', {}, legend('need'),
    h('p', { class: 'dim sm' }, 'Начальные значения. Потребности и эмоции меняются в симуляции сами. Не заданное = не определено (у андроида или мага потребности другие).'),
    h('div', { class: 'row' }, btn('Типичные потребности человека', () => { api('applyDefaultNeeds', { characterId: ed.id }); render(); }, 'ghost')),
    stateSection('need', NEED_L, 'Потребности'), legend('emotion'), stateSection('emotion', EMO_L, 'Эмоции'));
}
const REL_HINT = { friendship: 'дружеская симпатия', trust: 'верит словам и намерениям', attachment: 'как сильно привязан(а)', romance: 'романтические чувства', respect: 'ценит как личность', irritation: 'раздражает (чем больше, тем хуже)', jealousy: 'ревнует (чем больше, тем хуже)', closeness: 'эмоциональная близость', fear: 'боится (чем больше, тем хуже)' };
function tRel() {
  const box = h('div');
  box.append(legend('rel'));
  box.append(h('p', { class: 'dim sm' }, 'Отношения несимметричны: здесь — как этот персонаж относится к другим. Не заданное значение означает «не определено». Менять их будут события (этап 5).'));
  if (!ed.data.others.length) { box.append(h('p', { class: 'dim' }, 'В этом мире нет других персонажей.')); return box; }
  for (const o of ed.data.others) {
    const mine = ed.data.relations.filter(r => r.to_id === o.id);
    const back = ed.data.incoming.filter(r => r.from_id === o.id);
    const c = card(h('div', { class: 'li' }, avatar(o.name, 36), h('b', {}, o.name)));
    for (const r of mine) c.append(sliderRow(REL_L[r.param] || r.param, REL_HINT[r.param] || '', r.value,
      v => api('setRelation', { fromId: ed.id, toId: o.id, param: r.param, value: v }),
      () => { api('removeRelation', { fromId: ed.id, toId: o.id, param: r.param }); render(); }, 'rel'));
    const rest = Object.entries(REL_L).filter(([k]) => !mine.some(r => r.param === k));
    if (rest.length) c.append(h('div', { style: 'margin-top:10px' }, rest.map(([k, l]) =>
      chipBtn('＋ ' + l, () => { api('setRelation', { fromId: ed.id, toId: o.id, param: k, value: 50 }); render(); }))));
    if (back.length) c.append(h('div', { class: 'dim sm', style: 'margin-top:8px' }, o.name + ' к этому персонажу: ' + back.map(r => (REL_L[r.param] || r.param) + ' ' + r.value).join(', ')));
    box.append(c);
  }
  return box;
}
function rulesSheet(w) {
  const body = h('div');
  const draw = () => {
    body.replaceChildren();
    const rules = api('listRules', { worldId: w.id });
    if (!rules.length) body.append(h('p', { class: 'dim' }, 'Правил пока нет.'));
    for (const [k, l] of Object.entries(RULE_CATS)) {
      const rs = rules.filter(r => r.category === k);
      if (!rs.length) continue;
      body.append(h('h4', {}, l));
      for (const r of rs) body.append(h('div', { class: 'goal' }, h('div', { class: 'gt' }, r.text),
        h('button', { class: 'iconbtn', onclick: () => { api('deleteRule', { id: r.id }); draw(); } }, icon('trash', 18))));
    }
  };
  const txt = h('input', { type: 'text', maxlength: 500, placeholder: 'Например: персонаж не может быть в двух местах одновременно' });
  const cat = h('select', {}, Object.entries(RULE_CATS).map(([k, l]) => h('option', { value: k }, l)));
  onSheetClose = render;
  sheet(h('h3', {}, 'Правила мира «' + w.name + '»'),
    h('p', { class: 'dim sm' }, 'Правила сохраняются, но пока не проверяются кодом: RulesEngine появится на этапах 5–7.'), body,
    h('label', { class: 'fld' }, 'Новое правило', txt), h('label', { class: 'fld' }, 'Категория', cat),
    h('div', { class: 'row' }, btn('Добавить', () => {
      if (!txt.value.trim()) return toast('Введите текст правила');
      try { api('addRule', { worldId: w.id, category: cat.value, text: txt.value }); } catch (e) { return; }
      txt.value = ''; draw();
    }, '', 'plus'), btn('Готово', closeSheet, 'ghost')));
  draw();
}

function diagSheet() {
  let rep;
  try {
    const i = api('info'), g = api('diagnostics');
    rep = ['NEXUS ' + i.appVersion + ' · схема БД v' + g.schemaVersion, 'Целостность БД: ' + g.integrity + ' · нарушений связей: ' + g.fkViolations,
      'Записей: ' + Object.entries(g.counts).map(([k, v]) => k + '=' + v).join(', '), '', 'Последние ошибки:',
      LOG.length ? LOG.join('\n') : '(нет)'].join('\n');
  } catch (e) { rep = 'Не удалось собрать отчёт: ' + e.message; }
  const ta = h('textarea', { rows: 10, readonly: 'readonly' });
  ta.value = rep;
  sheet(h('h3', {}, 'Отчёт диагностики'), ta, h('div', { class: 'row' },
    btn('Копировать', () => { ta.select(); let ok = false; try { ok = document.execCommand('copy'); } catch (e) { } toast(ok ? 'Скопировано' : 'Выделите текст и скопируйте вручную'); }),
    btn('Закрыть', closeSheet, 'ghost')));
}


// ---------- события из нативного слоя и вызовы ИИ ----------
const waiters = new Map();
window.onNativeEvent = ev => { const w = waiters.get(ev.id); if (w) { waiters.delete(ev.id); clearTimeout(w.t); w.resolve(ev); } };
const rid = () => 'r' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7);
function aiCall(method, args) {
  const reqId = rid();
  return new Promise(resolve => {
    const t = setTimeout(() => { waiters.delete(reqId); resolve({ ok: false, kind: 'TIMEOUT', error: 'Нет ответа' }); }, 150000);
    waiters.set(reqId, { resolve, t });
    try { api(method, { ...args, reqId }); } catch (e) { clearTimeout(t); waiters.delete(reqId); resolve({ ok: false, kind: 'LOCAL', error: e.message }); }
  });
}
const ERR_TXT = { NO_NETWORK: 'Нет соединения с интернетом или сервером', AUTH: 'Неверный или просроченный ключ', NO_ACCESS: 'Нет доступа к модели или неверный адрес', RATE_LIMIT: 'Превышен лимит запросов провайдера', TIMEOUT: 'Таймаут ответа', SERVER: 'Ошибка на стороне провайдера', FORMAT: 'Запрос отклонён провайдером (формат или параметры)', BAD_RESPONSE: 'Ответ модели не удалось разобрать', BUDGET: 'Остановлено бюджетом' };
const errText = ev => (ERR_TXT[ev.kind] || 'Ошибка') + (ev.error ? ': ' + ev.error : '');

// ---------- выбор мира ----------
function worldPicker() {
  const d = api('listWorlds');
  sheet(h('h3', {}, 'Выбрать мир'), d.worlds.map(w => h('button', { class: 'pit' + (w.id === d.activeId ? ' on' : ''), onclick: () => { api('setActiveWorld', { id: w.id }); closeSheet(); render(); } },
    h('span', { class: 'pt' }, h('b', {}, w.name), h('span', { class: 'dim sm' }, 'персонажей: ' + w.character_count)), w.id === d.activeId ? icon('check', 18) : icon('plus', 18))),
    h('div', { class: 'row' }, btn('Закрыть', closeSheet, 'ghost')));
}

// ---------- ИИ и API ----------
const PRESETS = {
  openai: { name: 'OpenAI', format: 'openai_chat', baseUrl: 'https://api.openai.com/v1', authType: 'bearer' },
  openrouter: { name: 'OpenRouter', format: 'openai_chat', baseUrl: 'https://openrouter.ai/api/v1', authType: 'bearer' },
  groq: { name: 'Groq', format: 'openai_chat', baseUrl: 'https://api.groq.com/openai/v1', authType: 'bearer' },
  anthropic: { name: 'Anthropic', format: 'anthropic', baseUrl: 'https://api.anthropic.com/v1', authType: 'header' },
  gemini: { name: 'Google Gemini', format: 'gemini', baseUrl: 'https://generativelanguage.googleapis.com/v1beta', authType: 'header' },
  mistral: { name: 'Mistral', format: 'openai_chat', baseUrl: 'https://api.mistral.ai/v1', authType: 'bearer' },
  cerebras: { name: 'Cerebras', format: 'openai_chat', baseUrl: 'https://api.cerebras.ai/v1', authType: 'bearer' },
  nvidia: { name: 'NVIDIA NIM', format: 'openai_chat', baseUrl: 'https://integrate.api.nvidia.com/v1', authType: 'bearer' },
  github: { name: 'GitHub Models', format: 'openai_chat', baseUrl: 'https://models.github.ai/inference', authType: 'bearer' },
  local: { name: 'Локальный сервер', format: 'openai_chat', baseUrl: 'http://127.0.0.1:1234/v1', authType: 'none' },
  custom: { name: '', format: 'openai_chat', baseUrl: '', authType: 'bearer' }
};
const FORMATS = { openai_chat: 'OpenAI-compatible (Chat Completions)', anthropic: 'Anthropic Messages', gemini: 'Google Gemini' };
const AUTHS = { bearer: 'Bearer-токен', header: 'Ключ в заголовке', query: 'Ключ в URL (если требует провайдер)', none: 'Без авторизации' };
const TASK_L = { dialogue: 'Диалоги', decision: 'Решения персонажей', plot: 'Сюжет', memory: 'Память (свёртка, факты)', classify: 'Классификация событий', profile: 'Профили персонажей' };
const mkSel = (opts, val) => { const el = h('select', {}, Object.entries(opts).map(([k, l]) => h('option', { value: k }, l))); el.value = val; return el; };
const lab = (t, el, hint) => h('label', { class: 'fld' }, t, el, hint ? h('span', { class: 'hint' }, hint) : null);
const textIn = (v, max, type = 'text') => { const el = h('input', { type, maxlength: max }); el.value = v == null ? '' : v; return el; };

function connForm(c, presetKey) {
  const isNew = !c; c = c || {};
  const pre = mkSel(Object.fromEntries(Object.entries(PRESETS).map(([k, p]) => [k, k === 'custom' ? 'Свой (Custom API)' : p.name])), (isNew && presetKey) || (c.provider && PRESETS[c.provider] ? c.provider : 'custom'));
  const name = textIn(c.name, 60), base = textIn(c.base_url, 300), fmt = mkSel(FORMATS, c.format || 'openai_chat'), auth = mkSel(AUTHS, c.auth_type || 'bearer');
  const hdr = textIn(c.auth_header, 60), model = textIn(c.model, 100), key = textIn('', 500, 'password');
  const tmo = textIn(Math.round((c.timeout_ms || 60000) / 1000), 4), pin = textIn(c.price_in || 0, 10), pout = textIn(c.price_out || 0, 10);
  const extra = h('textarea', { rows: 2, placeholder: '{"HTTP-Referer":"https://example.com"}' }); extra.value = c.extra_headers && c.extra_headers !== '{}' ? c.extra_headers : '';
  if (isNew && presetKey && PRESETS[presetKey]) { const p0 = PRESETS[presetKey]; name.value = p0.name; base.value = p0.baseUrl; fmt.value = p0.format; auth.value = p0.authType; }
  if (isNew) pre.addEventListener('change', () => { const p = PRESETS[pre.value]; name.value = p.name; base.value = p.baseUrl; fmt.value = p.format; auth.value = p.authType; });
  sheet(h('h3', {}, isNew ? 'Новое подключение' : 'Изменить подключение'),
    isNew ? lab('Провайдер', pre) : null, lab('Название *', name), lab('Формат API', fmt), lab('Базовый URL *', base, 'Например https://api.openai.com/v1. Обычный http разрешён только для localhost.'),
    lab('Авторизация', auth), lab('Имя заголовка (если «ключ в заголовке»)', hdr, 'Пусто — стандартное для формата'),
    lab('API-ключ', key, c.has_key ? 'Ключ сохранён в защищённом хранилище. Оставьте пустым, чтобы не менять.' : 'Хранится в Android Keystore, в интерфейс не возвращается.'),
    lab('Модель', model, 'Можно выбрать из списка кнопкой «Модели» после сохранения'),
    lab('Таймаут, секунд', tmo), lab('Цена за 1 млн входных токенов (для оценки расходов)', pin), lab('Цена за 1 млн выходных токенов', pout), lab('Дополнительные заголовки (JSON)', extra),
    h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Сохранить', () => {
      let eh = {};
      if (extra.value.trim()) { try { eh = JSON.parse(extra.value); } catch (e) { return toast('Дополнительные заголовки: неверный JSON'); } }
      try {
        api('saveConnection', { id: c.id || '', name: name.value, provider: isNew ? pre.value : c.provider, format: fmt.value, baseUrl: base.value, authType: auth.value, authHeader: hdr.value,
          extraHeaders: eh, model: model.value, timeoutMs: Math.round((+tmo.value || 60) * 1000), priceIn: +pin.value || 0, priceOut: +pout.value || 0, apiKey: key.value, enabled: 1 });
      } catch (e) { return; }
      closeSheet(); render();
    })));
}
async function testConn(c) {
  toast('Проверяю подключение…');
  const ev = await aiCall('testConnection', { id: c.id });
  toast(ev.ok ? 'Подключение работает (' + ev.ms + ' мс)' : errText(ev));
  render();
}
async function pickModel(c) {
  toast('Загружаю список моделей…');
  const ev = await aiCall('listModels', { id: c.id });
  if (!ev.ok) return toast(errText(ev) + '. Модель можно ввести вручную в форме подключения.');
  const ids = ev.text ? ev.text.split('\n') : [];
  const list = h('div', { class: 'plist' });
  const draw = q => { list.replaceChildren(); for (const m of ids.filter(x => !q || x.toLowerCase().includes(q.toLowerCase())).slice(0, 80)) list.append(h('button', { class: 'pit' + (m === c.model ? ' on' : ''), onclick: () => { api('setConnectionModel', { id: c.id, model: m }); closeSheet(); render(); } }, h('span', { class: 'pt' }, h('b', {}, m)))); };
  const q = h('input', { type: 'text', placeholder: 'Поиск модели', oninput: () => draw(q.value) });
  sheet(h('h3', {}, 'Модели (' + ids.length + ')'), q, list, h('div', { class: 'row' }, btn('Закрыть', closeSheet, 'ghost')));
  draw('');
}
function logSheet() {
  const rows = api('requestLog', { limit: 40 });
  sheet(h('h3', {}, 'Журнал запросов'), h('p', { class: 'dim sm' }, 'Хранятся только метаданные: без текста запросов и ответов, без ключей.'),
    rows.length ? rows.map(r => h('div', { class: 'goal' }, h('div', { class: 'gt' }, h('b', {}, fmt(r.ts) + ' · ' + (r.task || '—')), h('div', { class: 'dim sm' },
      (r.status === 'ok' ? 'ок' : r.status === 'blocked' ? 'заблокирован' : 'ошибка ' + r.error_kind) + ' · ' + r.model + ' · ' + r.tokens_in + '+' + r.tokens_out + ' ток.' + (r.est ? ' (оценка)' : '') + ' · ' + r.ms + ' мс' + (r.retries ? ' · повторов ' + r.retries : ''))))) : h('p', { class: 'dim' }, 'Журнал пуст.'),
    h('div', { class: 'row' }, btn('Очистить журнал', () => { api('clearLog'); closeSheet(); render(); }, 'danger'), btn('Закрыть', closeSheet, 'ghost')));
}
function vAi(root) {
  const conns = api('listConnections'), routing = api('getRouting'), bs = api('budgetStatus'), st = api('requestStats');
  root.append(h('h4', {}, 'Подключения'));
  if (!conns.length) root.append(card(empty('gear', 'Подключений нет. ИИ нужен для создания персонажей по описанию и для живых разговоров в симуляции. Без него остальное работает. К одному ключу можно добавить сколько угодно моделей.')));
  const groups = new Map();
  for (const c of conns) { const k = c.group_id || c.id; if (!groups.has(k)) groups.set(k, []); groups.get(k).push(c); }
  for (const grp of groups.values()) root.append(connGroupCard(grp, routing, conns));
  root.append(btn('Добавить подключение', () => connForm(), 'block', 'plus'));
  root.append(freeApiCard());
  if (conns.length) {
    root.append(h('h4', {}, 'Какая модель для чего'));
    const opts = { '': '— не выбрано —' }; for (const c of conns) opts[c.id] = c.name + (c.model ? ' · ' + c.model : '');
    const mk = (label, cur, on) => { const s = mkSel(opts, cur || ''); s.addEventListener('change', () => { try { on(s.value); } catch (e) { } }); return lab(label, s); };
    root.append(card(mk('По умолчанию', routing.default, v => api('setRouting', { task: 'default', connectionId: v })),
      Object.entries(TASK_L).map(([t, l]) => mk(l, routing.tasks[t], v => api('setRouting', { task: t, connectionId: v }))),
      h('p', { class: 'dim sm' }, 'Если для задачи ничего не выбрано, берётся «по умолчанию». Автоматического переключения на другого провайдера нет. Модель отдельного персонажа задаётся в его профиле.')));
  }
  root.append(h('h4', {}, 'Бюджет и лимиты'));
  if (bs.stopped) root.append(h('div', { class: 'card', style: 'border-color:var(--err)' }, h('b', { class: 'err' }, 'Глобальная остановка ИИ'), h('p', { class: 'dim sm' }, bs.stopped), btn('Продолжить', () => { api('resumeBudget'); render(); }, 'block')));
  const L = bs.limits, inputs = {};
  const lim = (k, l, hint) => { const el = textIn(L[k], 12); el.setAttribute('inputmode', 'decimal'); inputs[k] = el; return lab(l, el, hint); };
  root.append(card(h('div', { class: 'stats' }, stat(bs.requestsToday, 'запросов сегодня'), stat(bs.tokensToday, 'токенов сегодня')),
    h('div', { class: 'dim sm', style: 'margin-top:8px' }, 'Оценочная стоимость сегодня: ' + (bs.costToday || 0).toFixed(4) + ' (по ценам, которые вы указали в подключениях; точный счёт — только у провайдера).'),
    lim('max_requests_day', 'Запросов в день', '0 — без лимита'), lim('max_tokens_day', 'Токенов в день', '0 — без лимита'), lim('max_cost_day', 'Денежный бюджет в день', '0 — без лимита'),
    lim('min_interval_ms', 'Минимальный интервал между запросами, мс', 'Для бесплатных тарифов, например 5000 = 1 запрос в 5 секунд'),
    lim('max_parallel', 'Параллельных запросов (1–6)'), lim('max_request_tokens', 'Максимальный размер одного запроса, токенов', '0 — без лимита'),
    h('div', { class: 'row' }, btn('Сохранить лимиты', () => { const v = {}; for (const k in inputs) v[k] = +inputs[k].value || 0; try { api('setBudget', v); toast('Лимиты сохранены'); } catch (e) { } render(); }, 'ghost')),
    h('p', { class: 'dim sm' }, 'Локальный счётчик не заменяет лимиты на стороне провайдера — настройте их и там. Уже принятый сервером запрос может тарифицироваться, даже если приложение перестало ждать.')));
  const t = st.totals;
  root.append(h('h4', {}, 'Статистика запросов'));
  root.append(card(t.n ? [h('div', { class: 'stats' }, stat(t.n, 'всего'), stat(t.errors + t.blocked, 'ошибок / блокировок')),
    h('div', { class: 'dim sm', style: 'margin-top:8px' }, 'Токены: ' + t.tokens_in + ' вход + ' + t.tokens_out + ' выход' + (t.estimated ? ' (для ' + t.estimated + ' запросов — оценка)' : '') + ' · среднее время ответа: ' + Math.round(t.avg_ms) + ' мс · повторов: ' + t.retries),
    st.byModel.length ? h('div', { class: 'sm', style: 'margin-top:8px' }, st.byModel.map(m => h('div', {}, (m.model || '—') + ': ' + m.n + ' запр., ' + m.tokens + ' ток., ≈' + m.cost.toFixed(4)))) : null,
    st.errors.length ? h('div', { class: 'sm dim', style: 'margin-top:8px' }, 'Ошибки: ' + st.errors.map(e => (ERR_TXT[e.error_kind] || e.error_kind) + ' ×' + e.n).join('; ')) : null,
    h('div', { class: 'row' }, btn('Журнал запросов', logSheet, 'ghost'))] : h('p', { class: 'dim' }, 'Запросов пока не было.')));
}

// ---------- события мира ----------
const IMP = { 1: 'Низкая', 2: 'Средняя', 3: 'Высокая', 4: 'Критическая' };
const EKIND = { world: 'Событие мира', conversation: 'Разговор', thought: 'Личная мысль' };
function vEvents(root) {
  const d = api('listCharacters');
  if (!d.world) { root.append(card(empty('worlds', 'Сначала создайте мир.'), btn('К мирам', () => go('worlds'), 'block'))); return; }
  const evs = api('listEvents', { worldId: d.world.id, limit: 100 });
  root.append(h('div', { class: 'dim sm' }, 'Мир: ' + d.world.name + '. Журнал хранит всё случившееся; каждый персонаж знает только то, что видел, в чём участвовал или что ему рассказали.'));
  if (!evs.length) root.append(card(empty('catalog', 'Событий пока нет. Добавьте первое кнопкой «+».')));
  for (const e of evs) {
    root.append(card(h('div', {}, chip(EKIND[e.kind] || e.kind, e.kind === 'thought' ? 'warn' : 'ac'), chip('важность: ' + (IMP[e.importance] || e.importance)), e.tag ? chip('тег: ' + e.tag) : null),
      h('p', {}, e.text), h('div', { class: 'dim sm' }, [e.world_time, e.location, fmt(e.created_at)].filter(Boolean).join(' · ')),
      h('div', { class: 'sm' }, 'Участвуют: ' + (e.participants || '—') + (e.witnesses ? ' · видели: ' + e.witnesses : ''))));
  }
  root.append(h('button', { class: 'fab', onclick: () => eventForm(d.world, d.characters) }, icon('plus', 26)));
}
function checks(chars) {
  const boxes = chars.map(c => { const i = h('input', { type: 'checkbox' }); return { id: c.id, i, row: h('label', { class: 'sw' }, i, c.name) }; });
  return { boxes, el: h('div', {}, boxes.map(b => b.row)), sel: () => boxes.filter(b => b.i.checked).map(b => b.id) };
}
function eventForm(world, chars) {
  if (chars.length < 1) return toast('Сначала добавьте персонажей');
  const kind = mkSel(EKIND, 'world'), text = h('textarea', { rows: 3, maxlength: 1000, placeholder: 'Лера выпила чай на кухне' });
  const loc = textIn('', 100), wt = textIn('', 60), tag = textIn('', 60), imp = mkSel(IMP, '2');
  const parts = checks(chars), wits = checks(chars);
  sheet(h('h3', {}, 'Новое событие'), lab('Тип', kind, 'Мысль видит только один персонаж и никому не передаётся'), lab('Что произошло *', text),
    h('h4', {}, 'Участники'), parts.el, h('h4', {}, 'Свидетели (видели со стороны)'), wits.el,
    lab('Место', loc, 'Нужно для правила «нельзя быть в двух местах одновременно»'), lab('Время в мире', wt, 'Например «вт 08:15»'), lab('Тег (для привычек)', tag, 'Например «чай утром»; привычка выводится только из ≥3 событий'), lab('Важность', imp),
    h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Записать', () => {
      if (!text.value.trim()) return toast('Опишите событие');
      try { api('recordEvent', { worldId: world.id, kind: kind.value, text: text.value, participants: parts.sel(), witnesses: wits.sel(), location: loc.value, worldTime: wt.value, tag: tag.value, importance: +imp.value }); } catch (e) { return; }
      closeSheet(); render();
    })));
}

// ---------- вкладки редактора: память и модель ----------
const KF = { all: 'Все', confirmed: 'Подтверждено', rumor: 'Слухи', assumption: 'Предположения', refuted: 'Опровергнуто' };
const STAT_L = { confirmed: 'подтверждено', rumor: 'слух', assumption: 'предположение', refuted: 'опровергнуто' };
function tMemory() {
  const box = h('div');
  const kn = api('knowledgeOf', { characterId: ed.id });
  box.append(h('p', { class: 'dim sm' }, 'Здесь только то, что персонаж знает сам, и откуда он это знает. Остальное в мире ему неизвестно.'));
  box.append(h('div', { class: 'row' }, btn('Рассказать/добавить знание', addKnowledgeSheet, 'ghost', 'plus'), btn('Проверить согласованность', consistencySheet, 'ghost')));
  const days = mkSel({ 0: 'любые', 1: 'старше 1 дня', 7: 'старше 7 дней', 30: 'старше 30 дней' }, '7');
  box.append(h('div', { class: 'row' }, lab('Свернуть записи', days), btn('Свернуть', () => { try { const r = api('compressMemory', { characterId: ed.id, olderThanDays: +days.value });
    toast('Сводок: ' + r.periodSummaries + ', свёрнуто записей: ' + r.compressedItems + ', привычек: ' + r.habits + '. Исходные события сохранены.'); } catch (e) { return; } render(); })));
  if (kn.summaries.length) {
    box.append(h('h4', {}, 'Сводки'));
    for (const s of kn.summaries) box.append(card(h('div', {}, chip({ period: 'период', habit: 'привычка', state: 'состояние' }[s.kind] || s.kind, 'ac'), s.pinned ? chip('закреплено', 'on') : null, chip('версия ' + s.version)),
      h('p', {}, s.content), h('div', { class: 'row' }, btn('Подробности', () => expandSheet(s.id), 'ghost'))));
  }
  box.append(h('h4', {}, 'Знания (' + kn.items.length + ')'));
  const seg = h('div', { class: 'tabs', style: 'padding:0 0 8px' }, Object.entries(KF).map(([k, l]) => h('button', { class: (ed.kf || 'all') === k ? 'on' : '', onclick: () => { ed.kf = k; render(); } }, l)));
  box.append(seg);
  const items = kn.items.filter(k => (ed.kf || 'all') === 'all' || k.status === ed.kf);
  if (!items.length) box.append(h('p', { class: 'dim' }, 'Ничего нет.'));
  for (const k of items) {
    box.append(card(h('div', {}, chip(k.source_label, 'ac'), chip(STAT_L[k.status] || k.status, k.status === 'confirmed' ? 'on' : 'warn'), chip('уверенность ' + k.confidence), k.is_private ? chip('личная мысль', 'warn') : null,
      k.pinned ? chip('закреплено', 'on') : null, k.locked ? chip('не сворачивать') : null, k.summary_id ? chip('свёрнуто') : null),
      h('p', { style: k.status === 'refuted' ? 'text-decoration:line-through' : '' }, k.content), h('div', { class: 'dim sm' }, [k.world_time, k.location, fmt(k.acquired_at)].filter(Boolean).join(' · ')),
      h('div', { class: 'row' },
        k.is_private || k.status === 'refuted' ? null : btn('Рассказать', () => tellSheet(k), 'ghost'),
        btn(k.pinned ? 'Открепить' : 'Закрепить', () => { api('updateKnowledge', { id: k.id, pinned: k.pinned ? 0 : 1 }); render(); }, 'ghost'),
        btn(k.locked ? 'Разрешить свёртку' : 'Запретить свёртку', () => { api('updateKnowledge', { id: k.id, locked: k.locked ? 0 : 1 }); render(); }, 'ghost'),
        btn(k.status === 'refuted' ? 'Вернуть' : 'Опровергнуть', () => { api('updateKnowledge', { id: k.id, status: k.status === 'refuted' ? 'confirmed' : 'refuted' }); render(); }, 'ghost'))));
  }
  return box;
}
function tellSheet(k) {
  if (!ed.data.others.length) return toast('В мире нет других персонажей');
  sheet(h('h3', {}, 'Кому рассказать?'), h('p', { class: 'dim sm' }, '«' + k.content + '»'), ed.data.others.map(o => h('button', { class: 'pit', onclick: () => {
    try { const r = api('tellKnowledge', { fromId: ed.id, toId: o.id, knowledgeId: k.id }); toast(r.created ? o.name + ' теперь знает об этом — со слов ' + ed.data.ch.name : o.name + ' уже знает об этом'); } catch (e) { return; }
    closeSheet(); }}, h('span', { class: 'pt' }, h('b', {}, o.name)), icon('plus', 18))), h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost')));
}
function addKnowledgeSheet() {
  const type = mkSel({ rumor: 'Слух', assumption: 'Предположение', document: 'Документ', external: 'Внешний источник', inference: 'Вывод' }, 'rumor');
  const text = h('textarea', { rows: 3, maxlength: 1000 }), src = mkSel({ '': '— неизвестно —', ...Object.fromEntries(ed.data.others.map(o => [o.id, o.name])) }, '');
  sheet(h('h3', {}, 'Добавить знание'), h('p', { class: 'dim sm' }, 'Так добавляются слухи, догадки и документы. Наблюдения и участие записываются только через «События мира».'),
    lab('Что знает персонаж *', text), lab('Тип источника', type), lab('От кого (для слуха)', src),
    h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Добавить', () => {
      if (!text.value.trim()) return toast('Введите текст');
      try { api('addKnowledge', { characterId: ed.id, content: text.value, sourceType: type.value, sourceCharacterId: src.value }); } catch (e) { return; }
      closeSheet(); render(); })));
}
function expandSheet(id) {
  const d = api('expandSummary', { id });
  sheet(h('h3', {}, 'Что стоит за сводкой'), h('p', {}, d.summary.content), h('h4', {}, 'Исходные записи (сохранены)'),
    d.items.map(i => h('div', { class: 'goal' }, h('div', { class: 'gt' }, i.content, h('div', { class: 'dim sm' }, [i.world_time, i.location, fmt(i.acquired_at)].filter(Boolean).join(' · '))))),
    d.versions.length > 1 ? h('div', { class: 'dim sm' }, 'Версий сводки: ' + d.versions.length) : null,
    h('div', { class: 'row' }, btn(d.summary.pinned ? 'Открепить' : 'Закрепить', () => { api('updateSummary', { id, pinned: d.summary.pinned ? 0 : 1 }); closeSheet(); render(); }, 'ghost'),
      btn('Отменить свёртку', () => { api('dropSummary', { id }); closeSheet(); render(); }, 'danger'), btn('Закрыть', closeSheet, 'ghost')));
}
function consistencySheet() {
  const iss = api('consistencyCheck', { characterId: ed.id });
  sheet(h('h3', {}, 'Согласованность памяти'), iss.length ? iss.map(i => h('div', { class: 'goal' }, h('div', { class: 'gt' }, h('b', { style: 'color:' + (i.severity === 'error' ? 'var(--err)' : 'var(--warn)') }, i.severity === 'error' ? 'Ошибка' : 'Замечание'), h('div', { class: 'sm' }, i.text))))
    : h('p', {}, '✓ Проблем не найдено.'), h('p', { class: 'dim sm' }, 'Проверка ничего не удаляет и не исправляет автоматически.'), h('div', { class: 'row' }, btn('Закрыть', closeSheet)));
}
function tModel() {
  const conns = api('listConnections');
  const opts = { '': '— как для задач (см. «ИИ и API») —' }; for (const c of conns) opts[c.id] = c.name + (c.model ? ' · ' + c.model : '');
  const s = mkSel(opts, ed.data.ch.ai_connection_id || '');
  s.addEventListener('change', () => { try { api('setCharacterConnection', { characterId: ed.id, connectionId: s.value }); setStatus('ok'); } catch (e) { } });
  return h('div', {}, h('p', { class: 'dim sm' }, 'Подключение для диалогов и решений этого персонажа. Смена модели не меняет его личность — она хранится в профиле, а не в модели.'),
    conns.length ? lab('Подключение ИИ', s) : h('div', {}, h('p', { class: 'dim' }, 'Подключений ещё нет.'), btn('Настроить ИИ', () => { flush(); go('ai'); }, 'ghost')));
}

// ---------- диагностика: сценарии памяти ----------
function selfTestSheet() {
  let res;
  try { res = api('memorySelfTest'); } catch (e) { return; }
  sheet(h('h3', {}, 'Проверка памяти и правил'), h('p', { class: 'dim sm' }, 'Тест на временных данных: они сразу откатываются, ваши миры не затрагиваются.'),
    res.map(r => h('div', { class: 'goal' }, h('span', { class: 'tick', style: 'border-color:' + (r.ok ? 'var(--ac2)' : 'var(--err)') }, r.ok ? icon('check', 16) : null),
      h('div', { class: 'gt' }, r.name, h('div', { class: 'dim sm' }, r.detail)))), h('div', { class: 'row' }, btn('Закрыть', closeSheet)));
}


// ================= ЖИВОЙ МИР: небо, карта, ауры =================
const MOOD_COL = { joy: '#FBBF24', sadness: '#60A5FA', fear: '#A78BFA', annoyance: '#FB923C', anger: '#F87171', calm: '#38D9C5', embarrassment: '#F472B6', surprise: '#FDE047', loneliness: '#818CF8', fatigue: '#94A3B8', interest: '#34D399', boredom: '#9CA3AF', disappointment: '#7DD3FC', excitement: '#F59E0B', gratitude: '#86EFAC' };
const aura = m => MOOD_COL[m] || '#4B5A7D';
const SKY_L = { dawn: 'Рассвет', day: 'День', dusk: 'Закат', night: 'Ночь' };
const KIND_L = { sleep: 'Сон', eat: 'Еда', work: 'Дело или работа', social: 'Общение', leisure: 'Досуг', rest: 'Отдых', other: 'Другое', idle: 'Свободен' };
const KIND_HINT = { sleep: 'восстанавливает сон и отдых', eat: 'восстанавливает еду и воду', work: 'даёт самореализацию и цели, быстрее устаёт', social: 'восстанавливает общение', leisure: 'восстанавливает развлечения', rest: 'восстанавливает отдых', other: 'ничего не восстанавливает' };
const tm = m => { m = Math.max(0, Math.min(1440, Math.round(m))); return String(Math.floor(m / 60)).padStart(2, '0') + ':' + String(m % 60).padStart(2, '0'); };
const toMin = v => { const m = /^(\d{1,2}):(\d{2})$/.exec(v || ''); return m ? (+m[1]) * 60 + (+m[2]) : null; };
const POS = ['friendship', 'trust', 'attachment', 'romance', 'respect', 'closeness'], NEG = ['irritation', 'jealousy', 'fear'];

// вес и «тон» связи для пары (по обеим сторонам); a,b — id
function edgeList(g, st) {
  const pairs = new Map();
  for (const r of g.relations) {
    const key = [r.from_id, r.to_id].sort().join('|');
    const p = pairs.get(key) || { a: r.from_id, b: r.to_id, pos: [], neg: [], rom: [] };
    if (POS.includes(r.param)) p.pos.push(+r.value); if (r.param === 'romance') p.rom.push(+r.value); if (NEG.includes(r.param)) p.neg.push(+r.value);
    pairs.set(key, p);
  }
  const loc = {}; for (const c of (st ? st.characters : [])) loc[c.id] = c.location_id;
  const avg = a => a.length ? a.reduce((x, y) => x + y, 0) / a.length : 0;
  return [...pairs.values()].map(p => {
    const pos = avg(p.pos), neg = avg(p.neg), rom = avg(p.rom);
    return { a: p.a, b: p.b, w: Math.min(1, Math.max(pos, neg) / 100), tone: neg > pos ? 'neg' : rom > 55 ? 'rom' : 'pos', colocated: !!loc[p.a] && loc[p.a] === loc[p.b] };
  }).filter(e => e.w > 0.05);
}

const plural = (n, a, b, c) => { const m = n % 100, d = n % 10; return (m > 10 && m < 15) ? c : d === 1 ? a : (d > 1 && d < 5) ? b : c; };
function charLine(c, onTap) {
  const mood = c.mood ? ' · ' + (EMO_L[c.mood] || c.mood) : '';
  return h('div', { class: 'tchar' + (c.kind === 'sleep' ? ' sleep' : ''), onclick: () => onTap && onTap(c) },
    h('div', { class: 'avwrap', style: '--aura:' + aura(c.mood) }, avatar(c.name, 30)),
    h('div', { class: 'grow' }, h('b', {}, c.name, c.is_player ? chip('вы', 'on') : null), h('span', { class: 'dim sm' }, (c.kind === 'sleep' ? 'спит' : (c.activity || 'свободен(а)')) + mood)));
}
// Текстовая «карта»: кто где находится и чем занят. Без рисования — читается на любом экране.
function textMap(st, onTap) {
  const box = h('div', { class: 'tmap' });
  const by = {}, away = [];
  for (const c of st.characters) { if (c.location_id) (by[c.location_id] = by[c.location_id] || []).push(c); else away.push(c); }
  for (const l of st.locations) {
    const here = by[l.id] || [];
    box.append(h('div', { class: 'tloc' + (here.length ? '' : ' empty') },
      h('div', { class: 'thead' }, icon('pin', 16), h('b', {}, l.name), h('span', { class: 'tcount' }, here.length ? here.length + ' ' + plural(here.length, 'персонаж', 'персонажа', 'персонажей') : 'пусто')),
      here.map(c => charLine(c, onTap)),
      here.length > 1 ? h('div', { class: 'tnear' }, 'Рядом друг с другом: ' + here.map(c => c.name).join(', ')) : null));
  }
  if (away.length) box.append(h('div', { class: 'tloc' }, h('div', { class: 'thead' }, icon('pin', 16), h('b', {}, st.locations.length ? 'Пока нигде' : 'В мире'), h('span', { class: 'tcount' }, String(away.length))), away.map(c => charLine(c, onTap))));
  if (!st.characters.length) box.append(h('p', { class: 'dim' }, 'В этом мире пока нет персонажей.'));
  return box;
}
function needBar(k, v) {
  const col = v < 20 ? '#FF6B6B' : v < 50 ? '#FBBF24' : '#38D9C5';
  return h('div', { class: 'nbar' }, h('span', { class: 'nl' }, NEED_L[k] || k), h('div', { class: 'nt' }, h('div', { class: 'nf', style: 'width:' + Math.max(2, v) + '%;background:' + col })), h('span', { class: 'nv' }, Math.round(v)));
}
function charSheet(c) {
  const needs = Object.entries(c.needs || {}), emos = Object.entries(c.emotions || {}).filter(([, v]) => v >= 5).sort((a, b) => b[1] - a[1]);
  sheet(h('div', { class: 'li' }, h('div', { class: 'avwrap', style: '--aura:' + aura(c.mood) }, avatar(c.name, 48)), h('div', { class: 'grow' }, h('b', {}, c.name), h('span', { class: 'dim sm' }, (KIND_L[c.kind] || '') + (c.activity ? ' · ' + c.activity : '') + (c.location ? ' · ' + c.location : '')))),
    h('div', { style: 'margin-top:8px' }, c.mood ? chip('настроение: ' + (EMO_L[c.mood] || c.mood), 'on') : chip('спокойно')),
    needs.length ? [h('h4', {}, 'Потребности (100 — всё хорошо)'), needs.map(([k, v]) => needBar(k, v))] : h('p', { class: 'dim sm' }, 'Потребности не заданы — в расчётах не участвуют.'),
    emos.length ? [h('h4', {}, 'Эмоции сейчас'), emos.map(([k, v]) => h('div', { class: 'nbar' }, h('span', { class: 'nl' }, EMO_L[k] || k), h('div', { class: 'nt' }, h('div', { class: 'nf', style: 'width:' + Math.max(2, v) + '%;background:' + aura(k) })), h('span', { class: 'nv' }, Math.round(v))))] : null,
    h('div', { class: 'row' }, btn('Открыть профиль', () => { closeSheet(); openEditor(c.id); }), btn('Закрыть', closeSheet, 'ghost')));
}
function clockEl(st) { return h('div', { class: 'clock' }, h('b', {}, st.time), h('span', {}, 'День ' + st.day + ' · ' + (SKY_L[st.sky] || ''))); }
function statusChip(st) { return st.status === 'running' ? chip('идёт', 'on') : st.status === 'paused' ? chip('на паузе', 'warn') : chip('остановлена'); }

// ================= СИМУЛЯЦИЯ =================
let simTimer = null;
function vSim(root) {
  const d = api('listCharacters');
  if (!d.world) { root.append(card(empty('worlds', 'Сначала создайте мир и добавьте персонажей.'), btn('К мирам', () => go('worlds'), 'block'))); return; }
  const wid = d.world.id;
  const hero = h('div'), playerBox = h('div'), ctrl = h('div'), chars = h('div'), feedBox = h('div');
  root.append(hero, playerBox, ctrl, chars, feedBox);
  let sigC = '', sigL = '';
  const act = (a, extra = {}) => { try { api('simControl', { worldId: wid, action: a, ...extra }); } catch (e) { return; } draw(); };
  function controls(st) {
    const mode = mkSel({ step: 'Пошаговый', normal: 'Обычный (1 мин мира в секунду)', fast: 'Ускоренный (10 мин в секунду)', custom: 'Свой' }, st.mode);
    const speed = textIn(st.speed, 6); speed.setAttribute('inputmode', 'decimal');
    const step = mkSel({ 10: '10 минут', 60: '1 час', 360: '6 часов', 1440: 'Сутки' }, '60');
    const ai = h('input', { type: 'checkbox', checked: st.aiEnabled ? 'checked' : null, onchange: () => act('config', { aiEnabled: ai.checked }) });
    mode.addEventListener('change', () => act('config', { mode: mode.value, ...(mode.value === 'normal' ? { speed: 1 } : mode.value === 'fast' ? { speed: 10 } : {}) }));
    speed.addEventListener('change', () => act('config', { speed: +speed.value || 1, mode: 'custom' }));
    let nconn = 0; try { nconn = api('listConnections').length; } catch (e) { }
    const nolocs = !st.locations.length;
    return card(h('div', {}, statusChip(st), chip('ходов: ' + st.tick), st.pendingAi ? chip('ИИ думает…', 'ac') : null),
      nolocs ? h('div', { class: 'sm', style: 'color:var(--warn);margin:6px 0' }, 'Нет локаций: персонажи не смогут перемещаться. Добавьте их — и расписания в профиле (вкладка «Привычки»).') : null,
      h('div', { class: 'row' }, st.status === 'running' ? btn('Пауза', () => act('pause'), '', 'check') : btn(st.status === 'paused' ? 'Продолжить' : 'Запустить', () => act('start'), '', 'plus'),
        btn('Остановить', () => act('stop'), 'ghost')),
      h('div', { class: 'row' }, lab('Шаг вперёд', step), btn('Сделать шаг', () => act('step', { minutes: +step.value }), 'ghost')),
      lab('Скорость времени', mode), mode.value === 'custom' ? lab('Минут мира в секунду (0.1–600)', speed) : null,
      h('label', { class: 'sw' }, ai, 'ИИ ведёт разговоры при встречах'),
      h('div', { class: 'dim sm' }, nconn ? 'Каждый разговор — один запрос к ИИ через бюджет и лимиты. Если лимит достигнут, разговоры становятся шаблонными, мир продолжает жить.' : 'ИИ не подключён: разговоры будут шаблонными. Остальное считается кодом.'),
      st.aiEnabled ? h('div', { class: 'dim sm' }, 'ИИ: применено ' + st.ai.applied + ', устарело ' + st.ai.stale + ', ошибок ' + st.ai.failed) : null,
      h('div', { class: 'row' }, btn('Задать время', () => timeSheet(st), 'ghost'), btn('Локации (' + st.locations.length + ')', () => locationsSheet({ id: wid, name: d.world.name }), 'ghost'), btn('Связи', () => go('graph'), 'ghost')),
      st.lastError ? h('div', { class: 'sm dim' }, 'Последняя заметка движка: ' + st.lastError) : null);
  }
  function doAct(action, extra) { try { api('playerAction', { worldId: wid, action, ...extra }); } catch (e) { return; } sigL = ''; draw(); }
  function timeSheet(st) {
    const day = textIn(st.day, 4), hh = textIn(st.time.slice(0, 2), 2), mm = textIn(st.time.slice(3), 2);
    sheet(h('h3', {}, 'Задать время мира'), h('p', { class: 'dim sm' }, 'Персонажи сразу подстроятся под расписание на это время.'), lab('День', day), lab('Часы (0–23)', hh), lab('Минуты (0–59)', mm),
      h('div', { class: 'row' }, btn('Отмена', closeSheet, 'ghost'), btn('Задать', () => { closeSheet(); act('setTime', { day: +day.value || 1, hour: +hh.value || 0, minute: +mm.value || 0 }); })));
  }
  function draw() {
    const st = api('simState', { worldId: wid });
    const sc = st.status + st.mode + st.speed + st.aiEnabled + st.locations.length + st.pendingAi + st.ai.applied + st.ai.stale + st.ai.failed;
    if (sc !== sigC) { sigC = sc; ctrl.replaceChildren(controls(st)); }
    const sl = st.tick + ':' + st.worldMin + ':' + st.status + ':' + st.pendingAi + ':' + st.playerNote + ':' + st.ai.applied + st.ai.stale + st.ai.failed;
    if (sl === sigL) return; sigL = sl;
    const fd = api('simFeed', { worldId: wid, limit: 25 });
    hero.replaceChildren(h('div', { class: 'hero sky-' + st.sky }, h('div', { class: 'hero-top' }, clockEl(st), h('div', {}, statusChip(st))), textMap(st, charSheet)));
    playerBox.replaceChildren(playerPanel(st, fd, doAct));
    chars.replaceChildren(h('h4', {}, 'Кто что делает'), st.characters.length ? st.characters.map(c => h('div', { class: 'card tap', onclick: () => charSheet(c) }, h('div', { class: 'li' },
      h('div', { class: 'avwrap', style: '--aura:' + aura(c.mood) }, avatar(c.name, 44)), h('div', { class: 'grow' }, h('b', {}, c.name),
        h('span', { class: 'dim sm' }, (c.activity ? c.activity : 'пока нигде не появлялся(ась)') + (c.location ? ' · ' + c.location : '')),
        h('div', {}, c.mood ? chip(EMO_L[c.mood] || c.mood, 'on') : null, c.kind && c.kind !== 'idle' ? chip(KIND_L[c.kind] || c.kind, 'ac') : null)))))
      : h('p', { class: 'dim' }, 'Персонажей нет.'));
    feedBox.replaceChildren(h('h4', {}, 'Летопись'), fd.events.length ? fd.events.slice(0, 20).map(e => h('div', { class: 'chron' }, h('div', { class: 'ct' }, e.world_time || fmt(e.created_at)),
      h('div', { class: 'cb' }, h('div', {}, e.text), e.location ? h('div', { class: 'dim sm' }, e.location) : null,
        e.detail ? h('details', {}, h('summary', {}, 'Реплики'), h('pre', { class: 'detail' }, e.detail)) : null))) : h('p', { class: 'dim' }, 'Событий пока нет. Запустите симуляцию или сделайте шаг.'),
      fd.changes.length ? [h('h4', {}, 'Как менялись отношения'), fd.changes.slice(0, 8).map(c => h('div', { class: 'sm', style: 'padding:4px 0' }, c.from_name + ' → ' + c.to_name + ' · ' + (REL_L[c.param] || c.param) + ' ' + (c.delta > 0 ? '+' : '') + c.delta + ' — ' + c.reason))] : null);
  }
  draw();
  clearInterval(simTimer);
  simTimer = setInterval(() => { if (view !== 'sim') { clearInterval(simTimer); return; } try { draw(); } catch (e) { } }, 1500);
}

// ================= Вы — персонаж-игрок =================
let playerDraft = { say: '', act: '', target: '', loc: '' };
function playerPanel(st, fd, doAct) {
  const me = st.characters.find(c => c.is_player);
  if (!me) return card(h('div', { class: 'kicker' }, 'Вы — наблюдатель'), h('p', { class: 'dim sm' }, 'Хотите играть сами? Откройте профиль любого персонажа, вкладка «Основное», и включите «Это мой персонаж». Тогда вы будете ходить, говорить и действовать за него, а остальные будут отвечать вам.'),
    btn('Выбрать персонажа', () => go('chars'), 'ghost'));
  const here = st.characters.filter(c => !c.is_player && c.location_id && c.location_id === me.location_id && c.kind !== 'sleep');
  const asleep = st.characters.filter(c => !c.is_player && c.location_id && c.location_id === me.location_id && c.kind === 'sleep');
  const otherLocs = st.locations.filter(l => l.id !== me.location_id);
  const chat = fd.events.filter(e => e.kind === 'conversation' && e.detail && (e.participants || '').indexOf(me.name) >= 0).slice(0, 6).reverse();
  const locSel = mkSel(Object.fromEntries(otherLocs.map(l => [l.id, l.name])), playerDraft.loc || (otherLocs[0] || {}).id || '');
  locSel.addEventListener('change', () => { playerDraft.loc = locSel.value; });
  const tgt = mkSel(Object.fromEntries(here.map(c => [c.id, c.name])), playerDraft.target || (here[0] || {}).id || '');
  tgt.addEventListener('change', () => { playerDraft.target = tgt.value; });
  const say = h('textarea', { rows: 2, maxlength: 400, placeholder: 'Что вы скажете?' }); say.value = playerDraft.say; say.addEventListener('input', () => { playerDraft.say = say.value; });
  const act = h('textarea', { rows: 2, maxlength: 300, placeholder: 'Что вы делаете? Например: достаю из рюкзака книгу' }); act.value = playerDraft.act; act.addEventListener('input', () => { playerDraft.act = act.value; });
  const busy = st.pendingAi > 0;
  return card(h('div', { class: 'kicker' }, 'Вы играете за'), h('h3', {}, me.name),
    h('div', { class: 'dim sm' }, me.location ? 'Вы находитесь: ' + me.location + (here.length ? '. Рядом: ' + here.map(c => c.name).join(', ') : '. Рядом никого.') + (asleep.length ? ' Спят: ' + asleep.map(c => c.name).join(', ') + '.' : '') : 'Вы пока нигде. Выберите, куда пойти.'),
    st.playerNote ? h('div', { class: 'sm', style: 'color:var(--warn);margin-top:6px' }, st.playerNote) : null,
    busy ? h('div', { class: 'sm', style: 'color:var(--ac2);margin-top:6px' }, 'Персонаж отвечает…') : null,
    chat.length ? h('div', { class: 'chat' }, chat.map(e => e.detail.split('\n').map(line => { const i = line.indexOf(': '); const who = i > 0 ? line.slice(0, i) : '', txt = i > 0 ? line.slice(i + 2) : line; return h('div', { class: 'bub ' + (who === me.name ? 'me' : 'they') }, h('b', {}, who), h('span', {}, txt)); }))) : null,
    otherLocs.length ? h('div', {}, lab('Куда пойти (10 минут пути)', locSel), h('div', { class: 'row' }, btn('Идти', () => { if (!locSel.value) return; doAct('move', { locationId: locSel.value }); }, 'ghost'))) : h('p', { class: 'dim sm' }, 'Добавьте локации мира, чтобы ходить.'),
    here.length ? h('div', {}, lab('Сказать', tgt), say, h('div', { class: 'row' }, btn('Сказать', () => { if (busy) return toast('Подождите ответа'); if (!say.value.trim()) return toast('Напишите реплику'); const t = say.value; playerDraft.say = ''; doAct('say', { targetId: tgt.value, text: t }); }))) : (me.location ? h('p', { class: 'dim sm' }, 'Поговорить можно, когда рядом кто-то бодрствует.') : null),
    me.location ? h('div', {}, lab('Действие', act), h('div', { class: 'row' }, btn('Сделать', () => { if (!act.value.trim()) return toast('Опишите действие'); const t = act.value; playerDraft.act = ''; doAct('act', { text: t }); }, 'ghost'))) : null,
    h('div', { class: 'row' }, btn('Ждать 10 минут', () => doAct('wait', { minutes: 10 }), 'ghost'), btn('Ждать час', () => doAct('wait', { minutes: 60 }), 'ghost')));
}

// ================= Связи персонажей =================
function relBar(label, v, param) {
  const col = NEG.includes(param) ? '#FF6B6B' : param === 'romance' ? '#F472B6' : '#38D9C5';
  return h('div', { class: 'nbar' }, h('span', { class: 'nl' }, label), h('div', { class: 'nt' }, h('div', { class: 'nf', style: 'width:' + Math.max(2, v) + '%;background:' + col })), h('span', { class: 'nv' }, Math.round(v)));
}
function vGraph(root) {
  const d = api('listCharacters');
  if (!d.world) { root.append(card(empty('worlds', 'Сначала создайте мир.'))); return; }
  const g = api('graphData', { worldId: d.world.id });
  const nm = id => (g.characters.find(c => c.id === id) || {}).name || '?';
  root.append(h('div', { class: 'dim sm' }, 'Мир: ' + d.world.name + '. Отношения несимметричны: у каждой пары показано, как каждый относится к другому. Менять их можно в профиле (вкладка «Отношения»); в симуляции они сдвигаются осторожно и с причиной.'));
  const edges = edgeList(g, null).sort((x, y) => y.w - x.w);
  if (!edges.length) { root.append(card(empty('chars', 'Отношений пока нет. Задайте их в профиле персонажа, вкладка «Отношения».'))); return; }
  const TONE = { pos: ['тёплая связь', 'on'], rom: ['романтическая', 'ac'], neg: ['напряжённая', 'warn'] };
  for (const e of edges) {
    const side = (from, to) => { const rs = g.relations.filter(r => r.from_id === from && r.to_id === to); return [h('div', { class: 'sm', style: 'margin-top:8px' }, h('b', {}, nm(from) + ' → ' + nm(to))), rs.length ? rs.map(r => relBar(REL_L[r.param] || r.param, r.value, r.param)) : h('div', { class: 'dim sm' }, 'не задано')]; };
    root.append(card(h('div', {}, h('h3', { style: 'display:inline' }, nm(e.a) + ' ↔ ' + nm(e.b)), ' ', chip(TONE[e.tone][0], TONE[e.tone][1])), side(e.a, e.b), side(e.b, e.a)));
  }
}

// ================= Локации и расписание =================
function locationsSheet(world) {
  const body = h('div');
  const draw = () => {
    body.replaceChildren();
    const ls = api('listLocations', { worldId: world.id });
    if (!ls.length) body.append(h('p', { class: 'dim' }, 'Локаций пока нет. Например: Дом, Кафе, Парк, Школа.'));
    for (const l of ls) body.append(h('div', { class: 'goal' }, h('div', { class: 'gt' }, l.name), h('button', { class: 'iconbtn', onclick: () => { api('deleteLocation', { id: l.id }); draw(); } }, icon('trash', 18))));
  };
  const nm = textIn('', 60); nm.setAttribute('placeholder', 'Название места');
  onSheetClose = render;
  sheet(h('h3', {}, 'Локации мира «' + world.name + '»'), h('p', { class: 'dim sm' }, 'Персонажи перемещаются между локациями по расписанию. Встречаются те, кто в одном месте.'), body, lab('Новая локация', nm),
    h('div', { class: 'row' }, btn('Добавить', () => { if (!nm.value.trim()) return toast('Введите название'); try { api('addLocation', { worldId: world.id, name: nm.value }); } catch (e) { return; } nm.value = ''; draw(); }, '', 'plus'),
      btn('Типовой набор', () => { const have = new Set(api('listLocations', { worldId: world.id }).map(l => l.name.toLowerCase())); for (const n of ['Дом', 'Кафе', 'Парк', 'Работа']) if (!have.has(n.toLowerCase())) api('addLocation', { worldId: world.id, name: n }); draw(); }, 'ghost'), btn('Готово', closeSheet, 'ghost')));
  draw();
}
function typicalDay(locs) {
  const find = re => (locs.find(l => re.test(l.name.toLowerCase())) || {}).id || '';
  const home = find(/дом|квартир|комнат/), work = find(/работ|офис|школ|универ|институт|колледж/), cafe = find(/каф|ресторан|бар|столов/), park = find(/парк|сад|улиц|площад/);
  const D = [[1380, 420, 'sleep', 'Спит', home], [420, 480, 'eat', 'Завтракает', home], [540, 780, 'work', 'Работает или учится', work], [780, 840, 'eat', 'Обедает', cafe || home],
    [840, 1080, 'work', 'Работает или учится', work], [1080, 1200, 'social', 'Проводит время с друзьями', cafe || park], [1200, 1380, 'leisure', 'Отдыхает', home]];
  try { for (const [s0, e0, k, a, l] of D) api('addScheduleBlock', { characterId: ed.id, startMin: s0, endMin: e0, kind: k, activity: a, locationId: l }); } catch (e) { return; }
  render();
}
function tSchedule() {
  const box = h('div');
  const locs = api('listLocations', { worldId: ed.data.ch.world_id }), blocks = api('listSchedule', { characterId: ed.id });
  box.append(h('h4', {}, 'Распорядок дня (для симуляции)'), h('p', { class: 'dim sm' }, 'Персонаж следует блокам по времени мира, вне блоков он свободен. Вид занятия определяет, какие потребности восстанавливаются. Блок может пересекать полночь (например, сон 23:00–07:00).'));
  if (!blocks.length) box.append(h('p', { class: 'dim' }, 'Блоков нет — персонаж будет «свободен» весь день.'));
  for (const b of blocks) box.append(h('div', { class: 'goal' }, h('div', { class: 'gt' }, h('b', {}, tm(b.start_min) + '–' + tm(b.end_min) + ' · ' + b.activity), h('div', { class: 'dim sm' }, (KIND_L[b.kind] || b.kind) + (b.location ? ' · ' + b.location : ''))),
    h('button', { class: 'iconbtn', onclick: () => { api('deleteScheduleBlock', { id: b.id }); render(); } }, icon('trash', 18))));
  const from = h('input', { type: 'time', value: '08:00' }), to = h('input', { type: 'time', value: '10:00' });
  const kind = mkSel(Object.fromEntries(Object.entries(KIND_L).filter(([k]) => k !== 'idle')), 'leisure'), act2 = textIn('', 80), loc = mkSel({ '': '— не меняет место —', ...Object.fromEntries(locs.map(l => [l.id, l.name])) }, '');
  const hint = h('div', { class: 'hint' }, KIND_HINT.leisure); kind.addEventListener('change', () => { hint.textContent = KIND_HINT[kind.value] || ''; });
  if (!blocks.length) box.append(h('div', { class: 'row' }, btn('Подставить типичный день', () => typicalDay(locs), 'ghost')), h('p', { class: 'dim sm' }, 'Сон, завтрак, работа или учёба, обед, друзья, вечерний отдых. Места подбираются по названиям ваших локаций (дом, работа/школа, кафе, парк); потом всё можно изменить.'));
  box.append(h('div', { class: 'card' }, h('b', {}, 'Добавить блок'), h('div', { class: 'row' }, lab('С', from), lab('До', to)), lab('Вид занятия', kind, null), hint, lab('Чем занят', act2), lab('Где', loc, locs.length ? null : 'Сначала добавьте локации мира (Симуляция → Локации)'),
    h('div', { class: 'row' }, btn('Добавить в распорядок', () => {
      const s = toMin(from.value), e = toMin(to.value);
      if (s == null || e == null) return toast('Укажите время');
      try { api('addScheduleBlock', { characterId: ed.id, startMin: s, endMin: e === 0 ? 1440 : e, kind: kind.value, activity: act2.value || KIND_L[kind.value], locationId: loc.value }); } catch (e2) { return; }
      render();
    }, '', 'plus'))));
  return box;
}


// ================= Где взять бесплатный API =================
const FREE_APIS = [
  { name: 'Google AI Studio (Gemini)', preset: 'gemini', url: 'https://aistudio.google.com/apikey', card: 'карта не нужна в большинстве стран',
    limits: 'примерно 5–15 запросов в минуту и 100–1000 запросов в день, зависит от модели (у «Flash-Lite» выше). Сброс суточного лимита — в полночь по тихоокеанскому времени.',
    note: 'Бесплатные запросы Google может использовать для улучшения моделей (в ЕС и Великобритании — нет).', apply: { min_interval_ms: 6000, max_requests_day: 250 } },
  { name: 'Groq', preset: 'groq', url: 'https://console.groq.com/keys', card: 'карта не нужна',
    limits: 'около 30 запросов в минуту. Дневные пределы у каждой модели свои: например gpt-oss-120b — около 1000 запросов и 200 тыс. токенов в день; llama-3.1-8b — до 14 400 запросов и 500 тыс. токенов.',
    note: 'Лимиты считаются на организацию, а не на ключ. Очень быстрая генерация.', apply: { min_interval_ms: 2500, max_requests_day: 800 } },
  { name: 'OpenRouter (модели «:free»)', preset: 'openrouter', url: 'https://openrouter.ai/keys', card: 'карта не нужна',
    limits: '20 запросов в минуту; 50 запросов в день без пополнения баланса и около 1000 в день после разового пополнения от $10.',
    note: 'Выбирайте модели с пометкой :free. Набор и качество бесплатных моделей меняются.', apply: { min_interval_ms: 3500, max_requests_day: 45 } },
  { name: 'Mistral (план Experiment)', preset: 'mistral', url: 'https://console.mistral.ai/api-keys', card: 'нужна проверка телефона',
    limits: 'низкая скорость (порядка 1 запроса в секунду или реже) и до ~1 млрд токенов в месяц.',
    note: 'Запросы на бесплатном плане могут использоваться для улучшения моделей.', apply: { min_interval_ms: 3000, max_requests_day: 0 } },
  { name: 'Cerebras', preset: 'cerebras', url: 'https://cloud.cerebras.ai', card: 'по свежей документации пробный уровень может требовать карту',
    limits: 'порядка 5–30 запросов в минуту и около 1 млн токенов в день; пробный кредит может действовать ограниченное время.',
    note: 'Очень быстрые Llama и gpt-oss. Условия менялись — проверьте в консоли.', apply: { min_interval_ms: 6000, max_requests_day: 0 } },
  { name: 'NVIDIA NIM', preset: 'nvidia', url: 'https://build.nvidia.com', card: 'для получения ключа нужна регистрация',
    limits: 'около 40 запросов в минуту на бесплатных моделях (расходуются кредиты разработчика).', note: 'Много открытых моделей через OpenAI-совместимый адрес.', apply: { min_interval_ms: 2000, max_requests_day: 0 } },
  { name: 'GitHub Models', preset: 'github', url: 'https://github.com/marketplace/models', card: 'нужен аккаунт GitHub; в качестве ключа — личный токен',
    limits: 'небольшое число запросов в день и жёсткие пределы размера: порядка 8 тыс. токенов запроса и 4 тыс. ответа.', note: 'Подходит для проб; для длинных контекстов мало.', apply: { min_interval_ms: 6000, max_requests_day: 50 } }
];
function freeApiCard() {
  return h('details', { class: 'card legend', style: 'padding:12px' }, h('summary', {}, 'Где взять бесплатный API и какие там лимиты'),
    h('p', { class: 'dim sm' }, 'Цифры ориентировочные: собраны из открытых источников в сентябре–октябре 2026 и меняются часто. Точные лимиты смотрите в консоли провайдера. Бесплатные тарифы нередко используют запросы для улучшения моделей — не отправляйте туда личное.'),
    h('p', { class: 'sm' }, 'Для NEXUS: каждая встреча в симуляции и каждая ваша реплика — 1 запрос. Кнопка «Применить лимиты» ставит безопасный интервал и дневной предел под этот тариф.'),
    FREE_APIS.map(f => h('div', { class: 'mrow', style: 'display:block' }, h('b', {}, f.name), h('div', {}, chip(f.card)), h('div', { class: 'sm' }, 'Лимиты: ' + f.limits), h('div', { class: 'dim sm' }, f.note),
      h('div', { class: 'row' }, btn('Получить ключ', () => { try { api('openUrl', { url: f.url }); } catch (e) { } }, 'ghost'), btn('Добавить подключение', () => connForm(null, f.preset), '', 'plus'),
        btn('Применить лимиты', () => { try { api('setBudget', f.apply); toast('Лимиты применены: интервал ' + (f.apply.min_interval_ms / 1000) + ' с' + (f.apply.max_requests_day ? ', до ' + f.apply.max_requests_day + ' запросов в день' : '')); render(); } catch (e) { } }, 'ghost')))));
}

// ================= Несколько моделей на один ключ =================
function addModelSheet(c) {
  const m = textIn('', 100), list = h('div', { class: 'plist' }), picked = new Set();
  const add = names => { let n = 0; for (const x of names) { try { api('cloneConnection', { id: c.id, model: x }); n++; } catch (e) { } } toast(n ? 'Добавлено моделей: ' + n : 'Ничего не добавлено'); closeSheet(); render(); };
  sheet(h('h3', {}, 'Добавить модель · ' + c.name), h('p', { class: 'dim sm' }, 'Тот же адрес и тот же ключ, другая модель. Каждой модели можно отдельно назначить задачи и персонажей.'),
    lab('Название модели (любое, что принимает провайдер)', m), h('div', { class: 'row' }, btn('Добавить', () => { if (!m.value.trim()) return toast('Введите название'); add([m.value.trim()]); })),
    h('h4', {}, 'Или выбрать из списка провайдера'), h('div', { class: 'row' }, btn('Загрузить список', async () => {
      toast('Загружаю список…');
      const ev = await aiCall('listModels', { id: c.id });
      if (!ev.ok) return toast(errText(ev));
      list.replaceChildren();
      for (const id of (ev.text ? ev.text.split('\n') : []).slice(0, 120)) {
        const cb = h('input', { type: 'checkbox', onchange: () => { cb.checked ? picked.add(id) : picked.delete(id); } });
        list.append(h('label', { class: 'sw' }, cb, id));
      }
      if (!list.children.length) list.append(h('p', { class: 'dim' }, 'Провайдер не вернул список — введите название вручную.'));
    }, 'ghost')), list, h('div', { class: 'row' }, btn('Добавить выбранные', () => picked.size ? add([...picked]) : toast('Ничего не выбрано')), btn('Закрыть', closeSheet, 'ghost')));
}
function connGroupCard(group, routing, conns) {
  const first = group[0];
  return card(h('h3', {}, first.name), h('div', {}, chip(FORMATS[first.format] || first.format), first.has_key || first.auth_type === 'none' ? chip('ключ есть', 'on') : chip('нет ключа', 'warn')), h('div', { class: 'dim sm' }, first.base_url),
    group.map(c => h('div', { class: 'mrow' }, h('div', { class: 'grow' }, h('b', {}, c.model || 'модель не выбрана'), h('div', {}, c.is_default ? chip('по умолчанию', 'on') : null,
      c.last_status ? (c.last_status === 'ok' ? chip('работает', 'on') : chip('ошибка: ' + c.last_status, 'warn')) : null), c.last_error ? h('div', { class: 'sm err' }, c.last_error) : null),
      h('div', { class: 'mbtn' }, btn('Проверить', () => testConn(c), 'ghost'), btn('Изменить', () => connForm(c), 'ghost'), btn('Убрать', () => confirmSheet('Убрать модель «' + (c.model || c.name) + '»?', 'Миры, персонажи и память останутся.', () => api('deleteConnection', { id: c.id })), 'danger')))),
    h('div', { class: 'row' }, btn('Добавить модель', () => addModelSheet(first), '', 'plus'), btn('Список моделей', () => pickModel(first), 'ghost')));
}

// ---------- навигация ----------
const NAV = [['home', 'Главная', 'home'], ['sim', 'Мир', 'orbit'], ['chars', 'Персонажи', 'chars'], ['worlds', 'Миры', 'worlds'], ['more', 'Ещё', 'more']];
const TITLES = { home: 'Главная', worlds: 'Миры', chars: 'Персонажи', catalog: 'Каталог', more: 'Ещё', settings: 'Настройки', ai: 'ИИ и API', events: 'События мира', sim: 'Живой мир', graph: 'Связи' };
let view = 'home', lastKey = '';
function go(v) { view = v; render(); }
function render() {
  clearInterval(simTimer);
  const root = $('view');
  const key = view + ':' + (view === 'editor' ? ed.tab : '');
  const keep = key === lastKey, st = root.scrollTop;
  const inEd = view === 'editor';
  $('hdr').hidden = inEd;
  $('ttl').textContent = TITLES[view] || '';
  const navKey = inEd ? 'chars' : (view === 'settings' || view === 'ai' || view === 'events' || view === 'catalog') ? 'more' : view === 'graph' ? 'sim' : view;
  for (const b of $('nav').children) b.classList.toggle('on', b.dataset.v === navKey);
  if (!inEd) {
    $('wchip').replaceChildren();
    try { const w = api('activeWorld'); if (w) $('wchip').append(h('span', { class: 'chip on', onclick: worldPicker }, w.name)); } catch (e) { }
  }
  root.replaceChildren();
  try { ({ home: vHome, worlds: vWorlds, chars: vChars, editor: vEditor, catalog: vCatalog, more: vMore, settings: vSettings, ai: vAi, events: vEvents, sim: vSim, graph: vGraph })[view](root); }
  catch (e) { root.append(h('p', { class: 'err' }, 'Ошибка экрана: ' + e.message)); }
  lastKey = view + ':' + (view === 'editor' ? ed.tab : '');
  root.scrollTop = keep ? st : 0;
}
window.nexusBack = () => {
  if (!$('sheet').hidden) { closeSheet(); return true; }
  if (view === 'editor') { leaveEditor(); return true; }
  if (view === 'settings' || view === 'ai' || view === 'events' || view === 'catalog') { go('more'); return true; }
  if (view === 'graph') { go('sim'); return true; }
  if (view !== 'home') { go('home'); return true; }
  return false;
};
window.onNativeResult = r => { toast(r.message); render(); };

for (const [k, label, ic] of NAV) {
  const b = h('button', { onclick: () => { if (view === 'editor') flush(); go(k); } }, icon(ic, 22), label);
  b.dataset.v = k;
  $('nav').append(b);
}
try { applyUi(api('getUi')); } catch (e) { }
try { const names = {}; for (const t of TRAITS) names[t.id] = t.name; for (const a of ARCHETYPES) names[a.id] = a.name; api('setCatalogNames', { names }); } catch (e) { }
render();
