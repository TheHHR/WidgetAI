const LOOK = code => code === 0 ? ["wb_sunny", "Clear"] : code <= 2 ? ["wb_cloudy", "Partly cloudy"] : code === 3 ? ["cloud", "Cloudy"] : code <= 48 ? ["cloud", "Fog"]
  : code <= 67 ? ["water_drop", "Rain"] : code <= 77 ? ["ac_unit", "Snow"] : code <= 82 ? ["water_drop", "Showers"] : code <= 86 ? ["ac_unit", "Snow showers"] : ["thunderstorm", "Thunderstorm"];
widget({
  name: "Weather",
  theme: "ocean",
  access: ["location"],
  refreshMinutes: 30,
  state: { data: null },
  async load(ctx) {
    const { latitude, longitude } = await device.location();
    const r = await fetch(`https://api.open-meteo.com/v1/forecast?latitude=${latitude.toFixed(2)}&longitude=${longitude.toFixed(2)}&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=5`);
    if (!r.ok) throw new Error("Weather service answered " + r.status);
    const j = await r.json();
    ctx.state.data = {
      temp: Math.round(j.current.temperature_2m), code: j.current.weather_code,
      days: j.daily.time.map((day, i) => ({ day, code: j.daily.weather_code[i], high: Math.round(j.daily.temperature_2m_max[i]), low: Math.round(j.daily.temperature_2m_min[i]) })),
    };
  },
  actions: { refresh: ctx => ctx.reload() },
  render(ctx) {
    const d = ctx.state.data;
    if (!d) return Empty(ctx.error ? "location_off" : "wb_sunny", ctx.error ? "Weather needs your location" : "Getting the weather", { onTap: tap("refresh") });
    const [icon, words] = LOOK(d.code), today = d.days[0];
    if (ctx.size === "strip") return Row({ gap: 12, onTap: tap("refresh") }, Icon(icon, { size: 36 }), Text(`${d.temp}°`, { style: "title" }), Text(words, { grow: 1 }), Text(`${today.high}° / ${today.low}°`, { color: "muted", size: 14 }));
    const now = Column({ gap: 2, grow: 1, justify: "center" }, Row({ gap: 10 }, Text(`${d.temp}°`, { style: "hero" }), Icon(icon, { size: 40 })), Text(words, { lines: 1 }), Text(`High ${today.high}°, low ${today.low}°`, { style: "caption" }));
    const days = d.days.slice(1).map(x => ({ ...x, name: fmt.date(x.day + "T12:00", "EEE"), icon: LOOK(x.code)[0] }));
    if (ctx.size === "small") return Column({ onTap: tap("refresh") }, now);
    if (ctx.size === "wide") return Column({ gap: 8, onTap: tap("refresh") }, now, Row({ justify: "between" }, days.map(x => Row({ gap: 6 }, Icon(x.icon, { size: 20 }), Column(Text(x.name, { style: "caption" }), Text(`${x.high}°`, { size: 14, bold: true }))))));
    return Column({ gap: 12, onTap: tap("refresh") }, now, Column({ bg: "box", radius: 16, pad: [8, 12], gap: 8 }, days.map(x => Row({ gap: 12 }, Text(x.name, { grow: 1 }), Icon(x.icon, { size: 20 }), Text(`${x.high}° / ${x.low}°`, { bold: true, size: 14 })))));
  },
});
