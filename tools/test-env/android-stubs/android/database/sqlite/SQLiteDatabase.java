package android.database.sqlite;
import android.content.ContentValues; import android.database.Cursor; import org.json.*; import java.io.*; import java.util.*;
public class SQLiteDatabase {
  private final Process p; private final BufferedWriter w; private final BufferedReader r;
  private int depth=0; private boolean success=false, failed=false;
  SQLiteDatabase(String path) throws IOException {
    p=new ProcessBuilder("python3","/tmp/h/sqlsrv.py",path).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    w=new BufferedWriter(new OutputStreamWriter(p.getOutputStream(),"UTF-8")); r=new BufferedReader(new InputStreamReader(p.getInputStream(),"UTF-8"));
  }
  synchronized JSONObject send(JSONObject req){
    try{ w.write(req.toString()); w.write("\n"); w.flush(); String line=r.readLine(); JSONObject o=new JSONObject(line);
      if(!o.optBoolean("ok",false)) throw new RuntimeException("SQLiteException: "+o.optString("error")+" | "+req.optString("sql"));
      return o; }catch(IOException|JSONException e){ throw new RuntimeException(e); }
  }
  private static JSONArray args(Object[] a) throws JSONException { JSONArray j=new JSONArray(); if(a!=null) for(Object o:a){ if(o==null) j.put(JSONObject.NULL); else if(o instanceof Boolean) j.put(((Boolean)o)?1:0); else j.put(o);} return j; }
  public void execSQL(String s){ execSQL(s,null); }
  public void execSQL(String s,Object[] a){ try{ send(new JSONObject().put("op","exec").put("sql",s).put("args",args(a))); }catch(JSONException e){throw new RuntimeException(e);} }
  public Cursor rawQuery(String s,String[] a){ try{ Object[] oa=a==null?null:(Object[])a; JSONObject o=send(new JSONObject().put("op","query").put("sql",s).put("args",args(oa)));
      return new RC(o.getJSONArray("rows"),o.getJSONArray("cols")); }catch(JSONException e){throw new RuntimeException(e);} }
  public int update(String t,ContentValues v,String where,String[] a){ StringBuilder sb=new StringBuilder("UPDATE "+t+" SET "); List<Object> l=new ArrayList<>(); boolean f=true; for(Map.Entry<String,Object> e:v.m.entrySet()){ if(!f) sb.append(","); f=false; sb.append(e.getKey()).append("=?"); l.add(e.getValue()); }
    sb.append(" WHERE ").append(where); if(a!=null) l.addAll(Arrays.asList((Object[])a)); try{ return send(new JSONObject().put("op","exec").put("sql",sb.toString()).put("args",args(l.toArray()))).getInt("changes"); }catch(JSONException e){throw new RuntimeException(e);} }
  public int delete(String t,String where,String[] a){ try{ return send(new JSONObject().put("op","exec").put("sql","DELETE FROM "+t+(where==null?"":" WHERE "+where)).put("args",args(a))).getInt("changes"); }catch(JSONException e){throw new RuntimeException(e);} }
  public void beginTransaction(){ try{ if(depth==0){ send(new JSONObject().put("op","begin")); failed=false; } depth++; success=false; }catch(JSONException e){throw new RuntimeException(e);} }
  public void setTransactionSuccessful(){ success=true; }
  public void endTransaction(){ try{ if(!success) failed=true; depth--; success=false; if(depth==0){ send(new JSONObject().put("op",failed?"rollback":"commit")); } }catch(JSONException e){throw new RuntimeException(e);} }
  public void setForeignKeyConstraintsEnabled(boolean b){}
  public void close(){ p.destroy(); }
  static final class RC implements Cursor { final JSONArray rows; final JSONArray cols; int pos=-1; RC(JSONArray r,JSONArray c){rows=r;cols=c;}
    public boolean moveToNext(){ pos++; return pos<rows.length(); } public boolean moveToFirst(){ pos=0; return rows.length()>0; }
    public int getColumnCount(){ return cols.length(); } public String getColumnName(int i){ return cols.optString(i); }
    private Object v(int i){ try{ return ((JSONArray)rows.get(pos)).opt(i);}catch(JSONException e){throw new RuntimeException(e);} }
    public int getType(int i){ Object o=v(i); if(o==null||o==JSONObject.NULL) return 0; if(o instanceof Integer||o instanceof Long) return 1; if(o instanceof Double) return 2; return 3; }
    public long getLong(int i){ Object o=v(i); return o instanceof Number?((Number)o).longValue():Long.parseLong(String.valueOf(o)); }
    public double getDouble(int i){ Object o=v(i); return ((Number)o).doubleValue(); }
    public String getString(int i){ Object o=v(i); return o==null||o==JSONObject.NULL?null:String.valueOf(o); } public void close(){} }
}
