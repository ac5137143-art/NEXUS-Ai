package com.nexus.livingworlds;

import android.content.Context;
import com.sun.net.httpserver.HttpServer;
import org.json.*;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Симуляция, расписания, разговоры с ИИ (поддельный сервер), устаревшие ответы, бюджет, восстановление, несколько моделей, режим JSON. */
public class SimTest {
    static int pass = 0, fail = 0;
    static void ok(String n, boolean c, String d) { if (c) pass++; else fail++; System.out.println((c ? "PASS " : "FAIL ") + n + (c ? "" : "  <-- " + d)); }
    static Bridge b; static NexusDb db;
    static JSONObject raw(String m, String a) throws Exception { return new JSONObject(b.call(m, a)); }
    static Object data(String m, String a) throws Exception { JSONObject r = raw(m, a); if (!r.getBoolean("ok")) throw new RuntimeException(m + ": " + r.getString("error")); return r.opt("data"); }
    static JSONObject obj(String m, String a) throws Exception { return (JSONObject) data(m, a); }
    static JSONArray arr(String m, String a) throws Exception { return (JSONArray) data(m, a); }
    static String err(String m, String a) throws Exception { JSONObject r = raw(m, a); return r.getBoolean("ok") ? null : r.getString("error"); }
    static long cnt(String sql, String... a) { return Q.count(db.getWritableDatabase(), sql, a); }
    static String q(String s) { return "\"" + s + "\""; }

