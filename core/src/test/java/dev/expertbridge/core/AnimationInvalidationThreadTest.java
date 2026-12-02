package dev.expertbridge.core;

import dev.expertbridge.api.Animations;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AnimationInvalidationThreadTest {
    @Test
    void workerInvalidationsAreCoalescedAndCannotRetireAReplacement() throws Exception {
        var notices = new ArrayList<Animations.TargetEvent>();
        var main = Thread.currentThread();
        var provider = new Animations.TargetProvider() {
            public boolean alive() { return true; }
            public Map<UUID, Animations.Binding> viewers() { return Map.of(); }
        };
        var service = new ServerAnimations(() -> 0, (id, bytes) -> {},
                id -> new ServerAnimations.Tracked(Animations.Kind.PLAYER, provider),
                name -> true, error -> { throw error; });
        var owner = service.owner("probe");
        owner.onLifecycle(event -> {
            assertSame(main, Thread.currentThread());
            if (event instanceof Animations.TargetEvent target) notices.add(target);
        });
        var id = UUID.randomUUID();
        var target = owner.track(id);
        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> {
                assertThrows(IllegalStateException.class, () -> service.invalidate(id));
                service.entityInvalidated(id);
                service.entityInvalidated(id);
            }).get(5, TimeUnit.SECONDS);
            assertEquals(1L, service.diagnostics().get("targets"));
            service.tick();
            assertEquals(0L, service.diagnostics().get("targets"));
            assertEquals(1, notices.stream().filter(notice ->
                    notice.generation() == target.generation()
                    && notice.closed().orElse(null) == Animations.EndReason.TARGET_LOST).count());

            owner.track(id);
            worker.submit(() -> service.entityInvalidated(id)).get(5, TimeUnit.SECONDS);
            service.invalidate(id);
            var replacement = owner.track(id);
            service.tick();
            assertEquals(replacement.generation(), owner.track(id).generation());
        } finally {
            service.shutdown();
        }
    }
}
