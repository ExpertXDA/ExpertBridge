package example;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Complete read-only catalog binding; the caller owns its UI Owner and owning-platform executor. */
public final class UiPagedExample implements AutoCloseable {
    private final ThreadPoolExecutor source =
            new ThreadPoolExecutor(
                    2,
                    2,
                    0,
                    TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(16),
                    task -> {
                        var thread = new Thread(task, "myplugin-ui-source");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());
    private final Subscription pages;

    public UiPagedExample(
            Uis.Owner owner,
            Predicate<UiPages.Request> access,
            Executor platform,
            Consumer<Throwable> errors) {
        pages =
                UiPages.bind(
                        owner,
                        "records",
                        new UiPages.Limits(16, 5000),
                        access,
                        request ->
                                CompletableFuture.supplyAsync(
                                        () -> rows(request.start(), request.count()), source),
                        platform,
                        errors);
    }

    private static List<UiDocument.Node> rows(int start, int count) {
        var result = new ArrayList<UiDocument.Node>();
        for (int i = start; i < start + count; i++)
            result.add(
                    UiNodes.node("record-" + i, UiDocument.Kind.TEXT)
                            .size(260, 18)
                            .text("Record " + i)
                            .build());
        return List.copyOf(result);
    }

    public static UiDocument document() {
        var root =
                UiNodes.node("records", UiDocument.Kind.LIST)
                        .at(0, 32)
                        .size(270, 88)
                        .text("Records")
                        .page(10_000, 0, 64, 18)
                        .action(new ActionId("myplugin:page"))
                        .add(rows(0, 64).toArray(UiDocument.Node[]::new))
                        .build();
        return new UiDocument(new ActionId("myplugin:catalog"), UiDocument.SCHEMA, root);
    }

    @Override
    public void close() {
        pages.close();
        source.shutdown();
    } // Drain finite row work without blocking the platform thread.
}
