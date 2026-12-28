# Radial hold surface (schema 25)

`Kind.RADIAL` is a WINDOW root, with a `UiRadial` control and 2–12 direct plain BUTTON
children. Their order is clockwise from twelve o'clock. They carry ordinary registered
ActionIds and enabled state. Only an empty-valued action for the selected child is sent.
The existing server ready/revision/action/owner checks remain authoritative.

Example:

```java
var root = UiNodes.node("wheel", UiDocument.Kind.RADIAL)
    .text("Target")
    .radial(new UiRadial(new ActionId("example:open")));
for (int i = 0; i < 5; i++) root.add(
    UiNodes.node("s" + i, UiDocument.Kind.BUTTON)
        .text("Choice " + i).action(new ActionId("example:choice" + i)).build());
var document = new UiDocument(new ActionId("example:wheel"), 25, root.build());
// Check capabilities.supports(document) BEFORE opening. Do not downgrade to a button list.
```

Activation is the user's existing local binding for the registered `example:open` action.
The activation action must share the UI owner's namespace. Keyboard chords and mouse
buttons are supported; empty, hidden, Escape and instantaneous mouse-wheel bindings cancel
safely. The binding must still be held when the response arrives, otherwise the open is
cancelled. No synthetic key events or forced keys are generated. Any member released from
a chord ends the hold. Changing the local binding during the gesture cancels it.

Default diameter 220 logical pixels is capped at 66% of the smaller viewport dimension.
The five-sector default uses the recovered wheel's exact numeric hit test: inner radius
0.18 × diameter, outer radius 0.49 × diameter, sector zero centered at the top. Both radius
boundaries are included. Deadzone and outside release cancel. Disabled sector release
cancels rather than executing. The diameter is bounded 64–1024, radii must be finite with
0 <= inner < outer <= 0.5, and the gesture timeout is 250–30000 ms (default 15000 ms).

The screen consumes clicks, scroll and keyboard events; clicks never select a sector.
Escape, focus loss, death, disconnect, UI disable, an overlay, timeout, replacement or
server close terminates the gesture. Screen removal permanently cancels the hold; there
is no later callback capable of committing in another screen. Hold release sends at most
one logical action. Existing idempotent action retries (same sequence) are bounded to two;
a missing result closes after six seconds. Server UI transitions to an ordinary window
are supported without an extra close of the transferred session. A new radial gesture
must use a new session. Same-session read-only text/enabled changes preserve the gesture;
changing sector identity or its action cancels it.

The schema kind is appended, preserving all prior kind ordinals; control wire tag 21 is
new. Peers through schema24 do not advertise RADIAL and cannot be sent it through Uis.
No generic renderer fallback is allowed, including nested radial nodes or HUD surfaces.

## Optional native artwork and font

The full constructor accepts `new UiRadial.Art("lovsplayer:textures/gui/quick_wheel.png",
"lovsplayer:misa_pencil", 220)`. Use empty identifiers and zero appearance time for the
generic default. Asset IDs are bounded data, never URLs. The texture must be a PNG path;
appearance time is bounded 0–1000 ms. Text uses the registered native font with the native
fallback provider. The font identifier has no `font/` prefix or `.json` extension.
The encrypted resource bundle must have completed native reload before opening. Missing
or unloaded specified assets cancel the screen, never substitute a generic wheel.
The original 18% cubic grow easing is applied to the texture over the requested duration;
hit-test geometry remains fixed during appearance, matching the recovered wheel.

## Verification and scope

`UiRadialTest` covers schema negotiation, round-trip, root/owner/budgets, 10000 comparisons
against original five-sector math, all supported sector counts, radius boundaries,
non-finite input, one-shot release, cancellation, disable, invalid focus, timeout, and
modal context-input suppression with physical-release requirements. Existing chat and
wheel input regression tests remain covered.
Client mapped-API compile and live gameplay tests must be reported separately.

This is a generic wheel primitive, not a complete Lovs port. The default renderer is
an annulus; original art/font and appearance animation can be selected through Art but
require the separate resource bundle. Relationship and sleep auxiliary hotspots,
target-specific validity rules, actual action/menu handlers, localization and other
screens must be supplied/integrated separately. Do not claim full
visual parity or consumer mechanics from this primitive alone.

## Sector icons

From 5.0.5, set the sector button's tooltip to `bridge.radial.icon/1|example:textures/gui/spear.png|Silk spear`. Install the PNG in the server's resource bundle and wait for it to be ready before opening the wheel. Use a square transparent image. Keep the button text as a fallback for older clients and unavailable images.

The client highlights the hovered icon locally and displays the caption below the wheel. For a selected marker and a countdown badge, append both fields, for example `|1|12`. The marker is 0 or 1. The badge is a nonnegative integer of up to nine digits. Zero hides it. Update the document to change the number. The client does not count down automatically. To show the time only on hover, include it in the caption and set the badge to zero.
