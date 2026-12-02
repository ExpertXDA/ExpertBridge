package dev.expertbridge.api;

@FunctionalInterface
public interface Subscription extends AutoCloseable {
    @Override
    void close();
}
