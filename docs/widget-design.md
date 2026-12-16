# Designing a Canvas widget

Choose one thing the reader should see or do at a glance. A clock's focal point is the time, not the word “Clock.” A static reminder can be just a sentence. Start with that element; add a second only if it clarifies the first.

- **Set a shared inset.** On a 320 × 160 canvas, start 24 units from the edge. Align related text to that inset. Keep related lines closer to each other than to a separate illustration. Don't wrap the whole design in another box just to make a border.
- **Give shapes a job.** In the focus starter, a ring isolates one dot beside “One thing at a time.” Both express the same idea. Prefer one recognizable silhouette over scattered marks. Delete any shape whose absence improves the reading order.
- **Check the ink, not just the palette.** Use a quiet ground and one accent. Aim for at least 4.5:1 contrast for text, including at the least legible point of a gradient. Don't rely on color alone to convey a distinction.
- **Design the resize, not a second layout.** Artwork scales uniformly and stays centered; a different host aspect ratio can leave empty space. Text stays on one line per layer and may be clipped or ellipsized. Give ascenders, descenders and line ends room. Check a compact 160 × 80 view, then a taller and a wider slot. If something disappears at half size, shorten the copy or simplify the mark rather than squeezing it in.
- **Leave native features their half.** For `clock` and `media`, keep every layer's `y + height <= height of canvas / 2` (80 on the starter canvas). Let the root background continue below. Android supplies the actual time or transport buttons. Don't paint a second clock face, dummy time, fake buttons, stock cover art, invented artist/title, progress bar or playing indicator. The upper half may be just a short label. Static widgets can use the whole canvas.

Before saving, look away and back. Can you read the intended message first? For a feature widget, does the design still make sense when playback stops or the hour changes? Remove anything that suggests data the widget doesn't have. See the [V1 schema](widget-v1.schema.json) for accepted fields and limits.
