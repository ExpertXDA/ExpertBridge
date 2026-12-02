package dev.expertbridge.core;

import java.io.*;
import java.util.zip.ZipInputStream;

/** Bounded capability preflight. Full authenticated client validation remains authoritative. */
public final class ResourceBundleFormat {
    private ResourceBundleFormat() {}
    public static boolean requiresPcmResources(byte[] archive){
        if(archive.length<4||archive[0]!='P'||archive[1]!='K')return false;
        long total=0;int entries=0;byte[] buffer=new byte[8192];
        try(var zip=new ZipInputStream(new ByteArrayInputStream(archive))){for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry()){
            if(++entries>2048||entry.getName().length()>256||entry.getName().startsWith("media/"))return true;
            for(int n;(n=zip.read(buffer))!=-1;)if((total+=n)>32L*1024*1024)return true;
        }}catch(IOException invalid){return true;}return false;
    }
    public static boolean requiresGuiResources(byte[] archive) {
        if(archive.length<4 || archive[0]!='P' || archive[1]!='K') return false;
        long total=0; int entries=0; byte[] buffer=new byte[8192];
        try(var zip=new ZipInputStream(new ByteArrayInputStream(archive))) {
            for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry()) {
                if(++entries>2048 || entry.getName().length()>256) return true;
                if(entry.getName().startsWith("assets/")) return true;
                for(int n;(n=zip.read(buffer))!=-1;) if((total+=n)>32L*1024*1024)return true;
            }
        } catch(IOException invalid) { return true; }
        return false;
    }
}
