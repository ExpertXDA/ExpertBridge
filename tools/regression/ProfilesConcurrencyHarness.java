import dev.expertbridge.core.Profiles;
import dev.expertbridge.api.*;
import java.io.*;
import java.net.URI;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.nio.file.spi.FileSystemProvider;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Real Profiles and real atomic file I/O, with a test-only provider barrier at move. */
public final class ProfilesConcurrencyHarness {
    static int checks;
    static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        boolean fixed = Boolean.parseBoolean(args[0]);
        Path root = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(root);
        GateProvider provider = new GateProvider();
        Path path = provider.wrap(root.resolve("profiles.properties"));
        Profiles profiles = new Profiles(path);
        ActionDefinition action = new ActionDefinition(new ActionId("fixture:profile"), "fixture",
                "Profile fixture", "Profile fixture", Set.of(EventType.PRESS), List.of(71), Scope.BACKEND);
        profiles.trust("before", "net", true);
        profiles.bind("before", "net", "one", action, List.of(72));
        profiles.hide("before", "net", "one", action, true);
        check(profiles.trusted("before", "net"), "initial trust");
        ExecutorService tasks = Executors.newFixedThreadPool(3);
        try {
            provider.entered = new CountDownLatch(1);
            provider.release = new CountDownLatch(1);
            Future<?> writer = tasks.submit(() -> {
                try { profiles.trust("after", "net", true); }
                catch (IOException error) { throw new UncheckedIOException(error); }
            });
            check(provider.entered.await(2, TimeUnit.SECONDS), "writer reached real atomic replacement");
            CountDownLatch readerStarted = new CountDownLatch(1);
            Future<Boolean> reader = tasks.submit(() -> {
                readerStarted.countDown();
                return profiles.trusted("before", "net") && !profiles.trusted("after", "net")
                        && profiles.binding("before", "net", "one", action).equals(List.of(72))
                        && profiles.hidden("before", "net", "one", action)
                        && profiles.timing("double", 250)==250;
            });
            check(readerStarted.await(2, TimeUnit.SECONDS), "reader scheduled");
            boolean blocked = false;
            try { check(reader.get(200, TimeUnit.MILLISECONDS), "pending write cannot leak speculative values"); }
            catch (TimeoutException expected) { blocked = true; }
            finally { provider.release.countDown(); }
            writer.get(3, TimeUnit.SECONDS);
            reader.get(3, TimeUnit.SECONDS);
            check(blocked != fixed, "baseline blocks; fixed does not block on in-flight disk replacement");
            check(profiles.trusted("after", "net"), "published after successful replacement");
            check(new Profiles(path).trusted("after", "net"), "durable replacement reloads");
            provider.entered = null; provider.release = null;

            provider.failNext = true;
            try { profiles.trust("failed", "net", true); throw new AssertionError("missing failure"); }
            catch (IOException expected) { checks++; }
            check(!profiles.trusted("failed", "net"), "failed replacement keeps last good snapshot");
            check(!new Profiles(path).trusted("failed", "net"), "failed replacement keeps durable snapshot");
            profiles.trust("retry", "net", true);
            check(profiles.trusted("retry", "net"), "retry succeeds");

            List<Future<?>> all = new ArrayList<>();
            for (int i=0; i<100; i++) {
                final int id = i;
                all.add(tasks.submit(() -> {
                    try { profiles.trust("parallel"+id, "net", true); }
                    catch (IOException error) { throw new UncheckedIOException(error); }
                }));
            }
            for (Future<?> future : all) future.get(15, TimeUnit.SECONDS);
            Profiles reloaded = new Profiles(path);
            for (int i=0; i<100; i++) {
                check(profiles.trusted("parallel"+i, "net"), "no lost in-memory updates "+i);
                check(reloaded.trusted("parallel"+i, "net"), "no lost durable updates "+i);
            }
            check(provider.maxWriters.get()==1, "disk writers serialize");
            profiles.reset("before", "net", "one", action);
            check(profiles.binding("before", "net", "one", action).equals(List.of(71)), "reset survives refactor");
            Path future = root.resolve("future.properties");
            Files.writeString(future, "schema=999\n");
            try {new Profiles(provider.wrap(future)); throw new AssertionError("future schema accepted");}
            catch(IOException expected){checks++;}
            check(Files.readString(future).equals("schema=999\n"), "unsupported schema untouched");
            try (var files=Files.list(root)) {
                check(files.filter(p -> p.getFileName().toString().endsWith(".tmp")).count()==0,
                        "temporary files cleaned on success and failure");
            }
            System.out.println("PASS fixed="+fixed+" checks="+checks+" blockedWhileDiskPending="+blocked);
        } finally {
            if (provider.release!=null) provider.release.countDown();
            tasks.shutdown();
            check(tasks.awaitTermination(5, TimeUnit.SECONDS), "test threads stopped");
        }
    }

    static final class GateProvider extends FileSystemProvider {
        final FileSystemProvider delegate = FileSystems.getDefault().provider();
        final GateFs fs = new GateFs(this);
        volatile CountDownLatch entered, release;
        volatile boolean failNext;
        final AtomicInteger writers=new AtomicInteger(), maxWriters=new AtomicInteger();
        Path wrap(Path path) { return new GatePath(path,fs); }
        static Path unwrap(Path path) { return path instanceof GatePath gp?gp.path:path; }
        public String getScheme(){return "gate";}
        public FileSystem newFileSystem(URI uri,Map<String,?> env){throw new UnsupportedOperationException();}
        public FileSystem getFileSystem(URI uri){return fs;}
        public Path getPath(URI uri){throw new UnsupportedOperationException();}
        public InputStream newInputStream(Path p,OpenOption... o)throws IOException{return delegate.newInputStream(unwrap(p),o);}
        public OutputStream newOutputStream(Path p,OpenOption... o)throws IOException{return delegate.newOutputStream(unwrap(p),o);}
        public SeekableByteChannel newByteChannel(Path p,Set<? extends OpenOption> o,FileAttribute<?>... a)throws IOException{return delegate.newByteChannel(unwrap(p),o,a);}
        public FileChannel newFileChannel(Path p,Set<? extends OpenOption> o,FileAttribute<?>... a)throws IOException{return delegate.newFileChannel(unwrap(p),o,a);}
        public DirectoryStream<Path> newDirectoryStream(Path p,DirectoryStream.Filter<? super Path> f)throws IOException{throw new UnsupportedOperationException();}
        public void createDirectory(Path p,FileAttribute<?>... a)throws IOException{delegate.createDirectory(unwrap(p),a);}
        public void delete(Path p)throws IOException{delegate.delete(unwrap(p));}
        public void copy(Path s,Path t,CopyOption...o)throws IOException{delegate.copy(unwrap(s),unwrap(t),o);}
        public void move(Path s,Path t,CopyOption...o)throws IOException{
            int active=writers.incrementAndGet();maxWriters.accumulateAndGet(active,Math::max);
            try {
                CountDownLatch signal=entered, gate=release;
                if(signal!=null&&gate!=null){signal.countDown();try{if(!gate.await(5,TimeUnit.SECONDS))throw new IOException("test gate timed out");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}}
                if(failNext){failNext=false;throw new IOException("injected atomic replacement failure");}
                delegate.move(unwrap(s),unwrap(t),o);
            } finally {writers.decrementAndGet();}
        }
        public boolean isSameFile(Path a,Path b)throws IOException{return delegate.isSameFile(unwrap(a),unwrap(b));}
        public boolean isHidden(Path p)throws IOException{return delegate.isHidden(unwrap(p));}
        public FileStore getFileStore(Path p)throws IOException{return delegate.getFileStore(unwrap(p));}
        public void checkAccess(Path p,AccessMode...m)throws IOException{delegate.checkAccess(unwrap(p),m);}
        public <V extends FileAttributeView> V getFileAttributeView(Path p,Class<V> t,LinkOption...o){return delegate.getFileAttributeView(unwrap(p),t,o);}
        public <A extends BasicFileAttributes>A readAttributes(Path p,Class<A>t,LinkOption...o)throws IOException{return delegate.readAttributes(unwrap(p),t,o);}
        public Map<String,Object>readAttributes(Path p,String a,LinkOption...o)throws IOException{return delegate.readAttributes(unwrap(p),a,o);}
        public void setAttribute(Path p,String a,Object v,LinkOption...o)throws IOException{delegate.setAttribute(unwrap(p),a,v,o);}
    }
    static final class GateFs extends FileSystem {
        final GateProvider provider;
        GateFs(GateProvider p){provider=p;}
        public FileSystemProvider provider(){return provider;}
        public void close(){}
        public boolean isOpen(){return true;}
        public boolean isReadOnly(){return false;}
        public String getSeparator(){return FileSystems.getDefault().getSeparator();}
        public Iterable<Path> getRootDirectories(){return List.of();}
        public Iterable<FileStore> getFileStores(){return FileSystems.getDefault().getFileStores();}
        public Set<String> supportedFileAttributeViews(){return FileSystems.getDefault().supportedFileAttributeViews();}
        public Path getPath(String first,String...more){return provider.wrap(Path.of(first,more));}
        public PathMatcher getPathMatcher(String s){return FileSystems.getDefault().getPathMatcher(s);}
        public UserPrincipalLookupService getUserPrincipalLookupService(){return FileSystems.getDefault().getUserPrincipalLookupService();}
        public WatchService newWatchService()throws IOException{throw new UnsupportedOperationException();}
    }
    static final class GatePath implements Path {
        final Path path; final GateFs fs;
        GatePath(Path p,GateFs f){path=p;fs=f;}
        Path wrap(Path p){return p==null?null:new GatePath(p,fs);}
        public FileSystem getFileSystem(){return fs;}
        public boolean isAbsolute(){return path.isAbsolute();}
        public Path getRoot(){return wrap(path.getRoot());}
        public Path getFileName(){return wrap(path.getFileName());}
        public Path getParent(){return wrap(path.getParent());}
        public int getNameCount(){return path.getNameCount();}
        public Path getName(int i){return wrap(path.getName(i));}
        public Path subpath(int a,int b){return wrap(path.subpath(a,b));}
        public boolean startsWith(Path p){return path.startsWith(GateProvider.unwrap(p));}
        public boolean endsWith(Path p){return path.endsWith(GateProvider.unwrap(p));}
        public Path normalize(){return wrap(path.normalize());}
        public Path resolve(Path p){return wrap(path.resolve(GateProvider.unwrap(p)));}
        public Path relativize(Path p){return wrap(path.relativize(GateProvider.unwrap(p)));}
        public URI toUri(){return path.toUri();}
        public Path toAbsolutePath(){return wrap(path.toAbsolutePath());}
        public Path toRealPath(LinkOption...o)throws IOException{return wrap(path.toRealPath(o));}
        public WatchKey register(WatchService w,WatchEvent.Kind<?>[] e,WatchEvent.Modifier...m)throws IOException{throw new UnsupportedOperationException();}
        public int compareTo(Path p){return path.compareTo(GateProvider.unwrap(p));}
        public boolean equals(Object o){return o instanceof GatePath p&&path.equals(p.path)&&fs==p.fs;}
        public int hashCode(){return path.hashCode();}
        public String toString(){return path.toString();}
    }
}
