package dev.expertbridge.paper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.expertbridge.core.ModVersion;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.PluginDescriptionFile;

import javax.net.ssl.HttpsURLConnection;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.jar.JarFile;

final class GitHubBridgeReleases {
    static final String REPOSITORY = "ExpertXDA/ExpertBridge";
    private static final URI API = URI.create("https://api.github.com/repos/" + REPOSITORY + "/releases/");
    private static final String PAGE = "https://github.com/" + REPOSITORY + "/releases/tag/";
    private static final Pattern VERSION = Pattern.compile("(?:0|[1-9][0-9]{0,8})(?:\\.(?:0|[1-9][0-9]{0,8})){2}");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final int MAX_JAR_BYTES = 32 * 1024 * 1024;
    private static final int MAX_RELEASE_BYTES = 1024 * 1024;

    record Release(String version, URI page, Asset asset, String notes) {
        Release(String version, URI page, Asset asset) { this(version, page, asset, ""); }
    }
    record Asset(long id, int bytes, String sha256) {}

    private final String token;

    GitHubBridgeReleases(String token) {
        this.token = token == null ? "" : token.trim();
    }

    Optional<Release> latest(String installed) throws IOException {
        var connection = open(API.resolve("latest"), "application/vnd.github+json", true);
        try {
            int status = connection.getResponseCode();
            if (status == 404) return Optional.empty();
            if (status != 200) throw new IOException("GitHub release check returned HTTP " + status);
            try (var input = connection.getInputStream()) {
                return parseRelease(readBounded(input, MAX_RELEASE_BYTES, Duration.ofSeconds(15)), installed);
            }
        } finally {
            connection.disconnect();
        }
    }

    static Optional<Release> parseRelease(String body, String installed) throws IOException {
        try {
            var json = JsonParser.parseString(body).getAsJsonObject();
            if (!Boolean.FALSE.equals(flag(json, "draft")) || !Boolean.FALSE.equals(flag(json, "prerelease")))
                return Optional.empty();
            String tag = string(json, "tag_name");
            String version = tag.startsWith("v") ? tag.substring(1) : tag;
            if (!VERSION.matcher(version).matches() || !ModVersion.older(installed, version)) return Optional.empty();
            Asset paper = null;
            boolean paperSeen = false;
            var assets = json.getAsJsonArray("assets");
            if (assets != null) {
                for (var entry : assets) {
                    if (!entry.isJsonObject()) continue;
                    var asset = entry.getAsJsonObject();
                    if (!string(asset, "name").equals("expertbridge-paper-" + version + ".jar")) continue;
                    if (paperSeen) throw new IOException("Multiple Paper JAR assets for the release");
                    paperSeen = true;
                    String digest = string(asset, "digest");
                    long bytes = positiveInteger(asset, "size");
                    long id = positiveInteger(asset, "id");
                    if (string(asset, "state").equals("uploaded") && DIGEST.matcher(digest).matches()
                            && bytes > 0 && bytes <= MAX_JAR_BYTES && id > 0)
                        paper = new Asset(id, (int) bytes, digest.substring(7));
                }
            }
            return Optional.of(new Release(version, URI.create(PAGE + tag), paper, dev.expertbridge.core.ReleaseNotes.plain(string(json, "body"))));
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException | com.google.gson.JsonParseException e) {
            throw new IOException("Invalid GitHub release response", e);
        }
    }

    static Optional<URI> installedReleasePage(String version) {
        return isStableVersion(version) ? Optional.of(URI.create(PAGE + "v" + version)) : Optional.empty();
    }

    static boolean isStableVersion(String version) {
        return version != null && VERSION.matcher(version).matches();
    }

