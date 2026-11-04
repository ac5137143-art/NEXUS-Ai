package com.nexus.livingworlds;

import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

/** Проверка ключевых сценариев памяти, правил и бюджета на данных во временной транзакции (всегда откатывается). */
final class SelfTest {
    private SelfTest() { }

    private static void check(JSONArray res, String name, boolean ok, String detail) throws Exception {
        res.put(new JSONObject().put("name", name).put("ok", ok).put("detail", detail));
    }

    static JSONArray run(NexusDb helper, BudgetManager budget) throws Exception {
        SQLiteDatabase db = helper.getWritableDatabase();
        JSONArray res = new JSONArray();
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            String w = Q.id(), ler = Q.id(), and = Q.id();
            db.execSQL("INSERT INTO worlds(id,name,description,kind,created_at,updated_at) VALUES(?,?,?,?,?,?)", new Object[]{w, "_selftest", "", "", now, now});
            for (String[] c : new String[][]{{ler, "Лера"}, {and, "Андрей"}}) {
                db.execSQL("INSERT INTO characters(id,world_id,name,created_at,updated_at) VALUES(?,?,?,?,?)", new Object[]{c[0], w, c[1], now, now});
            }
            // Сценарий 1: Андрей не видел и не слышал
            Memory.recordEvent(db, new JSONObject().put("worldId", w).put("text", "Лера выпила чай на кухне").put("participants", new JSONArray().put(ler))
                    .put("location", "Кухня").put("worldTime", "вт 08:15").put("tag", "чай утром"));
            long andKnow = Q.count(db, "SELECT COUNT(*) FROM knowledge WHERE character_id=?", and);
            int retr = Memory.retrieve(db, new JSONObject().put("characterId", and).put("query", "чай")).getJSONArray("items").length();
            check(res, "1. Андрей не знает о чае", andKnow == 0 && retr == 0, "знаний: " + andKnow + ", найдено при поиске: " + retr);
            // Сценарий 2: Лера рассказала
            String kid = Q.rows(db, "SELECT id FROM knowledge WHERE character_id=?", ler).getJSONObject(0).getString("id");
            Memory.tell(db, new JSONObject().put("fromId", ler).put("toId", and).put("knowledgeId", kid));
            JSONArray ak = Q.rows(db, "SELECT source_type,source_character_id FROM knowledge WHERE character_id=?", and);
            boolean ok2 = ak.length() == 1 && "told".equals(ak.getJSONObject(0).getString("source_type")) && ler.equals(ak.getJSONObject(0).getString("source_character_id"));
            check(res, "2. Знание появилось с источником «рассказ Леры»", ok2, "записей у Андрея: " + ak.length());
            // Сценарий 3: сжатие не уничтожает события
            for (int i = 0; i < 3; i++) {
                JSONObject e = Memory.recordEvent(db, new JSONObject().put("worldId", w).put("text", "Лера пила чай, день " + i).put("participants", new JSONArray().put(ler))
                        .put("importance", 1).put("tag", "чай утром"));
                long old = now - 10 * 86400000L - i * 1000L;
                db.execSQL("UPDATE events SET created_at=? WHERE id=?", new Object[]{old, e.getString("id")});
                db.execSQL("UPDATE knowledge SET acquired_at=? WHERE event_id=?", new Object[]{old, e.getString("id")});
            }
            long evBefore = Q.count(db, "SELECT COUNT(*) FROM events WHERE world_id=?", w);
            JSONObject cr = Memory.compress(db, new JSONObject().put("characterId", ler).put("olderThanDays", 7));
            long evAfter = Q.count(db, "SELECT COUNT(*) FROM events WHERE world_id=?", w);
            JSONArray sums = Q.rows(db, "SELECT id FROM memory_summaries WHERE character_id=? AND kind='period'", ler);
            int restored = sums.length() == 0 ? 0 : Memory.expand(db, sums.getJSONObject(0).getString("id")).getJSONArray("items").length();
            check(res, "3. Сжатие сохранило события и позволяет восстановить подробности", evBefore == evAfter && sums.length() == 1 && restored == 3,
                    "событий до/после: " + evBefore + "/" + evAfter + ", сводок: " + sums.length() + ", восстановлено: " + restored);
            long habitL = Q.count(db, "SELECT COUNT(*) FROM memory_summaries WHERE character_id=? AND kind='habit'", ler);
            long habitA = Q.count(db, "SELECT COUNT(*) FROM memory_summaries WHERE character_id=? AND kind='habit'", and);
            check(res, "3b. Привычка выводится только из ≥3 событий", habitL == 1 && habitA == 0, "у Леры: " + habitL + ", у Андрея (одно рассказанное событие): " + habitA);
            // Сценарий 4: запрещённое действие отклоняется до записи
            Memory.recordEvent(db, new JSONObject().put("worldId", w).put("text", "Лера в кафе").put("participants", new JSONArray().put(ler)).put("location", "Кафе").put("worldTime", "ср 09:00"));
            long before = Q.count(db, "SELECT COUNT(*) FROM events WHERE world_id=?", w);
            boolean rejected = false;
            try {
                Memory.recordEvent(db, new JSONObject().put("worldId", w).put("text", "Лера в парке").put("participants", new JSONArray().put(ler)).put("location", "Парк").put("worldTime", "ср 09:00"));
            } catch (IllegalArgumentException e) { rejected = true; }
            long after = Q.count(db, "SELECT COUNT(*) FROM events WHERE world_id=?", w);
            long rej = Q.count(db, "SELECT COUNT(*) FROM rule_rejections WHERE world_id=?", w);
            check(res, "4. Правило «одно место» отклонило действие до сохранения", rejected && before == after && rej == 1, "отклонено: " + rejected + ", записей отказа: " + rej);
            // Сценарий 5: бюджет
            Q.setSetting(db, "budget.max_requests_day", "1");
            db.execSQL("INSERT INTO request_log(id,ts,status) VALUES(?,?,?)", new Object[]{Q.id(), now, "ok"});
            boolean blocked1 = false, blocked2 = false;
            try { budget.reserve(10, 0, now); } catch (BudgetManager.BudgetException e) { blocked1 = true; }
            String stop = Q.getSetting(db, "budget.stop", "");
            try { budget.reserve(10, 0, now); } catch (BudgetManager.BudgetException e) { blocked2 = true; }
            budget.resume();
            boolean cleared = Q.getSetting(db, "budget.stop", "").isEmpty();
            check(res, "5. Лимит исчерпан: новые запросы блокируются, остановка сохраняется", blocked1 && blocked2 && !stop.isEmpty() && cleared,
                    "первый блок: " + blocked1 + ", повторный: " + blocked2 + ", причина: " + stop);
            // Согласованность
            JSONArray issues = Memory.consistency(db, new JSONObject().put("worldId", w));
            check(res, "6. Проверка согласованности не нашла проблем", issues.length() == 0, "найдено проблем: " + issues.length() + (issues.length() > 0 ? " — " + issues.getJSONObject(0).getString("text") : ""));
        } finally {
            db.endTransaction(); // без setTransactionSuccessful — всё откатывается
        }
        return res;
    }
}
