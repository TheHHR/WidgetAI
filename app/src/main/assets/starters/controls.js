widget({
  name: "Controls",
  theme: "auto",
  refreshMinutes: 15,
  state: { on: false, s: null },
  async load(ctx) { ctx.state.s = await device.status(); ctx.state.on = ctx.state.s.torch; },
  actions: {
    async torch(ctx) { await device.torch(!ctx.state.on); ctx.state.on = !ctx.state.on; },
    async volume(ctx, { by }) { ctx.state.s.volume = Math.min(100, Math.max(0, ctx.state.s.volume + by)); await device.volume(ctx.state.s.volume); },
  },
  render(ctx) {
    const { on, s } = ctx.state;
    if (!s) return Empty("tune", "Loading");
    const torch = Row({ gap: 8, bg: on ? "accent" : "box", radius: 16, pad: 12, grow: 1, height: 48, onTap: tap("torch"), label: "Flashlight, " + (on ? "on" : "off") },
      Icon("flashlight_on", { size: 20, color: on ? "onAccent" : "text" }), Text(on ? "On" : "Off", { bold: true, size: 14, color: on ? "onAccent" : "text" }));
    const wifi = Row({ gap: 8, bg: "box", radius: 16, pad: 12, grow: 1, height: 48, onTap: open({ action: "android.settings.WIFI_SETTINGS" }), label: "Open Wi-Fi settings" }, Icon("wifi", { size: 20 }), Text("Wi-Fi", { bold: true, size: 14, lines: 1 }));
    const volume = Row({ gap: 8 }, IconButton("remove", { label: "Volume down", onTap: tap("volume", { by: -10 }) }), Progress(s.volume / 100, { grow: 1 }), IconButton("add", { label: "Volume up", onTap: tap("volume", { by: 10 }) }));
    if (ctx.size === "strip") return Row({ gap: 8 }, torch, wifi);
    if (ctx.size === "small") return Column({ gap: 8, justify: "center" }, Text(`${s.battery}%`, { style: "title" }), Row(torch), volume);
    return Column({ gap: 10, justify: "center" },
      Header("Phone", { icon: "smartphone" }, Text(`${s.battery}%`, { bold: true }), Icon(s.charging ? "battery_charging_full" : "battery_full", { size: 18 })),
      Row({ gap: 8 }, torch, wifi), volume,
      ctx.size === "large" && Column({ grow: 1, bg: "box", radius: 16, pad: 12, gap: 6, justify: "center" }, Text(`${fmt.number(s.storageFree / 1e9, 0)} GB free`, { bold: true }), Progress(1 - s.storageFree / s.storageTotal), Text("Storage", { style: "caption" })));
  },
});
