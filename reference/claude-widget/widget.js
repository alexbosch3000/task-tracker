// Task timer. One task runs at a time: starting a task interrupts the running one at that very moment.
//
// DATA MODEL (ctx.state, on the phone, shared by all copies)
//   tasks: [{ id, title, key?, source?, url?, labels, created, status, ended, runs }]
//     key, source: identifier in an outside tracker and its name ("jira", "planner", "todo"). Absent for a local task
//     status: "open" | "done" | "cancelled". ended: ms, 0 while open
//     runs: [[start, end, by]], in ms. end 0: running now. by: id of the interrupting task, 0 for a plain pause
//   Every indicator derives from runs (see measure): work time, total time, interruptions and their cause.
//   Old closed tasks leave the state for storage["stats-v1"], summed by day and label (see archive).
const LABELS = [["Réunion", "chats"], ["Cérémonie", "arrowsClockwise"], ["Réalisation", "wrench"], ["Pilotage", "sliders"], ["Acculturation", "graduationCap"], ["Communication", "bullhorn"]];
const TRACKERS = [["jira", /atlassian\.net|\/browse\//i], ["planner", /planner\./i], ["todo", /to-do\./i]];
const MINUTE = 60000, TEN_HOURS = 600 * MINUTE, DETAIL_BYTES = 45000, FULL_BYTES = 60000, MOST_OPEN = 80, STATS = "stats-v1";

// TIME AND MEASURES
const FORMATS = new Map(), formatOf = (locale, options) => { const key = locale + JSON.stringify(options); if (!FORMATS.has(key)) FORMATS.set(key, new Intl.DateTimeFormat(locale, options)); return FORMATS.get(key); };
const midnights = (now, n = 3) => Array.from({ length: n }, (_, i) => { const d = new Date(now); return { at: new Date(d.getFullYear(), d.getMonth(), d.getDate() + i + 1).getTime() + 1000, state: {} }; });
const dayKey = (ms, ctx) => formatOf("en-CA", { year: "numeric", month: "2-digit", day: "2-digit", timeZone: ctx.timeZone }).format(ms);
const hourOf = (ms, ctx) => (dayKey(ms, ctx) === dayKey(ctx.now, ctx) ? "" : formatOf("fr-FR", { day: "numeric", month: "numeric", timeZone: ctx.timeZone }).format(ms) + " ") + formatOf("fr-FR", { hour: "2-digit", minute: "2-digit", hourCycle: "h23", timeZone: ctx.timeZone }).format(ms);
const spent = ms => { const m = Math.floor(ms / MINUTE); return m < 60 ? m + " min" : Math.floor(m / 60) + " h " + String(m % 60).padStart(2, "0"); };
const last = t => t.runs[t.runs.length - 1];
const stateOf = t => (t.status !== "open" ? t.status : !t.runs.length ? "todo" : last(t)[1] ? "paused" : "running");
const measure = (t, now) => ({
  work: t.runs.reduce((sum, [from, to]) => sum + (to || now) - from, 0),
  total: t.runs.length ? (t.ended || now) - t.runs[0][0] : 0,
  breaks: Math.max(0, t.runs.length - (stateOf(t) === "paused" ? 0 : 1)),
});
const nameOf = t => [t.key, t.title].filter(Boolean).join(" ");

// CHANGES. Each one goes through change(), which keeps what "Défaire" needs
const bytes = value => unescape(encodeURIComponent(JSON.stringify(value))).length;
const isFull = s => bytes(s) > FULL_BYTES || s.tasks.filter(t => t.status === "open").length >= MOST_OPEN;
const archive = (t, ctx) => { // per day and label: [done, cancelled, interruptions, total minutes, work minutes]
  const all = storage.get(STATS, {});
  const add = (day, index, n) => ["*", ...t.labels].forEach(name => { const row = ((all[day] ??= {})[name] ??= [0, 0, 0, 0, 0]); row[index] += n; });
  const m = measure(t, t.ended), day = dayKey(t.ended, ctx);
  add(day, t.status === "done" ? 0 : 1, 1); add(day, 2, m.breaks); add(day, 3, Math.round(m.total / MINUTE));
  t.runs.forEach(([from, to]) => add(dayKey(from, ctx), 4, Math.round((to - from) / MINUTE)));
  while (bytes(all) > 55000) { // the oldest day joins the sum of its month
    const old = Object.keys(all).filter(k => k.length === 10).sort()[0];
    if (!old) break;
    const month = (all[old.slice(0, 7)] ??= {});
    for (const [name, row] of Object.entries(all[old])) month[name] = row.map((n, i) => n + (month[name]?.[i] ?? 0));
    delete all[old];
  }
  storage.set(STATS, all);
};
const change = (ctx, edit) => {
  const s = ctx.state, old = s.tasks, tasks = old.map(t => ({ ...t, labels: [...t.labels], runs: t.runs.map(r => [...r]) }));
  edit(tasks);
  const now = new Map(tasks.map(t => [t.id, JSON.stringify(t)])), had = new Set(old.map(t => t.id));
  s.back = { was: old.filter(t => JSON.stringify(t) !== now.get(t.id)), added: tasks.filter(t => !had.has(t.id)).map(t => t.id) };
  s.tasks = tasks;
  while (bytes(s) > DETAIL_BYTES) {
    const oldest = s.tasks.filter(t => t.ended && !s.back.was.some(w => w.id === t.id) && !s.back.added.includes(t.id)).sort((a, b) => a.ended - b.ended)[0];
    if (!oldest) break;
    archive(oldest, ctx);
    s.tasks = s.tasks.filter(t => t !== oldest);
  }
};
const begin = (tasks, t, at) => {
  for (const o of tasks) if (o !== t && stateOf(o) === "running") { const r = last(o); if (r[0] >= at) o.runs.pop(); else { r[1] = at; r[2] = t.id; } }
  if (stateOf(t) === "running") return;
  const r = last(t);
  Object.assign(t, { status: "open", ended: 0 });
  if (r && !r[2] && at >= r[1] && at - r[1] < MINUTE) r[1] = 0; else t.runs.push([at, 0, 0]); // a pause under 1 minute is a slip, no interruption
};
const close = (t, status, at) => { if (stateOf(t) === "running") last(t)[1] = Math.max(last(t)[0], at); Object.assign(t, { status, ended: at }); };
const logPast = (tasks, t, from, to) => { // a finished run typed afterwards. A task that ran over it was interrupted by it
  for (const o of tasks) if (o !== t && stateOf(o) === "running") { const r = last(o); if (r[0] < from) { r[1] = from; r[2] = t.id; o.runs.push([to, 0, 0]); } else if (r[0] < to) r[0] = to; }
  t.runs.push([from, to, 0]);
  Object.assign(t, { status: "done", ended: to });
};
const edgeOf = (t, part) => (part && t.status !== "open" ? t.ended : last(t)[part]);
const bounds = (t, part, now) => (part ? [t.status !== "open" && last(t)[1] !== t.ended ? last(t)[1] : last(t)[0], now] : [t.runs[t.runs.length - 2]?.[1] ?? 0, last(t)[1] || now]);
const moveEdge = (tasks, t, part, at) => { // two tasks that meet at an interruption share that moment: both sides move
  const r = last(t), old = r[part];
  for (const o of tasks) { const q = last(o); if (o === t || !q) continue; if (!part && q[1] === old && q[2] === t.id) q[1] = Math.max(q[0], at); if (part && r[2] === o.id && q[0] === old) q[0] = at; }
  if (!part || t.status === "open") r[part] = at; else { if (r[1] === t.ended) r[1] = at; t.ended = at; }
};
const setEdge = (tasks, t, part, at, now) => { const [low, high] = bounds(t, part, now); if (at < low || at > high) throw new Error("time out of range"); moveEdge(tasks, t, part, at); };
const nudged = (t, part, by, now) => { const [low, high] = bounds(t, part, now); return Math.min(Math.max(edgeOf(t, part) + by * MINUTE, low), high); };

// TYPED TEXT: "ABC-123 Titre #label @9h15", "@9h-10h30", "@hier 14h", "@28/12 9h15-10h", "@-20" (20 minutes ago). In an edit also "fin 10h30"
const plain = text => text.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase();
const CLOCK = "(?:(hier|\\d{1,2}/\\d{1,2})\\s+)?(\\d{1,2})[h:](\\d{2})?";
const momentOf = (day, hour, minute, now) => {
  const d = new Date(now), [n, month] = (day ?? "").split("/").map(Number);
  if (+hour > 23 || +(minute ?? 0) > 59 || month > 12 || n > 31) throw new Error("not a time");
  if (day === "hier") d.setDate(d.getDate() - 1); else if (month) d.setMonth(month - 1, n);
  d.setHours(+hour, +(minute ?? 0), 0, 0);
  if (month && d.getTime() > now) d.setFullYear(d.getFullYear() - 1);
  if (d.getTime() > now) throw new Error("time to come");
  return d.getTime();
};
const labelFor = (word, s) => { // "#reu" finds "Réunion". A new word becomes a new label
  const names = [...LABELS.map(l => l[0]), ...s.labels], w = plain(word), hits = names.filter(n => plain(n) === w || plain(n) + "s" === w), near = names.filter(n => plain(n).startsWith(w));
  if (hits.length || near.length === 1) return hits[0] ?? near[0];
  if (near.length) throw new Error("two labels start so");
  if (s.labels.length >= 20) throw new Error("too many labels");
  const name = word[0].toUpperCase() + word.slice(1, 24);
  s.labels = [...s.labels, name];
  return name;
};
const read = (text, now, s, edit) => {
  const out = { labels: [] };
  let rest = " " + text.trim().replace(/\s+/g, " ") + " ";
  const take = (pattern, use) => { rest = rest.replace(pattern, (...found) => { use(...found); return " "; }).replace(/\s+/g, " "); };
  if (new RegExp("^ " + CLOCK + "(-\\d{1,2}[h:]\\d{0,2})? $", "i").test(rest)) rest = " @" + rest.trim() + " "; // a time alone needs no @
  take(/ (https:\/\/\S+)/i, (_, url) => { out.url = url; });
  take(/ @-(\d{1,3})(?= )/, (_, n) => { out.from = now - n * MINUTE; });
  take(new RegExp(" @" + CLOCK + "(?:-(\\d{1,2})[h:](\\d{2})?)?(?= )", "i"), (_, day, h, m, h2, m2) => { out.from = momentOf(day?.toLowerCase(), h, m, now); if (h2) out.to = momentOf(day?.toLowerCase(), h2, m2, now); });
  if (edit) take(new RegExp(" fin @?" + CLOCK + "(?= )", "i"), (_, day, h, m) => { out.to = momentOf(day?.toLowerCase(), h, m, now); });
  take(/ #([\p{L}\p{N}_-]+)(?= )/gu, (_, word) => { const name = labelFor(word, s); if (!out.labels.includes(name)) out.labels.push(name); });
  const key = (rest + (out.url ?? "")).match(/\b[A-Z][A-Z0-9]+-\d+\b/)?.[0];
  if (key) { out.key = key; rest = rest.replace(key, " "); }
  if (key || out.url) out.source = TRACKERS.find(([, p]) => p.test(out.url ?? ""))?.[0] ?? (key ? "jira" : undefined);
  out.title = rest.replace(/\s+/g, " ").trim();
  if (out.from >= out.to) throw new Error("ends before it starts");
  return out;
};

// LOOK
const M = Modifier, P = ColorProvider;
const K = { ground: P("#FFFFFF", "#1F1F1F"), ink: P("#191919", "#EFEFEF"), soft: P("#595959", "#B7B7B7"), box: P("#EFEFEF", "#333333"), line: P("#A8A8A8", "#6E6E6E"), accent: P("#191919", "#EFEFEF"), onAccent: P("#FFFFFF", "#1F1F1F"), softOnAccent: P("#CFCFCF", "#4A4A4A"), key: P("#E0E0E0", "#3F3F3F") };
const mid = gap => ({ verticalAlignment: Alignment.CenterVertically, horizontalArrangement: Arrangement.spacedBy(gap) });
const say = (text, size, weight, color, m = M, more) => Text(String(text), m, { fontSize: size, fontWeight: weight, color, letterSpacing: 0, maxLines: 1, overflow: TextOverflow.Ellipsis, ...(more?.maxLines > 1 && size < 20 ? { lineHeight: size * 1.3 } : {}), ...more });
const disc = (icon, says, onClick, fill, ink, m = M, size = 40, enabled = true) => FilledIconButton(m.size(size), { onClick, enabled, colors: IconButtonDefaults.filledIconButtonColors({ containerColor: fill, contentColor: ink }) }, Icon(icon, M.size(20), { bold: true, contentDescription: says }));
const pill = (text, onClick, fill, ink, m = M, icon, enabled = true) => Button(m.height(40), { onClick, enabled, shape: CircleShape, colors: ButtonDefaults.buttonColors({ containerColor: fill, contentColor: ink }), contentPadding: PaddingValues({ start: 10, end: 14 }) }, Icon(icon, M.size(20), { bold: true }), Spacer(M.width(6)), say(text, 15, FontWeight.SemiBold));
const chip = (icon, says, text, onClick, on, m) => OutlinedButton(m.height(32), { onClick, shape: CircleShape, border: BorderStroke(1, on ? K.accent : K.line), colors: ButtonDefaults.outlinedButtonColors(on ? { containerColor: K.accent, contentColor: K.onAccent } : { contentColor: K.ink }), contentPadding: PaddingValues({ horizontal: 8 }) }, Icon(icon, M.size(20), { contentDescription: says }), Spacer(M.width(4)), say(text, 13, FontWeight.Medium, on ? K.onAccent : K.ink, M.weight(1)));
const slim = (says, text, onClick, on, m) => Row(m.height(34).clip(CircleShape).background(on ? K.accent : K.key).semantics({ contentDescription: says }).clickable(onClick), { verticalAlignment: Alignment.CenterVertically, horizontalArrangement: Arrangement.Center }, say(text, 13, FontWeight.Medium, on ? K.onAccent : K.ink, M, { fontFamily: FontFamily.Condensed })); // a chip for the narrowest cells
const pick = (texts, size, room) => texts.find(t => t.length * size * 0.56 <= room) ?? texts[texts.length - 1]; // the fullest wording that fits
const fits = (room, pitch, ctx) => Math.max(1, Math.floor(room / (pitch * Math.min(ctx.fontScale, 1.2)) + (ctx.fontScale > 1 ? 0.15 : 0)));
const iconOf = name => LABELS.find(l => l[0] === name)?.[1] ?? "bookmark";
const WORDS = { running: "En cours", paused: "En pause", todo: "À faire", done: "Terminée", cancelled: "Annulée" };

// LIST ROWS. Each is { key, row: height modifier => node }, all of one height
const list = (rows, m, room, ctx) => { const k = fits(room, ctx.size === "large" ? 45 : ctx.size === "tall" ? 36 : 40, ctx); return LazyColumn(m, items(rows, { key: r => r.key }, r => r.row(M.fillMaxWidth().fillParentMaxHeight(1 / k)))); };
const line = (key, icon, text, onClick, room, meta) => ({ key, row: m => Row(m.clickable(onClick), mid(room < 130 ? 4 : 10), Box(M.size(room < 130 ? 20 : 32, 32), { contentAlignment: Alignment.Center }, Icon(icon, M.size(20), { tint: K.ink })), Column(M.weight(1), say(text, room < 190 ? 13 : 15, FontWeight.Medium, K.ink), meta && room >= 190 ? say(meta, 13, FontWeight.Normal, K.soft) : null)) });
const taskRow = (t, ctx, room) => ({ key: "t" + t.id, row: m => {
  const st = stateOf(t), live = t.status === "open", time = t.runs.length ? spent(measure(t, ctx.now).work) : "", bare = room < 130, w = room - (bare ? 0 : 42), full = [WORDS[st], time].filter(Boolean).join(" · ");
  const name = nameOf(t), font = room >= 190 && linesOf(name, 15, w) === 1 ? 15 : 13, thin = bare || w < 104, long = name.length * (thin ? 6.6 : 7.6) * font / 13 > w; // a long name takes both lines
  const face = long && linesOf(name, 13, w) > 2 ? TINY : thin ? { fontFamily: FontFamily.Condensed } : {};
  const labels = t.labels.filter(l => !t.title.startsWith(l)).join(", "), meta = pick([...(labels ? [full + " · " + labels] : []), full, time && live ? "Pause " + time : WORDS[st], time || WORDS[st]], 13, w);
  return Row(m.clickable(action("show", { id: t.id })), mid(10),
    bare ? null : disc(live ? "playFilled" : "arrowCounterClockwise", (!live ? "Rouvrir, " : t.runs.length ? "Reprendre, " : "Commencer, ") + nameOf(t), action(live ? "start" : "reopen", { id: t.id }), K.key, K.ink, M, 32),
    Column(M.weight(1), say(name, font, FontWeight.Medium, live ? K.ink : K.soft, M, { maxLines: long ? 2 : 1, ...face }), long ? null : say(meta, 13, FontWeight.Normal, K.soft)));
} });
const chipRows = (names, room, ctx, make) => { const n = room / Math.min(ctx.fontScale, 1.3) >= 290 && ctx.height < 480 ? 2 : 1; return Array.from({ length: Math.ceil(names.length / n) }, (_, i) => ({ key: "c" + n + "-" + i, row: m => Row(m, mid(8), names.slice(i * n, i * n + n).map(make), names.length < i * n + n ? Spacer(M.weight(1)) : null) })); };
const labelNames = s => [...LABELS.map(l => l[0]), ...s.labels];
const quickRows = (ctx, room) => chipRows(labelNames(ctx.state), room, ctx, name => (room < 130 ? slim("Commencer", name, action("quick", { label: name }), false, M.weight(1)) : chip("play", "Commencer", name, action("quick", { label: name }), false, M.weight(1)))); // 1 tap, nothing to type
const laterRow = (full, room) => (full ? [] : [line("later", "add", "Plus tard", action("add", { later: true }), room)]);
const stepper = (key, word, t, part, ctx, room) => ({ key, row: m => { const time = hourOf(edgeOf(t, part), ctx).split(" "), day = time.length > 1 ? time[0] : ""; // another day: its date stands with the word, or for it
  return Row(m, mid(4), Column(M.weight(1), say(pick([[word, day].filter(Boolean).join(" "), day || word], 13, room - (room >= 230 ? 144 : room >= 130 ? 80 : 38)), 13, FontWeight.Normal, K.soft), say(time[time.length - 1], 13, FontWeight.SemiBold, K.ink)),
  (room >= 230 ? [-30, -5, 5] : room >= 130 ? [-5, 5] : [-5]).map(by => Button(M.size(room < 230 ? 34 : 44, 34).semantics({ contentDescription: word + " " + by + " minutes" }), { onClick: action("nudge", { id: t.id, part, by }), shape: CircleShape, colors: ButtonDefaults.buttonColors({ containerColor: K.key, contentColor: K.ink }), contentPadding: PaddingValues(0) }, say((by > 0 ? "+" : "") + by, 13, FontWeight.SemiBold)))); } });
const detailRows = (t, ctx, room) => {
  const st = stateOf(t), live = t.status === "open", m = measure(t, ctx.now), id = { id: t.id };
  const times = m.breaks + (m.breaks > 1 ? " interruptions" : " interruption"), sums = [st === "running" ? null : "Actif " + spent(m.work), live ? null : "Total " + spent(m.total), room < 130 ? null : times].filter(Boolean).join(", ");
  return [
    live && st !== "running" && line("start", "playFilled", st === "todo" ? "Commencer" : "Reprendre", action("start", id), room),
    live ? line("finish", "check", "Terminer", action("finish", id), room) : line("reopen", "arrowCounterClockwise", "Rouvrir", action("reopen", id), room),
    st === "running" && line("pause", "pauseFilled", room < 130 ? "Pause" : "Mettre en pause", action("pause"), room),
    t.runs.length > 0 && stepper("from", t.runs.length > 1 ? "Reprise" : "Début", t, 0, ctx, room),
    t.runs.length > 0 && st !== "running" && stepper("to", st === "paused" ? "Pause" : "Fin", t, 1, ctx, room),
    line("edit", "edit", "Modifier", action("add", id), room, "@9h15-10h, fin 11h, #label"),
    live && line("cancel", "x", room < 130 ? "Annuler" : "Annuler la tâche", action("cancel", id), room),
    t.runs.length > 0 && sums && { key: "sum", row: r => Row(r, mid(0), say(sums, 13, FontWeight.Normal, K.soft, M, { maxLines: 2 })) },
    ...chipRows(labelNames(ctx.state), room, ctx, name => { const on = t.labels.includes(name); return room < 130 ? slim(on ? "Actif" : "Inactif", name, action("label", { id: t.id, label: name }), on, M.weight(1)) : chip(on ? "check" : iconOf(name), on ? "Actif" : "Inactif", name, action("label", { id: t.id, label: name }), on, M.weight(1)); }),
    t.url && line("url", "arrowOutSquare", room < 130 ? "Lien" : "Ouvrir le lien", openUrl(t.url), room),
  ].filter(Boolean);
};

// THE STACK: the current task on the top plate, one edge under it for each interrupted task (2 shown)
const clockOf = (t, size, color, ctx) => (t && stateOf(t) === "running"
  ? Chronometer({ base: last(t)[0] - (measure(t, ctx.now).work - (ctx.now - last(t)[0])), color, fontSize: size, fontWeight: FontWeight.Bold })
  : say(t ? spent(measure(t, ctx.now).work) : "Rien en cours", size, FontWeight.Bold, color, M, { fontFeatureSettings: "tnum", maxLines: t ? 1 : 2 }));
const linesOf = (name, size, room) => name.split(" ").reduce(([n, used], word) => { const w = word.length * size * 0.575; return w > room ? [99, 0] : used && used + size * 0.3 + w > room ? [n + 1, w] : [n, used + (used ? size * 0.3 : 0) + w]; }, [1, 0])[0]; // 99: a word would break
const TINY = { fontFamily: FontFamily.Condensed, autoSize: TextAutoSize.StepBased({ minFontSize: 10, maxFontSize: 13 }) };
const toggle = (t, fill, ink, m, size) => (stateOf(t) === "running" ? disc("pauseFilled", "Mettre en pause", action("pause"), fill, ink, m, size) : disc("playFilled", (t.runs.length ? "Reprendre, " : "Commencer, ") + nameOf(t), action("start", { id: t.id }), fill, ink, m, size));
const finish = (t, fill, ink, m) => (stateOf(t) === "running" ? disc("check", "Terminer", action("finish", { id: t.id }), fill, ink, m) : null);
const plate = (t, others, ctx, w, h, form) => {
  const st = t ? stateOf(t) : "none", on = st === "running", fill = on ? K.accent : K.key, ink = on ? K.onAccent : K.ink, soft = on ? K.softOnAccent : K.soft;
  const pad = w < 130 || h < 120 ? 10 : 14, small = form === "small", row = form === "line", side = form === "wide" || row, tall = form === "tall", inner = w - 2 * pad, discs = small || tall ? 0 : side && !row ? 46 : 96;
  const long = t && measure(t, ctx.now).work >= TEN_HOURS ? 4.3 : 3.7, size = [34, 28, 20].find(x => (h >= (x > 28 ? 130 : 100)) && (t ? long : 6.6) * x <= inner - (t ? discs : 0)) ?? 20;
  const since = t?.runs.length ? hourOf(last(t)[on ? 0 : 1], ctx) : "", head = !t ? "Tâches" : !since ? WORDS[st] : pick([WORDS[st] + " depuis " + since, (on ? "Depuis " : "Pause ") + since, on ? since : "Pause"], 13, inner - (side ? discs : ctx.state.back && !small ? 26 : 0));
  const undo = !small && !row && ctx.state.back ? IconButton(M.size(20).requiredSize(32), { onClick: action("undo") }, Icon("arrowBendUpLeft", M.size(20), { tint: ink, contentDescription: "Défaire" })) : null;
  const back = on ? K.onAccent : K.accent, front = on ? K.accent : K.onAccent, keys = m => (t && !small ? [toggle(t, back, front, m), finish(t, back, front, m)] : null);
  // The name shows whole wherever it can: smaller type first, then a smaller clock, then (small cells) no head line
  const wide = inner - (side ? discs : 0), room = (c, headed) => h - 2 * pad - (form === "large" ? 44 : c * 1.25) - (tall && t ? 48 : 0) - (headed ? 24 : 0);
  const plans = (small || row ? [true, false] : [true]).flatMap(headed => [size, 20].flatMap(clock => [15, 13].map(font => ({ headed, clock, font, lines: Math.floor(room(clock, headed) / (font * 1.3)) })))).filter(p => p.lines > 0);
  const plan = !t ? { headed: h > 100, clock: size } : plans.find(p => linesOf(nameOf(t), p.font, wide) <= p.lines) ?? plans.filter(p => p.font === 13).reduce((a, b) => (b.lines > a.lines ? b : a), { headed: false, clock: 20, font: 13, lines: plans.length ? 0 : Math.max(1, Math.floor(room(20, false) / 17)) }), { headed, clock } = plan;
  const words = Column(M.weight(1).fillMaxHeight(), headed ? Row(M.fillMaxWidth().height(20), mid(6), say(head, 13, FontWeight.Medium, soft, M.weight(1)), side && h >= 152 ? null : undo) : null,
    t ? say(nameOf(t), plan.font, FontWeight.SemiBold, ink, M.padding({ top: headed ? 4 : 0 }), { maxLines: plan.lines, ...(wide < 96 || linesOf(nameOf(t), 13, wide) > plan.lines ? TINY : {}) }) : null, Spacer(M.weight(1)),
    side || small ? clockOf(t, clock, ink, ctx) : tall ? [clockOf(t, clock, ink, ctx), t && Row(M.fillMaxWidth().height(48), { verticalAlignment: Alignment.Bottom, horizontalArrangement: Arrangement.spacedBy(8) }, keys(M.weight(1)))]
      : Row(M.fillMaxWidth().height(44), mid(8), Box(M.weight(1), clockOf(t, size, ink, ctx)), keys(M)));
  const lane = !side || (!t && !undo) ? null : row ? Row(mid(8), keys(M)) : Column(M.width(40).fillMaxHeight(), { horizontalAlignment: Alignment.CenterHorizontally, verticalArrangement: Arrangement.spacedBy(8, Alignment.Bottom) }, h >= 152 ? undo : null, Spacer(M.weight(1)), keys(M));
  const under = [1, 2].map(i => Box(M.padding({ top: 2 }).size(w - 24 * i, 6).background(others >= i ? K.line : K.box, RoundedCornerShape({ topStart: 0, topEnd: 0, bottomStart: 6, bottomEnd: 6 }))));
  return Column(M.size(w, h + 16), { horizontalAlignment: Alignment.CenterHorizontally }, Row(M.fillMaxWidth().height(h).background(fill, RoundedCornerShape(16)).clickable(t ? action("show", { id: small || row ? 0 : t.id }) : null).padding(pad), mid(6), words, lane), under);
};
const root = child => Surface({ color: K.ground, contentColor: K.ink }, child);

const visible = (t, ctx) => t.status === "open" || dayKey(t.ended, ctx) === dayKey(ctx.now, ctx);
const numbered = (name, ctx) => { const taken = new Set(ctx.state.tasks.filter(t => visible(t, ctx)).map(t => t.title)); let n = 1; while (taken.has(n > 1 ? name + " " + n : name)) n++; return n > 1 ? name + " " + n : name; };
const act = (edit, stay) => (ctx, a) => { change(ctx, tasks => edit(tasks, tasks.find(t => t.id === a?.id), ctx, a)); if (!stay || ctx.state.open[ctx.size] !== 0) ctx.state.open = {}; }; // stay: the list view stays open
widget = {
  initialState: { tasks: [], next: 1, labels: [], open: {}, back: null },
  refreshMinutes: 720,
  timeline(ctx) { // each new day, and the moment when the clock gets one more digit
    const t = ctx.state.tasks.find(x => stateOf(x) === "running"), at = t ? ctx.now + TEN_HOURS - measure(t, ctx.now).work : 0;
    return [...midnights(ctx.now), ...(at > ctx.now ? [{ at, state: {} }] : [])].sort((a, b) => a.at - b.at);
  },
  actions: {
    add(ctx, a) { // a.id: edit that task. a.go: start it. Else (also a shared text) keep it for later
      const s = ctx.state, now = ctx.now, got = read(a.text, now, s, !!a.id), { from, to } = got;
      const title = got.title || (a.id || got.key ? "" : got.labels[0] ? numbered(got.labels[0], ctx) : got.url?.slice(8).split("/")[0] ?? "");
      if (!a.id && !title && !got.key) throw new Error("no title");
      const twin = a.id || from || to ? null : s.tasks.find(t => visible(t, ctx) && (got.key ? t.key === got.key : !t.key && plain(t.title) === plain(title))); // typed again: the same task goes on
      if (!a.id && !twin && isFull(s)) throw new Error("full");
      change(ctx, tasks => {
        if (!a.id && !twin) tasks.push({ id: s.next++, title: "", labels: [], created: now, status: "open", ended: 0, runs: [] });
        const t = a.id || twin ? tasks.find(x => x.id === (a.id ?? twin.id)) : tasks[tasks.length - 1], st = stateOf(t);
        if (title) t.title = title;
        for (const k of ["key", "source", "url"]) if (got[k]) t[k] = got[k];
        t.labels = [...new Set([...t.labels, ...got.labels])];
        if (twin) { if (a.go) begin(tasks, t, now); else if (t.ended) Object.assign(t, { status: "open", ended: 0 }); return; }
        if (st === "todo") { if (to && from) logPast(tasks, t, from, to); else if (to) close(t, "done", to); else if (from || a.go) begin(tasks, t, from ?? now); return; }
        if (from && st === "paused" && from >= last(t)[1]) { if (to) logPast(tasks, t, from, to); else begin(tasks, t, from); return; }
        if (to && st === "running") { if (to <= (from ?? last(t)[0])) throw new Error("ends before it starts"); if (from) setEdge(tasks, t, 0, from, now); close(t, "done", to); return; }
        if (to && to > edgeOf(t, 1)) { setEdge(tasks, t, 1, to, now); if (from) setEdge(tasks, t, 0, from, now); } else { if (from) setEdge(tasks, t, 0, from, now); if (to) setEdge(tasks, t, 1, to, now); }
      });
    },
    quick(ctx, a) { if (isFull(ctx.state)) throw new Error("full"); change(ctx, tasks => { const t = { id: ctx.state.next++, title: numbered(a.label, ctx), labels: [a.label], created: ctx.now, status: "open", ended: 0, runs: [] }; tasks.push(t); begin(tasks, t, ctx.now); }); ctx.state.open = {}; },
    start: act((tasks, t, ctx) => { if (t) begin(tasks, t, ctx.now); }),
    pause: act((tasks, _, ctx) => { const t = tasks.find(x => stateOf(x) === "running"); if (t) last(t)[1] = ctx.now; }),
    finish: act((tasks, t, ctx) => { if (t?.status === "open") close(t, "done", ctx.now); }, true),
    cancel: act((tasks, t, ctx) => { if (t?.status === "open") close(t, "cancelled", ctx.now); }, true),
    reopen: act((tasks, t) => { if (t) Object.assign(t, { status: "open", ended: 0 }); }, true),
    nudge(ctx, a) { change(ctx, tasks => { const t = tasks.find(x => x.id === a.id); if (t) moveEdge(tasks, t, a.part, nudged(t, a.part, a.by, ctx.now)); }); },
    label(ctx, a) { change(ctx, tasks => { const t = tasks.find(x => x.id === a.id); if (t) t.labels = t.labels.includes(a.label) ? t.labels.filter(l => l !== a.label) : [...t.labels, a.label]; }); },
    undo(ctx) { const s = ctx.state, b = s.back; if (b) { s.tasks = s.tasks.filter(t => !b.added.includes(t.id)).map(t => b.was.find(w => w.id === t.id) ?? t); s.back = null; s.open = {}; } },
    show(ctx, a) { ctx.state.open = { ...ctx.state.open, [ctx.size]: a.id }; },
    hide(ctx) { const open = { ...ctx.state.open }; delete open[ctx.size]; ctx.state.open = open; },
  },
  render(ctx) {
    const s = ctx.state, W = ctx.width, H = ctx.height, E = 16, size = ctx.size, small = size === "small", full = isFull(s), room = W - 2 * E;
    const of = k => s.tasks.filter(t => stateOf(t) === k), paused = of("paused").sort((a, b) => last(b)[1] - last(a)[1]), todo = of("todo"), top = of("running")[0] ?? paused[0] ?? todo[0];
    const today = dayKey(ctx.now, ctx), closed = s.tasks.filter(t => t.ended && dayKey(t.ended, ctx) === today).sort((a, b) => b.ended - a.ended);
    const waiting = [...paused, ...todo].filter(t => t !== top), others = paused.filter(t => t !== top).length, go = action("add", { go: true });
    const listRows = room => { const rows = [...waiting.map(t => taskRow(t, ctx, room)), ...(size === "large" ? [] : laterRow(full, room)), ...quickRows(ctx, room)]; return [...rows, ...closed.slice(0, 98 - rows.length).map(t => taskRow(t, ctx, room))]; };
    const plus = (m, d = 40) => disc("add", full ? "Plein" : "Nouvelle tâche", go, K.accent, K.onAccent, m, d, !full), fresh = m => pill(full ? "Plein" : "Commencer", go, K.accent, K.onAccent, m, "add", !full);

    const view = s.open[size], shown = s.tasks.find(t => t.id === view);
    const compact = small || (size === "wide" && (W < 320 || H < 160)); // no room for the list beside the plate: it is a second view
    if (shown || (compact && view === 0)) {
      const rows = shown ? detailRows(shown, ctx, room) : [top && stateOf(top) === "running" && line("finish", "check", "Terminer", action("finish", { id: top.id }), room), top && line("more", "sliders", "Détail", action("show", { id: top.id }), room), s.back && line("undo", "arrowBendUpLeft", "Défaire", action("undo"), room), ...listRows(room)].filter(Boolean);
      const name = nameOf(shown ?? top ?? { title: "Tâches" }), thin = room < 130, tight = room < 190 || linesOf(name, 15, room - 42) > 1;
      if (thin && name !== "Tâches") rows.unshift({ key: "name", row: m => Row(m, mid(0), say(name, 13, FontWeight.SemiBold, K.ink, M, { maxLines: 2, fontFamily: FontFamily.Condensed })) });
      return root(Column(M.fillMaxSize().padding({ horizontal: E, top: 12, bottom: 12 }),
        Row(M.fillMaxWidth().height(36), mid(10), disc("caretLeft", "Retour", action("hide"), K.key, K.ink, M, 32), say(thin ? (shown ? "Tâche" : "Tâches") : name, tight ? 13 : 15, FontWeight.SemiBold, K.ink, M.weight(1), tight && !thin ? { maxLines: 2, ...(linesOf(name, 13, room - 42) > 2 ? TINY : {}) } : {})), Spacer(M.height(4)), list(rows, M.weight(1), H - 64, ctx)));
    }
    if (small) {
      const key = H < 190 ? 36 : 40, gap = H < 190 ? 4 : 8;
      return root(Column(M.fillMaxSize().padding(E), plate(top, others, ctx, room, H - 2 * E - 16 - gap - key, "small"), Spacer(M.weight(1)),
        Row(M.fillMaxWidth(), mid(8), top ? toggle(top, K.key, K.ink, M.weight(1), key) : disc("listBullet", "Commencer sans titre", action("show", { id: 0 }), K.key, K.ink, M.weight(1), key), plus(M.weight(1), key))));
    }
    if (size === "wide") {
      const more = disc("listBullet", "Liste des tâches", action("show", { id: 0 }), K.key, K.ink);
      if (H < 160) return root(Row(M.fillMaxSize().padding({ horizontal: E }), mid(8), Column(M.weight(1).clickable(top ? action("show", { id: 0 }) : null), say(top ? nameOf(top) : "Tâches", 15, FontWeight.SemiBold, K.ink), clockOf(top, 20, K.ink, ctx)),
        top ? [toggle(top, K.key, K.ink, M), W < 330 ? null : finish(top, K.key, K.ink, M)] : more, plus(M)));
      if (compact) return root(Column(M.fillMaxSize().padding(E), plate(top, others, ctx, room, H - 2 * E - 16 - 44, "line"), Spacer(M.weight(1)), Row(M.fillMaxWidth(), mid(8), fresh(M.weight(1)), more)));
      const w = Math.max(172, Math.round((room - 12) * 0.52)), right = room - 12 - w;
      return root(Row(M.fillMaxSize().padding(E), plate(top, others, ctx, w, H - 2 * E - 16, "wide"), Spacer(M.width(12)), Column(M.weight(1).fillMaxHeight(), right < 145 ? plus(M.fillMaxWidth()) : fresh(M.fillMaxWidth()), Spacer(M.height(6)), list(listRows(right), M.weight(1), H - 2 * E - 46, ctx))));
    }
    const tall = size === "tall", high = tall ? (H < 340 ? 128 : 176) : H < 340 ? 100 : H < 480 ? 136 : 152;
    return root(Column(M.fillMaxSize().padding(E), plate(top, others, ctx, room, high, size), Spacer(M.height(4)), list(listRows(room), M.weight(1), H - 2 * E - high - 16 - 8 - 40, ctx), Spacer(M.height(4)),
      tall ? (room < 130 ? plus(M.fillMaxWidth()) : fresh(M.fillMaxWidth())) : Row(M.fillMaxWidth(), mid(8), room < 280 ? plus(M.weight(1)) : fresh(M.weight(1)), pill("Plus tard", action("add", { later: true }), K.key, K.ink, M.weight(room < 280 ? 2 : 1), "add", !full))));
  },
  lockScreen: {
    circular: ctx => { const t = ctx.state.tasks.find(x => stateOf(x) === "running"); return Box(M.fillMaxSize().padding(10).semantics({ contentDescription: t ? "Tâche en cours depuis " + hourOf(last(t)[0], ctx) : "Aucune tâche en cours" }), { contentAlignment: Alignment.Center },
      Column({ horizontalAlignment: Alignment.CenterHorizontally }, Icon(t ? "timer" : "listBullet", M.size(16)), Text(t ? hourOf(last(t)[0], ctx).split(" ").pop() : ctx.state.tasks.some(x => stateOf(x) === "paused") ? "Pause" : "Rien", { fontSize: 13, fontWeight: 700, letterSpacing: 0, maxLines: 1 }))); },
    rectangular: ctx => { const on = ctx.state.tasks.find(x => stateOf(x) === "running"), t = on ?? ctx.state.tasks.filter(x => stateOf(x) === "paused").sort((a, b) => last(b)[1] - last(a)[1])[0];
      return Row(M.fillMaxSize().padding({ start: 20, end: 6 }), { verticalAlignment: Alignment.CenterVertically }, Column(M.weight(1).padding({ vertical: 10 }), say(t && ctx.width >= 150 ? t.key ?? t.title : "Tâche", 12, FontWeight.Normal, Color.White), say(on ? hourOf(last(on)[0], ctx).split(" ").pop() : t ? "Pause" : "Aucune", 14, FontWeight.Bold, Color.White)),
        t ? IconButton({ onClick: on ? action("pause") : action("start", { id: t.id }) }, Icon(on ? "pauseFilled" : "playFilled", { tint: Color.White, contentDescription: on ? "Mettre en pause" : "Reprendre" })) : null); },
  },
};
