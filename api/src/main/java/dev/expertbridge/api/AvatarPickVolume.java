package dev.expertbridge.api;
import java.util.*;
/** Owner-authored hit regions in the segmented humanoid rig's model-pixel space. */
public record AvatarPickVolume(List<Node> nodes,List<Box> boxes,float reach) {
 public record Node(int parent,String bone,float x,float y,float z,boolean viewAngles){public Node{if(parent< -1||bone==null||!bone.matches("[a-z][a-z0-9_]{0,47}"))throw new IllegalArgumentException("Pick node");for(float v:new float[]{x,y,z})AvatarFreeTouches.bound(v,-64,64);}}
 public record Box(int node,int zone,int side,float minX,float minY,float minZ,float maxX,float maxY,float maxZ,float slimMinX,float slimMaxX){public Box{if(node<0||zone< -1||zone>127||side!= -1&&side!=1)throw new IllegalArgumentException("Pick box identity");for(float v:new float[]{minX,minY,minZ,maxX,maxY,maxZ,slimMinX,slimMaxX})AvatarFreeTouches.bound(v,-64,64);if(minX>maxX||minY>maxY||minZ>maxZ||slimMinX>slimMaxX)throw new IllegalArgumentException("Pick box bounds");}}
 public static final AvatarPickVolume EMPTY=new AvatarPickVolume(List.of(),List.of(),3);
 public AvatarPickVolume{nodes=List.copyOf(nodes);boxes=List.copyOf(boxes);if(nodes.size()>32||boxes.size()>64)throw new IllegalArgumentException("Pick volume budget");AvatarFreeTouches.bound(reach,.01f,6);for(int i=0;i<nodes.size();i++)if(nodes.get(i).parent()>=i)throw new IllegalArgumentException("Pick hierarchy cycle");for(var b:boxes)if(b.node()>=nodes.size())throw new IllegalArgumentException("Pick box node");}
}
