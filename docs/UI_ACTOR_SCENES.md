# Detached actor scenes and player profiles — UI schema 22

`ACTOR_SCENE` combines an ordinary `UiEntityPreview`, consumer-authored `UiMesh.Scene`,
and `UiActorScene.Pose`. `HANDS_FORWARD` poses both arms only on a detached GUI render
state and clears its displayed hand items. It keeps skin, slim model, clothing layers
and body equipment. The original entity, inventory, camera and world poses are untouched.
The mesh is drawn before the actor in the same clipped cell. It is supplied by the
consumer; Bridge contains no consumer-specific core, school or manuscript model.

`NATURAL` keeps the actor's ordinary detached pose; native book items are omitted from
an authored model scene to avoid duplicating its consumer book. Armor/clothing remain.
`HANDS_FORWARD` with an explicit `CAST_PREVIEW` context adds a gentle continuous local
conjuring motion while the authored scene is displayed. Reduced motion disables that
oscillation. A server-supplied `ACCEPT` reaction can briefly pulse the displayed model;
the renderer never creates a success receipt or a gameplay cast itself. Plain schema-20
entity previews retain their short transient reactions. Detached preview states never
inherit the actual world's two-handed held-item cue.

`PLAYER_PORTRAIT` takes a UUID, Minecraft account name and optional bounded `textures`
property/signature. It does not require a loaded world entity. A tall cell draws the
native full avatar; a short cell draws the real skin's face. It uses the native skin
and profile cache, including the native UUID resolver for unloaded profiles. Texture
properties may contain only the pinned `textures.minecraft.net/texture/<hash>` endpoint;
Bridge does not accept arbitrary URLs or executable rendering instructions.

Loading and unavailable skins have distinct bounded placeholders. A failed download
is not relabelled as the player's custom skin. A currently connected profile with no
custom texture retains its actual vanilla default skin. Native shared futures and
skin textures are not cancelled or destroyed by a consumer window; Bridge drops only
its own references when a profile leaves the document or the window closes.

These two read-only components are WINDOW-only. The document budget is 4 total actor
scenes/entity previews, 24 profile portraits and 2048 total mesh triangles. Ordinary
mesh limits remain in effect. New controls use wire tags 18/19, with appended Kind
ordinals. Schema 21 and earlier cannot receive them; consumers must negotiate the
catalog and supply an explicit simpler presentation. Existing v1/v2 visual frames,
schema-20 entity previews and schema-21 standalone meshes retain their wire format.

This UI extension is separate from world model resources and two-handed held-item
choreography. Saving a Blockbench file or passing the UI protocol tests does not
prove those world features or a complete visual/loader acceptance.
