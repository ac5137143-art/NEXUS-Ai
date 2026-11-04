package org.json;
import java.util.*;
public class JSONArray {
  final ArrayList<Object> a = new ArrayList<>();
  public JSONArray(){}
  public JSONArray(String s) throws JSONException { Object o=new JSONParser(s).parseAll(); if(!(o instanceof JSONArray)) throw new JSONException("Not an array"); a.addAll(((JSONArray)o).a); }
  public JSONArray put(Object o){ a.add(o==null?JSONObject.NULL:o); return this; }
  public JSONArray put(long v){ a.add(v); return this; }
  public JSONArray put(int v){ a.add(v); return this; }
  public JSONArray put(boolean v){ a.add(v); return this; }
  public int length(){ return a.size(); }
  public Object opt(int i){ return i>=0&&i<a.size()?a.get(i):null; }
  public Object get(int i) throws JSONException { if(i<0||i>=a.size()) throw new JSONException("Index "+i); return a.get(i); }
  public String getString(int i) throws JSONException { return String.valueOf(get(i)); }
  public String optString(int i){ Object o=opt(i); return o==null?"":String.valueOf(o); }
  public JSONObject getJSONObject(int i) throws JSONException { Object o=get(i); if(o instanceof JSONObject) return (JSONObject)o; throw new JSONException("Not an object"); }
  public JSONObject optJSONObject(int i){ Object o=opt(i); return o instanceof JSONObject?(JSONObject)o:null; }
  @Override public String toString(){ StringBuilder b=new StringBuilder(); JSONParser.write(this,b); return b.toString(); }
}
