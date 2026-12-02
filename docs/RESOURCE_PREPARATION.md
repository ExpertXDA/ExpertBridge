# Resource bundle preparation (server hotfix)

The existing `installResourceBundle(UUID, String, byte[])` remains available and
owner-thread-only. A true result is queue admission, not client readiness. Its first
encounter with new or modified bytes still prepares synchronously for compatibility.
Repeated immutable byte-array calls compare against a snapshot, without repeating
SHA-256 or ZIP inflation. Mutating the same array invalidates the cached snapshot.
Do not mutate a supplied array concurrently with a call.

For potentially large archives, prepare once on an application-owned worker:

```java
PreparedResourceBundle prepared = PreparedResourceBundle.prepare(archive);
// Publish the completed immutable handle through a Future or equivalent safe handoff.
// Back on the owning platform thread:
visuals.installPreparedResourceBundle(viewer, namespace, prepared);
boolean acknowledged = visuals.resourceReady(viewer, namespace, prepared.hash());
```

`visuals.prepareResourceBundle(archive)` is the equivalent convenience method. It is
pure and may run off-thread. Capture the `Visuals` reference on the platform thread;
do not access Bukkit, viewer state, or the bridge service registry from the worker.
The consumer owns cancellation, shutdown, failure reporting and reload-generation
checks. A late worker result must not revive a disabled consumer. A pending worker
or an accepted install must never be reported as an acknowledged resource.

Preparation snapshots the input, hashes it and performs one bounded combined ZIP
capability inspection. The final API class is immutable and cannot be subclassed or
constructed with forged metadata. It can be shared across viewers and service
instances. Its exported archive is a defensive copy. Full client validation remains
authoritative; this capability preflight does not certify the archive's contents.

Prepared installation only commits owner-thread state. It retains all existing
capability, namespace, session, ACK, retry/backoff and delivery limits. Already
installed handles and deferred/rejected calls do not copy or reinsert an evicted
archive. New admission may make one defensive archive copy for delivery; it never
hashes or inflates the archive. Retry scheduling uses the existing prepared handle.

Each of the legacy preparation cache and shared delivery lookup cache has an
eight-entry and 32 MiB retained-payload budget. Legacy accounting includes caller
array plus snapshot; shared accounting includes snapshot plus delivery copy.
These are cache budgets, not a global memory bound: consumers may retain handles,
and existing active transfers can retain an evicted bundle until completion or
session cleanup. Eviction never creates readiness or bypasses retry limits.

This is an additive server API change, with no client wire-format change. Existing
client loader JARs do not require replacement for this hotfix. Consumers using the
new methods require the updated server API/plugin. The full visual-parity release
is a separate acceptance task.

## Full-candidate deployment scope

The old-client compatibility statement above applies only to the performance-only
preview.5-perf.1 hotfix. Full preview.16 also carries earlier visual/camera changes
and uses its matching Paper, Fabric, Forge and NeoForge build set. Source updates
and successful compilation do not certify complete native visual parity.