    void download(Release release, Path destination) throws IOException {
        if (release.asset() == null) throw new IOException("The release has no verified standalone Paper JAR");
        var connection = open(API.resolve("assets/" + release.asset().id()), "application/octet-stream", true);
        try {
            int status = connection.getResponseCode();
            if (status == 302) {
                URI target = assetRedirect(connection.getHeaderField("Location"));
                connection.disconnect();
                connection = open(target, "application/octet-stream", false);
                status = connection.getResponseCode();
            }
            if (status != 200) throw new IOException("GitHub asset download returned HTTP " + status);
            try (var source = connection.getInputStream()) {
                writeVerified(source, destination, release);
            }
        } finally {
            connection.disconnect();
        }
    }

    static URI assetRedirect(String location) throws IOException {
        try {
            URI uri = URI.create(location == null ? "" : location);
            String host = uri.getHost();
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getUserInfo() == null && uri.getFragment() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && ("release-assets.githubusercontent.com".equalsIgnoreCase(host)
                        || "objects.githubusercontent.com".equalsIgnoreCase(host))) return uri;
        } catch (IllegalArgumentException ignored) {
            // Report the same failure for invalid locations without logging the signed URL.
        }
        throw new IOException("GitHub redirected the asset to an unexpected endpoint");
    }

    static void writeVerified(InputStream source, Path destination, Release release) throws IOException {
        var digest = sha256();
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        int size = 0;
        try (var input = new DigestInputStream(source, digest); var output = Files.newOutputStream(destination)) {
            var buffer = new byte[16384];
            for (int count; (count = input.read(buffer)) != -1;) {
                size += count;
                if (size > release.asset().bytes() || System.nanoTime() - deadline >= 0 || Thread.currentThread().isInterrupted())
                    throw new IOException("Update exceeded its size or time budget");
                output.write(buffer, 0, count);
            }
        }
        if (size != release.asset().bytes() || !HexFormat.of().formatHex(digest.digest()).equals(release.asset().sha256()))
            throw new IOException("Update size or SHA-256 does not match GitHub");
    }

    static void verifyJar(Path jar, String version, String apiVersion) throws IOException {
        try (var archive = new JarFile(jar.toFile())) {
            var metadata = archive.getJarEntry("plugin.yml");
            if (metadata == null || metadata.getSize() < 1 || metadata.getSize() > 16384
                    || archive.getJarEntry("dev/expertbridge/paper/BridgePlugin.class") == null)
                throw new IOException("The asset is not an ExpertBridge Paper plugin");
            try (var input = archive.getInputStream(metadata)) {
                var yaml = readBounded(input, 16384, Duration.ofSeconds(2));
                var description = new PluginDescriptionFile(new java.io.StringReader(yaml));
                if (!"ExpertBridge".equals(description.getName()) || !version.equals(description.getVersion())
                        || !java.util.Objects.equals(apiVersion, description.getAPIVersion())
                        || !"dev.expertbridge.paper.BridgePlugin".equals(description.getMain()))
                    throw new IOException("Paper plugin metadata does not match the release");
            }
        } catch (InvalidDescriptionException e) {
            throw new IOException("Invalid Paper plugin metadata", e);
        }
    }

    static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private HttpsURLConnection open(URI uri, String accept, boolean authenticated) throws IOException {
        var connection = (HttpsURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestProperty("User-Agent", "ExpertBridge-Server-Updater");
        connection.setRequestProperty("Accept", accept);
        if (authenticated) {
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
        }
        return connection;
    }

    private static String readBounded(InputStream input, int limit, Duration timeout) throws IOException {
        var output = new java.io.ByteArrayOutputStream();
        long deadline = System.nanoTime() + timeout.toNanos();
        var buffer = new byte[8192];
        for (int count; (count = input.read(buffer)) != -1;) {
            if (output.size() + count > limit || System.nanoTime() - deadline >= 0 || Thread.currentThread().isInterrupted())
                throw new IOException("Update metadata exceeded its size or time budget");
            output.write(buffer, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    private static String string(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static Boolean flag(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() ? value.getAsBoolean() : null;
    }

    private static long positiveInteger(JsonObject object, String key) {
        var value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return -1;
        try { return value.getAsBigDecimal().longValueExact(); }
        catch (ArithmeticException | NumberFormatException e) { return -1; }
    }
}
