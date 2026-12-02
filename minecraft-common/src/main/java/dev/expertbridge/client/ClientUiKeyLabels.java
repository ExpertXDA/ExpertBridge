package dev.expertbridge.client;
import dev.expertbridge.api.*;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import java.util.*;
/** Bounded presentation-only labels resolve local remappings at draw time. Never dispatch actions. */
final class ClientUiKeyLabels {
 private ClientUiKeyLabels(){}
 static String label(ActionId id){var action=ClientBridge.actions.get(id);if(action==null||ClientBridge.hidden(action))return InputConstants.UNKNOWN.getDisplayName().getString();var keys=ClientBridge.binding(action);if(keys.isEmpty())return InputConstants.UNKNOWN.getDisplayName().getString();var names=new ArrayList<String>();for(int key:keys){if(key== -9||key== -10)names.add(ClientBridge.keyName(key));else names.add((key<0?InputConstants.Type.MOUSE.getOrCreate(-key-1):InputConstants.Type.KEYSYM.getOrCreate(key)).getDisplayName().getString());}return String.join(" + ",names);}
 static String resolve(String text,Map<String,ActionId> bindings){return dev.expertbridge.core.UiKeyLabels.resolve(text,bindings,ClientUiKeyLabels::label);}

 static boolean closeKey(ActionId id,int key){if(key==256)return true;if(id==null)return false;var action=ClientBridge.actions.get(id);if(action==null||ClientBridge.hidden(action))return false;var keys=ClientBridge.binding(action);if(!keys.contains(key))return false;long window=Minecraft.getInstance().getWindow().handle();return keys.stream().allMatch(k->k==key||(k<0?org.lwjgl.glfw.GLFW.glfwGetMouseButton(window,-k-1):org.lwjgl.glfw.GLFW.glfwGetKey(window,k))==org.lwjgl.glfw.GLFW.GLFW_PRESS);}
}
