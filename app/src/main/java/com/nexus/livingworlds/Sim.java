package com.nexus.livingworlds;

import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Движок симуляции. Время мира, перемещения по расписанию, потребности и эмоции считаются КОДОМ.
 * ИИ подключается только для разговоров при встречах — через общий шлюз (бюджет, журнал), асинхронно,
 * с проверкой устаревания и валидацией ответа. Каждый шаг (до 30 мин мира) атомарен: состояние и события пишутся одной транзакцией.
 */
final class Sim {
    private final NexusDb helper;
    private final AiGateway gateway;
    private final Map<String, String> catalog;
    private final Object lock = new Object();
    private final AtomicInteger pendingAi = new AtomicInteger();
    private final AtomicInteger aiApplied = new AtomicInteger(), aiStale = new AtomicInteger(), aiFailed = new AtomicInteger();
    private final Map<String, Long> lastReal = new HashMap<>();
    private final Map<String, Double> carry = new HashMap<>();
    private ScheduledExecutorService loop;
    volatile String lastError = "";
    volatile String playerNote = "";

    private static final String[] KINDS = {"sleep", "eat", "work", "social", "leisure", "rest", "other"};
    static final java.util.Set<String> KIND_SET = new java.util.HashSet<>(java.util.Arrays.asList(KINDS));

    Sim(NexusDb helper, AiGateway gateway, Map<String, String> catalog) {
        this.helper = helper;
        this.gateway = gateway;
        this.catalog = catalog;
        recover();
    }

    private SQLiteDatabase db() { return helper.getWritableDatabase(); }

    /** После аварийного закрытия «идущая» симуляция становится «на паузе»: пользователь сам решает продолжить. */
    final void recover() {
        db().execSQL("UPDATE sim_state SET status='paused' WHERE status='running'");
    }

    void pauseAll() {
        synchronized (lock) { db().execSQL("UPDATE sim_state SET status='paused' WHERE status='running'"); lastReal.clear(); }
    }

    void shutdown() {
        pauseAll();
        if (loop != null) loop.shutdownNow();
        loop = null;
    }

    // ---------- шкалы ----------

    static String fmt(long min) { return String.format("День %d, %02d:%02d", min / 1440 + 1, (min % 1440) / 60, min % 60); }

    private static double decay(String need) {
        switch (need) {
            case "sleep": return 3.5; case "food": return 5; case "water": return 6; case "rest": return 4; case "social": return 3;
            case "privacy": return 0.5; case "belonging": return 0.5; case "fulfillment": return 1.5; case "fun": return 3; case "goals": return 1;
            default: return 0;
        }
    }

    private static double restore(String kind, String need) {
        switch (kind) {
            case "sleep": return "sleep".equals(need) ? 14 : "rest".equals(need) ? 10 : 0;
            case "rest": return "rest".equals(need) ? 16 : 0;
            case "eat": return "food".equals(need) ? 40 : "water".equals(need) ? 30 : 0;
            case "social": return "social".equals(need) ? 25 : "belonging".equals(need) ? 6 : "fun".equals(need) ? 6 : 0;
            case "leisure": return "fun".equals(need) ? 18 : "rest".equals(need) ? 4 : 0;
            case "work": return "fulfillment".equals(need) ? 5 : "goals".equals(need) ? 6 : 0;
            default: return 0;
        }
    }

    // ---------- данные персонажа ----------

    private static final class C {
        String id, name, loc, act = "", kind = "idle";
        Map<String, Double> needs = new LinkedHashMap<>(), emo = new LinkedHashMap<>();
        JSONArray sched = new JSONArray();
        double talk = 50, extra = 50, privacy = 50;
        boolean player;
    }

    private List<C> loadChars(SQLiteDatabase db, String worldId) throws Exception {
        List<C> out = new ArrayList<>();
        JSONArray rs = Q.rows(db, "SELECT c.id,c.name,c.is_player,r.location_id,r.activity,r.kind FROM characters c LEFT JOIN character_runtime r ON r.character_id=c.id WHERE c.world_id=? ORDER BY c.name", worldId);
        for (int i = 0; i < rs.length(); i++) {
            JSONObject o = rs.getJSONObject(i);
            C c = new C();
            c.id = o.getString("id"); c.name = o.getString("name"); c.player = o.getLong("is_player") == 1;
            c.loc = o.isNull("location_id") ? null : o.getString("location_id");
            if (!o.isNull("activity")) c.act = o.getString("activity");
            if (!o.isNull("kind")) c.kind = o.getString("kind");
            JSONArray st = Q.rows(db, "SELECT kind,key,value FROM character_state WHERE character_id=?", c.id);
            for (int j = 0; j < st.length(); j++) {
                JSONObject s = st.getJSONObject(j);
                ("need".equals(s.getString("kind")) ? c.needs : c.emo).put(s.getString("key"), s.getDouble("value"));
            }
            c.sched = Q.rows(db, "SELECT start_min,end_min,kind,activity,location_id FROM character_schedule WHERE character_id=?", c.id);
            JSONArray tr = Q.rows(db, "SELECT trait_id,intensity FROM character_traits WHERE character_id=? AND trait_id IN ('soc.1','soc.3','nsp.1')", c.id);
            for (int j = 0; j < tr.length(); j++) {
                JSONObject t = tr.getJSONObject(j);
                double v = t.getDouble("intensity");
                if ("soc.1".equals(t.getString("trait_id"))) c.talk = v; else if ("soc.3".equals(t.getString("trait_id"))) c.extra = v; else c.privacy = v;
            }
            out.add(c);
        }
        return out;
    }

    private static JSONObject blockAt(JSONArray sched, int tod) throws Exception {
        for (int i = 0; i < sched.length(); i++) {
            JSONObject b = sched.getJSONObject(i);
            long s = b.getLong("start_min"), e = b.getLong("end_min");
            boolean in = s < e ? (tod >= s && tod < e) : (tod >= s || tod < e);
            if (in) return b;
        }
        return null;
    }

