package dev.expertbridge.appearance.common;

import java.io.*;
import java.util.*;
import static dev.expertbridge.appearance.common.FamiliarEvent.*;

/** Bounded sidecar, no entities and no arbitrary formatting language. Coordinates come from the server. */
public record InscriptionEvent(UUID id,long serial,Mode mode,double x,double y,double z,float yaw,int range,Art art){
 public static final String CHANNEL=dev.expertbridge.api.AppearancePack.INK;
 public static final int VERSION=1,MAX_BYTES=2048;
 public enum Mode {SHOW,PREVIEW,INVALID,REMOVE}
 public static final int[] FIRST={0xffdb94,0x80e4ff,0xd4adff,0x80f6c6,0xff9fa9,0xf5f8ff};
 public static final int[] LAST={0xff9276,0x9990ff,0xff8cc6,0x69beff,0xffe593,0xaedbff};
 public static final List<String> SYMBOLS=List.of("","✦","◆","❀","♥","☾");
 public record Art(List<String> lines,int font,int size,int palette,boolean gradient,int align,int gap,
                   int frame,int symbol,int motion,boolean face,float width,float height){
  public Art{
   lines=List.copyOf(lines);
   if(lines.isEmpty()||lines.size()>8||font<0||font>2||size<0||size>3||palette<0||palette>=FIRST.length||
      align<0||align>2||gap<0||gap>3||frame<0||frame>2||symbol<0||symbol>=SYMBOLS.size()||
      motion<0||motion>2||!(width>=.5f&&width<=5&&height>=.5f&&height<=4))throw new IllegalArgumentException("Параметры надписи");
   for(String line:lines)if(line.length()>64||line.chars().anyMatch(c->Character.isISOControl(c)||c=='§'||Character.isSurrogate((char)c)||Character.getType(c)==Character.FORMAT))
    throw new IllegalArgumentException("Некорректная строка");
  }
  public double span(){return (.55+.15*size)*width;}
  public double tall(){return (.55+.15*size)*height;}
  public int rgb(double at){
   int a=FIRST[palette],b=LAST[palette],rgb=0;
   if(!gradient)return a;
   for(int s=0;s<24;s+=8)rgb|=(int)Math.round(((a>>>s)&255)*(1-at)+((b>>>s)&255)*at)<<s;
   return rgb;
  }
  public byte[] encode(){
   return write(o->{
    o.writeByte(VERSION);
    o.writeByte(font);o.writeByte(size);o.writeByte(palette);o.writeBoolean(gradient);o.writeByte(align);
    o.writeByte(gap);o.writeByte(frame);o.writeByte(symbol);o.writeByte(motion);o.writeBoolean(face);
    o.writeFloat(width);o.writeFloat(height);o.writeByte(lines.size());for(var line:lines)o.writeUTF(line);
   });
  }
  public static Art decode(byte[] bytes){
   try(var i=input(bytes)){
    int font=i.readUnsignedByte(),size=i.readUnsignedByte(),color=i.readUnsignedByte();boolean gradient=i.readBoolean();
    int align=i.readUnsignedByte(),gap=i.readUnsignedByte(),frame=i.readUnsignedByte(),symbol=i.readUnsignedByte(),motion=i.readUnsignedByte();
    boolean face=i.readBoolean();float width=i.readFloat(),height=i.readFloat();int n=i.readUnsignedByte();
    if(n>8)throw new IllegalArgumentException("Слишком много строк");
    var lines=new ArrayList<String>();for(int j=0;j<n;j++)lines.add(i.readUTF());
    if(i.available()!=0)throw new IllegalArgumentException("Лишние данные");
    return new Art(lines,font,size,color,gradient,align,gap,frame,symbol,motion,face,width,height);
   }catch(IOException ex){throw new IllegalArgumentException("Неверное оформление",ex);}
  }
 }
 public InscriptionEvent{
  Objects.requireNonNull(id);Objects.requireNonNull(mode);
  if(serial<=0||!Double.isFinite(x+y+z+yaw)||Math.abs(x)>30000000||Math.abs(z)>30000000||Math.abs(y)>30000000||
    Math.abs(yaw)>360||range<8||range>64||((mode==Mode.REMOVE)!=(art==null)))throw new IllegalArgumentException("Некорректная надпись");
 }
 public byte[] encode(){
  return write(o->{
   o.writeByte(VERSION);uuid(o,id);o.writeLong(serial);o.writeByte(mode.ordinal());
   o.writeDouble(x);o.writeDouble(y);o.writeDouble(z);o.writeFloat(yaw);o.writeByte(range);
   if(art!=null)o.write(art.encode());
  });
 }
 private static DataInputStream input(byte[] bytes)throws IOException{
  if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("Надпись слишком велика");
  var i=new DataInputStream(new ByteArrayInputStream(bytes));
  if(i.readUnsignedByte()!=VERSION)throw new IllegalArgumentException("Версия надписей");
  return i;
 }
 public static InscriptionEvent decode(byte[] bytes){
  try(var i=input(bytes)){
   var id=uuid(i);long serial=i.readLong();var mode=Mode.values()[i.readUnsignedByte()];
   double x=i.readDouble(),y=i.readDouble(),z=i.readDouble();float yaw=i.readFloat();int range=i.readUnsignedByte();
   var art=i.available()==0?null:Art.decode(i.readAllBytes());
   return new InscriptionEvent(id,serial,mode,x,y,z,yaw,range,art);
  }catch(IOException|IndexOutOfBoundsException ex){throw new IllegalArgumentException("Неверные данные надписи",ex);}
 }
 public record Input(UUID session,long step,int key){
  public Input{if(step<1||key<1||key>8)throw new IllegalArgumentException("Управление надписью");}
  public byte[] encode(){return write(o->{o.writeByte(VERSION);uuid(o,session);o.writeLong(step);o.writeByte(key);});}
  public static Input decode(byte[] bytes){return read(bytes,VERSION,i->new Input(uuid(i),i.readLong(),i.readUnsignedByte()));}
 }
}
