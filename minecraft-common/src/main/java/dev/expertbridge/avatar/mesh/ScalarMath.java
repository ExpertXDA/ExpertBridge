package dev.expertbridge.avatar.mesh;
final class ScalarMath {
 static float lerp(float t,float a,float b){return a+(b-a)*t;}
 static float clamp(float v,float min,float max){return Math.min(Math.max(v,min),max);}
 static int clamp(int v,int min,int max){return Math.min(Math.max(v,min),max);}
 static float wrapDegrees(float v){float r=v%360;if(r>=180)r-=360;if(r< -180)r+=360;return r;}
}
