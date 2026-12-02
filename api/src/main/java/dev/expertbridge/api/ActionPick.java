package dev.expertbridge.api;
import java.util.Objects;
/** Action-time native crosshair classification. A claim, never permission to act on a block. */
public record ActionPick(Kind kind,String dimension,int x,int y,int z){
 public enum Kind{MISS,BLOCK,ENTITY}
 public ActionPick{Objects.requireNonNull(kind);if(dimension==null||dimension.length()>192||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||Math.abs((long)x)>30000000||Math.abs((long)y)>30000000||Math.abs((long)z)>30000000||kind!=Kind.BLOCK&&(x!=0||y!=0||z!=0))throw new IllegalArgumentException("Action pick bounds");}
}