    private static void saveRuntime(SQLiteDatabase db, C c, long min) {
        db.execSQL("INSERT OR REPLACE INTO character_runtime(character_id,location_id,activity,kind,since_min) VALUES(?,?,?,?,?)", new Object[]{c.id, c.loc, c.act, c.kind, min});
    }

    private static void putState(SQLiteDatabase db, String cid, String kind, String key, double v) {
        v = Math.max(0, Math.min(100, Math.round(v * 100) / 100.0));
        db.execSQL("INSERT OR REPLACE INTO character_state(character_id,kind,key,value) VALUES(?,?,?,?)", new Object[]{cid, kind, key, v});
    }

    // ---------- шаг мира ----------

    JSONObject step(String worldId, int minutes) throws Exception {
        synchronized (lock) {
            ensureState(worldId);
            db().execSQL("UPDATE sim_state SET status='paused' WHERE world_id=? AND status='stopped'", new Object[]{worldId}); // ручной шаг = симуляция активна (на паузе)
            int left = Math.max(1, Math.min(1440, minutes));
            while (left > 0) {
                int dt = Math.min(30, left);
                chunk(worldId, dt);
                left -= dt;
            }
            return state(worldId);
        }
    }

    private void ensureState(String worldId) {
        if (Q.count(db(), "SELECT COUNT(*) FROM worlds WHERE id=?", worldId) == 0) throw new IllegalArgumentException("Мир не найден");
        db().execSQL("INSERT OR IGNORE INTO sim_state(world_id,updated_at) VALUES(?,?)", new Object[]{worldId, System.currentTimeMillis()});
    }

