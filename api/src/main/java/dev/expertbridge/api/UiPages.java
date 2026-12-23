package dev.expertbridge.api;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Optional asynchronous list binding. The supplied executor must return work to the owning platform thread. */
public final class UiPages {
    public record Request(
            UUID player, UUID session, long sequence, int start, UiDocument.VirtualPage page) {
        public int count() {
            return Math.min(page.pageSize(), page.total() - start);
        }
    }

    /** Limits unresolved provider stages across this binding, including stages belonging to closed windows. */
    public record Limits(int maximumConcurrentRequests, long timeoutMillis) {
        public static final Limits DEFAULT = new Limits(64, 5000);

        public Limits {
            if (maximumConcurrentRequests < 1
                    || maximumConcurrentRequests > 256
                    || timeoutMillis < 100
                    || timeoutMillis > 60_000)
                throw new IllegalArgumentException("Invalid UI page provider limits");
        }
    }

    private UiPages() {}

    public static Subscription bind(
            Uis.Owner owner,
            String key,
            Predicate<Request> access,
            Function<Request, ? extends CompletionStage<List<UiDocument.Node>>> provider,
            Executor platform,
            Consumer<Throwable> errors) {
        return bind(owner, key, Limits.DEFAULT, access, provider, platform, errors);
    }

    public static Subscription bind(
            Uis.Owner owner,
            String key,
            Limits limits,
            Predicate<Request> access,
            Function<Request, ? extends CompletionStage<List<UiDocument.Node>>> provider,
            Executor platform,
            Consumer<Throwable> errors) {
        return new Binding(owner, key, limits, access, provider, platform, errors);
    }

    private static final class Binding implements Subscription {
        private final Thread thread = Thread.currentThread();
        private final Uis.Owner owner;
        private final String key;
        private final Limits limits;
        private final Predicate<Request> access;
        private final Function<Request, ? extends CompletionStage<List<UiDocument.Node>>> provider;
        private final Executor platform;
        private final Consumer<Throwable> errors;
        private final Map<UUID, Ticket> pending = new HashMap<>();
        private final Map<UUID, Flight> running = new HashMap<>();
        private final Set<Flight> active = new HashSet<>();
        private final Subscription actions, closes;
        private boolean closed;

        private record Ticket(Request request, ActionId action) {}

        private static final class Flight {
            final Ticket ticket;
            final CompletableFuture<Void> deadline = new CompletableFuture<>();
            boolean expired;

            Flight(Ticket ticket) {
                this.ticket = ticket;
            }
        }

        Binding(
                Uis.Owner owner,
                String key,
                Limits limits,
                Predicate<Request> access,
                Function<Request, ? extends CompletionStage<List<UiDocument.Node>>> provider,
                Executor platform,
                Consumer<Throwable> errors) {
            this.owner = Objects.requireNonNull(owner);
            this.key = Objects.requireNonNull(key);
            this.limits = Objects.requireNonNull(limits);
            this.access = Objects.requireNonNull(access);
            this.provider = Objects.requireNonNull(provider);
            this.platform = Objects.requireNonNull(platform);
            this.errors = Objects.requireNonNull(errors);
            actions = owner.onAction(this::request);
            closes =
                    owner.onClose(
                            event -> {
                                pending.remove(event.session());
                                var flight = running.remove(event.session());
                                if (flight != null) flight.deadline.complete(null);
                            });
        }

        private void check() {
            if (Thread.currentThread() != thread)
                throw new IllegalStateException(
                        "UI page binding requires the owning platform thread");
        }

        private boolean authorized(Ticket ticket) {
            try {
                if (access.test(ticket.request())) return true;
            } catch (RuntimeException failure) {
                report(failure);
            }
            owner.close(ticket.request().player(), ticket.request().session());
            return false;
        }

        private UiDocument current(Ticket ticket) {
            var request = ticket.request();
            var document = owner.document(request.player(), request.session());
            if (document.isEmpty() || !document.get().enabled(key)) return null;
            var node = document.get().index().get(key);
            if (node == null
                    || !(node.control() instanceof UiDocument.VirtualPage page)
                    || page.generation() != request.page().generation()
                    || page.total() != request.page().total()
                    || page.pageSize() != request.page().pageSize()
                    || page.rowHeight() != request.page().rowHeight()
                    || !Objects.equals(node.action(), ticket.action())) return null;
            return document.get();
        }

        private void request(Uis.Action event) {
            check();
            if (closed || !key.equals(event.key())) return;
            var document = owner.document(event.player(), event.session());
            if (document.isEmpty() || !document.get().enabled(key)) return;
            var node = document.get().index().get(key);
            if (node == null || !(node.control() instanceof UiDocument.VirtualPage page)) return;
            var range = Uis.PageRequest.parse(event.value());
            if (range.generation() != page.generation()) return;
            // Even an already loaded range supersedes a slower request for another viewport.
            var ticket =
                    new Ticket(
                            new Request(
                                    event.player(),
                                    event.session(),
                                    event.sequence(),
                                    range.start(),
                                    page),
                            node.action());
            if (!authorized(ticket)) return;
            pending.put(event.session(), ticket);
            if (range.start() == page.start() && !page.failed()) {
                pending.remove(event.session());
                return;
            }
            var flight = running.get(event.session());
            if (flight != null) {
                if (flight.ticket.request().page().generation() == page.generation()
                        || active.size() >= limits.maximumConcurrentRequests()) return;
                // A new data set can start while an obsolete provider still occupies its slot.
                running.remove(event.session(), flight);
                flight.deadline.complete(null);
            }
            start(ticket);
        }

