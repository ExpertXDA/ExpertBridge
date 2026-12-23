# Preview 23: held armor atlas UV correction

Candidate only, not a visual-parity release. Bridge 1.3.0-dev.38-lovs-preview.15 and LovsPlayer 0.1.28-lovs-preview.23.

The only product behavioral change from frozen preview22 keeps the original VertexConsumer for every armor vertex attribute. Native SpriteCoordinateExpander returns its delegate from addVertex; fluent chaining previously bypassed trim UV remapping. Material selection, pass ordering, dye/glint logic, geometry, normals, animation and camera remain unchanged. LovsPlayer changes matching version metadata only. Paper recommended-version remains the existing build-expanded @bridgeRecommendedVersion@ placeholder, with explicit configured overrides untouched.

Evidence before candidate build: actual MC wrapper CPU regressions reproduced baseline bad UV on 5760 vertices; held fix passed 63553 checks. Independent nested sprite/multi and per-vertex material checks passed 64861 assertions. These are component tests, not GPU results. The maintained Fabric JUnit regression uses an explicit Unsafe-seeded sprite rectangle fixture without image/GPU allocation; production classes never use this fixture.

Still unverified: real equipped trim/dye/glint GPU rendering, the user's first-person hug screenshot reproduction, original rendered parity, armor during transitions, moving Carry/F5 camera and full loader gameplay matrix. This candidate does not integrate clock precision, hidden test helpers, rescue modes or pending unrelated work. No fresh build, source apply, deployment or native acceptance has happened at this preparation checkpoint. Existing user configurations are not replaced.
