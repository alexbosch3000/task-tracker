// Plays real sequences of taps and typed texts against the actions of widget.js, with a fixed clock.
import fs from "node:fs";
import assert from "node:assert/strict";
process.env.TZ = "Europe/Paris";
const stub = () => new Proxy(function () {}, { get: (_, k) => (k === Symbol.toPrimitive ? () => "" : k === Symbol.iterator ? undefined : stub()), apply: () => stub(), construct: () => stub() });
const names = ["Modifier", "ColorProvider", "FontFamily", "TextAutoSize", "Alignment", "Arrangement", "TextOverflow", "FontWeight"];
const disk = new Map();
const storage = { get: (k, f) => (disk.has(k) ? JSON.parse(disk.get(k)) : f), set: (k, v) => { const s = JSON.stringify(v); if (Buffer.byteLength(s) > 65536) throw new Error("storage over 64 KB"); disk.set(k, s); } };
const code = fs.readFileSync(process.argv[2], "utf8");
const load = () => new Function(...names, "storage", "let widget;" + code + ";return { widget, measure, stateOf, hourOf };")(...names.map(stub), storage);
const { widget, measure, stateOf } = load();
const at = (h, m = 0, day = 30, month = 12) => new Date(2026, month - 1, day, h, m).getTime();
let state, now;
const fresh = () => { state = structuredClone(widget.initialState); disk.clear(); };
const run = (name, args = {}, size = "large") => { const s = structuredClone(state); widget.actions[name]({ state: s, now, size, timeZone: "Europe/Paris", locale: "fr-FR" }, args); state = JSON.parse(JSON.stringify(s)); };
const task = title => state.tasks.find(t => t.title === title || t.key === title);
const min = ms => Math.round(ms / 60000);
const is = (title, st, work, breaks) => { const t = task(title), m = measure(t, now); assert.equal(stateOf(t), st, title + " state"); if (work !== undefined) assert.equal(min(m.work), work, title + " work"); if (breaks !== undefined) assert.equal(m.breaks, breaks, title + " breaks"); };
const test = (name, fn) => { fresh(); fn(); console.log("ok  " + name); };

