package org.json;
import java.util.*;
public class JSONObject {
  public static final Object NULL = new Object(){ @Override public boolean equals(Object o){return o==this||o==null;} @Override public int hashCode(){return 0;} @Override public String toString(){return "null";} };
  final LinkedHashMap<String,Object> m = new LinkedHashMap<>();
  public JSONObject(){}
  public JSONObject(String s) throws JSONException { Object o = new JSONParser(s).parseAll(); if(!(o instanceof JSONObject)) throw new JSONException("Not an object"); m.putAll(((JSONObject)o).m); }
  public JSONObject put(String k,Object v) throws JSONException { if(v==null) m.remove(k); else m.put(k,v); return this; }
  public JSONObject put(String k,long v) throws JSONException { m.put(k,v); return this; }
  public JSONObject put(String k,int v) throws JSONException { m.put(k,v); return this; }
  public JSONObject put(String k,double v) throws JSONException { m.put(k,v); return this; }
  public JSONObject put(String k,boolean v) throws JSONException { m.put(k,v); return this; }
  public Object opt(String k){ return m.get(k); }
  public boolean has(String k){ return m.containsKey(k); }
  public boolean isNull(String k){ Object o=m.get(k); return o==null||o==NULL; }
  public int length(){ return m.size(); }
  public Iterator<String> keys(){ return new ArrayList<>(m.keySet()).iterator(); }
  public Object get(String k) throws JSONException { Object o=m.get(k); if(o==null) throw new JSONException("No value for "+k); return o; }
  public String getString(String k) throws JSONException { return String.valueOf(get(k)); }
  public long getLong(String k) throws JSONException { Object o=get(k); if(o instanceof Number) return ((Number)o).longValue(); throw new JSONException("Not a number: "+k); }
  public double getDouble(String k) throws JSONException { Object o=get(k); if(o instanceof Number) return ((Number)o).doubleValue(); throw new JSONException("Not a number: "+k); }
  public boolean getBoolean(String k) throws JSONException { Object o=get(k); if(o instanceof Boolean) return (Boolean)o; throw new JSONException("Not boolean: "+k); }
  public int getInt(String k) throws JSONException { return (int)getLong(k); }
  public JSONObject getJSONObject(String k) throws JSONException { Object o=get(k); if(o instanceof JSONObject) return (JSONObject)o; throw new JSONException("Not an object: "+k); }
  public JSONArray getJSONArray(String k) throws JSONException { Object o=get(k); if(o instanceof JSONArray) return (JSONArray)o; throw new JSONException("Not an array: "+k); }
  public JSONObject optJSONObject(String k){ Object o=m.get(k); return o instanceof JSONObject?(JSONObject)o:null; }
  public JSONArray optJSONArray(String k){ Object o=m.get(k); return o instanceof JSONArray?(JSONArray)o:null; }
  public String optString(String k){ return optString(k,""); }
  public String optString(String k,String d){ Object o=m.get(k); return o==null?d:String.valueOf(o); }
  public int optInt(String k){ return optInt(k,0); }
  public int optInt(String k,int d){ Object o=m.get(k); if(o instanceof Number) return ((Number)o).intValue(); if(o instanceof String){try{return Integer.parseInt((String)o);}catch(Exception e){} } return d; }
  public long optLong(String k,long d){ Object o=m.get(k); return o instanceof Number?((Number)o).longValue():d; }
  public double optDouble(String k,double d){ Object o=m.get(k); return o instanceof Number?((Number)o).doubleValue():d; }
  public boolean optBoolean(String k,boolean d){ Object o=m.get(k); return o instanceof Boolean?(Boolean)o:d; }
  @Override public String toString(){ StringBuilder b=new StringBuilder(); JSONParser.write(this,b); return b.toString(); }
}
