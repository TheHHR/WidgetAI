widget({
  name: "Tasks",
  theme: "paper",
  state: { items: [{ id: 1, title: "Tick me when done", done: false }], next: 2 },
  actions: {
    add(ctx, { text }) { ctx.state.items.unshift({ id: ctx.state.next++, title: text, done: false }); },
    toggle(ctx, { id }) { const item = ctx.state.items.find(i => i.id === id); if (item) item.done = !item.done; },
    clear(ctx) { ctx.state.items = ctx.state.items.filter(i => !i.done); },
  },
  render(ctx) {
    const { items } = ctx.state, left = items.filter(i => !i.done).length;
    const add = IconButton("add", { kind: "filled", label: "Add a task", onTap: input("add", "Add a task") });
    if (ctx.size === "strip") return Row({ gap: 12 }, Text(left ? `${left} to do` : "All done", { style: "title", grow: 1 }), add);
    return Column({ gap: 8 },
      Header(left ? `${left} to do` : "All done", { icon: "checklist" },
        items.some(i => i.done) && ctx.size !== "small" && IconButton("delete_sweep", { label: "Remove done tasks", kind: "plain", onTap: tap("clear") }), add),
      items.length
        ? List(items.map(i => ListItem({ title: i.title, done: i.done, left: Check(i.done, { label: i.title }), onTap: tap("toggle", { id: i.id }) })))
        : Empty("task_alt", "Nothing left to do"));
  },
});
