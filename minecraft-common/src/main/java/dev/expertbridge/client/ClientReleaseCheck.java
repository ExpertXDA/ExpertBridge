package dev.expertbridge.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.expertbridge.core.ModVersion;

import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

final class ClientReleaseCheck {
    private static final String REPOSITORY = "ExpertXDA/ExpertBridge";
    private static final URI LATEST = URI.create("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");
    private static final String DOWNLOAD = "https://github.com/" + REPOSITORY + "/releases/download/";
    private static final Pattern STABLE = Pattern.compile("v?(?:0|[1-9][0-9]{0,8})(?:\\.(?:0|[1-9][0-9]{0,8})){2}");
    private static final Pattern SHA256 = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final Set<String> LOADERS = Set.of("fabric", "forge", "neoforge");
    private static final Set<String> ASSET_HOSTS = Set.of("release-assets.githubusercontent.com", "objects.githubusercontent.com");
    private static final int MAX_RELEASE_BYTES = 512 * 1024;
    private static final int MAX_INVENTORY_BYTES = 64 * 1024;
    private static final int MAX_JAR_BYTES = 128 * 1024 * 1024;

    record Offer(String version, Asset jar, String loader, String minecraft, String notes) {
        Offer(String version, Asset jar, String loader, String minecraft) {
            this(version, jar, loader, minecraft, "");
        }
        URI download() { return jar.download(); }
        String sha256() { return jar.digest().substring(7); }
    }
    record Asset(String name, String digest, URI download, int bytes) {}
    record Candidate(String version, Asset jar, Asset inventory, String notes) {}

    private ClientReleaseCheck() {}

    static Optional<Offer> check(String installed, String loader, String minecraft) throws IOException {
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        byte[] release = fetch(LATEST, MAX_RELEASE_BYTES, deadline, false);
        if (release == null) return Optional.empty();
        var candidate = candidate(new String(release, StandardCharsets.UTF_8), installed, loader);
        if (candidate.isEmpty()) return Optional.empty();
        var found = candidate.get();
        byte[] inventory = fetch(found.inventory().download(), MAX_INVENTORY_BYTES, deadline, true);
        if (inventory == null || !digest(inventory).equals(found.inventory().digest())) return Optional.empty();
        return verifyInventory(new String(inventory, StandardCharsets.UTF_8), found, loader, minecraft);
    }

    static Optional<Candidate> candidate(String body, String installed, String loader) {
        var release = object(JsonParser.parseString(body));
        if (release == null || !LOADERS.contains(loader)
                || !explicitFalse(release.get("draft")) || !explicitFalse(release.get("prerelease"))) return Optional.empty();
        String tag = string(release, "tag_name");
        if (!STABLE.matcher(tag).matches()) return Optional.empty();
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        if ("0.0.0-unversioned".equals(installed) || !ModVersion.older(installed, version)) return Optional.empty();

        String jarName = "expertbridge-" + version + "-" + loader + ".jar";
        var assets = release.get("assets");
        if (assets == null || !assets.isJsonArray()) return Optional.empty();
        var jar = uniqueAsset(assets, tag, jarName);
        var inventory = uniqueAsset(assets, tag, "INVENTORY.json");
        return jar != null && inventory != null ? Optional.of(new Candidate(version, jar, inventory, dev.expertbridge.core.ReleaseNotes.plain(string(release, "body")))) : Optional.empty();
    }

    static Optional<Offer> verifyInventory(String body, Candidate candidate, String loader, String minecraft) {
        var inventory = object(JsonParser.parseString(body));
        if (inventory == null || !minecraft.equals(string(inventory, "minecraft"))
                || !candidate.version().equals(string(inventory, "version"))) return Optional.empty();
        var jars = object(inventory.get("jars"));
        var jar = jars == null ? null : object(jars.get(loader));
        if (jar == null || !candidate.jar().name().equals(string(jar, "file"))
                || !candidate.jar().digest().equals("sha256:" + string(jar, "sha256"))) return Optional.empty();
        return Optional.of(new Offer(candidate.version(), candidate.jar(), loader, minecraft, candidate.notes()));
    }

    private static Asset uniqueAsset(JsonElement assets, String tag, String name) {
        Asset match = null;
        for (var entry : assets.getAsJsonArray()) {
            var asset = object(entry);
            if (asset == null || !name.equals(string(asset, "name"))) continue;
            String sha256 = string(asset, "digest");
            String url = DOWNLOAD + tag + "/" + name;
            int bytes = size(asset.get("size"));
            if (match != null || !"uploaded".equals(string(asset, "state"))
                    || !SHA256.matcher(sha256).matches() || !url.equals(string(asset, "browser_download_url"))
                    || bytes < 1 || bytes > (name.equals("INVENTORY.json") ? MAX_INVENTORY_BYTES : MAX_JAR_BYTES)) return null;
            match = new Asset(name, sha256, URI.create(url), bytes);
        }
        return match;
    }