test("scenario of the request: an urgent task interrupts the first", () => {
  now = at(9); run("add", { text: "ABC-123 Préparer la démo #pilotage", go: true }); is("ABC-123", "running", 0, 0);
  assert.equal(task("ABC-123").source, "jira"); assert.deepEqual(task("ABC-123").labels, ["Pilotage"]); assert.equal(task("ABC-123").title, "Préparer la démo");
  now = at(9, 40); run("add", { text: "Incident prod", go: true }); is("ABC-123", "paused", 40, 1); is("Incident prod", "running", 0, 0);
  assert.equal(task("ABC-123").runs[0][1], at(9, 40)); assert.equal(task("ABC-123").runs[0][2], task("Incident prod").id);
  now = at(10, 10); run("finish", { id: task("Incident prod").id }); is("Incident prod", "done", 30, 0); is("ABC-123", "paused", 40, 1);
  run("start", { id: task("ABC-123").id }); now = at(10, 30); run("finish", { id: task("ABC-123").id });
  is("ABC-123", "done", 60, 1); assert.equal(min(measure(task("ABC-123"), now).total), 90);
});
test("creation without a start, then a start by button", () => {
  now = at(9); run("add", { text: "Relire la spec", later: true }); is("Relire la spec", "todo", 0, 0);
  now = at(9, 5); run("start", { id: 1 }); is("Relire la spec", "running", 0, 0);
});
test("start typed in the past moves the interruption too", () => {
  now = at(9); run("add", { text: "A", go: true }); now = at(10); run("add", { text: "B @9h45", go: true });
  is("A", "paused", 45, 1); is("B", "running", 15, 0);
  run("nudge", { id: 2, part: 0, by: -5 }); is("A", "paused", 40); is("B", "running", 20);
  run("add", { id: 2, text: "@-10" }); is("A", "paused", 50); is("B", "running", 10);
});
test("a past range splits the running task", () => {
  now = at(9); run("add", { text: "A", go: true }); now = at(12); run("add", { text: "Daily #cérémonie @10h-10h30", go: true });
  is("A", "running", 150, 1); is("Daily", "done", 30, 0); assert.deepEqual(task("Daily").labels, ["Cérémonie"]);
});
test("dates: yesterday, day and month, wrong and future times", () => {
  now = at(9); run("add", { text: "Veille @hier 14h-15h30", go: true }); is("Veille", "done", 90); assert.equal(task("Veille").runs[0][0], at(14, 0, 29));
  run("add", { text: "Atelier @28/12 9h15-10h", go: true }); is("Atelier", "done", 45); assert.equal(task("Atelier").runs[0][0], at(9, 15, 28));
  for (const text of ["X @14h", "X @25h", "X @10h-9h", "#pilotage #re", "   ", "X @45/12 9h"]) { const before = JSON.stringify(state); assert.throws(() => run("add", { text, go: true }), undefined, text); assert.equal(JSON.stringify(state), before); }
});
test("end typed by hand, from a running, a paused and a finished task", () => {
  now = at(9); run("add", { text: "A", go: true }); now = at(12);
  run("add", { id: 1, text: "fin 11h30" }); is("A", "done", 150); run("add", { id: 1, text: "9h15-10h" }); is("A", "done", 45);
  run("nudge", { id: 1, part: 1, by: 5 }); is("A", "done", 50); assert.equal(task("A").ended, at(10, 5));
  run("reopen", { id: 1 }); is("A", "paused", 50, 1);
});
test("undo restores the exact state, slips of the finger are no interruptions", () => {
  now = at(9); run("add", { text: "A", go: true }); now = at(9, 30); run("add", { text: "B", go: true });
  run("undo"); is("A", "running", 30, 0); assert.equal(state.tasks.length, 1);
  run("pause"); now += 5000; run("start", { id: 1 }); is("A", "running", 30, 0);
});
test("the same key or title goes on, labels, quick start, cancel, custom label", () => {
  now = at(9); run("add", { text: "ABC-7", go: true }); now = at(10); run("pause"); now = at(11); run("add", { text: "abc", later: true }); run("add", { text: "ABC-7", go: true });
  assert.equal(state.tasks.length, 2); is("ABC-7", "running", 60, 1);
  run("quick", { label: "Réunion" }); now += 60000; run("quick", { label: "Réunion" }); is("Réunion", "paused"); is("Réunion 2", "running");
  run("cancel", { id: task("Réunion 2").id }); is("Réunion 2", "cancelled");
  run("add", { text: "Budget #finops", later: true }); assert.deepEqual(state.labels, ["Finops"]); run("label", { id: task("Budget").id, label: "Réunion" }); assert.deepEqual(task("Budget").labels, ["Finops", "Réunion"]);
  run("add", { text: "https://acme.atlassian.net/browse/XY-9" }); assert.equal(task("XY-9").source, "jira"); is("XY-9", "todo");
  run("add", { text: "1234", later: true }); assert.equal(task("1234").title, "1234");
});
test("3 years of 12 tasks a day stay within the limits, and no closed task is lost to the totals", () => {
  let made = 0;
  for (let d = 0; d < 780; d++) for (let i = 0; i < 12; i++) { now = at(8, 0, 1, 1) + d * 86400000 + i * 40 * 60000; run("add", { text: "Tâche numéro " + d + "-" + i + " #" + ["reunion", "pilotage", "realisation", "communication"][i % 4], go: true }); made++; now += 30 * 60000; run("finish", { id: state.tasks[state.tasks.length - 1].id }); }
  const sums = Object.values(JSON.parse(disk.get("stats-v1"))), done = sums.reduce((n, d) => n + d["*"][0], 0), work = sums.reduce((n, d) => n + d["*"][4], 0);
  assert.equal(done + state.tasks.length, made); assert.equal(work, done * 30);
  console.log("    kept in detail: " + state.tasks.length + " tasks, state " + Buffer.byteLength(JSON.stringify(state)) + " bytes, totals " + Buffer.byteLength(disk.get("stats-v1")) + " bytes, " + sums.length + " periods");
});
