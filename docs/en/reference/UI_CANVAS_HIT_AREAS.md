# Canvas hit areas (UI23)

Since 1.2.0-dev.24, a canvas can contain ordinary server-owned `BUTTON` nodes and one decorative `CANVAS` layer. Use them for grids, skill maps and diagrams. The plugin supplies geometry, labels, selection and server action IDs.

Check `capabilities.schema >= 23` before sending a canvas with children. Use a supported layout with ordinary buttons and text on older clients. `minimumSchema()` returns 23 for a canvas with children. A canvas with no children retains its existing schema 16 representation. Other DTOs and wire fields retain their layouts.

Mark coordinates are normalized. Child button coordinates use the source canvas's logical pixels. A 20×18 button centered on mark `(.91, .09)` in a 220×220 canvas has `x = .91 * 220 - 10` and `y = .09 * 220 - 9`. When the canvas changes width, Bridge preserves its aspect ratio and recalculates the child centers. Button font and size stay fixed. The scroll viewport still clips input. A decorative canvas layer scales with its parent.

The server receives an ordinary button action. Window, actor, namespace, generation, revision, node availability, sequence and value checks are applied. The canvas supplies layout and drawing. `UiCanvas.Motion` provides a client-side pulse. Reduced motion uses the final static frame.

The canvas accepts up to 65 children, either buttons or a canvas layer without children. Dimensions can be up to 4096 logical pixels. Buttons must be at least 14×14. Existing caps of 1024 nodes and depth 24 per document and 64 marks and 512 segments per scene still apply. This component does not load images, URLs, Molang or scripts.

In dev.25, an interactive canvas directly inside a `SCROLL` is centered horizontally after fitting its available width and height. The canvas, its buttons and its decorative layer move together. Canvases without children retain their layout. The wire format and minimum schema stay the same.

The SDK demo `/bridgecanvasinput [player]` uses a 12-point grid with server-confirmed selection. Point 6 is disabled. It uses only the SDK, keeps state for online players and clears it on disconnect or plugin disable.

`UiCanvasHitAreaTest` covers stable native button sizes and normalized centers at widths 320, 427, 480, 854 and 1920, decorative layer alignment, action round trips, schema 22 rejection and text field rejection inside a canvas. Additional layout checks cover symmetric margins and matching hit areas in square and rectangular canvases.

The recorded dev.25 native runs used Fabric `1793495153250783100`, Forge `1793495253419991900` and NeoForge `1793495349201781300`. Each run covered four resolution/GUI-scale combinations, 44 accepted clicks, four disabled-point rejections, actual widget and clip coordinates, matching server responses, and unchanged player profile, items, cursor and XP. The pulse changed canvas pixels without a new server revision. The dev.22 client and dev.25 server run `1793495444171881500` rejected the newer document before replacing the current screen. The first failed handoff across owners remains in the evidence. An empty early Forge PNG was retained and replaced in the report with the completed screenshot from the same stopped run. The collector now waits for the saved callback and validates the PNG before copying it. These runs cover canvas input and rendering.