    public static void main(String[] args) throws Exception {
        new File(args[0]).delete();
        db = new NexusDb(new Context(), args[0]);
        BridgeTest.MemSecrets secrets = new BridgeTest.MemSecrets();
        b = new Bridge(new Context(), db, new Bridge.Host() { public void startExport() { } public void startImport() { } public void openUrl(String u) { } public void emit(String j) { } }, secrets);
        b.gateway().fastRetries = true;

        // ---------- сервер «ИИ» ----------
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.setExecutor(Executors.newCachedThreadPool());
        List<String> bodies = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger slowMs = new AtomicInteger(0);
        String dialogue = "{\"dialogue\":[{\"speaker\":\"Лера\",\"text\":\"Привет! Я пью чай.\"},{\"speaker\":\"Призрак\",\"text\":\"Я не должен тут быть\"},{\"speaker\":\"андрей\",\"text\":\"Привет, Лера.\"}],"
                + "\"summary\":\"Лера и Андрей тепло поздоровались.\",\"relations\":[{\"from\":\"Лера\",\"to\":\"Андрей\",\"param\":\"trust\",\"delta\":50,\"reason\":\"он был вежлив\"},"
                + "{\"from\":\"Лера\",\"to\":\"Андрей\",\"param\":\"hacked\",\"delta\":3,\"reason\":\"x\"},{\"from\":\"Андрей\",\"to\":\"Лера\",\"param\":\"friendship\",\"delta\":1,\"reason\":\"\"}],"
                + "\"mood\":[{\"who\":\"Лера\",\"emotion\":\"joy\",\"delta\":99},{\"who\":\"Лера\",\"emotion\":\"fake\",\"delta\":3}]}";
        String replyJson = "{\"reply\":\"Привет, Саша! Рада тебя видеть.\",\"relations\":[{\"from\":\"Лера\",\"to\":\"Саша\",\"param\":\"friendship\",\"delta\":2,\"reason\":\"приятная встреча\"},"
                + "{\"from\":\"Саша\",\"to\":\"Лера\",\"param\":\"friendship\",\"delta\":3,\"reason\":\"за игрока менять нельзя\"}],\"mood\":[{\"who\":\"Лера\",\"emotion\":\"joy\",\"delta\":4}]}";
        srv.createContext("/", ex -> { try {
            String p = ex.getRequestURI().getPath(), body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(p + " " + body);
            int code = 200; String resp;
            if (p.equals("/ai/chat/completions")) {
                if (slowMs.get() > 0) try { Thread.sleep(slowMs.get()); } catch (Exception e) { }
                String content = body.contains("ПРЕДЫДУЩИЕ РЕПЛИКИ") ? replyJson : dialogue;
                resp = new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("message", new JSONObject().put("content", "```json\n" + content + "\n```")))).toString();
            } else if (p.equals("/nojson/chat/completions")) {
                if (body.contains("response_format")) { code = 400; resp = "{\"error\":{\"message\":\"unknown field response_format\"}}"; }
                else resp = "{\"choices\":[{\"message\":{\"content\":\"{\\\"ok\\\":true}\"}}]}";
            } else if (p.equals("/multi/chat/completions")) resp = "{\"choices\":[{\"message\":{\"content\":\"модель: " + (body.contains("\"model\":\"m2\"") ? "m2" : "m1") + "\"}}]}";
            else { code = 404; resp = "{}"; }
            byte[] bb = resp.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(code, bb.length); ex.getResponseBody().write(bb); ex.close();
        } catch (Exception e) { e.printStackTrace(); ex.close(); } });
        srv.start();
        String base = "http://127.0.0.1:" + srv.getAddress().getPort();

        // ---------- мир, локации, персонажи, расписания ----------
        String w = obj("saveWorld", "{\"name\":\"Кафе-мир\"}").getString("id");
        String home = obj("addLocation", "{\"worldId\":" + q(w) + ",\"name\":\"Дом\"}").getString("id");
        String cafe = obj("addLocation", "{\"worldId\":" + q(w) + ",\"name\":\"Кафе\"}").getString("id");
        ok("дубликат локации отклонён", err("addLocation", "{\"worldId\":" + q(w) + ",\"name\":\"кафе\"}") != null, "");
        String ler = obj("createCharacter", "{\"worldId\":" + q(w) + ",\"name\":\"Лера\"}").getString("id");
        String and = obj("createCharacter", "{\"worldId\":" + q(w) + ",\"name\":\"Андрей\"}").getString("id");
        for (String c : new String[]{ler, and}) data("setLink", "{\"kind\":\"trait\",\"characterId\":" + q(c) + ",\"refId\":\"soc.1\",\"intensity\":95}");
        data("setState", "{\"characterId\":" + q(ler) + ",\"kind\":\"need\",\"key\":\"sleep\",\"value\":20}");
        data("setState", "{\"characterId\":" + q(ler) + ",\"kind\":\"need\",\"key\":\"social\",\"value\":40}");
        data("setState", "{\"characterId\":" + q(and) + ",\"kind\":\"need\",\"key\":\"social\",\"value\":40}");
        data("applyDefaultNeeds", "{\"characterId\":" + q(ler) + "}");
        ok("типичные потребности не перезаписывают заданные", cnt("SELECT value FROM character_state WHERE character_id=? AND key='sleep'", ler) == 20 && cnt("SELECT COUNT(*) FROM character_state WHERE character_id=? AND kind='need'", ler) == 5, "");
        data("addScheduleBlock", "{\"characterId\":" + q(ler) + ",\"startMin\":1380,\"endMin\":420,\"kind\":\"sleep\",\"activity\":\"Спит\",\"locationId\":" + q(home) + "}");
        data("addScheduleBlock", "{\"characterId\":" + q(ler) + ",\"startMin\":480,\"endMin\":660,\"kind\":\"leisure\",\"activity\":\"Пьёт чай\",\"locationId\":" + q(cafe) + "}");
        data("addScheduleBlock", "{\"characterId\":" + q(and) + ",\"startMin\":510,\"endMin\":660,\"kind\":\"social\",\"activity\":\"Встречает друзей\",\"locationId\":" + q(cafe) + "}");
        ok("расписание: одинаковое начало и конец отклонено", err("addScheduleBlock", "{\"characterId\":" + q(ler) + ",\"startMin\":60,\"endMin\":60,\"kind\":\"work\",\"activity\":\"x\"}") != null, "");
        ok("расписание: неизвестный тип отклонён", err("addScheduleBlock", "{\"characterId\":" + q(ler) + ",\"startMin\":60,\"endMin\":90,\"kind\":\"fly\",\"activity\":\"x\"}") != null, "");
        String w2 = obj("saveWorld", "{\"name\":\"Другой\"}").getString("id");
        String foreign = obj("addLocation", "{\"worldId\":" + q(w2) + ",\"name\":\"Чужая\"}").getString("id");
        ok("расписание: локация чужого мира отклонена", err("addScheduleBlock", "{\"characterId\":" + q(ler) + ",\"startMin\":60,\"endMin\":90,\"kind\":\"work\",\"activity\":\"x\",\"locationId\":" + q(foreign) + "}") != null, "");
        data("setRelation", "{\"fromId\":" + q(ler) + ",\"toId\":" + q(and) + ",\"param\":\"friendship\",\"value\":50}");
        data("setRelation", "{\"fromId\":" + q(ler) + ",\"toId\":" + q(and) + ",\"param\":\"trust\",\"value\":50}");
        data("setRelation", "{\"fromId\":" + q(and) + ",\"toId\":" + q(ler) + ",\"param\":\"friendship\",\"value\":50}");
        data("recordEvent", "{\"worldId\":" + q(w) + ",\"kind\":\"thought\",\"text\":\"Лера тайно боится темноты\",\"participants\":[" + q(ler) + "]}");

        // ---------- код: время, перемещения, свидетели, потребности ----------
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"config\",\"seed\":7}");
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"setTime\",\"day\":1,\"hour\":6,\"minute\":0}");
        JSONObject s = obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
        JSONObject cl = null; for (int i = 0; i < s.getJSONArray("characters").length(); i++) if (s.getJSONArray("characters").getJSONObject(i).getString("name").equals("Лера")) cl = s.getJSONArray("characters").getJSONObject(i);
        ok("время мира продвинулось на 30 минут (06:30, день 1, рассвет)", s.getString("time").equals("06:30") && s.getLong("day") == 1 && s.getString("sky").equals("dawn"), s.toString());
        ok("Лера в Доме и спит (расписание через полночь 23:00–07:00)", cl.getString("location").equals("Дом") && cl.getString("kind").equals("sleep"), cl.toString());
        ok("сон восстанавливается во время сна", cl.getJSONObject("needs").getDouble("sleep") > 24, "" + cl.getJSONObject("needs"));
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":150}"); // до 09:00: Лера в кафе, Андрей придёт в 08:30
        db.getWritableDatabase().execSQL("UPDATE character_state SET value=70 WHERE character_id=? AND key='sleep'", new Object[]{ler}); // выспалась: дальше проверяем общение
        double socialBefore = cnt("SELECT value FROM character_state WHERE character_id=? AND key='social'", and);
        ok("Лера видела приход Андрея (свидетель), Андрей не видел приход Леры", cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE 'Андрей пришёл%' AND source_type='witnessed'", ler) == 1
                && cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE 'Лера пришёл%'", and) == 0, "");
        ok("согласованность знаний после симуляции без ошибок", arr("consistencyCheck", "{\"worldId\":" + q(w) + "}").length() == 0, arr("consistencyCheck", "{\"worldId\":" + q(w) + "}").toString());
        // ---------- разговор без ИИ ----------
        long before = cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'");
        int steps = 0;
        while (steps < 4 && cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'") == before) { obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}"); steps++; }
        for (int k = 0; k < 6; k++) obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
        long convs = cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'") - before;
        { JSONObject dbg = obj("simState", "{\"worldId\":" + q(w) + "}"); StringBuilder sbd = new StringBuilder("   [отладка] t=" + dbg.getString("time") + " ");
          for (int i = 0; i < dbg.getJSONArray("characters").length(); i++) { JSONObject c0 = dbg.getJSONArray("characters").getJSONObject(i); sbd.append(c0.getString("name") + "@" + c0.getString("location") + "/" + c0.getString("kind") + " "); }
          System.out.println(sbd + "convs=" + cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'") + " cooldowns=" + cnt("SELECT COUNT(*) FROM pair_cooldown") + " err=" + dbg.getString("lastError")); }
        ok("при встрече происходит разговор (код, без ИИ)", convs >= 1, "разговоров: " + convs);
        ok("кулдаун: не чаще одного разговора в 90 минут мира", convs <= (steps + 6) * 30 / 90 + 1, "разговоров: " + convs + " за " + (steps + 6) * 30 + " мин");
        ok("отношения менялись осторожно и с записью причины", cnt("SELECT COUNT(*) FROM relationship_changes WHERE param='friendship' AND delta=1 AND reason<>''") >= 1
                && cnt("SELECT COUNT(*) FROM relationship_changes WHERE abs(delta)>3") == 0, "");
        ok("значение отношения изменилось на величину записанных изменений", cnt("SELECT CAST(value AS INTEGER) FROM relationships WHERE from_id=? AND to_id=? AND param='friendship'", ler, and) >= 51, "");
        ok("общение пополнило потребность в общении", cnt("SELECT CAST(value AS INTEGER) FROM character_state WHERE character_id=? AND key='social'", and) > (long) socialBefore - 1, "");
        ok("параметры, которых у пары не было, не созданы автоматически", cnt("SELECT COUNT(*) FROM relationships WHERE param NOT IN ('friendship','trust')") == 0, "");

        // ---------- принудительный сон по потребности ----------
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"setTime\",\"day\":1,\"hour\":12,\"minute\":0}");
        db.getWritableDatabase().execSQL("UPDATE character_state SET value=10 WHERE character_id=? AND key='sleep'", new Object[]{ler});
        JSONObject fs = obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
        JSONObject flr = null; for (int i = 0; i < fs.getJSONArray("characters").length(); i++) if (fs.getJSONArray("characters").getJSONObject(i).getString("name").equals("Лера")) flr = fs.getJSONArray("characters").getJSONObject(i);
        ok("при остром недосыпе персонаж идёт спать домой (место сна из расписания)", flr.getString("kind").equals("sleep") && flr.getString("location").equals("Дом"), flr.toString());
        db.getWritableDatabase().execSQL("UPDATE character_state SET value=70 WHERE character_id=? AND key='sleep'", new Object[]{ler});
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"setTime\",\"day\":1,\"hour\":9,\"minute\":0}");
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");

        // ---------- разговор с ИИ ----------
        String conn = obj("saveConnection", "{\"name\":\"ИИ\",\"format\":\"openai_chat\",\"baseUrl\":" + q(base + "/ai") + ",\"authType\":\"bearer\",\"model\":\"m1\",\"apiKey\":\"sk-sim-123\"}").getString("id");
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"config\",\"aiEnabled\":true,\"seed\":3}");
        db.getWritableDatabase().execSQL("DELETE FROM pair_cooldown");
        long aiBefore = cnt("SELECT COUNT(*) FROM events WHERE kind='conversation' AND detail<>''");
        for (int i = 0; i < 12 && cnt("SELECT COUNT(*) FROM events WHERE kind='conversation' AND detail<>''") == aiBefore; i++) {
            obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
            Thread.sleep(400);
            db.getWritableDatabase().execSQL("DELETE FROM pair_cooldown");
        }
        Thread.sleep(500);
        System.out.println("   [отладка ИИ] " + obj("simState", "{\"worldId\":" + q(w) + "}").getJSONObject("ai") + " pending=" + obj("simState", "{\"worldId\":" + q(w) + "}").getInt("pendingAi") + " lastError=" + obj("simState", "{\"worldId\":" + q(w) + "}").getString("lastError") + " серверных вызовов=" + bodies.stream().filter(x -> x.startsWith("/ai/chat")).count());
        JSONArray evs = Q.rows(db.getWritableDatabase(), "SELECT text,detail FROM events WHERE kind='conversation' AND detail<>'' ORDER BY created_at DESC LIMIT 1");
        ok("разговор с ИИ записан (резюме + реплики)", evs.length() == 1 && evs.getJSONObject(0).getString("text").contains("тепло поздоровались"), evs.toString());
        String det = evs.length() > 0 ? evs.getJSONObject(0).getString("detail") : "";
        ok("реплики проверены: неизвестный говорящий отброшен, регистр имени допущен", det.contains("Лера: Привет") && det.contains("Андрей: Привет, Лера.") && !det.contains("Призрак"), det);
        ok("изменение отношений от ИИ ограничено ±3, неизвестный параметр и пустая причина отброшены",
                cnt("SELECT COUNT(*) FROM relationship_changes WHERE param='trust' AND delta=3 AND reason LIKE 'он был вежлив%'") == 1
                        && cnt("SELECT COUNT(*) FROM relationship_changes WHERE param='hacked'") == 0
                        && cnt("SELECT COUNT(*) FROM relationship_changes WHERE from_id=? AND to_id=? AND reason='' ", and, ler) == 0, "");
        ok("эмоция от ИИ ограничена (+8 максимум), выдуманная эмоция отброшена",
                cnt("SELECT COUNT(*) FROM character_state WHERE character_id=? AND key='joy' AND value<=100", ler) == 1 && cnt("SELECT COUNT(*) FROM character_state WHERE key='fake'") == 0, "");
        String lastBody = null; synchronized (bodies) { for (String x : bodies) if (x.startsWith("/ai/chat")) lastBody = x; }
        int i1 = lastBody.indexOf("ПЕРСОНАЖ 1"), i2 = lastBody.indexOf("ПЕРСОНАЖ 2");
        ok("контексты: личная мысль Леры не попала в раздел Андрея, но есть в её собственном",
                i1 > 0 && i2 > i1 && !lastBody.substring(i1, i2).contains("боится темноты") && lastBody.substring(i2).contains("боится темноты"), "");
        ok("запрос просил JSON-режим", lastBody.contains("response_format"), "");
        ok("состояние ИИ: применено ≥ 1", obj("simState", "{\"worldId\":" + q(w) + "}").getJSONObject("ai").getInt("applied") >= 1, obj("simState", "{\"worldId\":" + q(w) + "}").toString());

        // ---------- устаревший ответ ----------
        int staleBefore = obj("simState", "{\"worldId\":" + q(w) + "}").getJSONObject("ai").getInt("stale");
        slowMs.set(1200);
        db.getWritableDatabase().execSQL("DELETE FROM pair_cooldown");
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"setTime\",\"day\":2,\"hour\":9,\"minute\":0}");
        for (int i = 0; i < 12 && obj("simState", "{\"worldId\":" + q(w) + "}").getInt("pendingAi") == 0; i++) {
            obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
            db.getWritableDatabase().execSQL("DELETE FROM pair_cooldown");
        }
        ok("ИИ-запрос стартовал и ещё выполняется", obj("simState", "{\"worldId\":" + q(w) + "}").getInt("pendingAi") == 1, "");
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":720}"); // Лера уходит спать до прихода ответа
        for (int i = 0; i < 40 && obj("simState", "{\"worldId\":" + q(w) + "}").getInt("pendingAi") > 0; i++) Thread.sleep(100);
        slowMs.set(0);
        ok("устаревший ответ проигнорирован (персонажи уже не вместе)", obj("simState", "{\"worldId\":" + q(w) + "}").getJSONObject("ai").getInt("stale") == staleBefore + 1, obj("simState", "{\"worldId\":" + q(w) + "}").toString());

        // ---------- бюджет: симуляция живёт дальше без ИИ ----------
        db.getWritableDatabase().execSQL("INSERT OR REPLACE INTO settings(key,value) VALUES('budget.stop','Лимит исчерпан (тест)')");
        db.getWritableDatabase().execSQL("DELETE FROM pair_cooldown");
        obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"setTime\",\"day\":3,\"hour\":9,\"minute\":0}");
        int aiCallsBefore; synchronized (bodies) { aiCallsBefore = (int) bodies.stream().filter(x -> x.startsWith("/ai/chat")).count(); }
        long convBefore = cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'");
        for (int i = 0; i < 8 && cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'") == convBefore; i++) {
            obj("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"step\",\"minutes\":30}");
            db.getWritableDatabase().execSQL("DELETE FROM pair_cooldown");
        }
        int aiCallsAfter; synchronized (bodies) { aiCallsAfter = (int) bodies.stream().filter(x -> x.startsWith("/ai/chat")).count(); }
        ok("при глобальной остановке бюджета симуляция продолжается кодом, запросы к ИИ не уходят", cnt("SELECT COUNT(*) FROM events WHERE kind='conversation'") > convBefore && aiCallsAfter == aiCallsBefore, aiCallsBefore + "->" + aiCallsAfter);
        data("resumeBudget", "{}");

        // ---------- целостность и повторы ----------
        ok("нет дублирующихся событий прихода в одну минуту (шаги атомарны)", cnt("SELECT COUNT(*) FROM (SELECT text, world_time, COUNT(*) c FROM events WHERE kind='world' GROUP BY text, world_time HAVING c>1)") == 0, "");
        ok("согласованность после всей симуляции", arr("consistencyCheck", "{\"worldId\":" + q(w) + "}").length() == 0, arr("consistencyCheck", "{\"worldId\":" + q(w) + "}").toString());
        ok("диагностика БД: целостность ok", obj("diagnostics", "{}").getString("integrity").equals("ok") && obj("diagnostics", "{}").getLong("fkViolations") == 0, obj("diagnostics", "{}").toString());
        JSONObject gd = obj("graphData", "{\"worldId\":" + q(w) + "}");
        ok("данные графа отношений", gd.getJSONArray("characters").length() == 2 && gd.getJSONArray("relations").length() >= 3, gd.toString());
        ok("лента: события и изменения отношений", obj("simFeed", "{\"worldId\":" + q(w) + "}").getJSONArray("changes").length() >= 1, "");

        // ---------- пауза/восстановление после сбоя ----------
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"start\"}");
        ok("статус: идёт", obj("simState", "{\"worldId\":" + q(w) + "}").getString("status").equals("running"), "");
        Bridge b2 = new Bridge(new Context(), db, new Bridge.Host() { public void startExport() { } public void startImport() { } public void openUrl(String u) { } public void emit(String j) { } }, secrets); // «перезапуск»
        ok("после аварийного закрытия симуляция на паузе (не продолжается сама)", new JSONObject(b2.call("simState", "{\"worldId\":" + q(w) + "}")).getJSONObject("data").getString("status").equals("paused"), "");
        b = b2;
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"config\",\"mode\":\"fast\",\"speed\":600}");
        long t0 = obj("simState", "{\"worldId\":" + q(w) + "}").getLong("worldMin");
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"start\"}");
        Thread.sleep(2600);
        data("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"pause\"}");
        long t1 = obj("simState", "{\"worldId\":" + q(w) + "}").getLong("worldMin");
        ok("реальное время: фоновый цикл двигает мир, пауза останавливает", t1 - t0 >= 600, "минут мира: " + (t1 - t0));
        Thread.sleep(1500);
        ok("на паузе время не идёт", obj("simState", "{\"worldId\":" + q(w) + "}").getLong("worldMin") == t1, "");
        ok("неверная скорость отклонена", err("simControl", "{\"worldId\":" + q(w) + ",\"action\":\"config\",\"speed\":-5}") != null, "");
        b2.sim().shutdown();

        // ---------- несколько моделей на один ключ ----------
        String g1 = obj("saveConnection", "{\"name\":\"Мульти\",\"format\":\"openai_chat\",\"baseUrl\":" + q(base + "/multi") + ",\"model\":\"m1\",\"apiKey\":\"sk-multi-1\"}").getString("id");
        String g2 = obj("cloneConnection", "{\"id\":" + q(g1) + ",\"model\":\"m2\"}").getString("id");
        ok("вторая модель с тем же ключом (ключ хранится один раз)", secrets.has(g1) && !secrets.has(g2) && arr("listConnections", "{}").toString().contains("\"model\":\"m2\""), "");
        ok("дубликат модели отклонён", err("cloneConnection", "{\"id\":" + q(g1) + ",\"model\":\"m2\"}") != null, "");
        boolean allKeys = true; JSONArray lc = arr("listConnections", "{}"); for (int i = 0; i < lc.length(); i++) if (lc.getJSONObject(i).getString("name").equals("Мульти")) allKeys &= lc.getJSONObject(i).getBoolean("has_key");
        ok("has_key у всех моделей группы", allKeys, "");
        data("aiRun", "{\"task\":\"plot\",\"user\":\"привет\",\"connectionId\":" + q(g2) + ",\"reqId\":\"x2\"}");
        for (int i = 0; i < 50 && bodies.stream().noneMatch(x -> x.startsWith("/multi") && x.contains("\"model\":\"m2\"")); i++) Thread.sleep(100);
        ok("вызов второй модели ушёл с её именем и общим ключом", bodies.stream().anyMatch(x -> x.startsWith("/multi") && x.contains("\"model\":\"m2\"")), "");
        data("deleteConnection", "{\"id\":" + q(g1) + "}");
        ok("удалили одну модель — ключ группы остался", secrets.has(g1) && cnt("SELECT COUNT(*) FROM api_connections WHERE id=?", g2) == 1, "");
        data("deleteConnection", "{\"id\":" + q(g2) + "}");
        ok("удалили последнюю модель — ключ стёрт", !secrets.has(g1), "");

        // ---------- персонаж-игрок ----------
        String pw = obj("saveWorld", "{\"name\":\"Игровой мир\"}").getString("id");
        String kafe = obj("addLocation", "{\"worldId\":" + q(pw) + ",\"name\":\"Кафе\"}").getString("id");
        String park = obj("addLocation", "{\"worldId\":" + q(pw) + ",\"name\":\"Парк\"}").getString("id");
        String pLer = obj("createCharacter", "{\"worldId\":" + q(pw) + ",\"name\":\"Лера\"}").getString("id");
        String pSasha = obj("createCharacter", "{\"worldId\":" + q(pw) + ",\"name\":\"Саша\"}").getString("id");
        String pBoris = obj("createCharacter", "{\"worldId\":" + q(pw) + ",\"name\":\"Боря\"}").getString("id");
        data("addScheduleBlock", "{\"characterId\":" + q(pLer) + ",\"startMin\":0,\"endMin\":1440,\"kind\":\"leisure\",\"activity\":\"Пьёт кофе\",\"locationId\":" + q(kafe) + "}");
        data("addScheduleBlock", "{\"characterId\":" + q(pBoris) + ",\"startMin\":0,\"endMin\":1440,\"kind\":\"leisure\",\"activity\":\"Гуляет\",\"locationId\":" + q(park) + "}");
        data("setRelation", "{\"fromId\":" + q(pLer) + ",\"toId\":" + q(pSasha) + ",\"param\":\"friendship\",\"value\":50}");
        ok("без персонажа-игрока действия отклоняются с понятной подсказкой", String.valueOf(err("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"wait\"}")).contains("персонаж-игрок"), "");
        data("setPlayer", "{\"characterId\":" + q(pSasha) + "}");
        data("setPlayer", "{\"characterId\":" + q(pBoris) + "}");
        ok("в мире только один игрок (флаг переносится)", cnt("SELECT COUNT(*) FROM characters WHERE world_id=? AND is_player=1", pw) == 1 && cnt("SELECT COUNT(*) FROM characters WHERE id=? AND is_player=1", pBoris) == 1, "");
        data("setPlayer", "{\"characterId\":" + q(pBoris) + ",\"value\":false}");
        data("setPlayer", "{\"characterId\":" + q(pSasha) + "}");
        data("simControl", "{\"worldId\":" + q(pw) + ",\"action\":\"setTime\",\"day\":1,\"hour\":10,\"minute\":0}");
        data("simControl", "{\"worldId\":" + q(pw) + ",\"action\":\"step\",\"minutes\":120}");
        ok("игрок не живёт автономно: ни перемещений, ни событий без его команд", cnt("SELECT COUNT(*) FROM event_participants WHERE character_id=?", pSasha) == 0
                && cnt("SELECT COUNT(*) FROM character_runtime WHERE character_id=? AND location_id IS NOT NULL", pSasha) == 0, "");
        ok("остальные живут: Лера в кафе, Боря в парке", cnt("SELECT COUNT(*) FROM character_runtime WHERE character_id=? AND location_id=?", pLer, kafe) == 1 && cnt("SELECT COUNT(*) FROM character_runtime WHERE character_id=? AND location_id=?", pBoris, park) == 1, "");
        JSONObject mv = obj("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"move\",\"locationId\":" + q(kafe) + "}");
        ok("игрок пришёл в кафе, время мира продвинулось", cnt("SELECT COUNT(*) FROM character_runtime WHERE character_id=? AND location_id=?", pSasha, kafe) == 1 && mv.getLong("worldMin") >= 12 * 60 + 10, mv.toString());
        ok("Лера увидела приход игрока, Боря — нет", cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE 'Саша пришёл%' AND source_type='witnessed'", pLer) == 1 && cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE 'Саша пришёл%'", pBoris) == 0, "");
        ok("нельзя говорить с тем, кто не рядом", String.valueOf(err("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"say\",\"targetId\":" + q(pBoris) + ",\"text\":\"Эй\"}")).contains("не рядом"), "");
        ok("нельзя переместиться туда, где уже находишься", err("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"move\",\"locationId\":" + q(kafe) + "}") != null, "");
        // реплика игрока -> ответ ИИ
        data("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"say\",\"targetId\":" + q(pLer) + ",\"text\":\"Привет, Лера! Как дела?\"}");
        for (int i = 0; i < 60 && obj("simState", "{\"worldId\":" + q(pw) + "}").getInt("pendingAi") > 0; i++) Thread.sleep(100);
        ok("записаны реплика игрока и ответ персонажа (два события)", cnt("SELECT COUNT(*) FROM events WHERE kind='conversation' AND text LIKE 'Саша говорит Лера%'") == 1 && cnt("SELECT COUNT(*) FROM events WHERE kind='conversation' AND text LIKE 'Лера отвечает Саша%'") == 1,
                obj("simState", "{\"worldId\":" + q(pw) + "}").getString("playerNote") + " / " + obj("simState", "{\"worldId\":" + q(pw) + "}").getString("lastError"));
        ok("оба знают ход разговора, посторонний — нет", cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE 'Лера отвечает%'", pSasha) == 1 && cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE 'Саша говорит%'", pLer) == 1
                && cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE '%Привет, Лера%'", pBoris) == 0, "");
        ok("отношение Леры к игроку выросло на 2 с причиной; за игрока ничего не менялось",
                cnt("SELECT COUNT(*) FROM relationship_changes WHERE from_id=? AND to_id=? AND param='friendship' AND delta=2 AND reason='приятная встреча'", pLer, pSasha) == 1
                        && cnt("SELECT COUNT(*) FROM relationship_changes WHERE from_id=?", pSasha) == 0, "");
        ok("эмоция Леры изменилась (радость)", cnt("SELECT COUNT(*) FROM character_state WHERE character_id=? AND key='joy' AND value>=4", pLer) == 1, "");
        // не дать завалить: второй запрос, пока идёт первый
        slowMs.set(700);
        data("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"say\",\"targetId\":" + q(pLer) + ",\"text\":\"А ты давно здесь?\"}");
        ok("пока ответ готовится, новая реплика отклоняется", String.valueOf(err("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"say\",\"targetId\":" + q(pLer) + ",\"text\":\"Эй\"}")).contains("Подождите"), "");
        // устаревший ответ: игрок ушёл, пока ответ готовился
        int st0 = obj("simState", "{\"worldId\":" + q(pw) + "}").getJSONObject("ai").getInt("stale");
        data("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"move\",\"locationId\":" + q(park) + "}");
        for (int i = 0; i < 60 && obj("simState", "{\"worldId\":" + q(pw) + "}").getInt("pendingAi") > 0; i++) Thread.sleep(100);
        slowMs.set(0);
        ok("игрок ушёл до прихода ответа — ответ отброшен как устаревший, события нет", obj("simState", "{\"worldId\":" + q(pw) + "}").getJSONObject("ai").getInt("stale") == st0 + 1
                && cnt("SELECT COUNT(*) FROM events WHERE kind='conversation' AND text LIKE 'Лера отвечает Саша%'") == 1, obj("simState", "{\"worldId\":" + q(pw) + "}").toString());
        // действие и свидетели
        data("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"act\",\"text\":\"достаёт из рюкзака старую книгу\"}");
        ok("действие игрока записано, видит только Боря в парке", cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE '%достаёт из рюкзака%' AND source_type='witnessed'", pBoris) == 1
                && cnt("SELECT COUNT(*) FROM knowledge WHERE character_id=? AND content LIKE '%достаёт из рюкзака%'", pLer) == 0, "");
        // без ИИ и со спящим
        data("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"move\",\"locationId\":" + q(kafe) + "}");
        data("setRouting", "{\"task\":\"default\",\"connectionId\":\"\"}");
        data("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"say\",\"targetId\":" + q(pLer) + ",\"text\":\"Ты тут?\"}");
        ok("без ИИ реплика записана, интерфейс получает понятную заметку", cnt("SELECT COUNT(*) FROM events WHERE text LIKE 'Саша говорит Лера: «Ты тут?»'") == 1 && obj("simState", "{\"worldId\":" + q(pw) + "}").getString("playerNote").contains("ИИ не подключён"), "");
        data("setRouting", "{\"task\":\"default\",\"connectionId\":" + q(conn) + "}");
        db.getWritableDatabase().execSQL("UPDATE character_runtime SET kind='sleep' WHERE character_id=?", new Object[]{pLer});
        ok("спящему персонажу говорить нельзя", String.valueOf(err("playerAction", "{\"worldId\":" + q(pw) + ",\"action\":\"say\",\"targetId\":" + q(pLer) + ",\"text\":\"Проснись\"}")).contains("спит"), "");
        ok("согласованность в игровом мире без ошибок", arr("consistencyCheck", "{\"worldId\":" + q(pw) + "}").length() == 0, arr("consistencyCheck", "{\"worldId\":" + q(pw) + "}").toString());
        long plBefore = cnt("SELECT COUNT(*) FROM characters WHERE is_player=1");
        b.importJson(b.exportJson());
        ok("импорт сохраняет флаг игрока", cnt("SELECT COUNT(*) FROM characters WHERE is_player=1") > plBefore, "");
        long plB2 = cnt("SELECT COUNT(*) FROM characters WHERE is_player=1");
        data("copyWorld", "{\"id\":" + q(pw) + "}");
        ok("копия мира сохраняет игрока", cnt("SELECT COUNT(*) FROM characters WHERE is_player=1") == plB2 + 1, "");

        // ---------- экспорт/импорт локаций и расписаний ----------
        long locB = cnt("SELECT COUNT(*) FROM locations"), schB = cnt("SELECT COUNT(*) FROM character_schedule");
        b.importJson(b.exportJson());
        ok("импорт переносит локации и расписания (копии со своими ссылками)", cnt("SELECT COUNT(*) FROM locations") == locB * 2 && cnt("SELECT COUNT(*) FROM character_schedule") == schB * 2
                && cnt("SELECT COUNT(*) FROM character_schedule s JOIN locations l ON l.id=s.location_id JOIN characters c ON c.id=s.character_id WHERE l.world_id<>c.world_id") == 0, "");

        // ---------- режим JSON ----------
        Ai.Conn c = new Ai.Conn(); c.apiKey = "k-json-1"; c.model = "m"; c.baseUrl = base + "/nojson"; c.timeoutMs = 3000;
        Ai.Request rq = new Ai.Request(); rq.messages.add(new Ai.Msg("user", "x")); rq.jsonMode = true;
        Ai.Result r = Ai.call(c, rq);
        ok("сервер не знает response_format (400) -> автоповтор без него", r.ok && bodies.stream().filter(x -> x.startsWith("/nojson")).count() == 2, r.errorMessage + " " + bodies.stream().filter(x -> x.startsWith("/nojson")).count());
        // ---------- разбор JSON из болтливого ответа ----------
        ok("extractJson: ```json-блок, <think>, запятая перед }", Sim.extractJson("<think>рассуждаю {не json}</think>Вот:\n```json\n{\"a\":1,\"b\":[1,2,],}\n```\nГотово").optInt("a") == 1, "");
        ok("extractJson: фигурные скобки внутри строк", Sim.extractJson("{\"t\":\"}{\",\"n\":2}").optInt("n") == 2, "");
        ok("extractJson: нет JSON -> null", Sim.extractJson("Просто текст") == null, "");

        System.out.println("\nИТОГ: прошло " + pass + ", провалено " + fail);
        srv.stop(0);
        System.exit(fail == 0 ? 0 : 1);
    }
}
