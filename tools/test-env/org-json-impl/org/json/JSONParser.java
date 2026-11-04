package org.json;
import java.util.*;
final class JSONParser {
  private final String s; private int i=0;
  JSONParser(String s){ this.s=s; }
  Object parseAll() throws JSONException { Object o=value(); ws(); if(i!=s.length()) throw new JSONException("Trailing data at "+i); return o; }
  private void ws(){ while(i<s.length()&&Character.isWhitespace(s.charAt(i))) i++; }
  private Object value() throws JSONException {
    ws(); if(i>=s.length()) throw new JSONException("EOF"); char c=s.charAt(i);
    if(c=='{'){ i++; JSONObject o=new JSONObject(); ws(); if(s.charAt(i)=='}'){i++;return o;}
      while(true){ ws(); Object k=value(); if(!(k instanceof String)) throw new JSONException("Key"); ws(); if(s.charAt(i++)!=':') throw new JSONException("Colon"); o.m.put((String)k,value()); ws(); char d=s.charAt(i++); if(d=='}') return o; if(d!=',') throw new JSONException("Comma at "+i); } }
    if(c=='['){ i++; JSONArray a=new JSONArray(); ws(); if(s.charAt(i)==']'){i++;return a;}
      while(true){ a.a.add(value()); ws(); char d=s.charAt(i++); if(d==']') return a; if(d!=',') throw new JSONException("Comma at "+i); } }
    if(c=='"'){ i++; StringBuilder b=new StringBuilder(); while(true){ if(i>=s.length()) throw new JSONException("Unterminated"); char d=s.charAt(i++); if(d=='"') return b.toString();
      if(d=='\\'){ char e=s.charAt(i++); switch(e){ case 'n':b.append('\n');break; case 't':b.append('\t');break; case 'r':b.append('\r');break; case 'b':b.append('\b');break; case 'f':b.append('\f');break; case 'u': b.append((char)Integer.parseInt(s.substring(i,i+4),16)); i+=4; break; default: b.append(e);} } else b.append(d); } }
    if(s.startsWith("true",i)){i+=4;return Boolean.TRUE;} if(s.startsWith("false",i)){i+=5;return Boolean.FALSE;} if(s.startsWith("null",i)){i+=4;return JSONObject.NULL;}
    int st=i; while(i<s.length()&&"+-0123456789.eE".indexOf(s.charAt(i))>=0) i++; String n=s.substring(st,i); if(n.isEmpty()) throw new JSONException("Unexpected '"+c+"' at "+i);
    try{ if(n.contains(".")||n.contains("e")||n.contains("E")) return Double.parseDouble(n); long l=Long.parseLong(n); return (l>=Integer.MIN_VALUE&&l<=Integer.MAX_VALUE)?(Object)(int)l:(Object)l; }catch(NumberFormatException e){ throw new JSONException("Number "+n); }
  }
  static void write(Object o, StringBuilder b){
    if(o==null||o==JSONObject.NULL) b.append("null");
    else if(o instanceof JSONObject){ b.append('{'); boolean f=true; for(Map.Entry<String,Object> e:((JSONObject)o).m.entrySet()){ if(!f) b.append(','); f=false; str(e.getKey(),b); b.append(':'); write(e.getValue(),b);} b.append('}'); }
    else if(o instanceof JSONArray){ b.append('['); boolean f=true; for(Object x:((JSONArray)o).a){ if(!f) b.append(','); f=false; write(x,b);} b.append(']'); }
    else if(o instanceof Number||o instanceof Boolean) b.append(o);
    else str(String.valueOf(o),b);
  }
  private static void str(String s, StringBuilder b){ b.append('"'); for(int k=0;k<s.length();k++){ char c=s.charAt(k); switch(c){ case '"':b.append("\\\"");break; case '\\':b.append("\\\\");break; case '\n':b.append("\\n");break; case '\r':b.append("\\r");break; case '\t':b.append("\\t");break; default: if(c<0x20) b.append(String.format("\\u%04x",(int)c)); else b.append(c);} } b.append('"'); }
}
