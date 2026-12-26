widget({
  name: "Clock",
  theme: "ink",
  render(ctx) {
    const alarm = open({ action: "android.intent.action.SHOW_ALARMS" });
    if (ctx.size === "strip") return Row({ gap: 12, onTap: alarm }, Clock({ grow: 1 }), Text(fmt.date(ctx.now, "EEE, MMM d"), { color: "accent", bold: true }));
    return Column({ justify: "center", gap: 4, onTap: alarm },
      Text(fmt.date(ctx.now, "EEEE"), { color: "accent", bold: true, size: 17 }),
      Clock({ size: ctx.size === "small" ? 44 : 72 }),
      Text(fmt.date(ctx.now, "MMMM d"), { color: "muted", size: 17 }));
  },
});
