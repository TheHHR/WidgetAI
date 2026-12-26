widget({
  name: "Now playing",
  theme: "berry",
  access: ["media"],
  state: { track: null },
  async load(ctx) { ctx.state.track = await device.media(); },
  actions: { key: (ctx, { name }) => device.mediaKey(name) },
  render(ctx) {
    const t = ctx.state.track;
    const key = (name, icon, label, kind) => IconButton(icon, { label, kind: kind ?? "plain", onTap: tap("key", { name }) });
    const toggle = key("toggle", t?.playing ? "pause" : "play_arrow", "Play or pause", "filled");
    const cover = (size) => t?.art ? Image(t.art, { width: size, height: size, radius: 12 }) : Box({ width: size, height: size, radius: 12, bg: "box", align: "center" }, Icon("music_note", { size: size / 2 }));
    const words = Column({ grow: 1, gap: 2, onTap: t?.app ? open({ app: t.app }) : false }, Text(t?.title ?? "Nothing playing", { bold: true, size: 17, lines: 1 }), Text(t?.artist ?? "Start your music app", { style: "caption", lines: 1 }));
    if (ctx.size === "strip") return Row({ gap: 12 }, cover(52), words, toggle);
    if (ctx.size === "small") return Column({ gap: 8 }, cover(48), Column({ grow: 1, justify: "center" }, words), Row({ justify: "between" }, toggle, key("next", "skip_next", "Next track")));
    return Column({ gap: 12, justify: "center" }, ctx.size === "large" ? Box({ grow: 1, align: "center" }, cover(Math.min(ctx.width - 80, ctx.height - 190))) : null,
      Row({ gap: 12 }, ctx.size === "wide" && cover(72), words),
      Row({ justify: "center", gap: 16 }, key("previous", "skip_previous", "Previous track"), toggle, key("next", "skip_next", "Next track")));
  },
});
