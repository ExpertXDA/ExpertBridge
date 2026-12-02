package dev.expertbridge.client;
import dev.expertbridge.api.UiLocalFolder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import java.nio.file.*;
/** Invoked only by a direct native click/key activation, never by document receipt. */
final class ClientLocalFolders {
 static boolean open(UiLocalFolder folder){var mc=Minecraft.getInstance();try{Path current=dev.expertbridge.core.UiLocalFolderPaths.prepare(mc.gameDirectory.toPath(),folder);net.minecraft.util.Util.getPlatform().openPath(current);return true;}catch(Exception unavailable){if(mc.player!=null)mc.player.displayClientMessage(Component.literal("Cannot open local content folder"),false);return false;}}
 private ClientLocalFolders(){}
}
