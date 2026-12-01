# Source camera policy audit

## Confirmed critical correction

Original AvatarRenderer.eye transforms head-local (0,-.25,0), then derives camera orientation as head-world rotation followed by local Z180. NativeBones exposes precisely that camera basis via its local (-1,-1,+1) axis conversion. Therefore public HEAD offset is (0,+.25,0), with zero local angular delta.

The former ClientCameras composition multiplied CameraTransforms.orientation(0,0,0), which is an absolute vanilla camera basis containing Y180. That accidentally rotated the already-authored camera by another180 degrees. Bone-relative localOrientation now has identity at zero. Absolute world and actor-relative camera conventions are unchanged. A 1000-pose differential regression compares all three basis axes with the original matrix expression, and explicitly reproduces the former reversed forward vector.

## Ordinary scenes

Source InteractionClient.camera + SceneCameraControl:
- First-person: use authored head orientation; no free look. Consume mouse locally after any authorized scene contact input.
- Third-person: seed orbit once per scene from initial camera yaw/pitch. Apply float dx*.13 to yaw, wrap to [-180,180); float dy*.13 to pitch, clamp[-90,90]. Preserve orbit when returning to first-person and back. Clear on scene change.
- Third-person does not use the authored eye position. Keep native entity eye origin, camera distance/collision and front-view mirror. Source injects angles before native third-person movement.
- Ordinary scene eyes have no partner-head clearance or sleep offset.

Generic equivalent now available in Cameras.VERSION3:

new Cameras.Pose(actor, Visuals.Bone.HEAD, 0, .25, 0, 0, 0, 0,
    null, new Cameras.Orbit(.13f, -90, 90))

capturePointer=false is appropriate when no network pointer stream is needed. Orbit policy consumes local look independently of pointer networking. Third-person orbit takes precedence over scene contact pointer routing, matching source ScenePetClient.mouse only being consulted in first-person.

The target1.21.11 Camera.setup has two initial setRotation call sites (minecart and ordinary branches), then a separate front-view mirror call. The new injection targets only the two initial sites. Actual Mixin/client F5 verification remains required; javac alone cannot prove injection behavior.

## Other source policies, not interchangeable with ordinary scenes

- Receiving touch: mouse consumed; first-person eye from touch-reaction rig. Sneaking adds y=-.1171875 before source world transform. Third-person keeps vanilla view when ordinary scene control is inactive.
- Together walk (action5): no authored camera orientation override. Follower position is TogetherClient.position + standing eye height in first-person; leader position/view remains native. Selected arm has its separate first-person submission policy.
- Carry (action6): follower uses togetherEye and bounded local look, yaw±60/pitch±45 at gain.13; apply source post-head rotateY(-yaw) then rotateX(-pitch). Leader keeps native first-person view. The carry input branch consumes deltas even when third-person, while its camera-angle override is first-person only. Walk/carry worker owns their generic paired policy integration.
- Downed: downedEye in first-person; separate DownedClient third-person control. Not ordinary scene policy.
- Sleep: ordinary authored eye plus slot0 root.rx-weighted offset, VISUAL raycast margin.04; sleep/affection only additionally use partner-head clearance margin.065/max.12 with VISUAL obstruction check. Sleep worker owns those generic constraints and effects.

Sources: recovered InteractionClient.mouse/camera lines209–277; SceneCameraControl; PlayerAnimation.register position provider; AvatarRenderer.eye/touchEye/togetherEye/downedEye; SceneEyeClearance; original CameraMixin.

## Validation boundary

Latest actual mapped1.21.11 API/core/common compile succeeds. Twelve camera JUnit tests cover quaternion composition, unchanged absolute conventions, 10,000 source-order orbit updates, bounds, session/perspective reset behavior and explicit wire roundtrip. Native screenshots must still establish matched camera/pose parity. Open sky by itself is neither proof of correctness nor proof of an absent partner renderer.
