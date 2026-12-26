const GOAL = 8;
widget({
  name: "Water",
  theme: "ocean",
  state: { day: "", count: 0, history: {} },
  actions: {
    add(ctx) { change(ctx.state, 1); },
    undo(ctx) { change(ctx.state, -1); },
  },
  render(ctx) {
    const s = ctx.state, count = s.day === dayKey() ? s.count : 0;
    const add = Button(ctx.size === "small" ? "Glass" : "Add a glass", { icon: "add", onTap: tap("add"), grow: 1 });
    const undo = count > 0 && IconButton("undo", { label: "Remove one glass", onTap: tap("undo") });
    if (ctx.size === "strip") return Row({ gap: 12 }, Icon("water_drop", { size: 28 }), Text(`${count} of ${GOAL} glasses`, { bold: true, grow: 1 }), undo, IconButton("add", { kind: "filled", label: "Add a glass", onTap: tap("add") }));
    const days = [6, 5, 4, 3, 2, 1, 0].map(n => { const at = ctx.now - n * 86400000; return { label: fmt.date(at, "EEE").slice(0, 1), value: s.history[dayKey(at)] ?? 0 }; });
    return Column({ gap: 8 },
      Header("Water", { icon: "water_drop" }),
      Row({ gap: 16, grow: 1 },
        Column({ gap: 0, grow: 1, justify: "center" }, Text(count, { style: "hero" }), Text(count >= GOAL ? "Goal reached" : `of ${GOAL} glasses`, { style: "caption" })),
        ctx.size === "wide" && Chart(days, { grow: 1, height: "fill", highlight: 6 })),
      ctx.size === "large" && Chart(days, { grow: 1, highlight: 6 }),
      Progress(count / GOAL),
      Row({ gap: 8 }, add, undo));
  },
});
function change(state, by) {
  const today = dayKey();
  if (state.day !== today) { state.day = today; state.count = 0; }
  state.count = Math.max(0, state.count + by);
  state.history[today] = state.count;
  for (const day of Object.keys(state.history).sort().slice(0, -7)) delete state.history[day];
}
