package dev.expertbridge.appearance.client;

import static java.lang.Math.*;

/** Tick-space headings in radians. A wrapped delta keeps interpolation on the short arc. */
final class FamiliarMotion {
 private boolean initialized,moving;
 private double travelAngle,travelRate,bodyAngle,filteredSpeed;
 static double difference(double to,double from){return atan2(sin(to-from),cos(to-from));}
 void advance(double dx,double dz,double bodyDegrees){
  double speed=hypot(dx,dz)*20,body=toRadians(bodyDegrees);
  if(!initialized){
   initialized=true;travelAngle=speed>.48?atan2(-dx,dz):body;bodyAngle=body;
  }
  filteredSpeed+=.26*(speed-filteredSpeed);
  moving=filteredSpeed>(moving?.24:.72);
  double error=moving&&speed>.18?difference(atan2(-dx,dz),travelAngle):0;
  // Keep the side of a half turn stable across +/- pi quantisation.
  if(abs(error)>2.94&&abs(travelRate)>.02)error=copySign(abs(error),travelRate);
  travelRate+=.48*(clamp(error*.30,-.24,.24)-travelRate);
  travelAngle+=travelRate;
  bodyAngle+=clamp(difference(body,bodyAngle)*.74,-.55,.55);
 }
 double travel(){return travelAngle;}
 double body(){return bodyAngle;}
 double stride(){return clamp(filteredSpeed/2.2,0,1);}
 boolean moving(){return moving;}
}
