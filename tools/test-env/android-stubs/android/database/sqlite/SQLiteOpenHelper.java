package android.database.sqlite; import android.content.Context; import android.database.Cursor;
public abstract class SQLiteOpenHelper { private final String name; private final int version; private SQLiteDatabase db;
  public SQLiteOpenHelper(Context c,String n,Object f,int v){ name=n; version=v; }
  public synchronized SQLiteDatabase getWritableDatabase(){ if(db!=null) return db;
    try{ db=new SQLiteDatabase(name); }catch(java.io.IOException e){ throw new RuntimeException(e); }
    onConfigure(db); int cur; try(Cursor c=db.rawQuery("PRAGMA user_version",null)){ c.moveToFirst(); cur=(int)c.getLong(0); }
    if(cur!=version){ db.beginTransaction(); try{ if(cur==0) onCreate(db); else onUpgrade(db,cur,version); db.execSQL("PRAGMA user_version="+version); db.setTransactionSuccessful(); } finally { db.endTransaction(); } }
    return db; }
  public void onConfigure(SQLiteDatabase db){} public abstract void onCreate(SQLiteDatabase db); public abstract void onUpgrade(SQLiteDatabase db,int o,int n); }
