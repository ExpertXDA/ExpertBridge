package dev.expertbridge.api;

/** A valid animation request exceeded a bounded cache or a viewer's render-work reservation.
 * Unlike malformed content/state errors, cache pressure can be retried after releasing idle assets. */
public final class AnimationCapacityException extends IllegalStateException {
    public enum Resource { REGISTERED_CLIPS, ENCODED_BYTES, DECODED_BYTES, VIEWER_SCALAR_OPERATIONS }

    private final Resource resource;
    private final long requested;
    private final long limit;

    public AnimationCapacityException(Resource resource, long requested, long limit) {
        super("Animation capacity exceeded: " + resource + " (" + requested + " > " + limit + ")");
        this.resource = java.util.Objects.requireNonNull(resource);
        this.requested = requested;
        this.limit = limit;
    }

    public Resource resource() { return resource; }
    public long requested() { return requested; }
    public long limit() { return limit; }
    public boolean cachePressure() { return resource != Resource.VIEWER_SCALAR_OPERATIONS; }
}