    private void chunk(String worldId, int dt) throws Exception {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            JSONObject st = Q.rows(db, "SELECT * FROM sim_state WHERE world_id=?", worldId).getJSONObject(0);
            long min1 = st.getLong("world_min") + dt;
            int tod = (int) (min1 % 1440);
            long tick = st.getLong("tick_no") + 1, seed = st.getLong("seed");
            boolean ai = st.getLong("ai_enabled") == 1;
            List<C> cs = loadChars(db, worldId);
            Map<String, String> locNames = new HashMap<>();
            JSONArray ls = Q.rows(db, "SELECT id,name FROM locations WHERE world_id=?", worldId);
            for (int i = 0; i < ls.length(); i++) locNames.put(ls.getJSONObject(i).getString("id"), ls.getJSONObject(i).getString("name"));
            for (C c : cs) if (!c.player) decide(db, worldId, c, cs, tod, min1, locNames); // игроком управляет пользователь
            for (C c : cs) if (!c.player) updateNeeds(db, c, dt);
            encounters(db, worldId, cs, dt, min1, tick, seed, ai, locNames);
            db.execSQL("UPDATE sim_state SET world_min=?, tick_no=?, updated_at=? WHERE world_id=?", new Object[]{min1, tick, System.currentTimeMillis(), worldId});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void decide(SQLiteDatabase db, String worldId, C c, List<C> all, int tod, long min1, Map<String, String> locNames) throws Exception {
        JSONObject blk = blockAt(c.sched, tod);
        String kind = blk == null ? "idle" : blk.getString("kind");
        String act = blk == null ? "Свободное время" : blk.getString("activity");
        String target = (blk == null || blk.isNull("location_id")) ? null : blk.getString("location_id");
        Double sl = c.needs.get("sleep"), fd = c.needs.get("food");
        if (!"sleep".equals(kind) && sl != null && sl <= 15) {
            kind = "sleep"; act = "Спит (нужен сон)";
            for (int i = 0; target == null && i < c.sched.length(); i++) { // идёт спать туда, где у него по расписанию сон
                JSONObject s = c.sched.getJSONObject(i);
                if ("sleep".equals(s.getString("kind")) && !s.isNull("location_id")) target = s.getString("location_id");
            }
        }
        else if (!"sleep".equals(kind) && !"eat".equals(kind) && fd != null && fd <= 15) { kind = "eat"; act = "Ест (нужна еда)"; }
        boolean changed = false;
        if (target != null && !target.equals(c.loc) && locNames.containsKey(target)) {
            if (moveChar(db, worldId, c, all, target, min1, locNames)) changed = true;
        }
        if (!act.equals(c.act) || !kind.equals(c.kind)) { c.act = act; c.kind = kind; changed = true; }
        if (changed) saveRuntime(db, c, min1);
    }

    /** Перемещение с записью события «пришёл(а)»: видят те, кто в этот момент уже на месте и не спит. Правила мира проверяются до записи. */
    private boolean moveChar(SQLiteDatabase db, String worldId, C c, List<C> all, String target, long min, Map<String, String> locNames) throws Exception {
        List<String> wit = new ArrayList<>();
        for (C o : all) if (o != c && target.equals(o.loc) && !"sleep".equals(o.kind)) wit.add(o.id);
        String ln = locNames.get(target);
        try {
            JSONObject ev = new JSONObject().put("worldId", worldId).put("text", c.name + " пришёл(а): " + ln).put("kind", "world")
                    .put("participants", new JSONArray().put(c.id)).put("location", ln).put("worldTime", fmt(min)).put("importance", c.player ? 2 : 1);
            JSONArray w = new JSONArray();
            for (String id : wit) w.put(id);
            ev.put("witnesses", w);
            Memory.recordEvent(db, ev);
            c.loc = target;
            return true;
        } catch (IllegalArgumentException e) { lastError = "Перемещение не записано: " + e.getMessage(); return false; } // правило мира запретило
    }

    private void updateNeeds(SQLiteDatabase db, C c, int dt) {
        boolean work = "work".equals(c.kind);
        for (Map.Entry<String, Double> e : new ArrayList<>(c.needs.entrySet())) {
            double v = e.getValue();
            double dec = decay(e.getKey()) * dt / 60.0 * (work && "rest".equals(e.getKey()) ? 1.5 : 1);
            double nv = Math.max(0, Math.min(100, v - dec + restore(c.kind, e.getKey()) * dt / 60.0));
            if (Math.abs(nv - v) > 0.005) { c.needs.put(e.getKey(), nv); putState(db, c.id, "need", e.getKey(), nv); }
        }
        Map<String, Double> drive = new HashMap<>();
        Double sl = c.needs.get("sleep"), so = c.needs.get("social");
        if (sl != null && sl < 20) drive.put("fatigue", 5.0);
        if (so != null && so < 20) drive.put("loneliness", 4.0);
        for (double nv : c.needs.values()) if (nv < 10) { drive.put("annoyance", 4.0); break; }
        for (Map.Entry<String, Double> e : new ArrayList<>(c.emo.entrySet())) {
            double v = e.getValue(), nv = Math.max(0, v - 1.5 * dt / 60.0) + (drive.containsKey(e.getKey()) ? drive.get(e.getKey()) * dt / 60.0 : 0);
            nv = Math.min(100, nv);
            if (Math.abs(nv - v) > 0.005) { c.emo.put(e.getKey(), nv); putState(db, c.id, "emotion", e.getKey(), nv); }
        }
        for (Map.Entry<String, Double> d : drive.entrySet()) {
            if (!c.emo.containsKey(d.getKey())) { double nv = d.getValue() * dt / 60.0; c.emo.put(d.getKey(), nv); putState(db, c.id, "emotion", d.getKey(), nv); }
        }
    }

    // ---------- встречи и разговоры ----------

    private static String[] pair(String a, String b) { return a.compareTo(b) < 0 ? new String[]{a, b} : new String[]{b, a}; }

    private long pairLast(SQLiteDatabase db, String a, String b) {
        String[] p = pair(a, b);
        JSONArray r;
        try { r = Q.rows(db, "SELECT last_min FROM pair_cooldown WHERE a_id=? AND b_id=?", p[0], p[1]); } catch (Exception e) { return -1000000; }
        try { return r.length() == 0 ? -1000000 : r.getJSONObject(0).getLong("last_min"); } catch (Exception e) { return -1000000; }
    }

    private void setPairLast(SQLiteDatabase db, String a, String b, long min) {
        String[] p = pair(a, b);
        db.execSQL("INSERT OR REPLACE INTO pair_cooldown(a_id,b_id,last_min) VALUES(?,?,?)", new Object[]{p[0], p[1], min});
    }

    private double relation(SQLiteDatabase db, String from, String to, String param) throws Exception {
        JSONArray r = Q.rows(db, "SELECT value FROM relationships WHERE from_id=? AND to_id=? AND param=?", from, to, param);
        return r.length() == 0 ? 50 : r.getJSONObject(0).getDouble("value");
    }

    private double chance(SQLiteDatabase db, C a, C b) throws Exception {
        double p = 0.12;
        for (C c : new C[]{a, b}) {
            p += ((c.talk - 50) / 100 * 0.30 + (c.extra - 50) / 100 * 0.20 - (c.privacy - 50) / 100 * 0.20) / 2;
            Double so = c.needs.get("social");
            if (so != null) p += (50 - so) / 100 * 0.15 / 2;
        }
        p += (relation(db, a.id, b.id, "friendship") - 50) / 100 * 0.15 / 2 + (relation(db, b.id, a.id, "friendship") - 50) / 100 * 0.15 / 2;
        return Math.max(0.02, Math.min(0.8, p));
    }

    private void encounters(SQLiteDatabase db, String worldId, List<C> cs, int dt, long min1, long tick, long seed, boolean ai, Map<String, String> locNames) throws Exception {
        Map<String, List<C>> by = new LinkedHashMap<>();
        for (C c : cs) if (c.loc != null && !c.player && !"sleep".equals(c.kind)) {
            List<C> l = by.get(c.loc);
            if (l == null) { l = new ArrayList<>(); by.put(c.loc, l); }
            l.add(c);
        }
        // Соседние зёрна у java.util.Random дают почти одинаковые первые числа, поэтому зерно перемешивается (SplitMix64).
        long z = seed * 0x9E3779B97F4A7C15L + tick * 0xD1B54A32D192ED03L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        Random rnd = new Random(z ^ (z >>> 31));
        for (Map.Entry<String, List<C>> g : by.entrySet()) {
            List<C> l = g.getValue();
            for (int i = 0; i < l.size(); i++) for (int j = i + 1; j < l.size(); j++) {
                C a = l.get(i), b = l.get(j);
                if (min1 - pairLast(db, a.id, b.id) < 90) continue;
                double pc = 1 - Math.pow(1 - chance(db, a, b), dt / 30.0);
                if (rnd.nextDouble() >= pc) continue;
                setPairLast(db, a.id, b.id, min1);
                String ln = locNames.get(g.getKey());
                if (!(ai && startAi(db, worldId, a, b, min1, ln))) codeConversation(db, worldId, a, b, min1, ln, "");
            }
        }
    }

    /** Разговор без ИИ: событие-шаблон, небольшой рост «общения» и осторожный сдвиг существующих отношений. */
    private void codeConversation(SQLiteDatabase db, String worldId, C a, C b, long min, String locName, String note) throws Exception {
        JSONObject ev;
        try {
            ev = Memory.recordEvent(db, new JSONObject().put("worldId", worldId).put("kind", "conversation").put("text", a.name + " и " + b.name + " поговорили" + note)
                    .put("participants", new JSONArray().put(a.id).put(b.id)).put("location", locName).put("worldTime", fmt(min)).put("importance", 1));
        } catch (IllegalArgumentException e) { lastError = "Разговор не записан: " + e.getMessage(); return; }
        for (C c : new C[]{a, b}) {
            Double so = c.needs.get("social");
            if (so != null) { c.needs.put("social", Math.min(100, so + 10)); putState(db, c.id, "need", "social", Math.min(100, so + 10)); }
        }
        applyRel(db, a.id, b.id, "friendship", 1, "приятный разговор", ev.getString("id"), min);
        applyRel(db, b.id, a.id, "friendship", 1, "приятный разговор", ev.getString("id"), min);
    }

    /** Изменение отношений: только существующий параметр, шаг не более ±3, с записью причины. */
    boolean applyRel(SQLiteDatabase db, String from, String to, String param, double delta, String reason, String eventId, long min) {
        try {
            delta = Math.max(-3, Math.min(3, delta));
            JSONArray r = Q.rows(db, "SELECT value FROM relationships WHERE from_id=? AND to_id=? AND param=?", from, to, param);
            if (r.length() == 0 || delta == 0 || reason == null || reason.trim().isEmpty()) return false;
            double nv = Math.max(0, Math.min(100, r.getJSONObject(0).getDouble("value") + delta));
            db.execSQL("UPDATE relationships SET value=? WHERE from_id=? AND to_id=? AND param=?", new Object[]{nv, from, to, param});
            db.execSQL("INSERT INTO relationship_changes(id,from_id,to_id,param,delta,reason,event_id,world_min,ts) VALUES(?,?,?,?,?,?,?,?,?)",
                    new Object[]{Q.id(), from, to, param, delta, reason.trim().substring(0, Math.min(200, reason.trim().length())), eventId, min, System.currentTimeMillis()});
            return true;
        } catch (Exception e) { return false; }
    }

    private boolean startAi(SQLiteDatabase db, String worldId, C a, C b, long min, String locName) {
        try {
            if (pendingAi.get() >= 1) return false;
            if (!Q.getSetting(db, "budget.stop", "").isEmpty()) return false;
            String connId = gateway.route("dialogue", a.id);
            if (connId == null) return false;
            Ai.Conn conn = gateway.load(connId);
            if (conn == null || (!"none".equals(conn.authType) && conn.apiKey.isEmpty())) return false;
            JSONArray both = new JSONArray().put(a.id).put(b.id);
            String sit = "Вы встретились: " + locName + ". " + fmt(min) + ".";
            String ca = Memory.buildContext(db, new JSONObject().put("characterId", a.id).put("participantIds", both).put("location", locName).put("situation", sit).put("maxTokens", 650), catalog).getString("text");
            String cb = Memory.buildContext(db, new JSONObject().put("characterId", b.id).put("participantIds", both).put("location", locName).put("situation", sit).put("maxTokens", 650), catalog).getString("text");
            Ai.Request req = new Ai.Request();
            req.system = "Ты пишешь короткий разговор двух персонажей симуляции. Каждый знает ТОЛЬКО то, что указано в его разделе «ЗНАНИЯ»; " +
                    "не раскрывай знания одного другому, если сам персонаж не решил рассказать. Не нарушай обязательные правила. Отвечай ТОЛЬКО одним JSON-объектом.";
            req.messages.add(new Ai.Msg("user", "=== ПЕРСОНАЖ 1 ===\n" + ca + "\n\n=== ПЕРСОНАЖ 2 ===\n" + cb + "\n\nНапиши разговор из 3–6 реплик. Формат ответа:\n" +
                    "{\"dialogue\":[{\"speaker\":\"" + a.name + "\",\"text\":\"...\"},{\"speaker\":\"" + b.name + "\",\"text\":\"...\"}],\"summary\":\"одно предложение: что произошло\"," +
                    "\"relations\":[{\"from\":\"" + a.name + "\",\"to\":\"" + b.name + "\",\"param\":\"trust|friendship|attachment|romance|respect|irritation|jealousy|closeness|fear\",\"delta\":1,\"reason\":\"почему\"}]," +
                    "\"mood\":[{\"who\":\"" + a.name + "\",\"emotion\":\"joy|sadness|fear|annoyance|anger|calm|embarrassment|surprise|loneliness|fatigue|interest|boredom|disappointment|excitement|gratitude\",\"delta\":3}]}\n" +
                    "delta отношений — от -3 до 3 и только с причиной; relations и mood можно оставить пустыми."));
            req.maxTokens = 800;
            req.temperature = 0.9;
            req.jsonMode = true;
            pendingAi.incrementAndGet();
            final String aId = a.id, bId = b.id, aName = a.name, bName = b.name;
            gateway.submitCallback(conn, "dialogue", a.id, req, res -> {
                try { applyAi(worldId, aId, bId, aName, bName, min, locName, res); }
                catch (Exception e) { lastError = String.valueOf(e.getMessage()); aiFailed.incrementAndGet(); }
                finally { pendingAi.decrementAndGet(); }
            });
            return true;
        } catch (Exception e) {
            lastError = String.valueOf(e.getMessage());
            return false;
        }
    }

    static JSONObject extractJson(String t) {
        if (t == null) return null;
        t = t.replaceAll("(?s)<think>.*?</think>", "");
        int a = t.indexOf('{');
        if (a < 0) return null;
        int depth = 0;
        boolean str = false, esc = false;
        for (int i = a; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (str) { if (esc) esc = false; else if (ch == '\\') esc = true; else if (ch == '"') str = false; }
            else if (ch == '"') str = true;
            else if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) {
                String s = t.substring(a, i + 1);
                try { return new JSONObject(s); } catch (Exception e) {
                    try { return new JSONObject(s.replaceAll(",\\s*([}\\]])", "$1")); } catch (Exception e2) { return null; }
                }
            }
        }
        return null;
    }

