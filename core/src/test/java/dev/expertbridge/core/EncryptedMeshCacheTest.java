package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EncryptedMeshCacheTest {
    @TempDir Path dir;
    private static VisualMesh.Asset mesh() throws Exception {
        var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var png=new ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",png);
        return new VisualMesh.Asset(new ActionId("example:secret"),List.of(new VisualMesh.Part("body",List.of(
            new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(1,0,0,1,0),
            new VisualMesh.Vertex(0,1,0,0,1)),List.of(new VisualMesh.Triangle(0,1,2)))),
            new VisualMesh.Png(1,1,png.toByteArray()));
    }
    @Test void persistsEncryptedAndRejectsTamperingAndWrongKeys() throws Exception {
        var mesh=mesh();byte[] plain=VisualMeshCodec.encode(mesh);String hash=VisualMeshAssembly.sha256(plain);
        Path cache=dir.resolve("cache"),key=dir.resolve("keys/key");
        new EncryptedMeshCache(cache,key).put(mesh);
        byte[] stored=Files.readAllBytes(cache.resolve(hash+".ebmc"));
        assertFalse(Arrays.equals(plain,stored));
        assertArrayEquals(plain,VisualMeshCodec.encode(new EncryptedMeshCache(cache,key).get(hash).orElseThrow()));
        assertTrue(new EncryptedMeshCache(cache,dir.resolve("other/key")).get(hash).isEmpty());
        stored[stored.length-1]^=1;Files.write(cache.resolve(hash+".ebmc"),stored);
        assertTrue(new EncryptedMeshCache(cache,key).get(hash).isEmpty());
    }
    @Test void arbitraryResourceIsEncryptedAndSurvivesRestart() throws Exception {
        var cache = new EncryptedMeshCache(dir.resolve("bundle"), dir.resolve("key"));
        byte[] data = new byte[80000]; new Random(3).nextBytes(data);
        String hash = VisualMeshAssembly.sha256(data);
        cache.putBytes(data);
        assertNotEquals(java.util.HexFormat.of().formatHex(data), java.util.HexFormat.of().formatHex(Files.readAllBytes(dir.resolve("bundle").resolve(hash + ".ebmc"))));
        assertArrayEquals(data, new EncryptedMeshCache(dir.resolve("bundle"), dir.resolve("key")).getBytes(hash).orElseThrow());
        assertTrue(cache.hashes().contains(hash));
    }
}
