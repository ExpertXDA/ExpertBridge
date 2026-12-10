package dev.expertbridge.client;

import java.io.DataInputStream;
import java.security.DigestInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/** Standalone helper that runs with just the JDK, after Minecraft releases the installed JAR. */
public final class BridgeUpdateRestart {
    private BridgeUpdateRestart() {}

    public static void main(String[] ignored) {
        try (var input = new DataInputStream(System.in)) {
            long parent = input.readLong();
            long parentStart = input.readLong();
            Path directory = Path.of(input.readUTF());
            Path mods = Path.of(input.readUTF());
            Path installed = Path.of(input.readUTF());
            String installedHash = input.readUTF();
            String updateHash = input.readUTF();
            Path workingDirectory = Path.of(input.readUTF());
            int count = input.readInt();
            if (count < 2 || count > 2048) return;
            var command = new ArrayList<String>(count);
            for (int i = 0; i < count; i++) command.add(input.readUTF());
            Path update = directory.resolve("update.part");
            verifyInstalled(mods, installed, installedHash);
            if (!matches(update, updateHash) || !Files.isDirectory(workingDirectory)) return;
            var owner = ProcessHandle.of(parent).filter(handle -> handle.info().startInstant()
                    .map(time -> time.toEpochMilli() == parentStart).orElse(false));
            if (owner.isEmpty()) return;
            System.out.write(1);
            System.out.flush();
            owner.get().onExit().get(90, TimeUnit.SECONDS);
            installAndRestart(directory, mods, installed, installedHash, update, updateHash, workingDirectory, command);
        } catch (Exception ignoredFailure) {
            // Do not expose the original launch command or launcher arguments.
        }
    }

    private static void installAndRestart(Path directory, Path mods, Path installed, String installedHash,
                                          Path update, String updateHash, Path workingDirectory,
                                          ArrayList<String> command) {
        var backup = directory.resolve(installed.getFileName().toString() + ".bak");
        var result = directory.resolve("result.txt");
        boolean replaced = false;
        try (var channel = FileChannel.open(directory.getParent().resolve(".install.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
             var lock = channel.lock()) {
            verifyInstalled(mods, installed, installedHash);
            if (!matches(update, updateHash)) throw new IOException("Update changed while waiting");
            Files.copy(installed, backup);
            Files.move(update, installed, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            replaced = true;
            var restart = launch(workingDirectory, command);
            if (restart.waitFor(10, TimeUnit.SECONDS) && restart.exitValue() != 0)
                throw new IOException("Updated game exited during launch");
            report(result, "Updated and restarted.");
        } catch (Exception failure) {
            try {
                if (replaced) Files.move(backup, installed, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                launch(workingDirectory, command);
                report(result, "The update failed. Relaunched the previous installation.");
            } catch (IOException | RuntimeException rollbackFailure) {
                report(result, "Could not restart Minecraft. The previous JAR is saved here if it was replaced.");
            }
        }
    }

    private static Process launch(Path directory, ArrayList<String> command) throws IOException {
        return new ProcessBuilder(command).directory(directory.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    private static void report(Path result, String message) {
        try { Files.writeString(result, message + '\n'); }
        catch (IOException ignored) { }
    }

    static void verifyInstalled(Path mods, Path installed, String expected) throws IOException {
        if (!mods.equals(mods.toRealPath()) || !mods.equals(installed.getParent())
                || !installed.getFileName().toString().endsWith(".jar") || !matches(installed, expected))
            throw new IOException("ExpertBridge JAR is not a regular file in the active mods directory");
    }

    private static boolean matches(Path path, String sha256) throws IOException {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && sha256(path).equals(sha256);
    }

    static String sha256(Path path) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var stream = new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), digest)) {
                stream.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
