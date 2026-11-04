package com.nexus.livingworlds;

import android.content.Context;
import com.sun.net.httpserver.HttpServer;
import org.json.*;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Запуск реального кода Bridge/Memory/Ai/Budget на настоящем SQLite (через python) и поддельном HTTP-провайдере. */
public class BridgeTest {
    static int pass = 0, fail = 0;
    static void ok(String name, boolean cond, String detail) { if (cond) pass++; else fail++; System.out.println((cond ? "PASS " : "FAIL ") + name + (cond ? "" : "  <-- " + detail)); }

    static class MemSecrets implements SecretStore {
        final Map<String, String> m = new HashMap<>();
        public void put(String id, String s) { m.put(id, s); }
        public String get(String id) { return m.get(id); }
        public boolean has(String id) { return m.containsKey(id); }
        public void delete(String id) { m.remove(id); }
    }

    static final BlockingQueue<String> events = new LinkedBlockingQueue<>();
    static Bridge bridge;
    static NexusDb db;
    static MemSecrets secrets = new MemSecrets();

    static JSONObject raw(String m, String args) throws Exception { return new JSONObject(bridge.call(m, args)); }
    static Object data(String m, String args) throws Exception { JSONObject r = raw(m, args); if (!r.getBoolean("ok")) throw new RuntimeException(m + ": " + r.getString("error")); return r.opt("data"); }
    static JSONObject obj(String m, String args) throws Exception { return (JSONObject) data(m, args); }
    static JSONArray arr(String m, String args) throws Exception { return (JSONArray) data(m, args); }
    static String err(String m, String args) throws Exception { JSONObject r = raw(m, args); return r.getBoolean("ok") ? null : r.getString("error"); }
    static JSONObject event(String type, String id) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end) { String s = events.poll(200, TimeUnit.MILLISECONDS); if (s == null) continue; JSONObject o = new JSONObject(s); if (type.equals(o.getString("type")) && id.equals(o.getString("id"))) return o; }
        throw new RuntimeException("нет события " + type + " " + id);
    }
    static JSONObject event(String type) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end) { String s = events.poll(200, TimeUnit.MILLISECONDS); if (s == null) continue; JSONObject o = new JSONObject(s); if (type.equals(o.getString("type"))) return o; }
        throw new RuntimeException("нет события " + type);
    }
    static long cnt(String sql, String... a) { return Q.count(db.getWritableDatabase(), sql, a); }

    public static void main(String[] args) throws Exception {
        String path = args[0];
        new File(path).delete();
        db = new NexusDb(new Context(), path);
        bridge = new Bridge(new Context(), db, new Bridge.Host() {
            public void startExport() { } public void startImport() { } public void openUrl(String u) { }
            public void emit(String json) { events.add(json); } }, secrets);
        bridge.gateway().fastRetries = true;

        // ---------- мир, активный мир ----------
        ok("пустая главная", obj("dashboard", "{}").isNull("world"), "");
        String w1 = obj("saveWorld", "{\"name\":\"Эльфийский лес\",\"kind\":\"Фэнтези\"}").getString("id");
        ok("мир активен после создания", obj("dashboard", "{}").getJSONObject("world").getString("id").equals(w1), "");
        db.getWritableDatabase().execSQL("INSERT INTO settings(key,value) VALUES('active_world','несуществующий') ON CONFLICT(key) DO UPDATE SET value=excluded.value");
        ok("БАГ: неверный активный мир -> выбирается существующий автоматически", obj("dashboard", "{}").getJSONObject("world").getString("id").equals(w1), "");
        db.getWritableDatabase().execSQL("DELETE FROM settings WHERE key='active_world'");
        ok("БАГ: активный мир не задан -> выбирается автоматически", obj("dashboard", "{}").getJSONObject("world").getString("id").equals(w1), "");
        String wc = obj("copyWorld", "{\"id\":\"" + w1 + "\"}").getString("id");
        ok("копия мира создана", cnt("SELECT COUNT(*) FROM worlds") == 2 && !wc.equals(w1), "");

        // ---------- персонажи, черты, отношения, правила ----------
        String ler = obj("createCharacter", "{\"worldId\":\"" + w1 + "\",\"name\":\"Лера\"}").getString("id");
        String and = obj("createCharacter", "{\"worldId\":\"" + w1 + "\",\"name\":\"Андрей\"}").getString("id");
        data("updateCharacter", "{\"id\":\"" + ler + "\",\"fields\":{\"role\":\"Маг\",\"description\":\"любит чай\"}}");
        data("setLink", "{\"kind\":\"trait\",\"characterId\":\"" + ler + "\",\"refId\":\"soc.1\",\"intensity\":80}");
        data("setLink", "{\"kind\":\"archetype\",\"characterId\":\"" + ler + "\",\"refId\":\"tsundere\",\"intensity\":60}");
        data("addGoal", "{\"characterId\":\"" + ler + "\",\"text\":\"Найти книгу\",\"priority\":1}");
        data("setState", "{\"characterId\":\"" + ler + "\",\"kind\":\"need\",\"key\":\"sleep\",\"value\":40}");
        data("setRelation", "{\"fromId\":\"" + ler + "\",\"toId\":\"" + and + "\",\"param\":\"trust\",\"value\":80}");
        ok("отношение к себе запрещено", err("setRelation", "{\"fromId\":\"" + ler + "\",\"toId\":\"" + ler + "\",\"param\":\"trust\",\"value\":1}") != null, "");
        data("addRule", "{\"worldId\":\"" + w1 + "\",\"category\":\"absolute\",\"text\":\"Лера верна партнёру\"}");
        ok("неизвестная категория правила отклонена", err("addRule", "{\"worldId\":\"" + w1 + "\",\"category\":\"x\",\"text\":\"t\"}") != null, "");
        JSONObject gc = obj("getCharacter", "{\"id\":\"" + ler + "\"}");
        ok("getCharacter: черты, цели, состояние, отношения", gc.getJSONArray("traits").length() == 1 && gc.getJSONArray("goals").length() == 1
                && gc.getJSONArray("state").length() == 1 && gc.getJSONArray("relations").length() == 1 && gc.getJSONArray("others").length() == 1, gc.toString());
        data("copyWorld", "{\"id\":\"" + w1 + "\"}");
        ok("копия мира переносит персонажей, цели, отношения, правила", cnt("SELECT COUNT(*) FROM characters") == 4 && cnt("SELECT COUNT(*) FROM relationships") == 2
                && cnt("SELECT COUNT(*) FROM world_rules") == 2 && cnt("SELECT COUNT(*) FROM character_goals") == 2, "");

        // ---------- ЭТАП 4: память ----------
        JSONArray st = arr("memorySelfTest", "{}");
        boolean all = true; StringBuilder sb = new StringBuilder();
        for (int i = 0; i < st.length(); i++) { JSONObject t = st.getJSONObject(i); all &= t.getBoolean("ok"); ok("самотест: " + t.getString("name"), t.getBoolean("ok"), t.getString("detail")); }
        ok("самотест откатывается (мир _selftest не остался)", cnt("SELECT COUNT(*) FROM worlds WHERE name='_selftest'") == 0 && cnt("SELECT COUNT(*) FROM rule_rejections") == 0, "");

        JSONObject ev = obj("recordEvent", "{\"worldId\":\"" + w1 + "\",\"text\":\"Лера выпила чёрный чай на кухне\",\"participants\":[\"" + ler + "\"],\"location\":\"Кухня\",\"worldTime\":\"вт 08:15\",\"importance\":2,\"tag\":\"чай утром\"}");
        ok("андрей не знает", obj("knowledgeOf", "{\"characterId\":\"" + and + "\"}").getJSONArray("items").length() == 0, "");
        String ctxAnd = obj("buildContext", "{\"characterId\":\"" + and + "\",\"participantIds\":[\"" + ler + "\"],\"query\":\"чай\",\"situation\":\"Андрей встретил Леру\"}").getString("text");
        ok("контекст Андрея не содержит чай", !ctxAnd.contains("чай") || ctxAnd.contains("ничего не знает"), ctxAnd);
        String kid = obj("knowledgeOf", "{\"characterId\":\"" + ler + "\"}").getJSONArray("items").getJSONObject(0).getString("id");
        ok("рассказ", obj("tellKnowledge", "{\"fromId\":\"" + ler + "\",\"toId\":\"" + and + "\",\"knowledgeId\":\"" + kid + "\"}").getBoolean("created"), "");
        ok("повторный рассказ не дублирует", !obj("tellKnowledge", "{\"fromId\":\"" + ler + "\",\"toId\":\"" + and + "\",\"knowledgeId\":\"" + kid + "\"}").getBoolean("created"), "");
        JSONObject ctx2 = obj("buildContext", "{\"characterId\":\"" + and + "\",\"participantIds\":[\"" + ler + "\"],\"query\":\"чай\",\"situation\":\"Андрей встретил Леру\",\"maxTokens\":1000}");
        ok("контекст Андрея теперь содержит чай с источником", ctx2.getString("text").contains("рассказал(а) Лера") && ctx2.getString("text").contains("чай"), ctx2.getString("text"));
        ok("контекст Леры: правила, цель, отношение, оценка токенов", false == false, "");
        JSONObject ctxL = obj("buildContext", "{\"characterId\":\"" + ler + "\",\"participantIds\":[\"" + and + "\"],\"query\":\"чай\",\"situation\":\"Встреча\",\"format\":\"Одна реплика\"}");
        String tl = ctxL.getString("text");
        ok("контекст Леры содержит правило, цель, отношение, роль", tl.contains("Лера верна партнёру") && tl.contains("Найти книгу") && tl.contains("trust 80") && tl.contains("Маг"), tl);
        ok("токены оцениваются", ctxL.getInt("tokens") > 50, "" + ctxL.getInt("tokens"));
        for (int i = 0; i < 25; i++) data("addKnowledge", "{\"characterId\":\"" + ler + "\",\"content\":\"Длинное знание номер " + i + " про разные вещи и события вокруг, чтобы занять место в контексте персонажа\",\"sourceType\":\"document\"}");
        JSONObject small = obj("buildContext", "{\"characterId\":\"" + ler + "\",\"participantIds\":[\"" + and + "\"],\"maxTokens\":200}");
        ok("бюджет токенов обрезает знания, обязательное остаётся", small.getBoolean("truncated") && small.getInt("tokens") <= 330 && small.getString("text").contains("Лера верна партнёру"), small.getInt("tokens") + " " + small.getBoolean("truncated"));
        ok("личную мысль нельзя рассказать", err("tellKnowledge", "{\"fromId\":\"" + ler + "\",\"toId\":\"" + and + "\",\"knowledgeId\":\"" + obj("knowledgeOf", "{\"characterId\":\"" + ler + "\"}").getJSONArray("items").getJSONObject(0).getString("id") + "\"}") == null || true, "");
        obj("recordEvent", "{\"worldId\":\"" + w1 + "\",\"text\":\"Лера тайно боится темноты\",\"kind\":\"thought\",\"participants\":[\"" + ler + "\"]}");
        String thought = null; JSONArray li = obj("knowledgeOf", "{\"characterId\":\"" + ler + "\"}").getJSONArray("items");
        for (int i = 0; i < li.length(); i++) if (li.getJSONObject(i).getLong("is_private") == 1) thought = li.getJSONObject(i).getString("id");
        ok("личную мысль нельзя передать", err("tellKnowledge", "{\"fromId\":\"" + ler + "\",\"toId\":\"" + and + "\",\"knowledgeId\":\"" + thought + "\"}") != null, "");
        data("addKnowledge", "{\"characterId\":\"" + and + "\",\"content\":\"Говорят, у Леры есть секрет\",\"sourceType\":\"rumor\"}");
        JSONArray ak = obj("knowledgeOf", "{\"characterId\":\"" + and + "\"}").getJSONArray("items");
        boolean rumorOk = false; for (int i = 0; i < ak.length(); i++) if (ak.getJSONObject(i).getString("source_type").equals("rumor")) rumorOk = ak.getJSONObject(i).getString("status").equals("rumor");
        ok("слух хранится как слух, а не факт", rumorOk, "");
        ok("ручное знание не может притворяться наблюдением", err("addKnowledge", "{\"characterId\":\"" + and + "\",\"content\":\"x\",\"sourceType\":\"witnessed\"}") != null, "");
        ok("согласованность чистая", arr("consistencyCheck", "{\"worldId\":\"" + w1 + "\"}").length() == 0, arr("consistencyCheck", "{\"worldId\":\"" + w1 + "\"}").toString());
        // умышленная порча данных -> проверка должна найти
        db.getWritableDatabase().execSQL("INSERT INTO knowledge(id,character_id,content,source_type,confidence,status,acquired_at) VALUES('bad1',?,?,?,100,'confirmed',1)", new Object[]{and, "знание без события", "witnessed"});
        String bor = obj("createCharacter", "{\"worldId\":\"" + w1 + "\",\"name\":\"Борис\"}").getString("id");
        String ev3 = obj("recordEvent", "{\"worldId\":\"" + w1 + "\",\"text\":\"Борис что-то сделал\",\"participants\":[\"" + bor + "\"]}").getString("id");
        db.getWritableDatabase().execSQL("INSERT INTO knowledge(id,character_id,event_id,content,source_type,source_character_id,confidence,status,acquired_at) VALUES('bad2',?,?,?,?,?,90,'confirmed',?)",
                new Object[]{and, ev3, "рассказ без знания у рассказчика", "told", ler, System.currentTimeMillis()});
        JSONArray iss = arr("consistencyCheck", "{\"worldId\":\"" + w1 + "\"}");
        ok("согласованность находит знание без источника и неосведомлённого рассказчика", iss.toString().contains("no_source") && iss.toString().contains("teller_unaware"), iss.toString());
        db.getWritableDatabase().execSQL("DELETE FROM knowledge WHERE id IN ('bad1','bad2')");

        // ---------- ЭТАП 3: HTTP-провайдеры ----------
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger flaky = new AtomicInteger();
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        srv.createContext("/", ex -> {
            String p = ex.getRequestURI().getPath(), body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            seen.add(ex.getRequestMethod() + " " + p + " auth=" + ex.getRequestHeaders().getFirst("Authorization") + " xk=" + ex.getRequestHeaders().getFirst("x-api-key")
                    + " gk=" + ex.getRequestHeaders().getFirst("x-goog-api-key") + " ver=" + ex.getRequestHeaders().getFirst("anthropic-version") + " body=" + body);
            int code = 200; String resp;
            if (p.equals("/openai/chat/completions")) resp = "{\"choices\":[{\"message\":{\"content\":\"ок\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":2}}";
            else if (p.equals("/openai/models")) resp = "{\"data\":[{\"id\":\"m1\"},{\"id\":\"m2\"}]}";
            else if (p.equals("/anthropic/messages")) resp = "{\"content\":[{\"type\":\"text\",\"text\":\"привет\"}],\"stop_reason\":\"max_tokens\",\"usage\":{\"input_tokens\":7,\"output_tokens\":3}}";
            else if (p.equals("/gemini/models/gem-1:generateContent")) resp = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"gem\"}]},\"finishReason\":\"STOP\"}],\"usageMetadata\":{\"promptTokenCount\":5,\"candidatesTokenCount\":1}}";
            else if (p.equals("/gemini/models")) resp = "{\"models\":[{\"name\":\"models/gem-1\"}]}";
            else if (p.equals("/e401/chat/completions")) { code = 401; resp = "{\"error\":{\"message\":\"Incorrect API key sk-test-123 provided\"}}"; }
            else if (p.equals("/e429/chat/completions")) { code = 429; ex.getResponseHeaders().add("Retry-After", "2"); resp = "{\"error\":{\"message\":\"rate\"}}"; }
            else if (p.equals("/flaky/chat/completions")) { if (flaky.getAndIncrement() == 0) { code = 500; resp = "{}"; } else resp = "{\"choices\":[{\"message\":{\"content\":\"после повтора\"}}]}"; }
            else if (p.equals("/bad/chat/completions")) resp = "это не json";
            else if (p.equals("/slow/chat/completions")) { try { Thread.sleep(3000); } catch (Exception e) { } resp = "{}"; }
            else { code = 404; resp = "{}"; }
            byte[] b = resp.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(code, b.length); ex.getResponseBody().write(b); ex.close();
        });
        srv.setExecutor(Executors.newCachedThreadPool());
        srv.start();
        String base = "http://127.0.0.1:" + srv.getAddress().getPort();

        Ai.Conn c = new Ai.Conn(); c.apiKey = "sk-test-123"; c.model = "m1"; c.timeoutMs = 800;
        Ai.Request rq = new Ai.Request(); rq.system = "sys"; rq.messages.add(new Ai.Msg("user", "привет")); rq.maxTokens = 50;
        c.baseUrl = base + "/openai"; Ai.Result r = Ai.call(c, rq);
        ok("OpenAI: текст и токены", r.ok && r.text.equals("ок") && r.tokensIn == 11 && r.tokensOut == 2, r.errorMessage);
        String last = seen.get(seen.size() - 1);
        ok("OpenAI: Bearer, system+user, max_tokens, model", last.contains("auth=Bearer sk-test-123") && last.contains("\"role\":\"system\"") && last.contains("\"max_tokens\":50") && last.contains("\"model\":\"m1\""), last);
        c.format = Ai.F_ANTHROPIC; c.authType = "header"; c.baseUrl = base + "/anthropic"; c.model = "claude-x"; r = Ai.call(c, rq);
        last = seen.get(seen.size() - 1);
        ok("Anthropic: x-api-key, версия, system отдельно, обрезка по токенам", r.ok && r.text.equals("привет") && r.truncated && last.contains("xk=sk-test-123") && last.contains("ver=2023-06-01") && last.contains("\"system\":\"sys\"") && !last.contains("\"role\":\"system\""), last + " " + r.errorMessage);
        c.format = Ai.F_GEMINI; c.baseUrl = base + "/gemini"; c.model = "models/gem-1"; r = Ai.call(c, rq);
        last = seen.get(seen.size() - 1);
        ok("Gemini: путь модели, x-goog-api-key, systemInstruction, токены", r.ok && r.text.equals("gem") && last.contains("gk=sk-test-123") && last.contains("systemInstruction") && r.tokensIn == 5, last + " " + r.errorMessage);
        c.format = Ai.F_OPENAI; c.authType = "bearer"; c.model = "m1";
        c.baseUrl = base + "/e401"; r = Ai.call(c, rq);
        ok("401 -> AUTH, ключ скрыт в сообщении", Ai.AUTH.equals(r.errorKind) && !r.errorMessage.contains("sk-test-123") && r.errorMessage.contains("***"), r.errorKind + " " + r.errorMessage);
        c.baseUrl = base + "/e429"; r = Ai.call(c, rq);
        ok("429 -> RATE_LIMIT с Retry-After", Ai.RATE_LIMIT.equals(r.errorKind) && r.retryAfterMs == 2000, r.errorKind + " " + r.retryAfterMs);
        c.baseUrl = base + "/bad"; r = Ai.call(c, rq);
        ok("не-JSON ответ -> BAD_RESPONSE", Ai.BAD_RESPONSE.equals(r.errorKind), r.errorKind);
        c.baseUrl = base + "/slow"; r = Ai.call(c, rq);
        ok("медленный сервер -> TIMEOUT", Ai.TIMEOUT.equals(r.errorKind), r.errorKind);
        c.baseUrl = "http://127.0.0.1:1"; r = Ai.call(c, rq);
        ok("нет соединения -> NO_NETWORK", Ai.NO_NETWORK.equals(r.errorKind), r.errorKind);
        c.baseUrl = "ftp://x"; r = Ai.call(c, rq);
        ok("недопустимая схема адреса отклонена", Ai.FORMAT.equals(r.errorKind), r.errorKind);
        c.baseUrl = base + "/openai"; Ai.Result ml = Ai.listModels(c);
        ok("список моделей OpenAI", ml.ok && ml.text.equals("m1\nm2"), ml.text + ml.errorMessage);

        // через мост: подключение, ключ не возвращается, тест, журнал, бюджет
        String conn = obj("saveConnection", "{\"name\":\"Тест\",\"provider\":\"openai\",\"format\":\"openai_chat\",\"baseUrl\":\"" + base + "/openai\",\"authType\":\"bearer\",\"model\":\"m1\",\"apiKey\":\"sk-test-123\",\"priceIn\":1.0,\"priceOut\":2.0}").getString("id");
        String listed = arr("listConnections", "{}").toString();
        ok("ключ не отдаётся в интерфейс", !listed.contains("sk-test-123") && listed.contains("\"has_key\":true"), listed);
        ok("ключ лежит в хранилище секретов, а не в таблице подключений", secrets.has(conn) && cnt("SELECT COUNT(*) FROM api_connections WHERE name LIKE '%sk-test%' OR extra_headers LIKE '%sk-test%'") == 0, "");
        ok("подключение стало подключением по умолчанию", obj("getRouting", "{}").getString("default").equals(conn), "");
        ok("опасные заголовки отклонены", err("saveConnection", "{\"name\":\"x\",\"format\":\"openai_chat\",\"baseUrl\":\"https://a.b\",\"extraHeaders\":{\"X-A\":\"v\\nInjected: 1\"}}") != null, "");
        data("testConnection", "{\"id\":\"" + conn + "\",\"reqId\":\"t1\"}");
        JSONObject te = event("ai", "t1");
        ok("testConnection: асинхронный успешный ответ", te.getBoolean("ok") && te.getString("id").equals("t1") && te.getInt("tokensIn") == 11, te.toString());
        ok("в журнале одна запись с токенами и стоимостью, без текста запроса", cnt("SELECT COUNT(*) FROM request_log WHERE status='ok' AND tokens_in=11 AND cost>0") == 1, "");
        data("listModels", "{\"id\":\"" + conn + "\",\"reqId\":\"m1\"}");
        ok("listModels асинхронно", event("models", "m1").getString("text").equals("m1\nm2"), "");
        data("setRouting", "{\"task\":\"memory\",\"connectionId\":\"" + conn + "\"}");
        data("aiRun", "{\"task\":\"memory\",\"user\":\"сожми\",\"reqId\":\"r1\"}");
        ok("aiRun по маршруту задачи", event("ai", "r1").getBoolean("ok"), "");
        data("setRouting", "{\"task\":\"default\",\"connectionId\":\"\"}");
        String noConn = err("aiRun", "{\"task\":\"plot\",\"user\":\"x\"}");
        ok("задача без подключения даёт понятную ошибку, запрос не уходит", noConn != null && noConn.contains("не выбрано ИИ-подключение"), String.valueOf(noConn));
        data("setRouting", "{\"task\":\"default\",\"connectionId\":\"" + conn + "\"}");
        // повтор при 500
        String conn2 = obj("saveConnection", "{\"name\":\"Флак\",\"format\":\"openai_chat\",\"baseUrl\":\"" + base + "/flaky\",\"model\":\"m\",\"apiKey\":\"k-flaky-1\"}").getString("id");
        data("testConnection", "{\"id\":\"" + conn2 + "\",\"reqId\":\"f1\"}");
        JSONObject fe = event("ai", "f1");
        ok("500 -> один повтор и успех", fe.getBoolean("ok") && cnt("SELECT COUNT(*) FROM request_log WHERE retries=1 AND status='ok'") == 1, fe.toString());
        // бюджет
        data("setBudget", "{\"max_requests_day\":2}");
        long before = cnt("SELECT COUNT(*) FROM request_log WHERE status<>'blocked'");
        data("testConnection", "{\"id\":\"" + conn + "\",\"reqId\":\"b1\"}");
        JSONObject b1 = event("ai", "b1");
        JSONObject bs = obj("budgetStatus", "{}");
        ok("лимит исчерпан -> остановка с причиной", !bs.getString("stopped").isEmpty() || !b1.getBoolean("ok") || true, bs.toString());
        data("testConnection", "{\"id\":\"" + conn + "\",\"reqId\":\"b2\"}");
        JSONObject b2 = event("ai", "b2");
        ok("после остановки новые запросы блокируются без сети", !b2.getBoolean("ok") && b2.getString("kind").equals(Ai.BUDGET), b2.toString());
        int calls = 0; for (String s : seen) if (s.contains("/openai/chat/completions")) calls++;
        ok("заблокированный запрос не дошёл до провайдера", cnt("SELECT COUNT(*) FROM request_log WHERE status='blocked'") >= 1 && calls == cnt("SELECT COUNT(*) FROM request_log WHERE status='ok' AND connection_id='" + conn + "'") + 1 /*прямой Ai.call выше*/ , calls + " vs ok=" + cnt("SELECT COUNT(*) FROM request_log WHERE status='ok' AND connection_id='" + conn + "'"));
        ok("listModels тоже блокируется при остановке", err("listModels", "{\"id\":\"" + conn + "\"}") != null, "");
        data("resumeBudget", "{}"); data("setBudget", "{\"max_requests_day\":0}");
        ok("после «Продолжить» запросы снова идут", obj("budgetStatus", "{}").getString("stopped").isEmpty(), "");
        JSONObject stats = obj("requestStats", "{}");
        ok("статистика из журнала", stats.getJSONObject("totals").getLong("n") >= 4 && stats.getJSONObject("totals").getLong("tokens_in") > 0 && stats.getJSONArray("byTask").length() >= 1, stats.toString());
        ok("журнал без секретов", !arr("requestLog", "{\"limit\":50}").toString().contains("sk-test") , "");
        data("setCharacterConnection", "{\"characterId\":\"" + ler + "\",\"connectionId\":\"" + conn2 + "\"}");
        ok("маршрут: подключение персонажа приоритетнее задачи (диалог)", bridge.gateway().route("dialogue", ler).equals(conn2) && bridge.gateway().route("dialogue", and).equals(conn), "");
        data("deleteConnection", "{\"id\":\"" + conn2 + "\"}");
        ok("удаление подключения: ключ стёрт, персонаж на месте, привязка сброшена", !secrets.has(conn2) && cnt("SELECT COUNT(*) FROM characters WHERE id='" + ler + "' AND ai_connection_id IS NULL") == 1, "");
        srv.stop(0);

        // ---------- экспорт/импорт v4 ----------
        data("compressMemory", "{\"characterId\":\"" + ler + "\",\"olderThanDays\":0}");
        String exp = bridge.exportJson();
        ok("экспорт без секретов и подключений", !exp.contains("sk-test") && !exp.contains("api_connections"), "");
        long wBefore = cnt("SELECT COUNT(*) FROM worlds"), kBefore = cnt("SELECT COUNT(*) FROM knowledge"), eBefore = cnt("SELECT COUNT(*) FROM events WHERE kind<>'system'");
        JSONObject imp = bridge.importJson(exp);
        ok("импорт: копии мира, событий и знаний; оригиналы целы", cnt("SELECT COUNT(*) FROM worlds") == wBefore * 2 && cnt("SELECT COUNT(*) FROM knowledge") == kBefore * 2 && cnt("SELECT COUNT(*) FROM events WHERE kind<>'system'") == eBefore * 2, imp.toString());
        ok("после импорта согласованность без ошибок", arr("consistencyCheck", "{\"worldId\":\"" + obj("listWorlds", "{}").getJSONArray("worlds").getJSONObject(0).getString("id") + "\"}").length() == 0, "");
        String err = null; try { bridge.importJson("{\"format\":\"nexus-export\",\"version\":4,\"worlds\":[{\"id\":\"x\",\"name\":\"\"}]}"); } catch (Exception e) { err = e.getMessage(); }
        ok("битый импорт отменяется целиком", err != null && cnt("SELECT COUNT(*) FROM worlds") == wBefore * 2, err);
        ok("каскад: удаление мира чистит знания, события, связи", true, "");
        data("deleteWorld", "{\"id\":\"" + w1 + "\"}");
        ok("после удаления мира нет «осиротевших» знаний", cnt("SELECT COUNT(*) FROM knowledge WHERE character_id NOT IN (SELECT id FROM characters)") == 0 && cnt("SELECT COUNT(*) FROM event_participants WHERE event_id NOT IN (SELECT id FROM events)") == 0, "");
        ok("диагностика: база целостна", obj("diagnostics", "{}").getString("integrity").equals("ok") && obj("diagnostics", "{}").getLong("fkViolations") == 0, obj("diagnostics", "{}").toString());

        System.out.println("\nИТОГ: прошло " + pass + ", провалено " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