    static void download(Offer offer, Path destination) throws IOException {
        long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
        var connection = open(offer.download(), "application/octet-stream", deadline);
        try {
            int status = connection.getResponseCode();
            if (redirect(status)) {
                URI target = assetRedirect(connection.getHeaderField("Location"));
                connection.disconnect();
                connection = open(target, "application/octet-stream", deadline);
                status = connection.getResponseCode();
            }
            if (status != 200) throw new IOException("Could not download the ExpertBridge JAR");
            var digest = sha256();
            try (var input = new DigestInputStream(connection.getInputStream(), digest);
                 var output = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW)) {
                var buffer = new byte[32 * 1024];
                int total = 0;
                for (int count; (count = input.read(buffer)) != -1;) {
                    total += count;
                    if (total > offer.jar().bytes() || System.nanoTime() - deadline >= 0)
                        throw new IOException("ExpertBridge download exceeded its budget");
                    output.write(buffer, 0, count);
                }
                if (total != offer.jar().bytes() || !offer.sha256().equals(HexFormat.of().formatHex(digest.digest())))
                    throw new IOException("ExpertBridge JAR checksum mismatch");
            }
            verifyJar(destination, offer);
        } finally {
            connection.disconnect();
        }
    }

    private static void verifyJar(Path file, Offer offer) throws IOException {
        try (var jar = new JarFile(file.toFile())) {
            String descriptor = switch (offer.loader()) {
                case "fabric" -> "fabric.mod.json";
                case "forge" -> "META-INF/mods.toml";
                case "neoforge" -> "META-INF/neoforge.mods.toml";
                default -> throw new IOException("Unsupported mod loader");
            };
            var build = jar.getJarEntry("assets/expertbridge/build.properties");
            if (jar.getJarEntry(descriptor) == null || build == null || build.getSize() < 1 || build.getSize() > 1024)
                throw new IOException("Unexpected ExpertBridge JAR contents");
            var version = new Properties();
            try (var stream = jar.getInputStream(build)) {
                version.load(stream);
            }
            if (!offer.version().equals(version.getProperty("version")))
                throw new IOException("ExpertBridge JAR version does not match the release");
        }
    }

    private static byte[] fetch(URI url, int limit, long deadline, boolean allowAssetRedirect) throws IOException {
        var connection = open(url, "application/vnd.github+json", deadline);
        try {
            int status = connection.getResponseCode();
            if (allowAssetRedirect && redirect(status))
                return fetch(assetRedirect(connection.getHeaderField("Location")), limit, deadline, false);
            if (status != 200) return null;
            try (var input = connection.getInputStream()) {
                var output = new ByteArrayOutputStream();
                var buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) {
                    if (output.size() + count > limit || System.nanoTime() - deadline >= 0)
                        throw new IOException("ExpertBridge update metadata exceeded its budget");
                    output.write(buffer, 0, count);
                }
                return output.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static HttpsURLConnection open(URI uri, String accept, long deadline) throws IOException {
        int timeoutMillis = (int) Math.min(5000, (deadline - System.nanoTime()) / 1_000_000);
        if (timeoutMillis <= 0) throw new IOException("ExpertBridge update check timed out");
        var connection = (HttpsURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(timeoutMillis);
        connection.setReadTimeout(timeoutMillis);
        connection.setRequestProperty("User-Agent", "ExpertBridge-Client-Update");
        connection.setRequestProperty("Accept", accept);
        return connection;
    }

    private static boolean redirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    static URI assetRedirect(String location) throws IOException {
        try {
            var target = URI.create(location == null ? "" : location);
            if ("https".equals(target.getScheme()) && target.getHost() != null && ASSET_HOSTS.contains(target.getHost())
                    && target.getUserInfo() == null && target.getFragment() == null
                    && (target.getPort() == -1 || target.getPort() == 443)) return target;
        } catch (IllegalArgumentException ignored) {
            // Discard malformed and unexpected redirect targets alike.
        }
        throw new IOException("Unexpected GitHub asset redirect");
    }

    private static String digest(byte[] bytes) {
        return "sha256:" + HexFormat.of().formatHex(sha256().digest(bytes));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static JsonObject object(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static String string(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static boolean explicitFalse(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && !value.getAsBoolean();
    }

    private static int size(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return -1;
        try { return value.getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException | NumberFormatException invalid) { return -1; }
    }
}
