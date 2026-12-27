package dev.expertbridge.appearance.common;

public final class WardrobeScale {
 private WardrobeScale(){}
 public static int fit(String template,int requested,int width,int height){
  if(!Catalog.matches(template))return requested;
  // Use the tallest page for every tab, including the title and flat window margins.
  int fit=Math.min(width*100/676,height*100/370);
  return Math.min(requested,Math.max(1,fit));
 }
}
