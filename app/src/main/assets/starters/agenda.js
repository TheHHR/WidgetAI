widget({
  name: "Agenda",
  theme: "auto",
  access: ["calendar"],
  refreshMinutes: 15,
  state: { events: null },
  async load(ctx) { ctx.state.events = await device.calendar({ days: 7 }); },
  actions: { refresh: ctx => ctx.reload() },
  render(ctx) {
    const events = ctx.state.events?.filter(e => e.end > ctx.now);
    const calendar = open({ url: "content://com.android.calendar/time/" + ctx.now });
    if (!events) return Empty("event", ctx.error ? "Calendar access is off" : "Reading your calendar", { onTap: tap("refresh") });
    if (!events.length) return Empty("event_available", "Nothing in the next 7 days", { onTap: calendar });
    const when = e => (dayKey(e.start) === dayKey() ? "" : fmt.date(e.start, "EEE") + " ") + (e.allDay ? "All day" : fmt.time(e.start));
    const link = e => open({ url: "content://com.android.calendar/events/" + e.id });
    const next = events[0];
    if (ctx.size === "strip" || ctx.size === "small") return Column({ gap: 4, justify: "center", onTap: link(next) },
      ctx.size === "small" && Icon("event", { size: 24 }), Text(when(next), { color: "accent", bold: true, size: 14 }), Text(next.title, { size: ctx.size === "strip" ? 17 : 20, bold: true, lines: ctx.size === "strip" ? 1 : 3 }),
      ctx.size === "small" && next.location ? Text(next.location, { style: "caption", lines: 1 }) : null);
    return Column({ gap: 8 },
      Header(fmt.date(ctx.now, "EEEE, MMM d"), { icon: "event" }, IconButton("open_in_new", { label: "Open calendar", kind: "plain", onTap: calendar })),
      List(events.map(e => ListItem({ title: e.title, subtitle: [when(e), e.location].filter(Boolean).join(" · "), left: Box({ width: 4, height: 32, radius: 2, bg: e.color || "accent" }), onTap: link(e) }))));
  },
});
