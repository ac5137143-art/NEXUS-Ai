package com.nexus.livingworlds;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

/** Небольшие общие помощники для работы с SQLite и JSON. */
final class Q {
    private Q() { }

    static JSONArray rows(SQLiteDatabase db, String sql, String... args) throws Exception {
        JSONArray out = new JSONArray();
        try (Cursor c = db.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                for (int i = 0; i < c.getColumnCount(); i++) {
                    String n = c.getColumnName(i);
                    switch (c.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL: o.put(n, JSONObject.NULL); break;
                        case Cursor.FIELD_TYPE_INTEGER: o.put(n, c.getLong(i)); break;
                        case Cursor.FIELD_TYPE_FLOAT: o.put(n, c.getDouble(i)); break;
                        default: o.put(n, c.getString(i));
                    }
                }
                out.put(o);
            }
        }
        return out;
    }

    static long count(SQLiteDatabase db, String sql, String... args) {
        try (Cursor c = db.rawQuery(sql, args)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    static String str(JSONObject a, String k, String label, int max, boolean required) {
        String v = a.isNull(k) ? "" : a.optString(k, "");
        v = v.trim();
        if (required && v.isEmpty()) throw new IllegalArgumentException("Поле «" + label + "» обязательно");
        if (v.length() > max) throw new IllegalArgumentException("Поле «" + label + "» слишком длинное (максимум " + max + ")");
        return v;
    }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    static String getSetting(SQLiteDatabase db, String k, String def) {
        try (Cursor c = db.rawQuery("SELECT value FROM settings WHERE key=?", new String[]{k})) {
            return c.moveToFirst() ? c.getString(0) : def;
        }
    }

    static void setSetting(SQLiteDatabase db, String k, String v) {
        db.execSQL("INSERT OR REPLACE INTO settings(key,value) VALUES(?,?)", new Object[]{k, v});
    }

    static String id() { return java.util.UUID.randomUUID().toString(); }
}