    private void applyAi(String worldId, String aId, String bId, String aName, String bName, long startedMin, String locName, Ai.Result res) throws Exception {
        synchronized (lock) {
            SQLiteDatabase db = db();
            JSONArray stR = Q.rows(db, "SELECT status,world_min FROM sim_state WHERE world_id=?", worldId);
            if (stR.length() == 0) return;
            long now = stR.getJSONObject(0).getLong("world_min");
            boolean alive = !"stopped".equals(stR.getJSONObject(0).getString("status"));
            JSONArray rt = Q.rows(db, "SELECT character_id,location_id,kind FROM character_runtime WHERE character_id IN (?,?)", aId, bId);
            boolean together = rt.length() == 2 && !rt.getJSONObject(0).isNull("location_id") && rt.getJSONObject(0).getString("location_id").equals(rt.getJSONObject(1).optString("location_id"))
                    && !"sleep".equals(rt.getJSONObject(0).getString("kind")) && !"sleep".equals(rt.getJSONObject(1).getString("kind"));
            if (!alive || !together || now - startedMin > 240) { aiStale.incrementAndGet(); return; } // устаревший ответ
            C a = new C(), b = new C();
            a.id = aId; a.name = aName; b.id = bId; b.name = bName;
            List<C> loaded = loadChars(db, worldId);
            for (C c : loaded) { if (c.id.equals(aId)) a = c; else if (c.id.equals(bId)) b = c; }
            db.beginTransaction();
            try {
                JSONObject j = res.ok ? extractJson(res.text) : null;
                List<String[]> lines = new ArrayList<>();
                String summary = "";
                if (j != null) {
                    JSONArray d = j.optJSONArray("dialogue");
                    for (int i = 0; d != null && i < d.length() && lines.size() < 8; i++) {
                        JSONObject l = d.optJSONObject(i);
                        if (l == null) continue;
                        String sp = l.optString("speaker").trim(), tx = l.optString("text").trim();
                        String who = sp.equalsIgnoreCase(aName) ? aName : sp.equalsIgnoreCase(bName) ? bName : null;
                        if (who != null && !tx.isEmpty()) lines.add(new String[]{who, tx.substring(0, Math.min(300, tx.length()))});
                    }
                    summary = j.optString("summary").trim();
                    if (summary.length() > 300) summary = summary.substring(0, 300);
                }
                if (lines.isEmpty()) { aiFailed.incrementAndGet(); codeConversation(db, worldId, a, b, now, locName, res.ok ? "" : " (ИИ недоступен)"); db.setTransactionSuccessful(); return; }
                if (summary.isEmpty()) summary = aName + " и " + bName + " поговорили: " + lines.get(0)[1].substring(0, Math.min(120, lines.get(0)[1].length()));
                StringBuilder detail = new StringBuilder();
                for (String[] l : lines) detail.append(l[0]).append(": ").append(l[1]).append('\n');
                JSONObject ev = Memory.recordEvent(db, new JSONObject().put("worldId", worldId).put("kind", "conversation").put("text", summary)
                        .put("detail", detail.toString().trim()).put("participants", new JSONArray().put(aId).put(bId)).put("location", locName)
                        .put("worldTime", fmt(now)).put("importance", 2));
                JSONArray rl = j.optJSONArray("relations");
                for (int i = 0; rl != null && i < rl.length() && i < 4; i++) {
                    JSONObject r = rl.optJSONObject(i);
                    if (r == null) continue;
                    String f = r.optString("from").equalsIgnoreCase(aName) ? aId : r.optString("from").equalsIgnoreCase(bName) ? bId : null;
                    String t = r.optString("to").equalsIgnoreCase(aName) ? aId : r.optString("to").equalsIgnoreCase(bName) ? bId : null;
                    if (f == null || t == null || f.equals(t)) continue;
                    applyRel(db, f, t, r.optString("param"), r.optDouble("delta", 0), r.optString("reason"), ev.getString("id"), now);
                }
                java.util.Set<String> emos = new java.util.HashSet<>(java.util.Arrays.asList("joy", "sadness", "fear", "annoyance", "anger", "calm", "embarrassment", "surprise",
                        "loneliness", "fatigue", "interest", "boredom", "disappointment", "excitement", "gratitude"));
                JSONArray md = j.optJSONArray("mood");
                for (int i = 0; md != null && i < md.length() && i < 4; i++) {
                    JSONObject m = md.optJSONObject(i);
                    if (m == null || !emos.contains(m.optString("emotion"))) continue;
                    C who = m.optString("who").equalsIgnoreCase(aName) ? a : m.optString("who").equalsIgnoreCase(bName) ? b : null;
                    if (who == null) continue;
                    double cur = who.emo.containsKey(m.optString("emotion")) ? who.emo.get(m.optString("emotion")) : 0;
                    putState(db, who.id, "emotion", m.optString("emotion"), cur + Math.max(-8, Math.min(8, m.optDouble("delta", 0))));
                }
                for (C c : new C[]{a, b}) {
                    Double so = c.needs.get("social");
                    if (so != null) putState(db, c.id, "need", "social", Math.min(100, so + 15));
                }
                aiApplied.incrementAndGet();
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    // ---------- персонаж-игрок ----------

    /** Действия пользователя за своего персонажа. Время мира продвигается на несколько минут, остальные живут своей жизнью. */
    JSONObject player(String worldId, JSONObject a) throws Exception {
        synchronized (lock) {
            ensureState(worldId);
            SQLiteDatabase db = db();
            db.execSQL("UPDATE sim_state SET status='paused' WHERE world_id=? AND status='stopped'", new Object[]{worldId});
            List<C> all = loadChars(db, worldId);
            C p = null;
            for (C c : all) if (c.player) p = c;
            if (p == null) throw new IllegalArgumentException("Не выбран персонаж-игрок: профиль, вкладка «Основное», «Это мой персонаж»");
            Map<String, String> locNames = new HashMap<>();
            JSONArray ls = Q.rows(db, "SELECT id,name FROM locations WHERE world_id=?", worldId);
            for (int i = 0; i < ls.length(); i++) locNames.put(ls.getJSONObject(i).getString("id"), ls.getJSONObject(i).getString("name"));
            long now = Q.rows(db, "SELECT world_min FROM sim_state WHERE world_id=?", worldId).getJSONObject(0).getLong("world_min");
            String act = a.optString("action");
            int minutes = Math.max(1, Math.min(240, a.optInt("minutes", 10)));
            playerNote = "";
            switch (act) {
                case "move": {
                    String target = a.optString("locationId");
                    if (!locNames.containsKey(target)) throw new IllegalArgumentException("Такой локации нет");
                    if (target.equals(p.loc)) throw new IllegalArgumentException("Вы уже здесь");
                    db.beginTransaction();
                    try {
                        if (!moveChar(db, worldId, p, all, target, now, locNames)) throw new IllegalArgumentException(lastError);
                        p.act = "Пришёл(а) в «" + locNames.get(target) + "»"; p.kind = "idle";
                        saveRuntime(db, p, now);
                        db.setTransactionSuccessful();
                    } finally { db.endTransaction(); }
                    step(worldId, a.optInt("minutes", 10));
                    break;
                }
                case "act": {
                    if (p.loc == null) throw new IllegalArgumentException("Сначала выберите, где вы находитесь");
                    String text = Q.str(a, "text", "Действие", 300, true);
                    JSONArray wit = new JSONArray();
                    for (C o : all) if (o != p && p.loc.equals(o.loc) && !"sleep".equals(o.kind)) wit.put(o.id);
                    Memory.recordEvent(db, new JSONObject().put("worldId", worldId).put("kind", "world").put("text", p.name + " " + text).put("participants", new JSONArray().put(p.id))
                            .put("witnesses", wit).put("location", locNames.get(p.loc)).put("worldTime", fmt(now)).put("importance", 2));
                    p.act = text.substring(0, Math.min(60, text.length())); saveRuntime(db, p, now);
                    step(worldId, a.optInt("minutes", 10));
                    break;
                }
                case "say": {
                    String tid = a.optString("targetId");
                    String text = Q.str(a, "text", "Реплика", 400, true);
                    C t = null;
                    for (C c : all) if (c.id.equals(tid)) t = c;
                    if (t == null || t.player) throw new IllegalArgumentException("Выберите, к кому обращаетесь");
                    if (p.loc == null || !p.loc.equals(t.loc)) throw new IllegalArgumentException(t.name + " сейчас не рядом с вами");
                    if ("sleep".equals(t.kind)) throw new IllegalArgumentException(t.name + " спит");
                    if (pendingAi.get() >= 1) throw new IllegalArgumentException("Подождите: предыдущий ответ ещё готовится");
                    String ln = locNames.get(p.loc);
                    Memory.recordEvent(db, new JSONObject().put("worldId", worldId).put("kind", "conversation").put("text", p.name + " говорит " + t.name + ": «" + text + "»")
                            .put("detail", p.name + ": " + text).put("participants", new JSONArray().put(p.id).put(t.id)).put("location", ln).put("worldTime", fmt(now)).put("importance", 2));
                    setPairLast(db, p.id, t.id, now);
                    if (!startReply(db, worldId, p, t, text, now, ln)) playerNote = t.name + " слышит вас, но ответить некому: ИИ не подключён, достигнут лимит или остановлен бюджет.";
                    step(worldId, 2);
                    break;
                }
                case "wait": step(worldId, minutes); break;
                default: throw new IllegalArgumentException("Неизвестное действие игрока");
            }
            return state(worldId);
        }
    }

    private boolean startReply(SQLiteDatabase db, String worldId, C p, C t, String text, long min, String locName) {
        try {
            if (!Q.getSetting(db, "budget.stop", "").isEmpty()) return false;
            String connId = gateway.route("dialogue", t.id);
            if (connId == null) return false;
            Ai.Conn conn = gateway.load(connId);
            if (conn == null || (!"none".equals(conn.authType) && conn.apiKey.isEmpty())) return false;
            String sit = p.name + " обращается к " + t.name + ": «" + text + "». Место: " + locName + ". " + fmt(min) + ".";
            String ctx = Memory.buildContext(db, new JSONObject().put("characterId", t.id).put("participantIds", new JSONArray().put(p.id)).put("location", locName)
                    .put("situation", sit).put("query", text).put("maxTokens", 900), catalog).getString("text");
            JSONArray hist = Q.rows(db, "SELECT e.detail FROM events e WHERE e.kind='conversation' AND e.detail<>'' AND EXISTS (SELECT 1 FROM event_participants a WHERE a.event_id=e.id AND a.character_id=?) " +
                    "AND EXISTS (SELECT 1 FROM event_participants b WHERE b.event_id=e.id AND b.character_id=?) ORDER BY e.created_at DESC LIMIT 4", p.id, t.id);
            StringBuilder hs = new StringBuilder();
            for (int i = hist.length() - 1; i >= 0; i--) hs.append(hist.getJSONObject(i).getString("detail")).append('\n');
            Ai.Request req = new Ai.Request();
            req.system = "Ты играешь персонажа «" + t.name + "» в симуляции и отвечаешь живому игроку «" + p.name + "». Говори ТОЛЬКО от лица персонажа, коротко (1–3 предложения). " +
                    "Знай только то, что указано в разделе «ЗНАНИЯ»; не выдумывай факты и не раскрывай то, чего персонаж не знает. Не нарушай обязательные правила. Отвечай ТОЛЬКО одним JSON-объектом.";
            req.messages.add(new Ai.Msg("user", ctx + "\n\nПРЕДЫДУЩИЕ РЕПЛИКИ:\n" + (hs.length() == 0 ? "(нет)\n" : hs.toString()) + "\n" + p.name + " говорит: «" + text + "»\n\nОтветь в роли " + t.name +
                    ". Формат: {\"reply\":\"реплика\",\"relations\":[{\"from\":\"" + t.name + "\",\"to\":\"" + p.name + "\",\"param\":\"trust|friendship|attachment|romance|respect|irritation|jealousy|closeness|fear\",\"delta\":1,\"reason\":\"почему\"}]," +
                    "\"mood\":[{\"who\":\"" + t.name + "\",\"emotion\":\"joy|sadness|fear|annoyance|anger|calm|embarrassment|surprise|interest|boredom|gratitude\",\"delta\":3}]}. relations и mood можно оставить пустыми; delta от -3 до 3 только с причиной."));
            req.maxTokens = 500;
            req.temperature = 0.85;
            req.jsonMode = true;
            pendingAi.incrementAndGet();
            final String pId = p.id, tId = t.id, pName = p.name, tName = t.name;
            gateway.submitCallback(conn, "dialogue", t.id, req, res -> {
                try { applyReply(worldId, pId, tId, pName, tName, min, locName, res); }
                catch (Exception e) { lastError = String.valueOf(e.getMessage()); aiFailed.incrementAndGet(); playerNote = tName + " не смог(ла) ответить: " + e.getMessage(); }
                finally { pendingAi.decrementAndGet(); }
            });
            return true;
        } catch (Exception e) { lastError = String.valueOf(e.getMessage()); return false; }
    }

    private void applyReply(String worldId, String pId, String tId, String pName, String tName, long startedMin, String locName, Ai.Result res) throws Exception {
        synchronized (lock) {
            SQLiteDatabase db = db();
            JSONArray stR = Q.rows(db, "SELECT status,world_min FROM sim_state WHERE world_id=?", worldId);
            if (stR.length() == 0) return;
            long now = stR.getJSONObject(0).getLong("world_min");
            JSONArray rt = Q.rows(db, "SELECT character_id,location_id,kind FROM character_runtime WHERE character_id IN (?,?)", pId, tId);
            boolean together = rt.length() == 2 && !rt.getJSONObject(0).isNull("location_id") && rt.getJSONObject(0).getString("location_id").equals(rt.getJSONObject(1).optString("location_id"))
                    && !"sleep".equals(rt.getJSONObject(1).getString("kind")) && !"sleep".equals(rt.getJSONObject(0).getString("kind"));
            if (!together || now - startedMin > 60 || "stopped".equals(stR.getJSONObject(0).getString("status"))) { aiStale.incrementAndGet(); playerNote = tName + " уже не рядом — ответ устарел и отброшен."; return; }
            if (!res.ok) { aiFailed.incrementAndGet(); playerNote = tName + " не ответил(а): " + res.errorMessage; return; }
            JSONObject j = extractJson(res.text);
            String reply = j == null ? "" : j.optString("reply").trim();
            if (reply.isEmpty() && j == null) reply = res.text.replaceAll("(?s)<think>.*?</think>", "").replaceAll("```[a-zA-Z]*", "").trim(); // модель ответила просто текстом
            if (reply.isEmpty()) { aiFailed.incrementAndGet(); playerNote = tName + " промолчал(а): пустой ответ модели."; return; }
            if (reply.length() > 500) reply = reply.substring(0, 500);
            db.beginTransaction();
            try {
                JSONObject ev = Memory.recordEvent(db, new JSONObject().put("worldId", worldId).put("kind", "conversation").put("text", tName + " отвечает " + pName + ": «" + reply + "»")
                        .put("detail", tName + ": " + reply).put("participants", new JSONArray().put(tId).put(pId)).put("location", locName).put("worldTime", fmt(now)).put("importance", 2));
                if (j != null) {
                    JSONArray rl = j.optJSONArray("relations");
                    for (int i = 0; rl != null && i < rl.length() && i < 3; i++) {
                        JSONObject r = rl.optJSONObject(i);
                        if (r == null) continue;
                        boolean fromT = r.optString("from").equalsIgnoreCase(tName), toP = r.optString("to").equalsIgnoreCase(pName);
                        boolean fromP = r.optString("from").equalsIgnoreCase(pName), toT = r.optString("to").equalsIgnoreCase(tName);
                        if (fromT && toP) applyRel(db, tId, pId, r.optString("param"), r.optDouble("delta", 0), r.optString("reason"), ev.getString("id"), now); // за игрока отношения не меняются
                    }
                    java.util.Set<String> emos = new java.util.HashSet<>(java.util.Arrays.asList("joy", "sadness", "fear", "annoyance", "anger", "calm", "embarrassment", "surprise",
                            "loneliness", "fatigue", "interest", "boredom", "disappointment", "excitement", "gratitude"));
                    JSONArray md = j.optJSONArray("mood");
                    for (int i = 0; md != null && i < md.length() && i < 3; i++) {
                        JSONObject m = md.optJSONObject(i);
                        if (m == null || !emos.contains(m.optString("emotion")) || !m.optString("who").equalsIgnoreCase(tName)) continue;
                        JSONArray cur = Q.rows(db, "SELECT value FROM character_state WHERE character_id=? AND kind='emotion' AND key=?", tId, m.optString("emotion"));
                        double v = cur.length() == 0 ? 0 : cur.getJSONObject(0).getDouble("value");
                        putState(db, tId, "emotion", m.optString("emotion"), v + Math.max(-8, Math.min(8, m.optDouble("delta", 0))));
                    }
                }
                aiApplied.incrementAndGet();
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    // ---------- состояние для интерфейса ----------

    static String sky(long min) {
        int h = (int) ((min % 1440) / 60);
        return h >= 5 && h < 8 ? "dawn" : h >= 8 && h < 18 ? "day" : h >= 18 && h < 21 ? "dusk" : "night";
    }

    JSONObject state(String worldId) throws Exception {
        SQLiteDatabase db = db();
        ensureState(worldId);
        JSONObject st = Q.rows(db, "SELECT * FROM sim_state WHERE world_id=?", worldId).getJSONObject(0);
        long min = st.getLong("world_min");
        JSONObject o = new JSONObject();
        o.put("status", st.getString("status")).put("worldMin", min).put("day", min / 1440 + 1).put("time", String.format("%02d:%02d", (min % 1440) / 60, min % 60))
                .put("sky", sky(min)).put("speed", st.getDouble("speed")).put("mode", st.getString("mode")).put("aiEnabled", st.getLong("ai_enabled") == 1)
                .put("tick", st.getLong("tick_no")).put("pendingAi", pendingAi.get()).put("lastError", lastError).put("playerNote", playerNote)
                .put("ai", new JSONObject().put("applied", aiApplied.get()).put("stale", aiStale.get()).put("failed", aiFailed.get()));
        JSONArray locs = Q.rows(db, "SELECT id,name,description FROM locations WHERE world_id=? ORDER BY created_at", worldId);
        o.put("locations", locs);
        Map<String, String> ln = new HashMap<>();
        for (int i = 0; i < locs.length(); i++) ln.put(locs.getJSONObject(i).getString("id"), locs.getJSONObject(i).getString("name"));
        JSONArray chars = new JSONArray();
        for (C c : loadChars(db, worldId)) {
            JSONObject co = new JSONObject();
            co.put("id", c.id).put("name", c.name).put("is_player", c.player).put("location_id", c.loc == null ? JSONObject.NULL : c.loc).put("location", c.loc == null ? "" : ln.getOrDefault(c.loc, ""))
                    .put("activity", c.act).put("kind", c.kind);
            String top = ""; double tv = 0;
            JSONObject needs = new JSONObject(), emo = new JSONObject();
            for (Map.Entry<String, Double> e : c.needs.entrySet()) needs.put(e.getKey(), Math.round(e.getValue() * 10) / 10.0);
            for (Map.Entry<String, Double> e : c.emo.entrySet()) { emo.put(e.getKey(), Math.round(e.getValue() * 10) / 10.0); if (e.getValue() > tv) { tv = e.getValue(); top = e.getKey(); } }
            co.put("needs", needs).put("emotions", emo).put("mood", tv >= 20 ? top : "").put("moodLevel", tv);
            chars.put(co);
        }
        o.put("characters", chars);
        return o;
    }

    JSONObject control(String worldId, JSONObject a) throws Exception {
        String action = a.optString("action");
        synchronized (lock) {
            ensureState(worldId);
            SQLiteDatabase db = db();
            switch (action) {
                case "start":
                    db.execSQL("UPDATE sim_state SET status='running' WHERE world_id=?", new Object[]{worldId});
                    lastReal.put(worldId, System.currentTimeMillis());
                    ensureLoop();
                    break;
                case "pause": db.execSQL("UPDATE sim_state SET status='paused' WHERE world_id=?", new Object[]{worldId}); lastReal.remove(worldId); break;
                case "stop": db.execSQL("UPDATE sim_state SET status='stopped' WHERE world_id=?", new Object[]{worldId}); lastReal.remove(worldId); break;
                case "setTime": {
                    long day = Math.max(1, a.optLong("day", 1)), hh = Math.max(0, Math.min(23, a.optLong("hour", 7))), mm = Math.max(0, Math.min(59, a.optLong("minute", 0)));
                    db.execSQL("UPDATE sim_state SET world_min=? WHERE world_id=?", new Object[]{(day - 1) * 1440 + hh * 60 + mm, worldId});
                    break;
                }
                case "config": {
                    if (a.has("speed")) {
                        double sp = a.optDouble("speed", 1);
                        if (!(sp > 0 && sp <= 600)) throw new IllegalArgumentException("Скорость должна быть от 0 до 600 минут мира в секунду");
                        db.execSQL("UPDATE sim_state SET speed=? WHERE world_id=?", new Object[]{sp, worldId});
                    }
                    if (a.has("mode")) {
                        String m = a.optString("mode");
                        if (!("step".equals(m) || "normal".equals(m) || "fast".equals(m) || "custom".equals(m))) throw new IllegalArgumentException("Неизвестный режим");
                        db.execSQL("UPDATE sim_state SET mode=? WHERE world_id=?", new Object[]{m, worldId});
                    }
                    if (a.has("aiEnabled")) db.execSQL("UPDATE sim_state SET ai_enabled=? WHERE world_id=?", new Object[]{a.optBoolean("aiEnabled", false) ? 1 : 0, worldId});
                    if (a.has("seed")) db.execSQL("UPDATE sim_state SET seed=? WHERE world_id=?", new Object[]{a.optLong("seed", 1), worldId});
                    break;
                }
                case "step": return step(worldId, a.optInt("minutes", 10));
                default: throw new IllegalArgumentException("Неизвестное действие симуляции");
            }
            return state(worldId);
        }
    }

    private synchronized void ensureLoop() {
        if (loop != null) return;
        loop = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "nexus-sim"); t.setDaemon(true); return t; });
        loop.scheduleWithFixedDelay(this::realTick, 1000, 1000, TimeUnit.MILLISECONDS);
    }

    private void realTick() {
        try {
            long now = System.currentTimeMillis();
            JSONArray run = Q.rows(db(), "SELECT world_id,speed,mode FROM sim_state WHERE status='running'");
            for (int i = 0; i < run.length(); i++) {
                JSONObject r = run.getJSONObject(i);
                String w = r.getString("world_id");
                if ("step".equals(r.getString("mode"))) continue;
                Long last = lastReal.get(w);
                double dt = Math.min(5, (now - (last == null ? now - 1000 : last)) / 1000.0);
                lastReal.put(w, now);
                double m = r.getDouble("speed") * dt + (carry.containsKey(w) ? carry.get(w) : 0);
                int whole = (int) m;
                carry.put(w, m - whole);
                if (whole > 0) step(w, whole);
            }
        } catch (Exception e) { lastError = String.valueOf(e.getMessage()); }
    }
}
