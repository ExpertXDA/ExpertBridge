# Custom 3D geometry in UI (schema 21)

`UiMesh.Scene` supplies geometry for a read-only `UiDocument.Kind.MESH` node on a WINDOW surface. The server plugin provides the vertices and local animation parameters.

```java
var mesh = UiNodes.node("preview", UiDocument.Kind.MESH)
    .size(width, height)
    .mesh(scene)
    .build();
```

Use UI schema 21 or later and check `capabilities.supports(document)` before opening. Keep a text or 2D document for clients without MESH support. Keep the keys and actions of adjacent controls stable when adding a preview.

A scene accepts up to eight uniquely named parts and 1,024 triangles. A document accepts 2,048 triangles across all its scenes. Each part holds 3–256 vertices and 1–256 faces. Vertex coordinates must be finite and within ±2 on each axis. A face references three distinct existing vertices and uses an ARGB color with nonzero alpha. Lists are copied when the scene is created. The wire format uses control tag 17 and the document retains the 512 KiB packet limit. The payload is limited to geometry and presentation values.

Part angles use radians, and angular velocities use radians per second. The bob amplitude is limited to 0.15 and the absolute phase to 16. The client interpolates rotation and bobbing locally. Reduced motion fixes the time to zero. Scene yaw, pitch, and zoom set a bounded orthographic projection. The GUI renderer applies depth sorting, lighting, and the current clip and pose. All drawing stays within the UI and the scene has no input actions.

Run `/bridgeentity` in the `ui-example` plugin for an octahedron mesh. Use [entity previews](UI_ENTITY_PREVIEW.md) to display an existing entity. The self-preview convenience method defaults to an empty prop list. Legacy `CORE` and `FLOATING_BOOK` props are available when selected explicitly.

`UiMeshTest` covers the codec, capability negotiation, invalid faces, and geometry budgets. Native screenshots and video are recorded separately for the relevant client build.
