package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** UI32 bounded HUD data codec. Validation is repeated by UiHudProgram after decoding. */
final class UiHudWire {
 private UiHudWire(){}
 private static void str(DataOutputStream o,String s)throws IOException{byte[] b=s.getBytes(StandardCharsets.UTF_8);o.writeShort(b.length);o.write(b);}
 private static String str(DataInputStream i,int max)throws IOException{int n=i.readUnsignedShort();if(n>max*4)throw new IllegalArgumentException("HUD string");byte[] b=i.readNBytes(n);if(b.length!=n)throw new EOFException();String s=new String(b,StandardCharsets.UTF_8);if(s.length()>max)throw new IllegalArgumentException("HUD string");return s;}
 private static int count(DataInputStream i,int max)throws IOException{int n=i.readUnsignedShort();if(n>max)throw new IllegalArgumentException("HUD collection");return n;}
 private static <T>T choice(T[] values,int n){if(n<0||n>=values.length)throw new IllegalArgumentException("HUD enum");return values[n];}
 static void write(DataOutputStream o,UiHudProgram p)throws IOException{
  str(o,p.identity());o.writeShort(p.scalars().size());for(var s:p.scalars()){o.writeByte(s.op().ordinal());for(int r:s.args())o.writeShort(r);o.writeDouble(s.value());str(o,s.key());}o.writeShort(p.scale());
  o.writeShort(p.text().size());for(var e:p.text().entrySet()){str(o,e.getKey());str(o,e.getValue());}o.writeShort(p.keyBindings().size());for(var e:p.keyBindings().entrySet()){str(o,e.getKey());str(o,e.getValue().value());}
  o.writeShort(p.assets().size());for(var s:p.assets()){str(o,s.texture());for(int n:new int[]{s.textureWidth(),s.textureHeight(),s.x(),s.y(),s.width(),s.height(),s.left(),s.right(),s.top(),s.bottom(),s.targetEdge()})o.writeInt(n);}
  o.writeShort(p.tracks().size());for(var t:p.tracks()){str(o,t.key());o.writeDouble(t.target());o.writeDouble(t.minimum());o.writeDouble(t.maximum());o.writeDouble(t.ticks());}
  o.writeShort(p.draws().size());for(var d:p.draws()){o.writeByte(d.primitive().ordinal());o.writeShort(d.condition());o.writeShort(d.x());o.writeShort(d.y());o.writeShort(d.width());o.writeShort(d.height());o.writeShort(d.color());str(o,d.text());o.writeByte(d.asset());}
  o.writeBoolean(p.contact()!=null);if(p.contact()!=null){str(o,p.contact().owner().value());o.writeLong(p.contact().scene().getMostSignificantBits());o.writeLong(p.contact().scene().getLeastSignificantBits());}o.writeByte(p.visibility().ordinal());
 }
 static UiHudProgram read(DataInputStream i)throws IOException{
  String id=str(i,96);int n=count(i,UiHudProgram.MAX_SCALARS);var scalars=new ArrayList<UiHudProgram.Scalar>();for(int j=0;j<n;j++){var op=choice(UiHudProgram.Op.values(),i.readUnsignedByte());var args=new ArrayList<Integer>();for(int k=0;k<op.arity;k++)args.add(i.readUnsignedShort());scalars.add(new UiHudProgram.Scalar(op,args,i.readDouble(),str(i,96)));}int scale=i.readUnsignedShort();
  n=count(i,64);var text=new LinkedHashMap<String,String>();for(int j=0;j<n;j++)if(text.put(str(i,96),str(i,4096))!=null)throw new IllegalArgumentException("HUD duplicate text");n=count(i,16);var keys=new LinkedHashMap<String,ActionId>();for(int j=0;j<n;j++)if(keys.put(str(i,96),new ActionId(str(i,193)))!=null)throw new IllegalArgumentException("HUD duplicate key");
  n=count(i,16);var assets=new ArrayList<UiStyledWindow.Slice>();for(int j=0;j<n;j++)assets.add(new UiStyledWindow.Slice(str(i,192),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt()));
  n=count(i,16);var tracks=new ArrayList<UiHudProgram.Track>();for(int j=0;j<n;j++)tracks.add(new UiHudProgram.Track(str(i,96),i.readDouble(),i.readDouble(),i.readDouble(),i.readDouble()));
  n=count(i,UiHudProgram.MAX_DRAWS);var draws=new ArrayList<UiHudProgram.Draw>();for(int j=0;j<n;j++)draws.add(new UiHudProgram.Draw(choice(UiHudProgram.Primitive.values(),i.readUnsignedByte()),i.readShort(),i.readUnsignedShort(),i.readUnsignedShort(),i.readUnsignedShort(),i.readUnsignedShort(),i.readUnsignedShort(),str(i,96),i.readByte()));
  UiHudProgram.Contact contact=i.readBoolean()?new UiHudProgram.Contact(new ActionId(str(i,193)),new UUID(i.readLong(),i.readLong())):null;
  return new UiHudProgram(id,scalars,scale,text,keys,assets,tracks,draws,contact,choice(UiWidgetPresentation.HudVisibility.values(),i.readUnsignedByte()));
 }
}