        private void start(Ticket ticket) {
            if (closed) return;
            var request = ticket.request();
            var document = current(ticket);
            if (document == null) {
                pending.remove(request.session(), ticket);
                return;
            }
            if (!authorized(ticket)) return;
            document = current(ticket);
            if (closed || document == null) {
                pending.remove(request.session(), ticket);
                return;
            }
            if (active.size() >= limits.maximumConcurrentRequests()) {
                pending.remove(request.session(), ticket);
                var node = document.index().get(key);
                failed(
                        request,
                        document,
                        node,
                        (UiDocument.VirtualPage) node.control(),
                        new RejectedExecutionException("UI page provider capacity exhausted"));
                return;
            }
            var flight = new Flight(ticket);
            running.put(request.session(), flight);
            active.add(flight);
            var result = new CompletableFuture<List<UiDocument.Node>>();
            result.whenComplete(
                    (rows, error) -> {
                        flight.deadline.complete(null);
                        dispatch(() -> complete(flight, rows, error));
                    });
            flight.deadline
                    .orTimeout(limits.timeoutMillis(), TimeUnit.MILLISECONDS)
                    .whenComplete(
                            (ignored, error) -> {
                                if (error != null) dispatch(() -> expire(flight, error));
                            });
            try {
                provider.apply(request)
                        .whenComplete(
                                (rows, error) -> {
                                    if (error != null) result.completeExceptionally(error);
                                    else
                                        try {
                                            if (rows == null || rows.size() != request.count())
                                                throw new IllegalArgumentException(
                                                        "Provider row count differs from requested page");
                                            result.complete(List.copyOf(rows));
                                        } catch (RuntimeException invalid) {
                                            result.completeExceptionally(invalid);
                                        }
                                });
            } catch (RuntimeException error) {
                result.completeExceptionally(error);
            }
        }

        private void dispatch(Runnable callback) {
            try {
                platform.execute(callback);
            } catch (RuntimeException rejected) {
                System.getLogger(UiPages.class.getName())
                        .log(
                                System.Logger.Level.WARNING,
                                "UI page completion discarded: the platform executor is unavailable or used the wrong thread");
            }
        }

        private void expire(Flight flight, Throwable failure) {
            check();
            var ticket = flight.ticket;
            var request = ticket.request();
            if (closed || running.get(request.session()) != flight) return;
            flight.expired = true;
            // A timeout ends presentation waiting, not the provider's I/O. Keep its admission slot
            // until settlement.
            pending.remove(request.session(), ticket);
            var document = current(ticket);
            if (document == null || !authorized(ticket)) return;
            document = current(ticket);
            if (closed || document == null) return;
            var node = document.index().get(key);
            failed(request, document, node, (UiDocument.VirtualPage) node.control(), failure);
        }

        private void complete(Flight flight, List<UiDocument.Node> rows, Throwable failure) {
            check();
            active.remove(flight);
            var ticket = flight.ticket;
            var request = ticket.request();
            if (closed || running.get(request.session()) != flight) return;
            running.remove(request.session());
            var latest = pending.get(request.session());
            if (flight.expired || latest != ticket) {
                if (latest != null) start(latest);
                return;
            }
            pending.remove(request.session());
            var document = current(ticket);
            if (document == null || !authorized(ticket)) return;
            document = current(ticket);
            if (closed || document == null) return;
            var node = document.index().get(key);
            var page = (UiDocument.VirtualPage) node.control();
            if (failure != null) {
                failed(request, document, node, page, failure);
                return;
            }
            try {
                var loaded =
                        new UiDocument.Node(
                                node.key(),
                                node.kind(),
                                node.bounds(),
                                node.text(),
                                node.action(),
                                node.enabled(),
                                rows,
                                new UiDocument.VirtualPage(
                                        page.total(),
                                        request.start(),
                                        page.pageSize(),
                                        page.rowHeight(),
                                        page.generation()),
                                node.tooltip());
                if (!owner.update(
                        request.player(),
                        request.session(),
                        UiTrees.replace(document, key, loaded)))
                    failed(
                            request,
                            document,
                            node,
                            page,
                            new IllegalStateException("UI page update rejected by outbound queue"));
            } catch (RuntimeException error) {
                failed(request, document, node, page, error);
            }
        }

        private void failed(
                Request request,
                UiDocument document,
                UiDocument.Node node,
                UiDocument.VirtualPage page,
                Throwable failure) {
            try {
                var failed =
                        new UiDocument.Node(
                                node.key(),
                                node.kind(),
                                node.bounds(),
                                node.text(),
                                node.action(),
                                node.enabled(),
                                node.children(),
                                new UiDocument.VirtualPage(
                                        page.total(),
                                        page.start(),
                                        page.pageSize(),
                                        page.rowHeight(),
                                        page.generation(),
                                        true),
                                node.tooltip());
                owner.update(
                        request.player(),
                        request.session(),
                        UiTrees.replace(document, key, failed));
            } catch (RuntimeException ignored) {
                /* The owning UI may have closed; never reopen it to display an error. */
            }
            report(
                    failure instanceof CompletionException wrapper && wrapper.getCause() != null
                            ? wrapper.getCause()
                            : failure);
        }

        private void report(Throwable failure) {
            try {
                errors.accept(failure);
            } catch (RuntimeException handlerFailure) {
                System.getLogger(UiPages.class.getName())
                        .log(System.Logger.Level.WARNING, "UI page error handler failed");
            }
        }

        @Override
        public void close() {
            check();
            if (closed) return;
            closed = true;
            pending.clear();
            running.clear();
            for (var flight : active) flight.deadline.complete(null);
            actions.close();
            closes.close();
        }
    }
}
