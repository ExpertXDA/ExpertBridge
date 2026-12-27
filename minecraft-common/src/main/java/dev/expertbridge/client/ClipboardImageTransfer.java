package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Minecraft starts headless. Run only the clipboard reader outside that JVM, on demand. */
final class ClipboardImageTransfer {
    private ClipboardImageTransfer() {}

    static byte[] read(int limit, long deadline) throws IOException, InterruptedException {
        remaining(deadline);
        Path archive = Files.createTempFile("expertbridge-paste-", ".jar");
        try {
            writeWorker(archive);
            remaining(deadline);
            Path bin = Path.of(System.getProperty("java.home"), "bin");
            Path java = bin.resolve(com.sun.jna.Platform.isWindows() ? "java.exe" : "java");
            var builder = new ProcessBuilder(java.toString(), "-Djava.awt.headless=false", "-Xmx128m",
                    "-XX:MaxDirectMemorySize=32m", "-XX:ActiveProcessorCount=2", "-cp", archive.toString(),
                    ClipboardImageWorker.class.getName()).redirectError(ProcessBuilder.Redirect.DISCARD);
            return receive(builder.start(), limit, deadline);
        } finally {
            try { Files.deleteIfExists(archive); }
            catch (IOException busy) { archive.toFile().deleteOnExit(); }
        }
    }

    // The mod loader's virtual class path isn't available in a separate JVM.
    static void writeWorker(Path archive) throws IOException {
        Class<?> worker = ClipboardImageWorker.class;
        String resource = worker.getName().replace('.', '/') + ".class";
        try (var jar = new JarOutputStream(Files.newOutputStream(archive));
             var bytes = worker.getResourceAsStream("/" + resource)) {
            if (bytes == null) throw new IOException("Missing image paste helper");
            jar.putNextEntry(new JarEntry(resource));
            bytes.transferTo(jar);
            jar.closeEntry();
        }
    }

    static byte[] receive(Process process, int limit, long deadline) throws IOException, InterruptedException {
        // Drain stdout while the encoder runs: even a small PNG can fill an OS pipe.
        var result = new FutureTask<byte[]>(() -> {
            try (var input = process.getInputStream()) {
                byte[] bytes = input.readNBytes(limit + 1);
                if (bytes.length > limit) throw new IOException("Oversized paste response");
                return bytes;
            }
        });
        try {
            if (limit < 1 || limit > MediaView.MAX_BYTES) throw new IOException("Invalid paste limit");
            remaining(deadline);
            try (var request = new DataOutputStream(process.getOutputStream())) {
                request.writeInt(limit);
            }
            Thread.startVirtualThread(result);
            byte[] bytes = result.get(remaining(deadline), TimeUnit.NANOSECONDS);
            if (!process.waitFor(remaining(deadline), TimeUnit.NANOSECONDS) || process.exitValue() != 0)
                throw new IOException("Image paste failed");
            return bytes.length == 0 ? null : bytes;
        } catch (TimeoutException | ExecutionException failure) {
            throw new IOException("Image paste unavailable", failure);
        } finally {
            try {
                // Windows keeps the helper JAR open briefly after termination was requested.
                if (process.isAlive()) process.destroyForcibly().waitFor(1, TimeUnit.SECONDS);
            } finally {
                result.cancel(true);
            }
        }
    }

    private static long remaining(long deadline) throws IOException, InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) throw new IOException("Image paste timed out");
        return nanos;
    }
}
