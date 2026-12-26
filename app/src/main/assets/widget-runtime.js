// Runs before every widget's code. Turns forgiving component calls into plain JSON nodes for the native renderer.
(() => {
  "use strict";
  const G = globalThis, host = G.__host;
  delete G.__host;
  const env = { months: [], days: [], hour12: false, locale: "en" };
  let def = null;
  const fail = message => { throw new Error(message); };

  // ---------- props ----------
  const ALIAS = {
    fontSize: "size", backgroundColor: "bg", background: "bg", borderRadius: "radius", cornerRadius: "radius", padding: "pad",
    flex: "grow", alignItems: "align", justifyContent: "justify", textAlign: "align", onClick: "onTap", onPress: "onTap", spacing: "gap",
    tint: "color", contentDescription: "label", accessibilityLabel: "label", maxLines: "lines", borderColor: "border", aspectRatio: "ratio",
  };
  const VALUE = { "flex-start": "start", "flex-end": "end", left: "start", right: "end", top: "start", bottom: "end", "space-between": "between", "space-around": "between", "space-evenly": "between", "100%": "fill" };
  const WORDS = new Set(["align", "justify", "width", "height"]);
  function props(raw) {
    const out = {};
    for (let [key, value] of Object.entries(raw)) {
      if (value === undefined || value === null) continue;
      key = ALIAS[key] ?? key;
      if (key === "fontWeight" || (key === "weight" && (typeof value === "string" || value >= 100))) { out.bold = value === "bold" || Number(value) >= 600; continue; }
      if (key === "weight") key = "grow";
      if (key === "onTap") {
        if (typeof value === "function") fail('onTap cannot be a function. Use onTap: tap("actionName", {args}), open("https://...") or input("actionName", "Hint")');
        if (value === false) continue;
        if (typeof value === "string") value = { action: value };
        if (!value.action && !value.open) fail('onTap must be tap("actionName"), open(target) or input("actionName", "Hint")');
        if (value.action && !def?.actions?.[value.action]) fail(`onTap names the action "${value.action}", but actions has no "${value.action}"`);
      }
      if (key === "grow" && value === true) value = 1;
      if (typeof value === "string" && /^-?[\d.]+(px|dp|sp)$/.test(value)) value = parseFloat(value);
      if (WORDS.has(key) && VALUE[value]) value = VALUE[value];
      out[key] = value;
    }
    return out;
  }
  // Components take text, props objects and children in any order.
  function read(args) {
    const p = {}, children = [], words = [];
    const visit = a => {
      if (a === null || a === undefined || a === false || a === true) return;
      if (Array.isArray(a)) a.forEach(visit);
      else if (typeof a === "string" || typeof a === "number") words.push(String(a));
      else if (typeof a === "function") fail("A function was passed where a component or props were expected. Call it first.");
      else if (typeof a.then === "function") fail("render() must not be async. Fetch in load() and read ctx.state in render().");
      else if (a.t) children.push(a);
      else Object.assign(p, props(a));
    };
    args.forEach(visit);
    return { p, children, words };
  }
  const node = (t, p, c = []) => ({ t, p, c });
  const container = t => (...args) => {
    const { p, children, words } = read(args);
    return node(t, p, words.length ? [...children, ...words.map(w => Text(w))] : children);
  };

  // Nobody wants to read -2.123085560189417.
  const tidy = text => text.replace(/-?\d+\.\d{5,}/g, n => fmt.number(n));

  // ---------- building blocks ----------
  const Column = container("column"), Row = container("row"), Box = container("box"), List = container("list");
  const Text = (...args) => { const { p, words } = read(args); return node("text", { ...p, text: tidy(p.text !== undefined ? String(p.text) : words.join("")) }); };
  const Icon = (...args) => { const { p, words } = read(args); return node("icon", { ...p, name: String(p.name ?? words[0] ?? "help").trim().toLowerCase().replace(/[\s-]+/g, "_") }); };
  const Image = (...args) => { const { p, words } = read(args); return node("image", { ...p, src: String(p.src ?? p.url ?? words[0] ?? "") }); };
  const Spacer = (...args) => { const { p, words } = read(args); return node("spacer", words.length ? { size: Number(words[0]), ...p } : p.size || p.width || p.height ? p : { grow: 1, ...p }); };
  const Divider = (...args) => node("divider", read(args).p);
  const value = v => { const n = Number(v); return Number.isFinite(n) ? Math.min(1, Math.max(0, n)) : 0; };
  const Progress = (v, ...args) => node("progress", { ...read(args).p, value: value(v) });
  const Ring = (v, ...args) => { const { p, children, words } = read(args); return node("ring", { ...p, value: value(v) }, [...children, ...words.map(w => Text(w, { bold: true }))]); };
  const Chart = (data, ...args) => {
    if (!Array.isArray(data)) fail("Chart needs an array first: Chart([3, 5, 2], {type: \"bar\"})");
    const { p } = read(args);
    const points = data.map(d => (typeof d === "object" && d ? { value: Number(d.value ?? d.y), label: d.label ?? d.x } : { value: Number(d) })).filter(d => Number.isFinite(d.value)).slice(0, 200);
    return node("chart", { type: "bar", ...p, values: points.map(d => d.value), labels: p.labels ?? (points.some(d => d.label !== undefined) ? points.map(d => String(d.label ?? "")) : undefined) });
  };
  const Clock = (...args) => { const { p, words } = read(args); return node("clock", { style: "hero", ...p, format: p.format ?? words[0] }); };
  const Timer = (at, ...args) => node("timer", { style: "hero", ...read(args).p, at: Number(at) || Date.now() });
  const Canvas = (...args) => {
    const { p } = read(args);
    if (!Array.isArray(p.draw)) fail("Canvas needs {viewBox: [100, 100], draw: [{circle: [50, 50, 20], fill: \"accent\"}]}");
    return node("canvas", { viewBox: [100, 100], ...p });
  };

  // ---------- ready-made parts ----------
  const Button = (...args) => {
    const { p, words } = read(args), { kind = "filled", icon, onTap, label, color, ...rest } = p;
    const ink = kind === "filled" ? "onAccent" : color ?? "accent";
    return node("row", { bg: kind === "filled" ? color ?? "accent" : kind === "soft" ? "box" : undefined, radius: 999, pad: [8, 14], minHeight: 40, gap: 6, justify: "center", align: "center", ...rest, onTap, label: label ?? words.join(" ") },
      [icon && Icon(icon, { size: 18, color: ink }), words.length && Text(words.join(" "), { size: 14, bold: true, color: ink, lines: 1 })].filter(Boolean));
  };
  const IconButton = (...args) => {
    const { p, words } = read(args), { kind = "soft", icon, onTap, label, color, size = 40, ...rest } = p, name = icon ?? words[0];
    const ink = kind === "filled" ? "onAccent" : color ?? "text";
    return node("box", { width: size, height: size, radius: 999, bg: kind === "filled" ? color ?? "accent" : kind === "soft" ? "box" : undefined, align: "center", ...rest, onTap, label: label ?? String(name).replace(/_/g, " ") },
      [Icon(name, { size: Math.round(size * 0.55), color: ink })]);
  };
  const Check = (on, ...args) => {
    const { p } = read(args), { onTap, label, color = "accent", size = 36 } = p;
    return node("box", { width: size, height: size, align: "center", onTap, label: (on ? "Done" : "Not done") + (label ? ", " + label : "") },
      [Icon(on ? "check_circle" : "radio_button_unchecked", { size: 24, color: on ? color : "muted" })]);
  };
  const Switch = (on, ...args) => {
    const { p } = read(args), { onTap, label, color = "accent" } = p;
    return node("box", { width: 52, height: 40, align: "center", onTap, label: (label ? label + ", " : "") + (on ? "on" : "off") },
      [node("box", { width: 48, height: 28, radius: 999, bg: on ? color : "track", pad: 4, align: on ? "centerEnd" : "centerStart" }, [node("box", { width: 20, height: 20, radius: 999, bg: on ? "onAccent" : "muted" })])]);
  };
  const Header = (...args) => {
    const { p, children, words } = read(args), { icon, right, color = "accent", ...rest } = p;
    return node("row", { gap: 8, align: "center", width: "fill", ...rest },
      [icon && Icon(icon, { size: 18, color }), Text(words.join(" "), { style: "label", grow: 1, lines: 1 }), right, ...children].filter(Boolean));
  };
  const Stat = (v, label, ...args) => {
    const { p } = read(args), { icon, color, ...rest } = p;
    return node("column", { gap: 2, ...rest }, [icon && Icon(icon, { size: 18, color: color ?? "accent" }), Text(String(v), { style: "title", color, lines: 1, fit: true }), Text(String(label ?? ""), { style: "caption", lines: 1 })].filter(Boolean));
  };
  const ListItem = (...args) => {
    const { p, children, words } = read(args), { title = words[0], subtitle = words[1], icon, image, left, right, color, done, onTap, ...rest } = p;
    return node("row", { gap: 10, align: "center", width: "fill", minHeight: 44, pad: [4, 0], ...rest, onTap, label: rest.label ?? String(title ?? "") },
      [left, image && Image(image, { width: 36, height: 36, radius: 10 }), icon && Icon(icon, { size: 22, color: color ?? "accent" }),
        node("column", { grow: 1, gap: 1 }, [Text(String(title ?? ""), { size: 15, lines: subtitle ? 1 : 2, color: done ? "muted" : "text", strike: !!done }), subtitle ? Text(String(subtitle), { style: "caption", lines: 1 }) : null].filter(Boolean)),
        typeof right === "string" || typeof right === "number" ? Text(String(right), { size: 14, bold: true, lines: 1 }) : right, ...children].filter(Boolean));
  };
  const Empty = (icon, text, ...args) => node("column", { grow: 1, align: "center", justify: "center", gap: 6, ...read(args).p }, [Icon(icon, { size: 32, color: "accent" }), Text(String(text ?? ""), { style: "body", align: "center", color: "muted" })]);

  // ---------- taps ----------
  const tap = (action, args) => ({ action: String(action), args: args ?? {} });
  const input = (action, hint, args) => ({ action: String(action), args: args ?? {}, input: String(hint ?? "Type here") });
  const open = target => (target ? { open: typeof target === "string" ? { url: target } : target } : false);

  // ---------- data ----------
  let drawing = false;
  // A failed call nobody awaited must not stop the widget, so every promise handed out counts as handled.
  const outside = work => (...args) => {
    if (drawing) fail("render() cannot fetch or use the device. Do it in load() or an action and keep the result in ctx.state");
    const promise = work(...args);
    promise.catch(() => {});
    return promise;
  };
  const call = outside(async (name, args) => {
    const reply = JSON.parse(await host(name, JSON.stringify(args ?? {})));
    if (reply.error !== undefined) fail(reply.error);
    return reply.value;
  });
  const query = o => typeof o === "object" && o ? o : {};
  const device = {
    status: () => call("status"), location: () => call("location"), media: () => call("media"), notifications: () => call("notifications"), apps: () => call("apps"),
    calendar: o => call("calendar", typeof o === "number" ? { days: o } : query(o)), contacts: o => call("contacts", typeof o === "string" ? { query: o } : query(o)),
    screenTime: () => call("screenTime"), sensor: type => call("sensor", { type }), query: (uri, o) => call("query", { ...query(o), uri }),
    insert: (uri, values) => call("insert", { uri, values }), mediaKey: key => call("mediaKey", { key }), torch: on => call("torch", { on: !!on }), volume: percent => call("volume", { percent }),
    vibrate: ms => call("vibrate", { ms: ms ?? 40 }), copy: text => call("copy", { text: String(text) }), toast: text => call("toast", { text: String(text) }),
    notify: (title, text) => call("notify", { title: String(title), text: String(text ?? "") }), sms: (number, text) => call("sms", { number: String(number), text: String(text) }), call: number => call("call", { number: String(number) }),
  };
  G.fetch = outside(async (url, options = {}) => {
    let { method = "GET", headers = {}, body } = options;
    if (body !== undefined && body !== null && typeof body !== "string") { body = JSON.stringify(body); headers = { "Content-Type": "application/json", ...headers }; }
    const r = await call("fetch", { url: String(url), method: String(method).toUpperCase(), headers, body: body ?? undefined });
    return {
      ok: r.status >= 200 && r.status < 300, status: r.status, headers: { get: name => r.headers[String(name).toLowerCase()] ?? null }, text: async () => r.body,
      json: async () => { try { return JSON.parse(r.body); } catch { fail(`${url} did not return JSON (HTTP ${r.status}). It starts with: ${r.body.slice(0, 80)}`); } },
    };
  });
  const ai = (prompt, o) => call("ai", { prompt: String(prompt), system: query(o).system });
  G.setTimeout = (fn, ms) => { call("sleep", { ms: Number(ms) || 0 }).then(fn); return 0; };

  // ---------- formatting (QuickJS has no Intl) ----------
  const two = n => String(n).padStart(2, "0");
  const group = s => s.replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  const fmt = {
    date(when, pattern = "EEE, MMM d") {
      const d = when instanceof Date ? when : new Date(when);
      if (isNaN(d)) return "";
      const h = d.getHours(), month = env.months[d.getMonth()] ?? "", day = env.days[d.getDay()] ?? "";
      const part = {
        yyyy: d.getFullYear(), yy: two(d.getFullYear() % 100), MMMM: month, MMM: month.slice(0, 3), MM: two(d.getMonth() + 1), M: d.getMonth() + 1, EEEE: day, EEE: day.slice(0, 3), E: day.slice(0, 3),
        dd: two(d.getDate()), d: d.getDate(), HH: two(h), H: h, hh: two(h % 12 || 12), h: h % 12 || 12, mm: two(d.getMinutes()), ss: two(d.getSeconds()), a: h < 12 ? "AM" : "PM",
      };
      return pattern.replace(/yyyy|yy|MMMM|MMM|MM|M|EEEE|EEE|E|dd|d|HH|H|hh|h|mm|ss|a/g, k => part[k]);
    },
    time: when => fmt.date(when, env.hour12 ? "h:mm a" : "HH:mm"),
    number(n, digits) {
      n = Number(n);
      if (!Number.isFinite(n)) return "–";
      const [whole, rest] = Math.abs(n).toFixed(digits ?? (Number.isInteger(n) ? 0 : Math.abs(n) < 1 ? 4 : 2)).split(".");
      return (n < 0 ? "-" : "") + group(whole) + (rest ? "." + (digits === undefined ? rest.replace(/0+$/, "") || "0" : rest) : "");
    },
    signed: (n, digits) => (Number(n) > 0 ? "+" : "") + fmt.number(n, digits),
    compact: n => { const a = Math.abs(n); return a >= 1e9 ? fmt.number(n / 1e9, 1) + "B" : a >= 1e6 ? fmt.number(n / 1e6, 1) + "M" : a >= 1e4 ? fmt.number(n / 1e3, 1) + "K" : fmt.number(n); },
    duration(ms) { const m = Math.max(0, Math.round(ms / 60000)), d = Math.floor(m / 1440), h = Math.floor((m % 1440) / 60); return d ? `${d}d ${h}h` : h ? `${h}h ${m % 60}m` : `${m}m`; },
    ago(when) { const ms = Date.now() - new Date(when); return ms < 60000 ? "now" : fmt.duration(ms).split(" ")[0] + " ago"; },
    until(when) { return fmt.duration(new Date(when) - Date.now()); },
  };
  const dayKey = when => { const d = when === undefined ? new Date() : new Date(when); return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`; };
  // days: {"2026-01-31": 1}. An unfinished today does not break the run.
  const streak = days => { let n = 0; for (let i = days?.[dayKey()] ? 0 : 1; days?.[dayKey(Date.now() - i * 86400000)]; i++) n++; return n; };
  Date.prototype.toLocaleDateString = function () { return fmt.date(this); };
  Date.prototype.toLocaleTimeString = function () { return fmt.time(this); };
  Date.prototype.toLocaleString = function () { return fmt.date(this) + ", " + fmt.time(this); };
  Number.prototype.toLocaleString = function (_, o) { return fmt.number(this, o?.maximumFractionDigits); };

  // ---------- definition ----------
  const widget = d => {
    if (!d || typeof d.render !== "function") fail("widget({...}) needs a render(ctx) function");
    if (def) fail("Call widget({...}) once");
    def = { state: {}, actions: {}, access: [], ...d };
    for (const [name, fn] of Object.entries(def.actions)) if (typeof fn !== "function") fail(`actions.${name} must be a function (ctx, args) => {...}`);
  };

  // V1 designs from older app versions: absolute shapes plus an optional clock or media strip.
  const legacy = spec => {
    const fill = l => (l.gradient ? { fill: [l.gradient.startColor, l.gradient.endColor], dir: l.gradient.direction } : { fill: l.color });
    const draw = [{ rect: [0, 0, spec.width, spec.height], fill: spec.background }, ...(spec.layers ?? []).map(l => l.type === "text" ? { text: l.text, x: l.x, y: l.y + l.fontSize * 0.95, size: l.fontSize, fill: l.color, max: l.width }
      : { [l.type === "oval" ? "oval" : "rect"]: [l.x, l.y, l.width, l.height], radius: l.radius, ...fill(l) })];
    const art = Canvas({ viewBox: [spec.width, spec.height], draw, width: "fill", height: "fill" });
    const label = (spec.layers ?? []).filter(l => l.type === "text").map(l => l.text).join(" ") || "My widget";
    const media = spec.feature === "media", key = (name, icon, text) => IconButton(icon, { label: text, onTap: tap("key", { name }) });
    widget({
      name: label, theme: { bg: spec.background }, access: media ? ["media"] : [], state: { track: null },
      async load(ctx) { if (media) ctx.state.track = await device.media(); },
      actions: { key: (ctx, a) => device.mediaKey(a.name) },
      render: ctx => Box({ pad: 0, label }, art, !spec.feature ? null : Column({ pad: [8, 12] }, Spacer(), spec.feature === "clock" ? Clock({ grow: 1, align: "center" })
        : Row({ grow: 1, gap: 6 }, Text(ctx.state.track?.title ?? "No track", { grow: 1, bold: true }), key("previous", "skip_previous", "Previous track"), key("toggle", "play_arrow", "Play or pause"), key("next", "skip_next", "Next track")))),
    });
  };

  // ---------- entry point for the app ----------
  const plain = (v, what) => { const s = JSON.stringify(v); if (s === undefined) fail(`${what} must be plain JSON data`); return JSON.parse(s); };
  const describe = e => {
    const message = e instanceof Error ? e.message : String(e), line = /widget\.js:(\d+)/.exec(e?.stack ?? "")?.[1];
    const hint = /'?Intl'? is not defined/.test(message) ? ". There is no Intl here: use fmt.date, fmt.time or fmt.number" : /'?(document|window|localStorage|require)'? is not defined/.test(message) ? ". This is not a browser or Node: keep data in ctx.state" : "";
    return message + hint + (line ? ` (line ${line})` : "");
  };
  Object.defineProperty(G, "__run", { value: async request => {
    try {
      const r = JSON.parse(request);
      Object.assign(env, r.env);
      if (!def) fail("The code never calls widget({...})");
      const start = plain(def.state, "state");
      let state = { ...start, ...(r.state ?? {}) }, error = null, done = false;
      const context = extra => ({ state, now: Date.now(), dark: r.env.dark, locale: r.env.locale, timeZone: r.env.timeZone, hour12: r.env.hour12, error, ...extra });
      if (r.step) {
        const before = plain(state, "ctx.state"), ctx = context();
        ctx.reload = async () => { await def.load?.(ctx); };
        try {
          if (r.step.action === undefined) await def.load?.(ctx);
          else {
            const fn = def.actions[r.step.action];
            if (!fn) fail(`actions has no "${r.step.action}"`);
            await fn(ctx, r.step.args ?? {});
          }
          state = plain(ctx.state, "ctx.state");
          done = true;
        } catch (e) { state = before; error = describe(e); }
      }
      await host("phase", JSON.stringify({ name: "render" }));
      drawing = true;
      const trees = r.sizes.map(s => {
        const [width, height] = s, size = height < 120 ? "strip" : width < 250 ? "small" : height < 280 ? "wide" : "large";
        const tree = def.render(context({ width, height, size }));
        if (!tree || !tree.t) fail(`render(ctx) must return one component, such as Column(...), at size "${size}"`);
        let shown = tree;
        if (error && !/\.error\b/.test(def.render.toString())) {
          const words = r.step.action !== undefined && error.length < 45 ? error.replace(/ \(line \d+\)$/, "") : "Couldn’t update";
          tree.p.pad ??= size === "strip" ? [8, 16] : 16;
          shown = node("box", { pad: 0, bg: tree.p.bg }, [tree, node("box", { pad: 10, place: "bottomEnd" }, [Text(words, { size: 11, pad: [3, 8], radius: 8, bg: "box", color: "muted", lines: 1 })])]);
        }
        return plain(shown, "render(ctx)");
      });
      return JSON.stringify({ name: String(def.name ?? "My widget"), theme: def.theme ?? "auto", access: [].concat(def.access ?? []).map(String), refreshMinutes: Number(def.refreshMinutes) || 0, hasLoad: !!def.load, actions: Object.keys(def.actions), state, trees, error, done });
    } catch (e) { return JSON.stringify({ fatal: describe(e) }); }
  } });
  Object.assign(G, { widget, legacy, Column, Row, Box, List, Text, Icon, Image, Spacer, Divider, Progress, Ring, Chart, Clock, Timer, Canvas, Button, IconButton, Check, Switch, Header, Stat, ListItem, Empty, tap, input, open, device, ai, fmt, dayKey, streak });
})();
