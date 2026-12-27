package dev.expertbridge.appearance.common;
public record Preferences(Quality quality,boolean sound,boolean reducedFlicker,boolean equipment) {
 public enum Quality { OFF,LOW,MEDIUM,HIGH; public int count(int a,int b,int c){return switch(this){case OFF->0;case LOW->a;case MEDIUM->b;case HIGH->c;};} }
 public static final Preferences DEFAULT=new Preferences(Quality.HIGH,true,false,true);
 public Preferences { java.util.Objects.requireNonNull(quality); }
}