package dev.expertbridge.core;
import dev.expertbridge.api.ActionId;
import java.util.Map;
import java.util.function.Function;
/** A single nonrecursive substitution pass. Literal text cannot create nested placeholders. */
public final class UiKeyLabels {
 private UiKeyLabels(){}
 public static String resolve(String text,Map<String,ActionId> bindings,Function<ActionId,String> label){
  if(bindings.isEmpty())return text;var out=new StringBuilder();
  for(int i=0;i<text.length();){int start=text.indexOf('{',i);if(start<0){out.append(text,i,text.length());break;}out.append(text,i,start);int end=text.indexOf('}',start+1);if(end<0){out.append(text,start,text.length());break;}var action=bindings.get(text.substring(start+1,end));out.append(action==null?text.substring(start,end+1):label.apply(action));i=end+1;}
  return out.toString();
 }
}
