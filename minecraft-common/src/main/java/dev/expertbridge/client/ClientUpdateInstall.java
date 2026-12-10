package dev.expertbridge.client;

import com.sun.jna.NativeLibrary;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Shell32Util;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class ClientUpdateInstall {
    private ClientUpdateInstall() {}

    static void prepare(Path game, Path installed, ClientReleaseCheck.Offer offer) throws IOException {
        var owner = ProcessHandle.current();
        var info = owner.info();
        String executable = info.command().orElseThrow(() -> new IOException("Launcher command unavailable"));
        String[] command = launchCommand(executable, info);
        Path workingDirectory = Path.of("").toAbsolutePath();
        Path mods = game.toRealPath().resolve("mods");
        installed = Objects.requireNonNull(installed).toAbsolutePath().normalize();
        String installedHash = BridgeUpdateRestart.sha256(installed);
        BridgeUpdateRestart.verifyInstalled(mods, installed, installedHash);

        Path updates = game.toRealPath().resolve("expertbridge-updates");
        Files.createDirectories(updates);
        if (!Files.isDirectory(updates, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid update directory");
        Path stage = Files.createTempDirectory(updates, offer.version() + "-");
        Path downloaded = stage.resolve("update.part");
        try {
            ClientReleaseCheck.download(offer, downloaded);
            String helper = BridgeUpdateRestart.class.getName();
            String resource = helper.replace('.', '/') + ".class";
            Path helperFile = stage.resolve(resource);
            Files.createDirectories(helperFile.getParent());
            try (var input = BridgeUpdateRestart.class.getResourceAsStream("/" + resource)) {
                if (input == null) throw new IOException("Missing restart helper");
                Files.copy(input, helperFile);
            }
            Process restart = new ProcessBuilder(executable, "-cp", stage.toString(), helper)
                    .directory(workingDirectory.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                try (var output = new DataOutputStream(restart.getOutputStream())) {
                    output.writeLong(owner.pid());
                    output.writeLong(info.startInstant().orElseThrow(() -> new IOException("Missing launcher start time")).toEpochMilli());
                    output.writeUTF(stage.toString());
                    output.writeUTF(mods.toString());
                    output.writeUTF(installed.toString());
                    output.writeUTF(installedHash);
                    output.writeUTF(offer.sha256());
                    output.writeUTF(workingDirectory.toString());
                    output.writeInt(command.length);
                    for (String argument : command) output.writeUTF(argument);
                }
                int status = CompletableFuture.supplyAsync(() -> {
                    try { return restart.getInputStream().read(); }
                    catch (IOException failure) { return -1; }
                }).get(12, TimeUnit.SECONDS);
                restart.getInputStream().close();
                if (status != 1) throw new IOException("Restart helper could not validate the installation");
            } catch (Exception failure) {
                restart.destroyForcibly();
                throw new IOException("Could not prepare the Minecraft restart");
            }
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(downloaded);
            throw failure;
        }
    }

    private static String[] launchCommand(String executable, ProcessHandle.Info info) throws IOException {
        if (Platform.isWindows()) {
            var pointer = NativeLibrary.getInstance("kernel32").getFunction("GetCommandLineW").invokePointer(new Object[0]);
            if (pointer == null) throw new IOException("Windows launcher command unavailable");
            String[] arguments = Shell32Util.CommandLineToArgv(pointer.getWideString(0));
            if (arguments.length < 2) throw new IOException("Windows launcher arguments unavailable");
            arguments[0] = executable;
            return arguments;
        }
        var arguments = info.arguments().orElseThrow(() -> new IOException("Launcher arguments unavailable"));
        if (arguments.length == 0) throw new IOException("Launcher arguments unavailable");
        var command = new String[arguments.length + 1];
        command[0] = executable;
        System.arraycopy(arguments, 0, command, 1, arguments.length);
        return command;
    }
}
