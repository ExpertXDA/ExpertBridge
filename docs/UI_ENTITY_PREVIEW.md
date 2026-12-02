# Native GUI scenes — schema20, development19

UiEntityPreview is a WINDOW-only, noninteractive leaf. It cannot send actions or
execute gameplay. Optional.empty selects the actual local player; a UUID selects
only the corresponding loaded client entity. Missing subject explicitly displays
an unavailable-model message, never substitutes the administrator. Access to the
screen/UUID remains the server consumer responsibility. No skin URLs or remote
asset downloads are accepted in the document.

The client extracts a native entity render state (1.21.11 Mojmap), poses only that
state, and submits it to the standard GUI entity renderer. It does not change
entity rotation, location, equipment, the global PlayerRenderer or server data.
Skin model, clothing and compatible native layers follow the native renderer.
Equipment can be hidden in the extracted preview state. Unsupported third-party
render layers are not claimed compatible without real tests.

IDLE, LOOK_AT, TURN, POINT, CAST_PREVIEW, INSPECT, ACCEPT, REJECT, RITUAL,
RETURN_IDLE are bounded semantic cues with a stable revision. Repeated snapshots
do not restart a cue. Changing a cue/revision interrupts the old cue; transient
reactions return to idle. The scene clock interpolates locally, clamps direction,
and never produces business success: the consumer must set ACCEPT only after its
own successful server receipt. Current humanoid gesture uses native attack swing;
the full authored weaving/pointing/receiving choreography remains OPEN.

lookTargets lists up to32 existing component keys. The screen follows visible,
enabled hovered or keyboard-focused controls, or referenced text labels. No
per-frame messages leave the client. Up to4 scenes per document, FPS policy10–60
for extracted render-state refresh, native cache reuse, hidden scenes skip work.
This is not yet a measured GPU frame-rate/performance guarantee.

FLOATING_BOOK is a local native BookModel rendered below the gaze/midtorso,
with bounded page movement and vertical drift. Held book render state is hidden
while this prop is present; actual inventory/equipment is not modified.
CORE uses a dedicated native EndCrystalRenderState with no pedestal/beam and no world entity. The crystal is a local volumetric ornament, not a representation of an actual deployed end crystal.
Both decorations follow reduced motion. Native scene caches are cleared on close.

UiInsets(left,top,right,bottom,gap) decorates a COLUMN/PANEL with bounded logical
padding. Reflow measures inside the insets. The new control also requires schema20.
On small windows optional scene columns collapse before essential content.
Use capability.supports(candidate); keep the previous schema19/static/legacy
document when schema20 or ENTITY_PREVIEW is not negotiated.

Unit/wire/layout evidence is separate from native acceptance. The25 Live
Manuscript requirements, all48routes and original fullBridge acceptance remain
open until per-hash native evidence is reviewed. See Magic docs/bridgegui.


Dev21: self() по умолчанию использует пустой props. Для собственных объёмных моделей
используй отдельный [UiMesh](UI_MESH.md), schema21. Для удерживаемого игрового предмета
применяй [Visuals v2 HeldMask](VISUAL_API.md), а не GUI-реквизит.
