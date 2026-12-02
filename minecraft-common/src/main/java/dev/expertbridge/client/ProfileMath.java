package dev.expertbridge.client;
final class ProfileMath {
 static float clamp(float v,float min,float max){return Math.min(Math.max(v,min),max);}
 static float lerp(float t,float a,float b){return a+(b-a)*t;}
}
