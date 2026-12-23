# Styled window contract (UI schema 27)

UiStyledWindow is a bounded root control for COLUMN/PANEL windows. It describes
native resource-backed nine-slice panel/button art, a palette, optional font,
viewport-relative boxes, number display precision, tooltips and local preview links.
The child catalog is limited to text, button, slider and preview editor leaves.
It is not scripting or CSS. Earlier peers cannot receive this control.

Expressions use W/H, prior named variables, arithmetic, min/max, floor, round and
fmul (source-compatible float multiplication). Depth, tokens, variable/box counts,
string lengths and numeric results are bounded. Invalid viewport geometry disables
interaction. Art must be acknowledged and available in the native resource pack.

Numeric step zero explicitly means continuous bounded input and requires schema 27,
even in an otherwise ordinary window. Positive steps keep their previous semantics.
Preview links update a local draft immediately; release still sends a normal,
server-validated Uis action. They do not authorize persistence. Focus loss,
replacement, rejection and removal cancel active gestures and release local state.

Cancelling a styled slider drag restores the slider and its linked preview to the
values before the press. A new window snapshot supplies the server-confirmed
parameters. The user can then press the slider again to start a new drag.

UiStyledLayoutTest covers bounded formulas, source slice coverage and wire/schema
contracts. The separate Lovs consumer UI checks compare its source layout across
viewport sizes and exercise draft/Done/Cancel/conflict behavior. These checks do not
prove live Minecraft rendering, texture orientation or platform input dispatch.
