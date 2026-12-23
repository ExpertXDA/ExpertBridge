package dev.expertbridge.core;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class MeshTexturePoolTest {
    @Test void lookupRetainsOnlyTheCurrentTextureWithTheSameSize() {
        var pool = new MeshTexturePool<String>(1, 4);
        var disposed = new ArrayList<String>();
        assertNull(pool.acquireExisting("shared", 4));
        var first = pool.acquire("shared", 4, () -> "texture");
        assertThrows(IllegalArgumentException.class, () -> pool.acquireExisting("shared", 8));
        var reused = pool.acquireExisting("shared", 4);
        assertSame(first, reused);
        pool.release(first, disposed::add);
        assertTrue(disposed.isEmpty());
        pool.release(reused, disposed::add);
        assertEquals(List.of("texture"), disposed);
        assertNull(pool.acquireExisting("shared", 4));
    }
    @Test void equalTexturesDecodeOnceAndSurviveUntilLastAssetReleases() {
        var pool=new MeshTexturePool<String>(2,8);var disposed=new ArrayList<String>();
        var first=pool.acquire("a",4,()->"texture");
        var second=pool.acquire("a",4,()->{throw new AssertionError("decoded twice");});
        assertSame(first,second);assertEquals(4,pool.bytes());
        pool.release(first,disposed::add);assertTrue(disposed.isEmpty());assertEquals(1,pool.size());
        pool.release(second,disposed::add);assertEquals(List.of("texture"),disposed);assertEquals(0,pool.bytes());
    }
    @Test void failuresAndBudgetRejectionDoNotLeakAndClearDisposesEachTextureOnce() {
        var pool=new MeshTexturePool<String>(1,4);var disposed=new ArrayList<String>();
        assertThrows(IllegalArgumentException.class,()->pool.acquire("bad",4,()->{throw new IllegalArgumentException();}));
        assertEquals(0,pool.bytes());pool.acquire("a",4,()->"one");pool.acquire("a",4,()->"duplicate");
        assertNull(pool.acquire("b",4,()->"two"));pool.clear(disposed::add);
        assertEquals(List.of("one"),disposed);assertEquals(0,pool.size());
    }
}
