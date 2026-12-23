# Keyed mesh poses

An optional pose clip uses an ordinary VisualMesh.Asset. A model node references a base mesh part named kfloop_3200_wing or kfhold_650_wing. The integer is the duration in milliseconds, from 50 to 60000. Additional parts use the same name followed by _1, _2 and so on. All poses use identical triangle indices and vertex counts. The usual asset vertex and triangle limits apply to all poses together.

The visual owner starts or seeks the node clock with Visuals.surfaceAt. A Surface with zero cycles and minimum brightness one provides a clock without changing brightness. A loop interpolates from the last pose back to the first. A one-shot holds its final pose. The renderer interpolates positions and normals in the current material pass. Per-pose UVs use the nearer authored key, which allows separate palette entries without sweeping through unrelated atlas cells. A client that does not support keyed poses renders the base mesh.

The first-person arm opt-in uses a node name starting with fp_arm_ and a LEFT_ARM or RIGHT_ARM attachment. Only the arm whose geometry reached the native submission is eligible for that first-person pass. The model group still refers to the keyed mesh part. World and third-person views use the same authored geometry and clock.

Player-mesh history uses visible history_hands and history_body marker nodes. The suffix _merge collapses past samples. The suffix _stop progressively arrests them. The renderer samples the actual visible arm or body bones locally. Losing a visible marker or changing world clears its history. No per-tick skeletal data is sent to the server.
