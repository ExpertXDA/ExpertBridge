package dev.expertbridge.client;
import java.io.*;import java.util.*;import org.objectweb.asm.*;import org.objectweb.asm.tree.*;
/** Physical interpolation clock contract across receive -> shared install. Not a visual sampler test. */
public final class ClockBytecodeChecks {
 private static final String INSTALL="(JLdev/expertbridge/api/AvatarConstraints$Grant;Ldev/expertbridge/core/AvatarConstraintWire$RelativeSet;Ldev/expertbridge/api/PeerPoseProgram$Pair;Ldev/expertbridge/api/PeerPoseProgram$Advanced;Ldev/expertbridge/api/PeerPoseProgram$Rooted;)V";
 static ClassNode read()throws IOException{try(var in=ClockBytecodeChecks.class.getClassLoader().getResourceAsStream("dev/expertbridge/client/ClientAvatarPeerControl.class")){if(in==null)throw new AssertionError("Missing actual class");var c=new ClassNode();new ClassReader(in).accept(c,0);return c;}}
 static MethodNode method(ClassNode c,String name,String desc){return c.methods.stream().filter(m->m.name.equals(name)&&m.desc.equals(desc)).findFirst().orElseThrow();}
 static void validate(ClassNode c){
  MethodNode now=method(c,"now","(F)D");int bridge=0,div=0,fifty=0;
  for(var i:now.instructions){if(i instanceof MethodInsnNode m){if(!m.owner.equals("dev/expertbridge/client/ClientBridge")||!m.name.equals("now")||!m.desc.equals("()J"))throw new AssertionError("Unexpected clock call");bridge++;}if(i.getOpcode()==Opcodes.DDIV)div++;if(i instanceof LdcInsnNode l&&Double.valueOf(50).equals(l.cst))fifty++;}
  if(bridge!=1||div!=1||fifty!=1)throw new AssertionError("Clock shape");
  var opcodes=new ArrayList<Integer>();for(var i:now.instructions)if(i.getOpcode()>=0)opcodes.add(i.getOpcode());
  if(!opcodes.equals(List.of(Opcodes.INVOKESTATIC,Opcodes.L2D,Opcodes.LDC,Opcodes.DDIV,Opcodes.DRETURN)))throw new AssertionError("Physical clock semantic opcode sequence");
  MethodNode receive=method(c,"receive","([B)V"),install=method(c,"install",INSTALL);int delegates=0;
  for(var i:receive.instructions)if(i instanceof MethodInsnNode m&&m.owner.equals(c.name)&&m.name.equals("install")&&m.desc.equals(INSTALL))delegates++;
  if(delegates!=5)throw new AssertionError("All five Set branches must delegate to shared install");
  routes(c,receive,"Set",true);routes(c,receive,"RelativeSet",true);routes(c,receive,"ProgramSet",true);routes(c,receive,"AdvancedSet",true);routes(c,receive,"RootedSet",true);routes(c,receive,"RelativeClear",false);
  for(MethodNode node:new MethodNode[]{receive,install}){
   int calls=0;
   for(var i:node.instructions)if(i instanceof MethodInsnNode m){
    if(m.name.equals("getGameTime")||m.name.equals("getGameTimeDeltaPartialTick"))throw new AssertionError("World clock");
    if(m.owner.equals(c.name)&&m.name.equals("now")&&m.desc.equals("(F)D")){var prev=i.getPrevious();while(prev!=null&&prev.getOpcode()<0)prev=prev.getPrevious();if(prev==null||prev.getOpcode()!=Opcodes.FCONST_0)throw new AssertionError("not now(0)");calls++;}
   }
   if(calls!=(node==install?1:0))throw new AssertionError("Physical clock must be sampled once in shared install");
  }
 }
 /** Normal-flow CFG with the packet's instanceof results fixed, other guards explored both ways. */
 static void routes(ClassNode c,MethodNode receive,String packet,boolean mustReachInstall){
  var instructions=receive.instructions.toArray();var index=new IdentityHashMap<AbstractInsnNode,Integer>();for(int n=0;n<instructions.length;n++)index.put(instructions[n],n);
  record Step(int index,int calls){}var todo=new ArrayDeque<Step>();var seen=new HashSet<Step>();todo.add(new Step(0,0));boolean reached=false;
  while(!todo.isEmpty()){
   var step=todo.removeFirst();if(step.index()<0||step.index()>=instructions.length||!seen.add(step))continue;
   var i=instructions[step.index()];int calls=step.calls();
   if(i instanceof MethodInsnNode m&&m.owner.equals(c.name)&&m.name.equals("install")&&m.desc.equals(INSTALL)){calls++;reached=true;if(!mustReachInstall||calls>1)throw new AssertionError("Invalid physical install route for "+packet);}
   if(i.getOpcode()>=Opcodes.IRETURN&&i.getOpcode()<=Opcodes.RETURN||i.getOpcode()==Opcodes.ATHROW)continue;
   if(i instanceof JumpInsnNode jump){
    if(jump.getOpcode()==Opcodes.GOTO){todo.add(new Step(index.get(jump.label),calls));continue;}
    var prev=i.getPrevious();while(prev!=null&&prev.getOpcode()<0)prev=prev.getPrevious();
    if(prev instanceof TypeInsnNode type&&type.getOpcode()==Opcodes.INSTANCEOF&&type.desc.startsWith("dev/expertbridge/core/AvatarConstraintWire$")){
     boolean match=type.desc.equals("dev/expertbridge/core/AvatarConstraintWire$"+packet);
     if(jump.getOpcode()!=Opcodes.IFEQ&&jump.getOpcode()!=Opcodes.IFNE)throw new AssertionError("Unexpected instanceof branch");
     boolean take=jump.getOpcode()==Opcodes.IFEQ?!match:match;todo.add(new Step(take?index.get(jump.label):step.index()+1,calls));continue;
    }
    todo.add(new Step(index.get(jump.label),calls));
   }
   if(i instanceof TableSwitchInsnNode||i instanceof LookupSwitchInsnNode)throw new AssertionError("Unreviewed receive switch");
   todo.add(new Step(step.index()+1,calls));
  }
  if(reached!=mustReachInstall)throw new AssertionError("Missing or forbidden install route for "+packet);
 }
 static void rejected(ClassNode c){try{validate(c);}catch(AssertionError expected){return;}throw new AssertionError("Broken contract accepted");}
 public static void main(String[]args)throws Exception{
  validate(read());
  var bad=read();for(var i:method(bad,"install",INSTALL).instructions)if(i instanceof MethodInsnNode m&&m.owner.equals(bad.name)&&m.name.equals("now")){m.name="getGameTime";break;}rejected(bad);
  bad=read();var install=method(bad,"install",INSTALL);for(var i:install.instructions)if(i instanceof MethodInsnNode m&&m.owner.equals(bad.name)&&m.name.equals("now")){var prev=i.getPrevious();while(prev.getOpcode()<0)prev=prev.getPrevious();install.instructions.set(prev,new InsnNode(Opcodes.FCONST_1));break;}rejected(bad);
  bad=read();var receive=method(bad,"receive","([B)V");for(var i:receive.instructions)if(i instanceof MethodInsnNode m&&m.name.equals("install")){receive.instructions.remove(i);break;}rejected(bad);
  bad=read();for(var i:method(bad,"now","(F)D").instructions)if(i instanceof MethodInsnNode m){m.name="currentTimeMillis";break;}rejected(bad);
  bad=read();receive=method(bad,"receive","([B)V");boolean moved=false;for(var i:receive.instructions)if(i instanceof MethodInsnNode m&&m.name.equals("install")){m.name="notInstall";break;}for(var i:receive.instructions)if(i instanceof MethodInsnNode m&&m.name.equals("withdraw")){receive.instructions.insertBefore(i,new MethodInsnNode(Opcodes.INVOKESTATIC,bad.name,"install",INSTALL,false));moved=true;break;}if(!moved)throw new AssertionError("Missing Clear withdraw");rejected(bad);
  bad=read();var clock=method(bad,"now","(F)D");for(var i:clock.instructions)if(i.getOpcode()==Opcodes.DRETURN){clock.instructions.insertBefore(i,new InsnNode(Opcodes.DNEG));break;}rejected(bad);
  System.out.println("PASS actual physical now/receive/install bytecode contract + 6 negative shapes; not receive execution or visual clock proof");
 }
}
