package dev.expertbridge.velocity;

import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.Wire;
import java.util.List;
import java.util.stream.IntStream;

/** Backend SDKs reject unknown versions before negotiation. Announce the complete descending
 * range, just like a native client, so an older backend can select its own highest version. */
final class BackendVisualVersions {
    private BackendVisualVersions() {}

    static List<Wire.VisualFeatures> announcements(long epoch, int selected) {
        if (selected < 0 || selected > Visuals.VERSION)
            throw new IllegalArgumentException("Selected visual version");
        return IntStream.iterate(selected, version -> version > 0, version -> version - 1)
                .mapToObj(version -> new Wire.VisualFeatures(epoch, version)).toList();
    }
}
