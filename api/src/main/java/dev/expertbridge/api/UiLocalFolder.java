package dev.expertbridge.api;
/** User-click-only folder button constrained to mods/<owning namespace>/... . No arbitrary paths. */
public record UiLocalFolder(String relativePath) implements UiDocument.Control {
 public UiLocalFolder{if(relativePath==null||relativePath.length()>192||!relativePath.matches("mods/[a-z0-9_.-]+(?:/[a-zA-Z0-9_-]+){1,6}")||relativePath.contains(".."))throw new IllegalArgumentException("Local content folder");}
}
