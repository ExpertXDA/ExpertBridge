# UI text and native controls

UI30 retains earlier widget wire formats when no extension is used. Extended presentation supports bounded ellipsis, line-flow positioning, vertical centering, numeric progress, current registered key labels and an optional registered close binding. Key labels are a single nonrecursive `{name}` substitution pass through an explicitly supplied map of owned ActionIds. They never dispatch actions or execute text.

Styled HUD documents use schema30 or newer. They contain only text and progress, no actions, interactive widgets, backdrop, preview links or modal close binding. `HudVisibility.STANDARD` preserves Bridge's usual exclusions. `IN_WORLD` renders whenever a player/world exists, GUI is not hidden and no screen is open, including the Tab/debug/dead/spectator cases. This choice is presentation-only and cannot capture input.

Styled modal controls use native invisible Buttons and sliders for focus traversal, narration, click sounds and input. The declarative renderer draws once. Scroll-list rows are native buttons with the current visible IDs; callbacks check the current document, readiness and enabled state. Sliders retain local preview changes while dragging and commit on release or keyboard change. Source catalog text and native row focus remain subject to actual GPU/UI acceptance.

UI31 ButtonRows supplies an optional texture slice, button height and whole-window scroll flag. Rows retain an explicit stride, so gaps are not clickable. Default lists keep their original inset geometry, separators and scrollbar.

Verification: wire compatibility and schema rejection, owned key names, noninteractive HUD restrictions, literal substitution and exact row hit rectangles are covered by core tests. Real mapped Minecraft compilation passed. No native GUI/runtime equivalence claim is implied.
