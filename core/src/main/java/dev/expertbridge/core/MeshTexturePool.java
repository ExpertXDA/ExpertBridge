package dev.expertbridge.core;

import java.util.*;
import java.util.function.*;

/** Render-thread-owned hash-addressed resource references; disposal occurs after the last owner. */
public final class MeshTexturePool<T> {
    public record Lease<T>(String hash, T resource, int bytes) {}
    private static final class Entry<T> {
        final Lease<T> lease; int references=1;
        Entry(Lease<T> lease) { this.lease=lease; }
    }
    private final Map<String,Entry<T>> entries=new HashMap<>();
    private final int maxCount,maxBytes;
    private int bytes;
    public MeshTexturePool(int maxCount,int maxBytes) { this.maxCount=maxCount; this.maxBytes=maxBytes; }
    public Lease<T> acquire(String hash,int size,Supplier<T> create) {
        var existing=entries.get(hash);
        if(existing!=null) {
            if(existing.lease.bytes()!=size) throw new IllegalArgumentException("Texture hash/size conflict");
            existing.references++; return existing.lease;
        }
        if(size<1 || entries.size()>=maxCount || (long)bytes+size>maxBytes) return null;
        var lease=new Lease<>(hash,Objects.requireNonNull(create.get()),size);
        entries.put(hash,new Entry<>(lease)); bytes+=size; return lease;
    }
    public void release(Lease<T> lease,Consumer<T> dispose) {
        var entry=entries.get(lease.hash());
        if(entry==null || entry.lease!=lease) throw new IllegalStateException("Unknown texture lease");
        if(--entry.references==0) { entries.remove(lease.hash()); bytes-=lease.bytes(); dispose.accept(lease.resource()); }
    }
    public void clear(Consumer<T> dispose) {
        for(var entry:entries.values()) dispose.accept(entry.lease.resource());
        entries.clear(); bytes=0;
    }
    public int size() { return entries.size(); }
    public int bytes() { return bytes; }
}
