package com.nexus.livingworlds;

import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Память и знания. Принципы: мир помнит всё (журнал событий), персонаж знает только то, что воспринял или узнал
 * (таблица knowledge с источником), сжатие создаёт сводки и НИЧЕГО не удаляет, правила проверяются до записи.
 */
final class Memory {
    private Memory() { }

    private static final Set<String> MANUAL = new HashSet<>(Arrays.asList("rumor", "assumption", "document", "external", "inference"));
    private static final Set<String> STATUSES = new HashSet<>(Arrays.asList("confirmed", "assumption", "rumor", "refuted"));
    private static final Set<String> KINDS = new HashSet<>(Arrays.asList("world", "conversation", "thought"));

    // ---------- общие ----------

    private static List<String> ids(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i);
            if (!s.isEmpty() && !out.contains(s)) out.add(s);
        }
        return out;
    }

    private static String name(SQLiteDatabase db, String charId) throws Exception {
        JSONArray r = Q.rows(db, "SELECT name FROM characters WHERE id=?", charId);
        return r.length() == 0 ? "?" : r.getJSONObject(0).getString("name");
    }

    static String sourceLabel(String type, String sourceName) {
        switch (type) {
            case "witnessed": return "видел(а) лично";
            case "participated": return "участвовал(а)";
            case "told": return "рассказал(а) " + (sourceName == null ? "кто-то" : sourceName);
            case "rumor": return "слух" + (sourceName == null ? "" : " от " + sourceName);
            case "assumption": return "предположение";
            case "document": return "документ";
            case "external": return "внешний источник";
            case "inference": return "вывод";
            default: return type;
        }
    }

    private static String insertKnowledge(SQLiteDatabase db, String cid, String eventId, String content, String sourceType,
                                          String sourceChar, int conf, String status, int priv, String note, long now) {
        String id = Q.id();
        db.execSQL("INSERT INTO knowledge(id,character_id,event_id,content,source_type,source_character_id,confidence,status,is_private,note,acquired_at) " +
                "VALUES(?,?,?,?,?,?,?,?,?,?,?)", new Object[]{id, cid, eventId, content, sourceType, sourceChar, conf, status, priv, note, now});
        return id;
    }

    // ---------- журнал событий + знания участников ----------

    static JSONObject recordEvent(SQLiteDatabase db, JSONObject a) throws Exception {
        String worldId = a.optString("worldId", "");
        String text = Q.str(a, "text", "Описание события", 1000, true);
        String kind = a.optString("kind", "world");
        if (!KINDS.contains(kind)) throw new IllegalArgumentException("Неизвестный тип события");
        String loc = Q.str(a, "location", "Место", 100, false);
        String wt = Q.str(a, "worldTime", "Время мира", 60, false);
        String tag = Q.str(a, "tag", "Тег", 60, false);
        int imp = Q.clamp(a.optInt("importance", 2), 1, 4);
        String evDetail = Q.str(a, "detail", "Подробности", 3000, false);
        if (Q.count(db, "SELECT COUNT(*) FROM worlds WHERE id=?", worldId) == 0) throw new IllegalArgumentException("Мир не найден");
        List<String> parts = ids(a.optJSONArray("participants"));
        List<String> wits = ids(a.optJSONArray("witnesses"));
        wits.removeAll(parts);
        if ("thought".equals(kind) && (parts.size() != 1 || !wits.isEmpty())) throw new IllegalArgumentException("У мысли должен быть ровно один персонаж и нет свидетелей");
        if ("world".equals(kind) && parts.isEmpty()) throw new IllegalArgumentException("Выберите хотя бы одного участника");
        if ("conversation".equals(kind) && parts.size() < 2) throw new IllegalArgumentException("В разговоре должно быть минимум два участника");
        List<String> all = new ArrayList<>(parts);
        all.addAll(wits);
        for (String id : all) {
            if (Q.count(db, "SELECT COUNT(*) FROM characters WHERE id=? AND world_id=?", id, worldId) == 0)
                throw new IllegalArgumentException("Персонаж не принадлежит этому миру");
        }
        // Жёсткое правило: персонаж не может быть в двух местах одновременно (проверка ДО записи).
        if (!wt.isEmpty() && !loc.isEmpty() && !"thought".equals(kind)) {
            for (String id : all) {
                if (Q.count(db, "SELECT COUNT(*) FROM events e JOIN event_participants p ON p.event_id=e.id " +
                        "WHERE p.character_id=? AND e.world_id=? AND e.world_time=? AND e.location<>'' AND e.location<>?", id, worldId, wt, loc) > 0) {
                    String detail = "«" + name(db, id) + "» уже находится в другом месте в момент «" + wt + "»";
                    db.execSQL("INSERT INTO rule_rejections(id,world_id,ts,rule,detail) VALUES(?,?,?,?,?)",
                            new Object[]{Q.id(), worldId, System.currentTimeMillis(), "one_place", detail});
                    throw new IllegalArgumentException("Отклонено правилом «нельзя быть в двух местах»: " + detail);
                }
            }
        }
        long now = System.currentTimeMillis();
        String eid = Q.id();
        int n = 0;
        db.beginTransaction();
        try {
            db.execSQL("INSERT INTO events(id,world_id,kind,text,created_at,world_time,location,importance,tag,rules_status,detail) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    new Object[]{eid, worldId, kind, text, now, wt, loc, imp, tag, "ok", evDetail});
            int priv = "thought".equals(kind) ? 1 : 0;
            for (String id : parts) {
                db.execSQL("INSERT INTO event_participants(event_id,character_id,role) VALUES(?,?,?)", new Object[]{eid, id, "participant"});
                insertKnowledge(db, id, eid, text, "participated", null, 100, "confirmed", priv, "", now);
                n++;
            }
            for (String id : wits) {
                db.execSQL("INSERT INTO event_participants(event_id,character_id,role) VALUES(?,?,?)", new Object[]{eid, id, "witness"});
                insertKnowledge(db, id, eid, text, "witnessed", null, 100, "confirmed", 0, "", now);
                n++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return new JSONObject().put("id", eid).put("knowledge", n);
    }

    static JSONArray listEvents(SQLiteDatabase db, String worldId, int limit) throws Exception {
        return Q.rows(db, "SELECT e.id,e.kind,e.text,e.detail,e.created_at,e.world_time,e.location,e.importance,e.tag," +
                "(SELECT group_concat(c.name, ', ') FROM event_participants p JOIN characters c ON c.id=p.character_id WHERE p.event_id=e.id AND p.role='participant') AS participants," +
                "(SELECT group_concat(c.name, ', ') FROM event_participants p JOIN characters c ON c.id=p.character_id WHERE p.event_id=e.id AND p.role='witness') AS witnesses " +
                "FROM events e WHERE e.world_id=? AND e.kind<>'system' ORDER BY e.created_at DESC LIMIT " + Q.clamp(limit, 1, 500), worldId);
    }

    // ---------- передача и ручное добавление знаний ----------

    /** KnowledgeValidator + передача: знание можно рассказать, только если рассказчик его имеет и оно не личное. */
    static JSONObject tell(SQLiteDatabase db, JSONObject a) throws Exception {
        String from = a.getString("fromId"), to = a.getString("toId"), kid = a.getString("knowledgeId");
        if (from.equals(to)) throw new IllegalArgumentException("Нельзя рассказать самому себе");
        if (Q.count(db, "SELECT COUNT(*) FROM characters a JOIN characters b ON a.world_id=b.world_id WHERE a.id=? AND b.id=?", from, to) == 0)
            throw new IllegalArgumentException("Персонажи должны быть в одном мире");
        JSONArray r = Q.rows(db, "SELECT * FROM knowledge WHERE id=? AND character_id=?", kid, from);
        if (r.length() == 0) throw new IllegalArgumentException("Рассказчик не знает этого");
        JSONObject k = r.getJSONObject(0);
        if (k.getLong("is_private") == 1) throw new IllegalArgumentException("Личные мысли нельзя передавать");
        if ("refuted".equals(k.getString("status"))) throw new IllegalArgumentException("Это знание опровергнуто");
        String ev = k.isNull("event_id") ? null : k.getString("event_id");
        if (ev != null && Q.count(db, "SELECT COUNT(*) FROM knowledge WHERE character_id=? AND event_id=?", to, ev) > 0)
            return new JSONObject().put("created", false).put("reason", "already");
        boolean solid = "confirmed".equals(k.getString("status"));
        int conf = solid ? Math.min(90, (int) k.getLong("confidence")) : Math.min(50, (int) k.getLong("confidence"));
        String status = solid ? "confirmed" : "rumor";
        String id = insertKnowledge(db, to, ev, k.getString("content"), "told", from, conf, status, 0, "Рассказ: " + name(db, from), System.currentTimeMillis());
        return new JSONObject().put("created", true).put("id", id);
    }

    static JSONObject addKnowledge(SQLiteDatabase db, JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        String content = Q.str(a, "content", "Содержание", 1000, true);
        String type = a.optString("sourceType");
        if (!MANUAL.contains(type)) throw new IllegalArgumentException("Недопустимый тип источника");
        if (Q.count(db, "SELECT COUNT(*) FROM characters WHERE id=?", cid) == 0) throw new IllegalArgumentException("Персонаж не найден");
        String src = a.optString("sourceCharacterId", "");
        if (!src.isEmpty() && Q.count(db, "SELECT COUNT(*) FROM characters a JOIN characters b ON a.world_id=b.world_id WHERE a.id=? AND b.id=?", cid, src) == 0)
            throw new IllegalArgumentException("Источник должен быть персонажем этого мира");
        String status = "rumor".equals(type) ? "rumor" : ("assumption".equals(type) || "inference".equals(type)) ? "assumption" : "confirmed";
        int def = "rumor".equals(type) ? 40 : ("assumption".equals(type) || "inference".equals(type)) ? 50 : "document".equals(type) ? 90 : 80;
        String id = insertKnowledge(db, cid, null, content, type, src.isEmpty() ? null : src, Q.clamp(a.optInt("confidence", def), 0, 100), status, 0,
                Q.str(a, "note", "Заметка", 300, false), System.currentTimeMillis());
        return new JSONObject().put("id", id);
    }

    /** Меняются содержание, заметка, статус, уверенность и флаги. Источник и привязка к событию неизменны. */
    static void updateKnowledge(SQLiteDatabase db, JSONObject a) throws Exception {
        String id = a.getString("id");
        List<String> sets = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (a.has("content")) { sets.add("content=?"); args.add(Q.str(a, "content", "Содержание", 1000, true)); }
        if (a.has("note")) { sets.add("note=?"); args.add(Q.str(a, "note", "Заметка", 300, false)); }
        if (a.has("status")) {
            String s = a.optString("status");
            if (!STATUSES.contains(s)) throw new IllegalArgumentException("Недопустимый статус");
            sets.add("status=?"); args.add(s);
        }
        if (a.has("confidence")) { sets.add("confidence=?"); args.add(Q.clamp(a.optInt("confidence", 50), 0, 100)); }
        if (a.has("pinned")) { sets.add("pinned=?"); args.add(a.optInt("pinned", 0) == 1 ? 1 : 0); }
        if (a.has("locked")) { sets.add("locked=?"); args.add(a.optInt("locked", 0) == 1 ? 1 : 0); }
        if (sets.isEmpty()) return;
        args.add(id);
        if (Q.count(db, "SELECT COUNT(*) FROM knowledge WHERE id=?", id) == 0) throw new IllegalArgumentException("Знание не найдено");
        db.execSQL("UPDATE knowledge SET " + String.join(",", sets) + " WHERE id=?", args.toArray());
    }

    static JSONObject knowledgeOf(SQLiteDatabase db, JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        int limit = Q.clamp(a.optInt("limit", 200), 1, 1000);
        JSONArray items = Q.rows(db, "SELECT k.id,k.content,k.source_type,k.source_character_id,k.confidence,k.status,k.is_private,k.pinned,k.locked," +
                "k.summary_id,k.note,k.acquired_at,k.event_id,COALESCE(e.importance,2) AS importance,e.world_time,e.location,sc.name AS source_name " +
                "FROM knowledge k LEFT JOIN events e ON e.id=k.event_id LEFT JOIN characters sc ON sc.id=k.source_character_id " +
                "WHERE k.character_id=? ORDER BY k.acquired_at DESC LIMIT " + limit, cid);
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i);
            o.put("source_label", sourceLabel(o.getString("source_type"), o.isNull("source_name") ? null : o.getString("source_name")));
        }
        return new JSONObject().put("items", items).put("summaries",
                Q.rows(db, "SELECT id,kind,content,version,pinned,updated_at FROM memory_summaries WHERE character_id=? ORDER BY updated_at DESC", cid));
    }

    // ---------- MemoryRetriever ----------

    private static List<String> keywords(String q) {
        List<String> out = new ArrayList<>();
        for (String w : q.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 3) out.add(w.length() > 5 ? w.substring(0, 5) : w);
        }
        return out;
    }

    static JSONObject retrieve(SQLiteDatabase db, JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        int limit = Q.clamp(a.optInt("limit", 8), 1, 50);
        long now = a.optLong("now", System.currentTimeMillis());
        Set<String> scene = new HashSet<>(ids(a.optJSONArray("participantIds")));
        scene.remove(cid);
        String loc = a.optString("location", "").trim().toLowerCase(Locale.ROOT);
        List<String> kws = keywords(a.optString("query", ""));
        JSONArray rows = Q.rows(db, "SELECT k.id,k.content,k.source_type,k.confidence,k.status,k.pinned,k.acquired_at,k.event_id," +
                "COALESCE(e.importance,2) AS imp,COALESCE(e.location,'') AS loc,sc.name AS source_name " +
                "FROM knowledge k LEFT JOIN events e ON e.id=k.event_id LEFT JOIN characters sc ON sc.id=k.source_character_id " +
                "WHERE k.character_id=? AND k.status<>'refuted' AND k.summary_id IS NULL", cid);
        Map<String, Set<String>> evParts = new HashMap<>();
        JSONArray pr = Q.rows(db, "SELECT event_id,character_id FROM event_participants WHERE event_id IN (SELECT event_id FROM knowledge WHERE character_id=? AND event_id IS NOT NULL)", cid);
        for (int i = 0; i < pr.length(); i++) {
            JSONObject o = pr.getJSONObject(i);
            Set<String> s = evParts.get(o.getString("event_id"));
            if (s == null) { s = new HashSet<>(); evParts.put(o.getString("event_id"), s); }
            s.add(o.getString("character_id"));
        }
        final List<JSONObject> scored = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject k = rows.getJSONObject(i);
            String content = k.getString("content").toLowerCase(Locale.ROOT);
            int hits = 0;
            for (String w : kws) if (content.contains(w)) hits++;
            double days = Math.max(0, (now - k.getLong("acquired_at")) / 86400000.0);
            double score = k.getLong("imp") * 10 + (k.getLong("pinned") == 1 ? 50 : 0) + 20.0 / (1 + days) + hits * 8 + k.getLong("confidence") / 20.0;
            if (!k.isNull("event_id") && !scene.isEmpty()) {
                Set<String> s = evParts.get(k.getString("event_id"));
                if (s != null) for (String p : scene) if (s.contains(p)) { score += 12; break; }
            }
            if (!loc.isEmpty() && loc.equals(k.getString("loc").toLowerCase(Locale.ROOT))) score += 6;
            k.put("score", Math.round(score * 10) / 10.0);
            k.put("source", sourceLabel(k.getString("source_type"), k.isNull("source_name") ? null : k.getString("source_name")));
            scored.add(k);
        }
        Collections.sort(scored, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject x, JSONObject y) { return Double.compare(y.optDouble("score", 0), x.optDouble("score", 0)); }
        });
        JSONArray items = new JSONArray();
        for (int i = 0; i < Math.min(limit, scored.size()); i++) items.put(scored.get(i));
        JSONArray sums = Q.rows(db, "SELECT id,kind,content FROM memory_summaries WHERE character_id=? AND kind IN ('habit','state') ORDER BY updated_at DESC LIMIT 5", cid);
        JSONArray per = Q.rows(db, "SELECT id,kind,content FROM memory_summaries WHERE character_id=? AND kind='period' ORDER BY updated_at DESC LIMIT 2", cid);
        for (int i = 0; i < per.length(); i++) sums.put(per.getJSONObject(i));
        return new JSONObject().put("items", items).put("summaries", sums);
    }

    // ---------- MemoryCompressor / версии сводок ----------

    private static void setSummary(SQLiteDatabase db, String id, String content, String sourceIds) throws Exception {
        JSONArray r = Q.rows(db, "SELECT version FROM memory_summaries WHERE id=?", id);
        int v = r.length() == 0 ? 1 : (int) r.getJSONObject(0).getLong("version") + 1;
        long now = System.currentTimeMillis();
        db.execSQL("UPDATE memory_summaries SET content=?, source_ids=COALESCE(?,source_ids), version=?, updated_at=? WHERE id=?", new Object[]{content, sourceIds, v, now, id});
        db.execSQL("INSERT INTO memory_versions(id,summary_id,version,content,created_at) VALUES(?,?,?,?,?)", new Object[]{Q.id(), id, v, content, now});
    }

    private static String newSummary(SQLiteDatabase db, String cid, String kind, String content, JSONArray sources) {
        String id = Q.id();
        long now = System.currentTimeMillis();
        db.execSQL("INSERT INTO memory_summaries(id,character_id,kind,content,source_ids,version,pinned,created_at,updated_at) VALUES(?,?,?,?,?,1,0,?,?)",
                new Object[]{id, cid, kind, content, sources.toString(), now, now});
        db.execSQL("INSERT INTO memory_versions(id,summary_id,version,content,created_at) VALUES(?,?,?,?,?)", new Object[]{Q.id(), id, 1, content, now});
        return id;
    }

    private static String clip(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }

    /** Свёртка без ИИ: исходные события и знания остаются, создаются сводки; привычка — только при ≥3 независимых событиях. */
    static JSONObject compress(SQLiteDatabase db, JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        int days = Q.clamp(a.optInt("olderThanDays", 7), 0, 3650);
        long now = a.optLong("now", System.currentTimeMillis());
        long cutoff = now - days * 86400000L;
        JSONArray cand = Q.rows(db, "SELECT k.id,k.content,k.acquired_at FROM knowledge k LEFT JOIN events e ON e.id=k.event_id " +
                "WHERE k.character_id=? AND k.summary_id IS NULL AND k.pinned=0 AND k.locked=0 AND k.status<>'refuted' " +
                "AND COALESCE(e.importance,2)<=2 AND k.acquired_at<? ORDER BY k.acquired_at", cid, String.valueOf(cutoff));
        Map<Long, List<JSONObject>> byDay = new LinkedHashMap<>();
        for (int i = 0; i < cand.length(); i++) {
            JSONObject k = cand.getJSONObject(i);
            long day = k.getLong("acquired_at") / 86400000L;
            List<JSONObject> l = byDay.get(day);
            if (l == null) { l = new ArrayList<>(); byDay.put(day, l); }
            l.add(k);
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        int periods = 0, items = 0, habits = 0;
        db.beginTransaction();
        try {
            for (Map.Entry<Long, List<JSONObject>> e : byDay.entrySet()) {
                if (e.getValue().size() < 3) continue;
                StringBuilder sb = new StringBuilder("День " + f.format(new java.util.Date(e.getKey() * 86400000L)) + ": ");
                JSONArray src = new JSONArray();
                for (JSONObject k : e.getValue()) {
                    if (src.length() > 0) sb.append("; ");
                    sb.append(clip(k.getString("content"), 80));
                    src.put(k.getString("id"));
                }
                String sid = newSummary(db, cid, "period", clip(sb.toString(), 700), src);
                for (JSONObject k : e.getValue()) db.execSQL("UPDATE knowledge SET summary_id=? WHERE id=?", new Object[]{sid, k.getString("id")});
                periods++;
                items += e.getValue().size();
            }
            JSONArray tags = Q.rows(db, "SELECT e.tag AS tag, COUNT(DISTINCT e.id) AS n, group_concat(k.id) AS ids FROM knowledge k JOIN events e ON e.id=k.event_id " +
                    "WHERE k.character_id=? AND e.tag<>'' AND k.source_type='participated' AND k.status<>'refuted' " +
                    "GROUP BY e.tag HAVING COUNT(DISTINCT e.id)>=3", cid);
            for (int i = 0; i < tags.length(); i++) {
                JSONObject t = tags.getJSONObject(i);
                String prefix = "Обычно: " + t.getString("tag") + " (";
                String content = prefix + "подтверждено событиями: " + t.getLong("n") + ")";
                JSONArray src = new JSONArray();
                for (String id : t.getString("ids").split(",")) src.put(id);
                JSONArray ex = Q.rows(db, "SELECT id,content FROM memory_summaries WHERE character_id=? AND kind='habit' AND substr(content,1,?)=?", cid, String.valueOf(prefix.length()), prefix);
                if (ex.length() == 0) { newSummary(db, cid, "habit", content, src); habits++; }
                else if (!ex.getJSONObject(0).getString("content").equals(content)) { setSummary(db, ex.getJSONObject(0).getString("id"), content, src.toString()); habits++; }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return new JSONObject().put("periodSummaries", periods).put("compressedItems", items).put("habits", habits);
    }

    static JSONObject expand(SQLiteDatabase db, String summaryId) throws Exception {
        JSONArray s = Q.rows(db, "SELECT * FROM memory_summaries WHERE id=?", summaryId);
        if (s.length() == 0) throw new IllegalArgumentException("Сводка не найдена");
        JSONObject sum = s.getJSONObject(0);
        JSONArray src = new JSONArray(sum.getString("source_ids"));
        JSONArray items = new JSONArray();
        for (int i = 0; i < src.length(); i++) {
            JSONArray k = Q.rows(db, "SELECT k.id,k.content,k.source_type,k.acquired_at,e.text AS event_text,e.world_time,e.location FROM knowledge k LEFT JOIN events e ON e.id=k.event_id WHERE k.id=?", src.getString(i));
            if (k.length() > 0) items.put(k.getJSONObject(0));
        }
        return new JSONObject().put("summary", sum).put("items", items)
                .put("versions", Q.rows(db, "SELECT version,content,created_at FROM memory_versions WHERE summary_id=? ORDER BY version DESC", summaryId));
    }

    /** Удаляет сводку и возвращает знания в «подробный» вид. Журнал событий не затрагивается. */
    static void dropSummary(SQLiteDatabase db, String id) {
        db.beginTransaction();
        try {
            db.execSQL("UPDATE knowledge SET summary_id=NULL WHERE summary_id=?", new Object[]{id});
            db.delete("memory_summaries", "id=?", new String[]{id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static void updateSummary(SQLiteDatabase db, JSONObject a) throws Exception {
        String id = a.getString("id");
        if (Q.count(db, "SELECT COUNT(*) FROM memory_summaries WHERE id=?", id) == 0) throw new IllegalArgumentException("Сводка не найдена");
        if (a.has("pinned")) db.execSQL("UPDATE memory_summaries SET pinned=? WHERE id=?", new Object[]{a.optInt("pinned", 0) == 1 ? 1 : 0, id});
        if (a.has("content")) setSummary(db, id, Q.str(a, "content", "Сводка", 1000, true), null);
        if (a.has("restoreVersion")) {
            JSONArray v = Q.rows(db, "SELECT content FROM memory_versions WHERE summary_id=? AND version=?", id, String.valueOf(a.optInt("restoreVersion")));
            if (v.length() == 0) throw new IllegalArgumentException("Версия не найдена");
            setSummary(db, id, v.getJSONObject(0).getString("content"), null);
        }
    }

    // ---------- MemoryConsistencyChecker ----------

    static JSONArray consistency(SQLiteDatabase db, JSONObject a) throws Exception {
        String scope, arg;
        if (!a.optString("characterId", "").isEmpty()) { scope = "k.character_id=?"; arg = a.getString("characterId"); }
        else { scope = "k.character_id IN (SELECT id FROM characters WHERE world_id=?)"; arg = a.getString("worldId"); }
        JSONArray out = new JSONArray();
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k WHERE " + scope + " AND k.source_type IN ('witnessed','participated') AND k.event_id IS NULL", arg),
                "error", "no_source", "Знание без источника-события");
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k WHERE " + scope + " AND k.source_type IN ('witnessed','participated') AND k.event_id IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM event_participants p WHERE p.event_id=k.event_id AND p.character_id=k.character_id)", arg),
                "error", "no_basis", "Персонаж не был участником или свидетелем события");
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k WHERE " + scope + " AND k.source_type='told' AND k.source_character_id IS NULL", arg),
                "error", "told_no_teller", "Рассказанное знание без указания рассказчика");
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k WHERE " + scope + " AND k.source_type='told' AND k.source_character_id IS NOT NULL AND k.event_id IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM knowledge s WHERE s.character_id=k.source_character_id AND s.event_id=k.event_id)", arg),
                "error", "teller_unaware", "Рассказчик не знал об этом событии");
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k WHERE " + scope + " AND k.is_private=1 AND EXISTS " +
                "(SELECT 1 FROM knowledge o WHERE o.event_id=k.event_id AND o.character_id<>k.character_id)", arg),
                "error", "private_leak", "Личная мысль известна другому персонажу");
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k JOIN events e ON e.id=k.event_id WHERE " + scope + " AND k.acquired_at<e.created_at", arg),
                "warn", "time_order", "Знание получено раньше, чем зарегистрировано событие");
        add(out, Q.rows(db, "SELECT k.id,k.content FROM knowledge k WHERE " + scope + " AND k.summary_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM memory_summaries s WHERE s.id=k.summary_id)", arg),
                "error", "dangling_summary", "Ссылка на несуществующую сводку");
        String sscope = scope.replace("k.character_id", "s.character_id");
        JSONArray sums = Q.rows(db, "SELECT s.id,s.kind,s.content,s.source_ids FROM memory_summaries s WHERE " + sscope, arg);
        for (int i = 0; i < sums.length(); i++) {
            JSONObject s = sums.getJSONObject(i);
            JSONArray src = new JSONArray(s.getString("source_ids"));
            int missing = 0;
            Set<String> evs = new HashSet<>();
            for (int j = 0; j < src.length(); j++) {
                JSONArray k = Q.rows(db, "SELECT event_id FROM knowledge WHERE id=?", src.getString(j));
                if (k.length() == 0) missing++;
                else if (!k.getJSONObject(0).isNull("event_id")) evs.add(k.getJSONObject(0).getString("event_id"));
            }
            if (missing > 0) out.put(issue("error", "summary_missing_sources", "Сводка ссылается на отсутствующие записи: " + missing, s.getString("id")));
            if ("habit".equals(s.getString("kind")) && evs.size() < 3) out.put(issue("error", "weak_habit", "Привычка выведена менее чем из трёх независимых событий", s.getString("id")));
        }
        return out;
    }

    private static void add(JSONArray out, JSONArray rows, String sev, String kind, String text) throws Exception {
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.getJSONObject(i);
            out.put(issue(sev, kind, text + ": «" + clip(r.getString("content"), 60) + "»", r.getString("id")));
        }
    }

    private static JSONObject issue(String sev, String kind, String text, String ref) throws Exception {
        return new JSONObject().put("severity", sev).put("kind", kind).put("text", text).put("ref", ref);
    }

    // ---------- ContextBuilder ----------

    private static String lvl(int v) { return v < 20 ? "почти нет" : v < 40 ? "слабо" : v < 60 ? "умеренно" : v < 80 ? "заметно" : "сильно"; }

    private static String catName(SQLiteDatabase db, Map<String, String> catalog, String id) throws Exception {
        String n = catalog.get(id);
        if (n != null) return n;
        JSONArray r = Q.rows(db, "SELECT name FROM custom_traits WHERE id=? UNION SELECT name FROM custom_archetypes WHERE id=?", id, id);
        return r.length() > 0 ? r.getJSONObject(0).getString("name") : id;
    }

    /** Собирает минимально достаточный контекст: обязательное всегда, остальное — по бюджету токенов (оценка: символы/3). */
    static JSONObject buildContext(SQLiteDatabase db, JSONObject a, Map<String, String> catalog) throws Exception {
        String cid = a.getString("characterId");
        int budget = Q.clamp(a.optInt("maxTokens", 1500), 200, 20000);
        JSONArray cr = Q.rows(db, "SELECT * FROM characters WHERE id=?", cid);
        if (cr.length() == 0) throw new IllegalArgumentException("Персонаж не найден");
        JSONObject ch = cr.getJSONObject(0);
        List<String> required = new ArrayList<>();
        List<String> optional = new ArrayList<>();
        required.add("Ты играешь персонажа в симуляции. Говори и действуй только от его лица. Знай только то, что перечислено в разделе «Знания». " +
                "Не выдумывай факты о мире и других. Обязательные правила нарушать нельзя.");
        StringBuilder p = new StringBuilder("ПЕРСОНАЖ: " + ch.getString("name"));
        for (String f : new String[]{"role", "species", "age"}) if (!ch.getString(f).isEmpty()) p.append("; ").append(f.equals("role") ? "роль " : f.equals("species") ? "вид " : "возраст ").append(ch.getString(f));
        if (!ch.getString("description").isEmpty()) p.append("\nОписание: ").append(clip(ch.getString("description"), 400));
        JSONArray tr = Q.rows(db, "SELECT trait_id,intensity FROM character_traits WHERE character_id=? ORDER BY intensity DESC LIMIT 10", cid);
        if (tr.length() > 0) {
            p.append("\nЧерты: ");
            for (int i = 0; i < tr.length(); i++) p.append(i > 0 ? ", " : "").append(catName(db, catalog, tr.getJSONObject(i).getString("trait_id"))).append(" (").append(lvl((int) tr.getJSONObject(i).getLong("intensity"))).append(")");
        }
        JSONArray ar = Q.rows(db, "SELECT archetype_id,intensity FROM character_archetypes WHERE character_id=? ORDER BY intensity DESC LIMIT 5", cid);
        if (ar.length() > 0) {
            p.append("\nАрхетипы: ");
            for (int i = 0; i < ar.length(); i++) p.append(i > 0 ? ", " : "").append(catName(db, catalog, ar.getJSONObject(i).getString("archetype_id"))).append(" (").append(lvl((int) ar.getJSONObject(i).getLong("intensity"))).append(")");
        }
        JSONArray st = Q.rows(db, "SELECT kind,key,value FROM character_state WHERE character_id=? ORDER BY value DESC", cid);
        if (st.length() > 0) {
            p.append("\nСостояние: ");
            for (int i = 0; i < st.length(); i++) p.append(i > 0 ? ", " : "").append(st.getJSONObject(i).getString("key")).append(" ").append(st.getJSONObject(i).getLong("value"));
        }
        required.add(p.toString());
        JSONArray rules = Q.rows(db, "SELECT category,text FROM world_rules WHERE world_id=? AND category IN ('absolute','conditional') ORDER BY category, created_at", ch.getString("world_id"));
        if (rules.length() > 0) {
            StringBuilder r = new StringBuilder("ОБЯЗАТЕЛЬНЫЕ ПРАВИЛА МИРА:");
            for (int i = 0; i < rules.length(); i++) r.append("\n- ").append("conditional".equals(rules.getJSONObject(i).getString("category")) ? "(условное) " : "").append(rules.getJSONObject(i).getString("text"));
            required.add(r.toString());
        }
        List<String> scene = ids(a.optJSONArray("participantIds"));
        scene.remove(cid);
        String sit = a.optString("situation", "").trim();
        StringBuilder s = new StringBuilder("СЦЕНА:");
        if (!a.optString("location", "").isEmpty()) s.append(" место — ").append(a.optString("location")).append(";");
        if (!scene.isEmpty()) {
            s.append(" присутствуют — ");
            for (int i = 0; i < scene.size(); i++) s.append(i > 0 ? ", " : "").append(name(db, scene.get(i)));
            s.append(";");
        }
        if (!sit.isEmpty()) s.append(" ").append(clip(sit, 600));
        required.add(s.toString());
        String fmt = a.optString("format", "").trim();
        if (!fmt.isEmpty()) required.add("ФОРМАТ ОТВЕТА: " + clip(fmt, 300));
        JSONArray goals = Q.rows(db, "SELECT text FROM character_goals WHERE character_id=? AND status='active' ORDER BY priority, created_at LIMIT 5", cid);
        if (goals.length() > 0) {
            StringBuilder g = new StringBuilder("АКТИВНЫЕ ЦЕЛИ:");
            for (int i = 0; i < goals.length(); i++) g.append("\n- ").append(goals.getJSONObject(i).getString("text"));
            optional.add(g.toString());
        }
        if (!scene.isEmpty()) {
            StringBuilder rl = new StringBuilder();
            for (String other : scene) {
                JSONArray rr = Q.rows(db, "SELECT param,value FROM relationships WHERE from_id=? AND to_id=?", cid, other);
                if (rr.length() == 0) continue;
                rl.append("\n- к ").append(name(db, other)).append(": ");
                for (int i = 0; i < rr.length(); i++) rl.append(i > 0 ? ", " : "").append(rr.getJSONObject(i).getString("param")).append(" ").append(rr.getJSONObject(i).getLong("value"));
            }
            if (rl.length() > 0) optional.add("ОТНОШЕНИЯ:" + rl);
        }
        JSONObject rq = new JSONObject().put("characterId", cid).put("participantIds", a.optJSONArray("participantIds") == null ? new JSONArray() : a.optJSONArray("participantIds"))
                .put("location", a.optString("location", "")).put("query", a.optString("query", sit)).put("limit", 12);
        JSONObject ret = retrieve(db, rq);
        int used = 0;
        JSONArray usedIds = new JSONArray();
        StringBuilder out = new StringBuilder();
        int tokens = 0;
        for (String r : required) { out.append(r).append("\n\n"); tokens += (r.length() + 2) / 3 + 1; }
        boolean truncated = tokens > budget;
        for (String o : optional) {
            int t = o.length() / 3 + 1;
            if (tokens + t > budget) { truncated = true; continue; }
            out.append(o).append("\n\n");
            tokens += t;
        }
        JSONArray items = ret.getJSONArray("items");
        JSONArray sums = ret.getJSONArray("summaries");
        StringBuilder mem = new StringBuilder("ЗНАНИЯ (только это известно персонажу; метка — откуда он это знает):");
        int memTokens = mem.length() / 3 + 1;
        boolean any = false;
        for (int i = 0; i < sums.length(); i++) {
            String line = "\n- [сводка] " + sums.getJSONObject(i).getString("content");
            if (tokens + memTokens + line.length() / 3 + 1 > budget) { truncated = true; continue; }
            mem.append(line); memTokens += line.length() / 3 + 1; any = true;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject k = items.getJSONObject(i);
            String line = "\n- [" + k.getString("source") + (k.getString("status").equals("confirmed") ? "" : ", " + k.getString("status")) + "] " + k.getString("content");
            if (tokens + memTokens + line.length() / 3 + 1 > budget) { truncated = true; continue; }
            mem.append(line); memTokens += line.length() / 3 + 1; used++; any = true;
            usedIds.put(k.getString("id"));
        }
        if (!any) mem.append("\n- (персонаж ничего не знает по этой теме)");
        out.append(mem);
        tokens += memTokens;
        return new JSONObject().put("text", out.toString().trim()).put("tokens", tokens).put("truncated", truncated)
                .put("memoriesUsed", used).put("knowledgeIds", usedIds);
    }
}
