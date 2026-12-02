package dev.expertbridge.core;
/** Pure admission decision for physical buttons. No character keys or global attack override. */
public final class SceneButtonPolicy {private SceneButtonPolicy(){}public static boolean captures(boolean installed,int mask,int button,boolean focused,boolean screen,boolean overlay){return installed&&focused&&!screen&&!overlay&&button>=0&&button<8&&(mask&(1<<button))!=0;}}
