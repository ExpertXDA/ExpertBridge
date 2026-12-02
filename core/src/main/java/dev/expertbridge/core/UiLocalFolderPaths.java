package dev.expertbridge.core;
import dev.expertbridge.api.UiLocalFolder;
import java.nio.file.*;import java.io.IOException;
/** User-activated content folder preparation; caller must never invoke while receiving a UI packet. */
public final class UiLocalFolderPaths {
 private UiLocalFolderPaths(){}
 public static Path prepare(Path gameDirectory,UiLocalFolder folder)throws IOException{Path root=gameDirectory.toRealPath(),current=root;for(String part:folder.relativePath().split("/")){current=current.resolve(part);if(Files.isSymbolicLink(current))throw new IOException("Symbolic content path");if(!Files.exists(current,LinkOption.NOFOLLOW_LINKS))Files.createDirectory(current);if(!Files.isDirectory(current,LinkOption.NOFOLLOW_LINKS))throw new IOException("Not a content directory");current=current.toRealPath();if(!current.startsWith(root))throw new IOException("Content path boundary");}return current;}
}
