package com.nexus.livingworlds;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Единственная точка входа из WebView в нативный слой: call(method, argsJson) -> {"ok":..,"data"|"error":..}. */
public class Bridge {
    public interface Host {
        void startExport();
        void startImport();
        void openUrl(String url); // только проверенные https-адреса
        void emit(String json); // событие для WebView (результаты асинхронных ИИ-запросов)
    }

    // Поля персонажа, доступные для редактирования (белый список), с лимитами длины и подписями для ошибок.
    private static final String[] FIELDS = {"name", "role", "age", "gender", "species", "description",
            "appearance", "motivation", "habits", "schedule", "restrictions"};
    private static final int[] MAXLEN = {100, 100, 40, 40, 100, 4000, 4000, 2000, 2000, 2000, 4000};
    private static final String[] LABELS = {"Имя", "Роль", "Возраст", "Пол", "Раса или вид", "Описание",
            "Внешность", "Мотивация", "Привычки", "Расписание", "Ограничения"};
    private static java.util.Set<String> set(String... a) { return new java.util.HashSet<>(java.util.Arrays.asList(a)); }
    private static final java.util.Set<String> NEED_KEYS = set("sleep", "rest", "food", "water", "safety", "social", "privacy", "belonging", "fulfillment", "fun", "goals");
    private static final java.util.Set<String> EMOTION_KEYS = set("joy", "sadness", "fear", "annoyance", "anger", "calm", "embarrassment", "surprise",
            "loneliness", "fatigue", "interest", "boredom", "disappointment", "excitement", "gratitude");
    private static final java.util.Set<String> REL_KEYS = set("friendship", "trust", "attachment", "romance", "respect", "irritation", "jealousy", "closeness", "fear");
    private static final java.util.Set<String> RULE_CATS = set("absolute", "conditional", "preference", "soft", "plot");
    private static final String INSERT_CHAR;

    static {
        StringBuilder c = new StringBuilder("INSERT INTO characters(id,world_id,created_at,updated_at");
        StringBuilder q = new StringBuilder(" VALUES(?,?,?,?");
        for (String f : FIELDS) { c.append(',').append(f); q.append(",?"); }
        INSERT_CHAR = c.append(')').append(q).append(')').toString();
    }

    private final Context ctx;
    private final NexusDb helper;
    private final Host host;
    private final SecretStore secrets;
    private final BudgetManager budget;
    private final AiGateway gateway;
    private final Sim sim;
    private final Map<String, String> catalog = new HashMap<>(); // id -> название встроенных черт/архетипов (присылает интерфейс)

    private static final java.util.Set<String> TASKS = set("dialogue", "decision", "plot", "memory", "classify", "profile", "test");
    private static final java.util.Set<String> FORMATS = set(Ai.F_OPENAI, Ai.F_ANTHROPIC, Ai.F_GEMINI);
    private static final java.util.Set<String> AUTHS = set("bearer", "header", "query", "none");

    Bridge(Context ctx, NexusDb helper, Host host, SecretStore secrets) {
        this.ctx = ctx;
        this.helper = helper;
        this.host = host;
        this.secrets = secrets;
        this.budget = new BudgetManager(helper);
        this.gateway = new AiGateway(helper, secrets, budget);
        this.sim = new Sim(helper, gateway, catalog);
    }

    Sim sim() { return sim; }

    AiGateway gateway() { return gateway; }
    BudgetManager budget() { return budget; }

    @JavascriptInterface
    public String call(String method, String argsJson) {
        try {
            JSONObject a = (argsJson == null || argsJson.isEmpty()) ? new JSONObject() : new JSONObject(argsJson);
            Object data;
            switch (method) {
                case "dashboard": data = dashboard(); break;
                case "info": data = info(); break;
                case "activeWorld": data = activeWorld(); break;
                case "listWorlds": data = listWorlds(); break;
                case "saveWorld": data = saveWorld(a); break;
                case "deleteWorld": data = deleteWorld(a.getString("id")); break;
                case "setActiveWorld": setSetting("active_world", a.optString("id", "")); data = JSONObject.NULL; break;
                case "listCharacters": data = listCharacters(a.optString("worldId", "")); break;
                case "createCharacter": data = createCharacter(a); break;
                case "getCharacter": data = getCharacter(a.getString("id")); break;
                case "updateCharacter": data = updateCharacter(a); break;
                case "deleteCharacter": data = deleteCharacter(a.getString("id")); break;
                case "setLink": data = setLink(a); break;
                case "removeLink": data = removeLink(a); break;
                case "addGoal": data = addGoal(a); break;
                case "updateGoal": data = updateGoal(a); break;
                case "deleteGoal": db().delete("character_goals", "id=?", new String[]{a.getString("id")}); data = JSONObject.NULL; break;
                case "setState": data = setState(a); break;
                case "removeState": data = removeState(a); break;
                case "setRelation": data = setRelation(a); break;
                case "removeRelation": data = removeRelation(a); break;
                case "listRules": data = rows("SELECT id,category,text FROM world_rules WHERE world_id=? ORDER BY created_at", a.getString("worldId")); break;
                case "addRule": data = addRule(a); break;
                case "deleteRule": db().delete("world_rules", "id=?", new String[]{a.getString("id")}); data = JSONObject.NULL; break;
                case "listConnections": data = listConnections(); break;
                case "saveConnection": data = saveConnection(a); break;
                case "deleteConnection": data = deleteConnection(a.getString("id")); break;
                case "testConnection": data = testConnection(a); break;
                case "listModels": data = listModelsAsync(a); break;
                case "cloneConnection": data = cloneConnection(a); break;
                case "simState": data = sim.state(a.getString("worldId")); break;
                case "simControl": data = sim.control(a.getString("worldId"), a); break;
                case "setPlayer": data = setPlayer(a); break;
                case "playerAction": data = sim.player(a.getString("worldId"), a); break;
                case "openUrl": data = openUrl(a.optString("url")); break;
                case "simFeed": data = simFeed(a.getString("worldId"), a.optInt("limit", 40)); break;
                case "graphData": data = graphData(a.getString("worldId")); break;
                case "listLocations": data = rows("SELECT id,name,description FROM locations WHERE world_id=? ORDER BY created_at", a.getString("worldId")); break;
                case "addLocation": data = addLocation(a); break;
                case "deleteLocation": db().delete("locations", "id=?", new String[]{a.getString("id")}); data = JSONObject.NULL; break;
                case "listSchedule": data = rows("SELECT s.id,s.start_min,s.end_min,s.kind,s.activity,s.location_id,l.name AS location FROM character_schedule s LEFT JOIN locations l ON l.id=s.location_id WHERE s.character_id=? ORDER BY s.start_min", a.getString("characterId")); break;
                case "addScheduleBlock": data = addScheduleBlock(a); break;
                case "deleteScheduleBlock": db().delete("character_schedule", "id=?", new String[]{a.getString("id")}); data = JSONObject.NULL; break;
                case "applyDefaultNeeds": data = applyDefaultNeeds(a.getString("characterId")); break;
                case "setConnectionModel": {
                    String m = str(a, "model", "Модель", 100, true);
                    if (count("SELECT COUNT(*) FROM api_connections WHERE id=?", a.getString("id")) == 0) throw new IllegalArgumentException("Подключение не найдено");
                    db().execSQL("UPDATE api_connections SET model=?, updated_at=? WHERE id=?", new Object[]{m, System.currentTimeMillis(), a.getString("id")});
                    data = JSONObject.NULL;
                    break;
                }
                case "aiRun": data = aiRun(a); break;
                case "getRouting": data = getRouting(); break;
                case "setRouting": data = setRouting(a); break;
                case "setCharacterConnection": data = setCharacterConnection(a); break;
                case "budgetStatus": data = budget.status(System.currentTimeMillis()); break;
                case "setBudget": budget.setLimits(a); data = JSONObject.NULL; break;
                case "resumeBudget": budget.resume(); data = JSONObject.NULL; break;
                case "requestStats": data = requestStats(); break;
                case "requestLog": data = rows("SELECT ts,model,task,status,error_kind,http_code,ms,tokens_in,tokens_out,est,cost,retries FROM request_log ORDER BY ts DESC LIMIT " + clamp(a.optInt("limit", 30), 1, 200)); break;
                case "clearLog": db().execSQL("DELETE FROM request_log"); data = JSONObject.NULL; break;
                case "recordEvent": data = Memory.recordEvent(db(), a); break;
                case "listEvents": data = Memory.listEvents(db(), a.getString("worldId"), a.optInt("limit", 100)); break;
                case "tellKnowledge": data = Memory.tell(db(), a); break;
                case "addKnowledge": data = Memory.addKnowledge(db(), a); break;
                case "updateKnowledge": Memory.updateKnowledge(db(), a); data = JSONObject.NULL; break;
                case "knowledgeOf": data = Memory.knowledgeOf(db(), a); break;
                case "retrieveMemories": data = Memory.retrieve(db(), a); break;
                case "compressMemory": data = Memory.compress(db(), a); break;
                case "expandSummary": data = Memory.expand(db(), a.getString("id")); break;
                case "dropSummary": Memory.dropSummary(db(), a.getString("id")); data = JSONObject.NULL; break;
                case "updateSummary": Memory.updateSummary(db(), a); data = JSONObject.NULL; break;
                case "consistencyCheck": data = Memory.consistency(db(), a); break;
                case "buildContext": data = Memory.buildContext(db(), a, catalog); break;
                case "setCatalogNames": setCatalogNames(a); data = JSONObject.NULL; break;
                case "memorySelfTest": data = SelfTest.run(helper, budget); break;
                case "copyWorld": data = copyWorld(a.getString("id")); break;
                case "diagnostics": data = diagnostics(); break;
                case "listCustom": data = listCustom(); break;
                case "addCustom": data = addCustom(a); break;
                case "deleteCustom": data = deleteCustom(a); break;
                case "getUi": data = getUi(); break;
                case "setUi": data = setUi(a); break;
                case "startExport": host.startExport(); data = JSONObject.NULL; break;
                case "startImport": host.startImport(); data = JSONObject.NULL; break;
                default: return error("Неизвестный метод: " + method);
            }
            JSONObject r = new JSONObject();
            r.put("ok", true);
            r.put("data", data == null ? JSONObject.NULL : data);
            return r.toString();
        } catch (Exception e) {
            return error(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private String error(String msg) {
        try {
            JSONObject r = new JSONObject();
            r.put("ok", false);
            r.put("error", msg);
            return r.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"internal\"}";
        }
    }

    // ---------- helpers ----------

    private SQLiteDatabase db() { return helper.getWritableDatabase(); }

    private static String str(JSONObject a, String k, String label, int max, boolean required) {
        String v = a.isNull(k) ? "" : a.optString(k, "");
        v = v.trim();
        if (required && v.isEmpty()) throw new IllegalArgumentException("Поле «" + label + "» обязательно");
        if (v.length() > max) throw new IllegalArgumentException("Поле «" + label + "» слишком длинное (максимум " + max + ")");
        return v;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private static JSONArray arr(JSONObject o, String k) {
        JSONArray a = o.optJSONArray(k);
        return a == null ? new JSONArray() : a;
    }

    private JSONArray rows(String sql, String... args) throws Exception {
        return Q.rows(db(), sql, args); // числа с плавающей точкой возвращаются числами, а не строками
    }

    private long count(String sql, String... args) {
        try (Cursor c = db().rawQuery(sql, args)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    private String getSetting(String k) {
        try (Cursor c = db().rawQuery("SELECT value FROM settings WHERE key=?", new String[]{k})) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    private void setSetting(String k, String v) {
        db().execSQL("INSERT OR REPLACE INTO settings(key,value) VALUES(?,?)", new Object[]{k, v});
    }

    /** Активный мир. Если выбранного нет (удалён, импорт, копия) — автоматически берётся последний изменённый мир. */
    private String activeWorldId() {
        String s = getSetting("active_world");
        if (s != null && !s.isEmpty() && count("SELECT COUNT(*) FROM worlds WHERE id=?", s) > 0) return s;
        try (Cursor c = db().rawQuery("SELECT id FROM worlds ORDER BY updated_at DESC LIMIT 1", new String[0])) {
            if (c.moveToFirst()) {
                String id = c.getString(0);
                setSetting("active_world", id);
                return id;
            }
        }
        return null;
    }

    private void logEvent(String worldId, String text) {
        db().execSQL("INSERT INTO events(id,world_id,kind,text,created_at) VALUES(?,?,?,?,?)",
                new Object[]{UUID.randomUUID().toString(), worldId, "system", text, System.currentTimeMillis()});
    }

    private static int fieldIndex(String k) {
        for (int i = 0; i < FIELDS.length; i++) if (FIELDS[i].equals(k)) return i;
        return -1;
    }

    /** Имена таблицы и столбца для связей «персонаж — черта/архетип» (белый список). */
    private static String[] linkTable(String kind) {
        if ("trait".equals(kind)) return new String[]{"character_traits", "trait_id"};
        if ("archetype".equals(kind)) return new String[]{"character_archetypes", "archetype_id"};
        throw new IllegalArgumentException("Неизвестный тип связи: " + kind);
    }

    // ---------- общие ----------

    private JSONObject info() throws Exception {
        JSONObject o = new JSONObject();
        String v = "?";
        try { v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        o.put("appVersion", v);
        o.put("schemaVersion", NexusDb.VERSION);
        return o;
    }

    private Object activeWorld() throws Exception {
        String id = activeWorldId();
        if (id == null) return JSONObject.NULL;
        return rows("SELECT id,name FROM worlds WHERE id=?", id).getJSONObject(0);
    }

    private JSONObject getUi() throws Exception {
        String rm = getSetting("ui.reduce_motion");
        return new JSONObject().put("reduce_motion", "1".equals(rm) ? "1" : "0");
    }

    private JSONObject setUi(JSONObject a) throws Exception {
        String key = a.getString("key");
        if (!"reduce_motion".equals(key)) throw new IllegalArgumentException("Неизвестная настройка");
        setSetting("ui." + key, "1".equals(a.optString("value")) ? "1" : "0");
        return new JSONObject();
    }

    private JSONObject dashboard() throws Exception {
        JSONObject d = new JSONObject();
        d.put("worldCount", count("SELECT COUNT(*) FROM worlds"));
        String active = activeWorldId();
        if (active == null) {
            d.put("world", JSONObject.NULL);
        } else {
            d.put("world", rows("SELECT * FROM worlds WHERE id=?", active).getJSONObject(0));
            d.put("characterCount", count("SELECT COUNT(*) FROM characters WHERE world_id=?", active));
            d.put("eventCount", count("SELECT COUNT(*) FROM events WHERE world_id=?", active));
            d.put("traitLinks", count("SELECT COUNT(*) FROM character_traits t JOIN characters c ON c.id=t.character_id WHERE c.world_id=?", active));
            d.put("goalCount", count("SELECT COUNT(*) FROM character_goals g JOIN characters c ON c.id=g.character_id WHERE c.world_id=?", active));
            d.put("relationCount", count("SELECT COUNT(*) FROM relationships r JOIN characters c ON c.id=r.from_id WHERE c.world_id=?", active));
            d.put("events", rows("SELECT text,created_at FROM events WHERE world_id=? ORDER BY created_at DESC LIMIT 5", active));
        }
        return d;
    }

    // ---------- миры ----------

    private JSONObject listWorlds() throws Exception {
        JSONObject o = new JSONObject();
        o.put("worlds", rows("SELECT w.*, " +
                "(SELECT COUNT(*) FROM characters c WHERE c.world_id=w.id) AS character_count, " +
                "(SELECT COUNT(*) FROM events e WHERE e.world_id=w.id) AS event_count, " +
                "(SELECT COUNT(*) FROM world_rules r WHERE r.world_id=w.id) AS rule_count, " +
                "(SELECT COUNT(*) FROM locations l WHERE l.world_id=w.id) AS location_count " +
                "FROM worlds w ORDER BY w.updated_at DESC"));
        String active = activeWorldId();
        o.put("activeId", active == null ? JSONObject.NULL : active);
        return o;
    }

    private JSONObject saveWorld(JSONObject a) throws Exception {
        String id = a.optString("id", "");
        String name = str(a, "name", "Название", 100, true);
        String desc = str(a, "description", "Описание", 2000, false);
        String kind = str(a, "kind", "Тип мира", 40, false);
        long now = System.currentTimeMillis();
        SQLiteDatabase db = db();
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
            db.execSQL("INSERT INTO worlds(id,name,description,kind,created_at,updated_at) VALUES(?,?,?,?,?,?)",
                    new Object[]{id, name, desc, kind, now, now});
            logEvent(id, "Мир создан");
            if (activeWorldId() == null) setSetting("active_world", id);
        } else {
            ContentValues cv = new ContentValues();
            cv.put("name", name);
            cv.put("description", desc);
            cv.put("kind", kind);
            cv.put("updated_at", now);
            if (db.update("worlds", cv, "id=?", new String[]{id}) == 0) throw new IllegalArgumentException("Мир не найден");
        }
        return new JSONObject().put("id", id);
    }

    /** Полная копия мира (персонажи, черты, архетипы, цели, состояние, отношения, правила) — одной транзакцией. */
    private JSONObject copyWorld(String id) throws Exception {
        JSONArray w = rows("SELECT * FROM worlds WHERE id=?", id);
        if (w.length() == 0) throw new IllegalArgumentException("Мир не найден");
        JSONObject src = w.getJSONObject(0);
        String nid = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        String name = src.getString("name") + " (копия)";
        if (name.length() > 100) name = name.substring(0, 100);
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            db.execSQL("INSERT INTO worlds(id,name,description,kind,created_at,updated_at) VALUES(?,?,?,?,?,?)",
                    new Object[]{nid, name, src.getString("description"), src.getString("kind"), now, now});
            Map<String, String> cm = new HashMap<>();
            JSONArray cs = rows("SELECT * FROM characters WHERE world_id=?", id);
            for (int i = 0; i < cs.length(); i++) {
                JSONObject x = cs.getJSONObject(i);
                String ncid = UUID.randomUUID().toString();
                Object[] v = new Object[4 + FIELDS.length];
                v[0] = ncid; v[1] = nid; v[2] = now; v[3] = now;
                for (int k = 0; k < FIELDS.length; k++) v[4 + k] = x.getString(FIELDS[k]);
                db.execSQL(INSERT_CHAR, v);
                if (x.getLong("is_player") == 1) db.execSQL("UPDATE characters SET is_player=1 WHERE id=?", new Object[]{ncid});
                cm.put(x.getString("id"), ncid);
            }
            for (Map.Entry<String, String> e : cm.entrySet()) {
                Object[] a = new Object[]{e.getValue(), e.getKey()};
                db.execSQL("INSERT INTO character_traits(character_id,trait_id,intensity) SELECT ?,trait_id,intensity FROM character_traits WHERE character_id=?", a);
                db.execSQL("INSERT INTO character_archetypes(character_id,archetype_id,intensity) SELECT ?,archetype_id,intensity FROM character_archetypes WHERE character_id=?", a);
                db.execSQL("INSERT INTO character_state(character_id,kind,key,value) SELECT ?,kind,key,value FROM character_state WHERE character_id=?", a);
                JSONArray gs = rows("SELECT text,priority,status,created_at FROM character_goals WHERE character_id=?", e.getKey());
                for (int i = 0; i < gs.length(); i++) {
                    JSONObject g = gs.getJSONObject(i);
                    db.execSQL("INSERT INTO character_goals(id,character_id,text,priority,status,created_at) VALUES(?,?,?,?,?,?)",
                            new Object[]{UUID.randomUUID().toString(), e.getValue(), g.getString("text"), g.getLong("priority"), g.getString("status"), g.getLong("created_at")});
                }
                JSONArray rl = rows("SELECT to_id,param,value FROM relationships WHERE from_id=?", e.getKey());
                for (int i = 0; i < rl.length(); i++) {
                    JSONObject r = rl.getJSONObject(i);
                    String to = cm.get(r.getString("to_id"));
                    if (to == null) continue;
                    db.execSQL("INSERT INTO relationships(from_id,to_id,param,value) VALUES(?,?,?,?)",
                            new Object[]{e.getValue(), to, r.getString("param"), r.getLong("value")});
                }
            }
            JSONArray rs = rows("SELECT category,text FROM world_rules WHERE world_id=?", id);
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.getJSONObject(i);
                db.execSQL("INSERT INTO world_rules(id,world_id,category,text,created_at) VALUES(?,?,?,?,?)",
                        new Object[]{UUID.randomUUID().toString(), nid, r.getString("category"), r.getString("text"), now});
            }
            logEvent(nid, "Мир скопирован из «" + src.getString("name") + "»");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return new JSONObject().put("id", nid);
    }

    // ---------- симуляция: локации, расписания, лента, граф ----------

    private JSONObject addLocation(JSONObject a) throws Exception {
        String wid = a.getString("worldId");
        String name = str(a, "name", "Название локации", 60, true);
        if (count("SELECT COUNT(*) FROM worlds WHERE id=?", wid) == 0) throw new IllegalArgumentException("Мир не найден");
        JSONArray existing = rows("SELECT name FROM locations WHERE world_id=?", wid);
        for (int i = 0; i < existing.length(); i++)
            if (existing.getJSONObject(i).getString("name").toLowerCase(java.util.Locale.ROOT).equals(name.toLowerCase(java.util.Locale.ROOT))) throw new IllegalArgumentException("Локация с таким названием уже есть");
        String id = UUID.randomUUID().toString();
        db().execSQL("INSERT INTO locations(id,world_id,name,description,created_at) VALUES(?,?,?,?,?)", new Object[]{id, wid, name, str(a, "description", "Описание", 500, false), System.currentTimeMillis()});
        return new JSONObject().put("id", id);
    }

    private JSONObject addScheduleBlock(JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        int s = a.optInt("startMin", -1), e = a.optInt("endMin", -1);
        if (s < 0 || s > 1439 || e < 0 || e > 1440 || s == e) throw new IllegalArgumentException("Неверное время: начало и конец должны различаться");
        String kind = a.optString("kind");
        if (!Sim.KIND_SET.contains(kind)) throw new IllegalArgumentException("Неизвестный тип занятия");
        String act = str(a, "activity", "Занятие", 80, true);
        String loc = a.optString("locationId", "");
        if (!loc.isEmpty() && count("SELECT COUNT(*) FROM locations l JOIN characters c ON c.world_id=l.world_id WHERE l.id=? AND c.id=?", loc, cid) == 0)
            throw new IllegalArgumentException("Локация не из мира персонажа");
        String id = UUID.randomUUID().toString();
        db().execSQL("INSERT INTO character_schedule(id,character_id,start_min,end_min,kind,activity,location_id) VALUES(?,?,?,?,?,?,?)",
                new Object[]{id, cid, s, e, kind, act, loc.isEmpty() ? null : loc});
        return new JSONObject().put("id", id);
    }

    /** Типичные стартовые потребности для человека. Только добавляет отсутствующие, существующие значения не трогает. */
    private JSONObject applyDefaultNeeds(String cid) throws Exception {
        if (count("SELECT COUNT(*) FROM characters WHERE id=?", cid) == 0) throw new IllegalArgumentException("Персонаж не найден");
        String[][] d = {{"sleep", "80"}, {"food", "80"}, {"rest", "70"}, {"social", "60"}, {"fun", "60"}};
        for (String[] x : d) db().execSQL("INSERT OR IGNORE INTO character_state(character_id,kind,key,value) VALUES(?,?,?,?)", new Object[]{cid, "need", x[0], Integer.parseInt(x[1])});
        return new JSONObject();
    }

    private static final java.util.Set<String> URL_HOSTS = set("aistudio.google.com", "console.groq.com", "openrouter.ai", "console.mistral.ai", "cloud.cerebras.ai", "build.nvidia.com", "github.com");

    private JSONObject openUrl(String url) throws Exception {
        java.net.URI u = new java.net.URI(url);
        if (!"https".equals(u.getScheme()) || u.getHost() == null || !URL_HOSTS.contains(u.getHost())) throw new IllegalArgumentException("Этот адрес нельзя открыть из приложения");
        host.openUrl(url);
        return new JSONObject();
    }

    /** Персонаж-игрок: в мире может быть только один; им управляет пользователь, автономное поведение для него выключено. */
    private JSONObject setPlayer(JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        JSONArray r = rows("SELECT world_id FROM characters WHERE id=?", cid);
        if (r.length() == 0) throw new IllegalArgumentException("Персонаж не найден");
        db().execSQL("UPDATE characters SET is_player=0 WHERE world_id=?", new Object[]{r.getJSONObject(0).getString("world_id")});
        if (a.optBoolean("value", true)) db().execSQL("UPDATE characters SET is_player=1 WHERE id=?", new Object[]{cid});
        return new JSONObject();
    }

    private JSONObject simFeed(String worldId, int limit) throws Exception {
        JSONObject o = new JSONObject();
        o.put("events", Memory.listEvents(db(), worldId, clamp(limit, 1, 200)));
        o.put("changes", rows("SELECT rc.param,rc.delta,rc.reason,rc.world_min,a.name AS from_name,b.name AS to_name FROM relationship_changes rc " +
                "JOIN characters a ON a.id=rc.from_id JOIN characters b ON b.id=rc.to_id WHERE a.world_id=? ORDER BY rc.ts DESC LIMIT 30", worldId));
        return o;
    }

    private JSONObject graphData(String worldId) throws Exception {
        JSONObject o = new JSONObject();
        o.put("characters", rows("SELECT id,name,is_player FROM characters WHERE world_id=? ORDER BY name COLLATE NOCASE", worldId));
        o.put("relations", rows("SELECT r.from_id,r.to_id,r.param,r.value FROM relationships r JOIN characters c ON c.id=r.from_id WHERE c.world_id=?", worldId));
        return o;
    }

    // ---------- ИИ: подключения, маршрутизация, статистика ----------

    private void setCatalogNames(JSONObject a) {
        JSONObject n = a.optJSONObject("names");
        if (n == null) return;
        catalog.clear();
        for (Iterator<String> it = n.keys(); it.hasNext(); ) {
            String k = it.next();
            catalog.put(k, n.optString(k));
        }
    }

    private JSONArray listConnections() throws Exception {
        JSONArray r = rows("SELECT id,name,provider,format,base_url,auth_type,auth_header,extra_headers,model,timeout_ms,price_in,price_out,enabled,last_status,last_error,group_id " +
                "FROM api_connections ORDER BY created_at");
        String def = getSetting("ai.default_connection");
        for (int i = 0; i < r.length(); i++) {
            JSONObject o = r.getJSONObject(i);
            o.put("has_key", secrets.has(o.optString("group_id", "").isEmpty() ? o.getString("id") : o.getString("group_id")));
            o.put("is_default", o.getString("id").equals(def));
        }
        return r;
    }

    private JSONObject saveConnection(JSONObject a) throws Exception {
        String id = a.optString("id", "");
        String name = str(a, "name", "Название", 60, true);
        String format = a.optString("format");
        if (!FORMATS.contains(format)) throw new IllegalArgumentException("Неподдерживаемый формат API");
        String base = str(a, "baseUrl", "Базовый URL", 300, true);
        if (!(base.startsWith("https://") || base.startsWith("http://"))) throw new IllegalArgumentException("Адрес должен начинаться с https:// или http://");
        String provider = str(a, "provider", "Провайдер", 30, false);
        if (provider.isEmpty()) provider = "custom";
        String authType = a.optString("authType", "bearer");
        if (!AUTHS.contains(authType)) throw new IllegalArgumentException("Неизвестный способ авторизации");
        String authHeader = str(a, "authHeader", "Заголовок", 60, false);
        if (!authHeader.isEmpty() && !authHeader.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Недопустимое имя заголовка");
        JSONObject extra = new JSONObject();
        JSONObject in = a.optJSONObject("extraHeaders");
        if (in != null) {
            for (Iterator<String> it = in.keys(); it.hasNext(); ) {
                String k = it.next(), v = in.optString(k);
                if (!k.matches("[A-Za-z0-9_-]{1,60}") || v.length() > 200 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0)
                    throw new IllegalArgumentException("Недопустимый дополнительный заголовок: " + k);
                extra.put(k, v);
            }
        }
        String model = str(a, "model", "Модель", 100, false);
        int timeout = clamp(a.optInt("timeoutMs", 60000), 5000, 300000);
        double pi = Math.max(0, a.optDouble("priceIn", 0)), po = Math.max(0, a.optDouble("priceOut", 0));
        int enabled = a.optInt("enabled", 1) == 0 ? 0 : 1;
        String key = a.optString("apiKey", "").trim();
        if (key.length() > 500) throw new IllegalArgumentException("Ключ слишком длинный");
        long now = System.currentTimeMillis();
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
            db().execSQL("INSERT INTO api_connections(id,name,provider,format,base_url,auth_type,auth_header,extra_headers,model,timeout_ms,price_in,price_out,enabled,created_at,updated_at,group_id) " +
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", new Object[]{id, name, provider, format, base, authType, authHeader, extra.toString(), model, timeout, pi, po, enabled, now, now, id});
            if (getSetting("ai.default_connection") == null || getSetting("ai.default_connection").isEmpty()) setSetting("ai.default_connection", id);
        } else {
            if (count("SELECT COUNT(*) FROM api_connections WHERE id=?", id) == 0) throw new IllegalArgumentException("Подключение не найдено");
            db().execSQL("UPDATE api_connections SET name=?,provider=?,format=?,base_url=?,auth_type=?,auth_header=?,extra_headers=?,model=?," +
                    "timeout_ms=?,price_in=?,price_out=?,enabled=?,updated_at=? WHERE id=?",
                    new Object[]{name, provider, format, base, authType, authHeader, extra.toString(), model, timeout, pi, po, enabled, now, id});
        }
        String grp = groupOf(id);
        // общие поля группы моделей (адрес, формат, авторизация) обновляются у всех её членов; модель и цены — у каждого свои
        db().execSQL("UPDATE api_connections SET name=?,provider=?,format=?,base_url=?,auth_type=?,auth_header=?,extra_headers=?,timeout_ms=? WHERE group_id=?",
                new Object[]{name, provider, format, base, authType, authHeader, extra.toString(), timeout, grp});
        if (!key.isEmpty()) secrets.put(grp, key);           // ключ общий для всех моделей группы
        if (a.optBoolean("clearKey", false)) secrets.delete(grp);
        return new JSONObject().put("id", id);
    }

    private String groupOf(String id) throws Exception {
        JSONArray r = rows("SELECT group_id FROM api_connections WHERE id=?", id);
        String g = r.length() == 0 ? "" : r.getJSONObject(0).optString("group_id", "");
        return g.isEmpty() ? id : g;
    }

    /** Ещё одна модель с тем же адресом и ключом (группа). Ключ не копируется: он общий и лежит один раз. */
    private JSONObject cloneConnection(JSONObject a) throws Exception {
        String src = a.getString("id");
        String model = str(a, "model", "Модель", 100, true);
        JSONArray r = rows("SELECT * FROM api_connections WHERE id=?", src);
        if (r.length() == 0) throw new IllegalArgumentException("Подключение не найдено");
        JSONObject c = r.getJSONObject(0);
        if (count("SELECT COUNT(*) FROM api_connections WHERE group_id=? AND model=?", groupOf(src), model) > 0) throw new IllegalArgumentException("Такая модель уже добавлена");
        String id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        db().execSQL("INSERT INTO api_connections(id,name,provider,format,base_url,auth_type,auth_header,extra_headers,model,timeout_ms,price_in,price_out,enabled,created_at,updated_at,group_id) " +
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", new Object[]{id, c.getString("name"), c.getString("provider"), c.getString("format"), c.getString("base_url"),
                c.getString("auth_type"), c.getString("auth_header"), c.getString("extra_headers"), model, c.getLong("timeout_ms"), c.getDouble("price_in"), c.getDouble("price_out"), 1, now, now, groupOf(src)});
        return new JSONObject().put("id", id);
    }

    private JSONObject deleteConnection(String id) throws Exception {
        String grp = groupOf(id);
        db().delete("api_connections", "id=?", new String[]{id}); // маршруты удаляются каскадом, у персонажей подключение обнуляется
        if (count("SELECT COUNT(*) FROM api_connections WHERE group_id=?", grp) == 0) secrets.delete(grp); // ключ стирается вместе с последней моделью группы
        if (id.equals(getSetting("ai.default_connection"))) setSetting("ai.default_connection", "");
        return new JSONObject();
    }

    private void checkNotStopped() {
        String stop = getSetting("budget.stop");
        if (stop != null && !stop.isEmpty()) throw new IllegalArgumentException("Глобальная остановка: " + stop);
    }

    private Ai.Conn needConn(String id) throws Exception {
        Ai.Conn c = gateway.load(id);
        if (c == null) throw new IllegalArgumentException("Подключение не найдено или отключено");
        if (!"none".equals(c.authType) && c.apiKey.isEmpty()) throw new IllegalArgumentException("Ключ API не задан");
        return c;
    }

    private JSONObject testConnection(JSONObject a) throws Exception {
        Ai.Conn c = needConn(a.getString("id"));
        String reqId = a.optString("reqId", UUID.randomUUID().toString());
        Ai.Request r = new Ai.Request();
        r.messages.add(new Ai.Msg("user", "Ответь одним словом: ок"));
        r.maxTokens = 16;
        gateway.submit(reqId, c, "test", null, r, host::emit);
        return new JSONObject().put("reqId", reqId);
    }

    private JSONObject listModelsAsync(JSONObject a) throws Exception {
        checkNotStopped();
        Ai.Conn c = needConn(a.getString("id"));
        String reqId = a.optString("reqId", UUID.randomUUID().toString());
        gateway.submitModels(reqId, c, host::emit);
        return new JSONObject().put("reqId", reqId);
    }

    private JSONObject aiRun(JSONObject a) throws Exception {
        String task = a.optString("task", "dialogue");
        if (!TASKS.contains(task)) throw new IllegalArgumentException("Неизвестная задача: " + task);
        String characterId = a.optString("characterId", "");
        String connId = a.optString("connectionId", "");
        if (connId.isEmpty()) connId = gateway.route(task, characterId);
        if (connId == null) throw new IllegalArgumentException("Для задачи «" + task + "» не выбрано ИИ-подключение (раздел «ИИ и API»)");
        Ai.Conn c = needConn(connId);
        Ai.Request r = new Ai.Request();
        r.system = a.optString("system", "");
        JSONArray ms = a.optJSONArray("messages");
        int total = r.system.length();
        if (ms != null) {
            for (int i = 0; i < ms.length(); i++) {
                JSONObject m = ms.getJSONObject(i);
                String role = "assistant".equals(m.optString("role")) ? "assistant" : "user";
                r.messages.add(new Ai.Msg(role, m.optString("content")));
                total += m.optString("content").length();
            }
        } else {
            String u = a.optString("user", "");
            r.messages.add(new Ai.Msg("user", u));
            total += u.length();
        }
        if (r.messages.isEmpty() || total == 0) throw new IllegalArgumentException("Пустой запрос");
        if (total > 60000) throw new IllegalArgumentException("Запрос слишком большой для одной отправки");
        r.maxTokens = clamp(a.optInt("maxTokens", 512), 1, 4000);
        r.jsonMode = a.optBoolean("json", false);
        if (a.has("temperature")) r.temperature = Math.max(0, Math.min(2, a.optDouble("temperature", 1)));
        String reqId = a.optString("reqId", UUID.randomUUID().toString());
        gateway.submit(reqId, c, task, characterId.isEmpty() ? null : characterId, r, host::emit);
        return new JSONObject().put("reqId", reqId);
    }

    private JSONObject getRouting() throws Exception {
        JSONObject o = new JSONObject();
        String def = getSetting("ai.default_connection");
        o.put("default", def == null ? "" : def);
        JSONObject t = new JSONObject();
        JSONArray r = rows("SELECT task,connection_id FROM task_routing");
        for (int i = 0; i < r.length(); i++) t.put(r.getJSONObject(i).getString("task"), r.getJSONObject(i).getString("connection_id"));
        o.put("tasks", t);
        return o;
    }

    private JSONObject setRouting(JSONObject a) throws Exception {
        String task = a.optString("task"), conn = a.optString("connectionId", "");
        if (!conn.isEmpty() && count("SELECT COUNT(*) FROM api_connections WHERE id=?", conn) == 0) throw new IllegalArgumentException("Подключение не найдено");
        if ("default".equals(task)) { setSetting("ai.default_connection", conn); return new JSONObject(); }
        if (!TASKS.contains(task)) throw new IllegalArgumentException("Неизвестная задача");
        if (conn.isEmpty()) db().delete("task_routing", "task=?", new String[]{task});
        else db().execSQL("INSERT OR REPLACE INTO task_routing(task,connection_id) VALUES(?,?)", new Object[]{task, conn});
        return new JSONObject();
    }

    private JSONObject setCharacterConnection(JSONObject a) throws Exception {
        String cid = a.getString("characterId"), conn = a.optString("connectionId", "");
        if (!conn.isEmpty() && count("SELECT COUNT(*) FROM api_connections WHERE id=?", conn) == 0) throw new IllegalArgumentException("Подключение не найдено");
        db().execSQL("UPDATE characters SET ai_connection_id=? WHERE id=?", new Object[]{conn.isEmpty() ? null : conn, cid});
        return new JSONObject();
    }

    private JSONObject requestStats() throws Exception {
        JSONObject o = new JSONObject();
        o.put("totals", rows("SELECT COUNT(*) AS n, COALESCE(SUM(status='ok'),0) AS ok, COALESCE(SUM(status='error'),0) AS errors, COALESCE(SUM(status='blocked'),0) AS blocked, " +
                "COALESCE(SUM(tokens_in),0) AS tokens_in, COALESCE(SUM(tokens_out),0) AS tokens_out, COALESCE(SUM(cost),0) AS cost, COALESCE(SUM(retries),0) AS retries, " +
                "COALESCE(SUM(est),0) AS estimated, COALESCE(AVG(CASE WHEN status='ok' THEN ms END),0) AS avg_ms FROM request_log").getJSONObject(0));
        o.put("byModel", rows("SELECT model, COUNT(*) AS n, COALESCE(SUM(tokens_in+tokens_out),0) AS tokens, COALESCE(SUM(cost),0) AS cost FROM request_log WHERE status<>'blocked' GROUP BY model ORDER BY n DESC LIMIT 10"));
        o.put("byTask", rows("SELECT task, COUNT(*) AS n, COALESCE(SUM(tokens_in+tokens_out),0) AS tokens FROM request_log WHERE status<>'blocked' GROUP BY task ORDER BY n DESC"));
        o.put("errors", rows("SELECT error_kind, COUNT(*) AS n FROM request_log WHERE error_kind<>'' GROUP BY error_kind ORDER BY n DESC"));
        return o;
    }

    /** Диагностика без личного содержимого: только версии, счётчики и проверка целостности. */
    private JSONObject diagnostics() throws Exception {
        JSONObject o = new JSONObject();
        o.put("schemaVersion", NexusDb.VERSION);
        JSONObject c = new JSONObject();
        for (String t : new String[]{"worlds", "characters", "character_traits", "character_archetypes", "character_goals",
                "character_state", "relationships", "world_rules", "events", "custom_traits", "custom_archetypes"}) {
            c.put(t, count("SELECT COUNT(*) FROM " + t));
        }
        o.put("counts", c);
        String qc = "?";
        try (Cursor cur = db().rawQuery("PRAGMA quick_check", null)) { if (cur.moveToFirst()) qc = cur.getString(0); }
        o.put("integrity", qc);
        long fk = 0;
        try (Cursor cur = db().rawQuery("PRAGMA foreign_key_check", null)) { while (cur.moveToNext()) fk++; }
        o.put("fkViolations", fk);
        return o;
    }

    private JSONObject deleteWorld(String id) throws Exception {
        db().delete("worlds", "id=?", new String[]{id}); // персонажи, связи и события удаляются каскадом
        return new JSONObject();
    }

    // ---------- персонажи ----------

    private JSONObject listCharacters(String worldId) throws Exception {
        if (worldId.isEmpty()) {
            String active = activeWorldId();
            worldId = active == null ? "" : active;
        }
        JSONObject o = new JSONObject();
        if (worldId.isEmpty()) {
            o.put("world", JSONObject.NULL);
            o.put("characters", new JSONArray());
            return o;
        }
        JSONArray w = rows("SELECT id,name FROM worlds WHERE id=?", worldId);
        o.put("world", w.length() == 0 ? JSONObject.NULL : w.getJSONObject(0));
        o.put("characters", rows("SELECT c.id,c.name,c.role,c.age,c.species,c.updated_at,c.is_player, " +
                "(SELECT text FROM character_goals g WHERE g.character_id=c.id AND g.status='active' ORDER BY g.priority, g.created_at LIMIT 1) AS top_goal, " +
                "(SELECT COUNT(*) FROM character_traits t WHERE t.character_id=c.id) AS trait_count, " +
                "(SELECT COUNT(*) FROM character_archetypes r WHERE r.character_id=c.id) AS archetype_count " +
                "FROM characters c WHERE c.world_id=? ORDER BY c.name COLLATE NOCASE", worldId));
        return o;
    }

    private JSONObject createCharacter(JSONObject a) throws Exception {
        String worldId = a.optString("worldId", "");
        String name = str(a, "name", "Имя", 100, true);
        if (count("SELECT COUNT(*) FROM worlds WHERE id=?", worldId) == 0) throw new IllegalArgumentException("Мир не найден");
        String id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        Object[] v = new Object[4 + FIELDS.length];
        v[0] = id; v[1] = worldId; v[2] = now; v[3] = now;
        for (int i = 0; i < FIELDS.length; i++) v[4 + i] = FIELDS[i].equals("name") ? name : "";
        db().execSQL(INSERT_CHAR, v);
        logEvent(worldId, "Добавлен персонаж: " + name);
        return new JSONObject().put("id", id);
    }

    private JSONObject getCharacter(String id) throws Exception {
        JSONArray r = rows("SELECT * FROM characters WHERE id=?", id);
        if (r.length() == 0) throw new IllegalArgumentException("Персонаж не найден");
        JSONObject o = new JSONObject();
        o.put("ch", r.getJSONObject(0));
        o.put("traits", rows("SELECT trait_id AS ref, intensity FROM character_traits WHERE character_id=? ORDER BY intensity DESC", id));
        o.put("archetypes", rows("SELECT archetype_id AS ref, intensity FROM character_archetypes WHERE character_id=? ORDER BY intensity DESC", id));
        o.put("goals", rows("SELECT id,text,priority,status FROM character_goals WHERE character_id=? " +
                "ORDER BY (status='done'), priority, created_at", id));
        o.put("state", rows("SELECT kind,key,value FROM character_state WHERE character_id=?", id));
        o.put("relations", rows("SELECT to_id,param,value FROM relationships WHERE from_id=?", id));
        o.put("incoming", rows("SELECT from_id,param,value FROM relationships WHERE to_id=?", id));
        o.put("others", rows("SELECT id,name FROM characters WHERE world_id=? AND id<>? ORDER BY name COLLATE NOCASE",
                r.getJSONObject(0).getString("world_id"), id));
        return o;
    }

    /** Частичное обновление: меняются только переданные поля из белого списка. */
    private JSONObject updateCharacter(JSONObject a) throws Exception {
        String id = a.getString("id");
        JSONObject f = a.getJSONObject("fields");
        ContentValues cv = new ContentValues();
        Iterator<String> it = f.keys();
        while (it.hasNext()) {
            String k = it.next();
            int i = fieldIndex(k);
            if (i < 0) throw new IllegalArgumentException("Неизвестное поле: " + k);
            cv.put(k, str(f, k, LABELS[i], MAXLEN[i], "name".equals(k)));
        }
        if (cv.size() == 0) return new JSONObject();
        cv.put("updated_at", System.currentTimeMillis());
        if (db().update("characters", cv, "id=?", new String[]{id}) == 0) throw new IllegalArgumentException("Персонаж не найден");
        return new JSONObject();
    }

    private JSONObject deleteCharacter(String id) throws Exception {
        JSONArray r = rows("SELECT world_id,name FROM characters WHERE id=?", id);
        if (r.length() > 0) {
            db().delete("characters", "id=?", new String[]{id}); // связи и цели — каскадом
            logEvent(r.getJSONObject(0).getString("world_id"), "Удалён персонаж: " + r.getJSONObject(0).getString("name"));
        }
        return new JSONObject();
    }

    private JSONObject setLink(JSONObject a) throws Exception {
        String[] t = linkTable(a.optString("kind"));
        String cid = a.getString("characterId");
        String ref = str(a, "refId", "Идентификатор", 100, true);
        int intensity = clamp(a.optInt("intensity", 50), 0, 100);
        if (count("SELECT COUNT(*) FROM characters WHERE id=?", cid) == 0) throw new IllegalArgumentException("Персонаж не найден");
        db().execSQL("INSERT OR REPLACE INTO " + t[0] + "(character_id," + t[1] + ",intensity) VALUES(?,?,?)",
                new Object[]{cid, ref, intensity});
        return new JSONObject();
    }

    private JSONObject removeLink(JSONObject a) throws Exception {
        String[] t = linkTable(a.optString("kind"));
        db().delete(t[0], "character_id=? AND " + t[1] + "=?", new String[]{a.getString("characterId"), a.getString("refId")});
        return new JSONObject();
    }

    private JSONObject addGoal(JSONObject a) throws Exception {
        String cid = a.getString("characterId");
        String text = str(a, "text", "Цель", 500, true);
        int pr = clamp(a.optInt("priority", 2), 1, 3);
        if (count("SELECT COUNT(*) FROM characters WHERE id=?", cid) == 0) throw new IllegalArgumentException("Персонаж не найден");
        String id = UUID.randomUUID().toString();
        db().execSQL("INSERT INTO character_goals(id,character_id,text,priority,status,created_at) VALUES(?,?,?,?,?,?)",
                new Object[]{id, cid, text, pr, "active", System.currentTimeMillis()});
        return new JSONObject().put("id", id);
    }

    private JSONObject updateGoal(JSONObject a) throws Exception {
        ContentValues cv = new ContentValues();
        if (a.has("text")) cv.put("text", str(a, "text", "Цель", 500, true));
        if (a.has("priority")) cv.put("priority", clamp(a.optInt("priority", 2), 1, 3));
        if (a.has("status")) {
            String s = a.optString("status");
            if (!"active".equals(s) && !"done".equals(s)) throw new IllegalArgumentException("Неверный статус цели");
            cv.put("status", s);
        }
        if (cv.size() > 0 && db().update("character_goals", cv, "id=?", new String[]{a.getString("id")}) == 0)
            throw new IllegalArgumentException("Цель не найдена");
        return new JSONObject();
    }

    // ---------- состояние, отношения, правила ----------

    private static boolean validState(String kind, String key) {
        return ("need".equals(kind) && NEED_KEYS.contains(key)) || ("emotion".equals(kind) && EMOTION_KEYS.contains(key));
    }

    private JSONObject setState(JSONObject a) throws Exception {
        String kind = a.optString("kind"), key = a.optString("key");
        if (!validState(kind, key)) throw new IllegalArgumentException("Неизвестный параметр состояния");
        String cid = a.getString("characterId");
        if (count("SELECT COUNT(*) FROM characters WHERE id=?", cid) == 0) throw new IllegalArgumentException("Персонаж не найден");
        db().execSQL("INSERT OR REPLACE INTO character_state(character_id,kind,key,value) VALUES(?,?,?,?)",
                new Object[]{cid, kind, key, clamp(a.optInt("value", 50), 0, 100)});
        return new JSONObject();
    }

    private JSONObject removeState(JSONObject a) throws Exception {
        db().delete("character_state", "character_id=? AND kind=? AND key=?",
                new String[]{a.getString("characterId"), a.optString("kind"), a.optString("key")});
        return new JSONObject();
    }

    private JSONObject setRelation(JSONObject a) throws Exception {
        String from = a.getString("fromId"), to = a.getString("toId"), param = a.optString("param");
        if (!REL_KEYS.contains(param)) throw new IllegalArgumentException("Неизвестный параметр отношений");
        if (from.equals(to)) throw new IllegalArgumentException("Нельзя задать отношение к самому себе");
        if (count("SELECT COUNT(*) FROM characters a JOIN characters b ON a.world_id=b.world_id WHERE a.id=? AND b.id=?", from, to) == 0)
            throw new IllegalArgumentException("Персонажи должны быть в одном мире");
        db().execSQL("INSERT OR REPLACE INTO relationships(from_id,to_id,param,value) VALUES(?,?,?,?)",
                new Object[]{from, to, param, clamp(a.optInt("value", 50), 0, 100)});
        return new JSONObject();
    }

    private JSONObject removeRelation(JSONObject a) throws Exception {
        db().delete("relationships", "from_id=? AND to_id=? AND param=?",
                new String[]{a.getString("fromId"), a.getString("toId"), a.optString("param")});
        return new JSONObject();
    }

    private JSONObject addRule(JSONObject a) throws Exception {
        String wid = a.getString("worldId"), cat = a.optString("category");
        if (!RULE_CATS.contains(cat)) throw new IllegalArgumentException("Неизвестная категория правила");
        String text = str(a, "text", "Правило", 500, true);
        if (count("SELECT COUNT(*) FROM worlds WHERE id=?", wid) == 0) throw new IllegalArgumentException("Мир не найден");
        String id = UUID.randomUUID().toString();
        db().execSQL("INSERT INTO world_rules(id,world_id,category,text,created_at) VALUES(?,?,?,?,?)",
                new Object[]{id, wid, cat, text, System.currentTimeMillis()});
        return new JSONObject().put("id", id);
    }

    // ---------- пользовательский каталог ----------

    private JSONObject listCustom() throws Exception {
        JSONObject o = new JSONObject();
        o.put("traits", rows("SELECT id,name,category,description FROM custom_traits ORDER BY name COLLATE NOCASE"));
        o.put("archetypes", rows("SELECT id,name,description FROM custom_archetypes ORDER BY name COLLATE NOCASE"));
        return o;
    }

    private JSONObject addCustom(JSONObject a) throws Exception {
        String kind = a.optString("kind");
        String name = str(a, "name", "Название", 60, true);
        String desc = str(a, "description", "Описание", 500, false);
        String id = "c." + UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        if ("trait".equals(kind)) {
            db().execSQL("INSERT INTO custom_traits(id,name,category,description,created_at) VALUES(?,?,?,?,?)",
                    new Object[]{id, name, str(a, "category", "Категория", 60, false), desc, now});
        } else if ("archetype".equals(kind)) {
            db().execSQL("INSERT INTO custom_archetypes(id,name,description,created_at) VALUES(?,?,?,?)",
                    new Object[]{id, name, desc, now});
        } else {
            throw new IllegalArgumentException("Неизвестный тип");
        }
        return new JSONObject().put("id", id);
    }

    private JSONObject deleteCustom(JSONObject a) throws Exception {
        String kind = a.optString("kind");
        String id = a.getString("id");
        String[] t = linkTable(kind);
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            db.delete(t[0], t[1] + "=?", new String[]{id});
            db.delete("trait".equals(kind) ? "custom_traits" : "custom_archetypes", "id=?", new String[]{id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return new JSONObject();
    }

    // ---------- экспорт / импорт (вызываются из MainActivity) ----------

    String exportJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("format", "nexus-export");
        o.put("version", 5);
        o.put("exportedAt", System.currentTimeMillis());
        o.put("worlds", rows("SELECT * FROM worlds"));
        o.put("characters", rows("SELECT * FROM characters"));
        o.put("character_traits", rows("SELECT * FROM character_traits"));
        o.put("character_archetypes", rows("SELECT * FROM character_archetypes"));
        o.put("character_goals", rows("SELECT * FROM character_goals"));
        o.put("custom_traits", rows("SELECT * FROM custom_traits"));
        o.put("custom_archetypes", rows("SELECT * FROM custom_archetypes"));
        o.put("character_state", rows("SELECT * FROM character_state"));
        o.put("relationships", rows("SELECT * FROM relationships"));
        o.put("world_rules", rows("SELECT * FROM world_rules"));
        o.put("events", rows("SELECT * FROM events WHERE kind<>'system'"));
        o.put("event_participants", rows("SELECT * FROM event_participants"));
        o.put("knowledge", rows("SELECT * FROM knowledge"));
        o.put("memory_summaries", rows("SELECT * FROM memory_summaries"));
        o.put("locations", rows("SELECT * FROM locations"));
        o.put("character_schedule", rows("SELECT * FROM character_schedule"));
        return o.toString(); // API-подключения и ключи в экспорт не попадают
    }

    /** Импорт всегда создаёт копии с новыми ID — существующие данные не затрагиваются. Всё или ничего. Принимает версии 1–5. */
    JSONObject importJson(String text) throws Exception {
        JSONObject o = new JSONObject(text);
        if (!"nexus-export".equals(o.optString("format"))) throw new IllegalArgumentException("Это не файл экспорта NEXUS");
        int ver = o.optInt("version", 0);
        if (ver < 1 || ver > 5) throw new IllegalArgumentException("Неподдерживаемая версия формата: " + o.opt("version"));
        JSONArray ws = o.getJSONArray("worlds");
        JSONArray cs = arr(o, "characters");
        Map<String, String> worldMap = new HashMap<>();
        Map<String, String> charMap = new HashMap<>();
        Map<String, String> customMap = new HashMap<>();
        int w = 0, c = 0, skipped = 0, links = 0, goals = 0, rules = 0, evCount = 0, kCount = 0;
        long now = System.currentTimeMillis();
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            for (int i = 0; i < ws.length(); i++) {
                JSONObject x = ws.getJSONObject(i);
                String name = str(x, "name", "Название мира", 100, true);
                String nid = UUID.randomUUID().toString();
                db.execSQL("INSERT INTO worlds(id,name,description,kind,created_at,updated_at) VALUES(?,?,?,?,?,?)",
                        new Object[]{nid, name, str(x, "description", "Описание", 2000, false), str(x, "kind", "Тип", 40, false), now, now});
                worldMap.put(x.getString("id"), nid);
                logEvent(nid, "Мир импортирован");
                w++;
            }
            JSONArray ctr = arr(o, "custom_traits");
            for (int i = 0; i < ctr.length(); i++) {
                JSONObject x = ctr.getJSONObject(i);
                String nid = "c." + UUID.randomUUID().toString();
                db.execSQL("INSERT INTO custom_traits(id,name,category,description,created_at) VALUES(?,?,?,?,?)",
                        new Object[]{nid, str(x, "name", "Название черты", 60, true), str(x, "category", "Категория", 60, false),
                                str(x, "description", "Описание", 500, false), now});
                customMap.put(x.getString("id"), nid);
            }
            JSONArray car = arr(o, "custom_archetypes");
            for (int i = 0; i < car.length(); i++) {
                JSONObject x = car.getJSONObject(i);
                String nid = "c." + UUID.randomUUID().toString();
                db.execSQL("INSERT INTO custom_archetypes(id,name,description,created_at) VALUES(?,?,?,?)",
                        new Object[]{nid, str(x, "name", "Название архетипа", 60, true), str(x, "description", "Описание", 500, false), now});
                customMap.put(x.getString("id"), nid);
            }
            for (int i = 0; i < cs.length(); i++) {
                JSONObject x = cs.getJSONObject(i);
                String nw = worldMap.get(x.optString("world_id"));
                if (nw == null) { skipped++; continue; }
                String nid = UUID.randomUUID().toString();
                Object[] v = new Object[4 + FIELDS.length];
                v[0] = nid; v[1] = nw; v[2] = now; v[3] = now;
                for (int k = 0; k < FIELDS.length; k++) v[4 + k] = str(x, FIELDS[k], LABELS[k], MAXLEN[k], "name".equals(FIELDS[k]));
                db.execSQL(INSERT_CHAR, v);
                charMap.put(x.getString("id"), nid);
                if (x.optInt("is_player", 0) == 1) db.execSQL("UPDATE characters SET is_player=1 WHERE id=?", new Object[]{nid});
                c++;
                if (ver == 1) { // в версии 1 цель хранилась прямо в персонаже
                    String g = str(x, "goal", "Цель", 500, false);
                    if (!g.isEmpty()) {
                        db.execSQL("INSERT INTO character_goals(id,character_id,text,priority,status,created_at) VALUES(?,?,?,?,?,?)",
                                new Object[]{UUID.randomUUID().toString(), nid, g, 2, "active", now});
                        goals++;
                    }
                }
            }
            String[][] linkSets = {{"character_traits", "character_traits", "trait_id"}, {"character_archetypes", "character_archetypes", "archetype_id"}};
            for (String[] ls : linkSets) {
                JSONArray la = arr(o, ls[0]);
                for (int i = 0; i < la.length(); i++) {
                    JSONObject x = la.getJSONObject(i);
                    String nc = charMap.get(x.optString("character_id"));
                    if (nc == null) continue;
                    String ref = str(x, ls[2], "Идентификатор", 100, true);
                    if (customMap.containsKey(ref)) ref = customMap.get(ref);
                    db.execSQL("INSERT OR REPLACE INTO " + ls[1] + "(character_id," + ls[2] + ",intensity) VALUES(?,?,?)",
                            new Object[]{nc, ref, clamp(x.optInt("intensity", 50), 0, 100)});
                    links++;
                }
            }
            JSONArray cg = arr(o, "character_goals");
            for (int i = 0; i < cg.length(); i++) {
                JSONObject x = cg.getJSONObject(i);
                String nc = charMap.get(x.optString("character_id"));
                if (nc == null) continue;
                String st = "done".equals(x.optString("status")) ? "done" : "active";
                db.execSQL("INSERT INTO character_goals(id,character_id,text,priority,status,created_at) VALUES(?,?,?,?,?,?)",
                        new Object[]{UUID.randomUUID().toString(), nc, str(x, "text", "Цель", 500, true), clamp(x.optInt("priority", 2), 1, 3), st, now});
                goals++;
            }
            JSONArray wr = arr(o, "world_rules");
            for (int i = 0; i < wr.length(); i++) {
                JSONObject x = wr.getJSONObject(i);
                String nw = worldMap.get(x.optString("world_id"));
                if (nw == null) continue;
                String cat = RULE_CATS.contains(x.optString("category")) ? x.optString("category") : "soft";
                db.execSQL("INSERT INTO world_rules(id,world_id,category,text,created_at) VALUES(?,?,?,?,?)",
                        new Object[]{UUID.randomUUID().toString(), nw, cat, str(x, "text", "Правило", 500, true), now});
                rules++;
            }
            JSONArray cst = arr(o, "character_state");
            for (int i = 0; i < cst.length(); i++) {
                JSONObject x = cst.getJSONObject(i);
                String nc = charMap.get(x.optString("character_id"));
                if (nc == null || !validState(x.optString("kind"), x.optString("key"))) continue;
                db.execSQL("INSERT OR REPLACE INTO character_state(character_id,kind,key,value) VALUES(?,?,?,?)",
                        new Object[]{nc, x.optString("kind"), x.optString("key"), clamp(x.optInt("value", 50), 0, 100)});
                links++;
            }
            JSONArray rel = arr(o, "relationships");
            for (int i = 0; i < rel.length(); i++) {
                JSONObject x = rel.getJSONObject(i);
                String f = charMap.get(x.optString("from_id")), t = charMap.get(x.optString("to_id"));
                if (f == null || t == null || f.equals(t) || !REL_KEYS.contains(x.optString("param"))) continue;
                db.execSQL("INSERT OR REPLACE INTO relationships(from_id,to_id,param,value) VALUES(?,?,?,?)",
                        new Object[]{f, t, x.optString("param"), clamp(x.optInt("value", 50), 0, 100)});
                links++;
            }
            // --- локации и расписания (версия 5) ---
            Map<String, String> locMap = new HashMap<>();
            JSONArray lcs = arr(o, "locations");
            for (int i = 0; i < lcs.length(); i++) {
                JSONObject x = lcs.getJSONObject(i);
                String nw = worldMap.get(x.optString("world_id"));
                if (nw == null) continue;
                String nid = UUID.randomUUID().toString();
                db.execSQL("INSERT INTO locations(id,world_id,name,description,created_at) VALUES(?,?,?,?,?)",
                        new Object[]{nid, nw, str(x, "name", "Локация", 60, true), str(x, "description", "Описание", 500, false), now});
                locMap.put(x.getString("id"), nid);
            }
            JSONArray scs = arr(o, "character_schedule");
            for (int i = 0; i < scs.length(); i++) {
                JSONObject x = scs.getJSONObject(i);
                String nc = charMap.get(x.optString("character_id"));
                int s0 = x.optInt("start_min", -1), e0 = x.optInt("end_min", -1);
                if (nc == null || s0 < 0 || s0 > 1439 || e0 < 0 || e0 > 1440 || s0 == e0 || !Sim.KIND_SET.contains(x.optString("kind"))) continue;
                String nl = x.isNull("location_id") ? null : locMap.get(x.optString("location_id"));
                db.execSQL("INSERT INTO character_schedule(id,character_id,start_min,end_min,kind,activity,location_id) VALUES(?,?,?,?,?,?,?)",
                        new Object[]{UUID.randomUUID().toString(), nc, s0, e0, x.getString("kind"), str(x, "activity", "Занятие", 80, true), nl});
            }
            // --- журнал событий, знания и сводки (версия 4) ---
            Map<String, String> evMap = new HashMap<>(), kMap = new HashMap<>();
            JSONArray evs = arr(o, "events");
            for (int i = 0; i < evs.length(); i++) {
                JSONObject x = evs.getJSONObject(i);
                String nw = worldMap.get(x.optString("world_id"));
                String kind = x.optString("kind");
                if (nw == null || !("world".equals(kind) || "conversation".equals(kind) || "thought".equals(kind))) continue;
                String nid = UUID.randomUUID().toString();
                db.execSQL("INSERT INTO events(id,world_id,kind,text,created_at,world_time,location,importance,tag,rules_status) VALUES(?,?,?,?,?,?,?,?,?,?)",
                        new Object[]{nid, nw, kind, str(x, "text", "Событие", 1000, true), x.optLong("created_at", now), str(x, "world_time", "Время", 60, false),
                                str(x, "location", "Место", 100, false), clamp(x.optInt("importance", 2), 1, 4), str(x, "tag", "Тег", 60, false), "ok"});
                evMap.put(x.getString("id"), nid);
                evCount++;
            }
            JSONArray eps = arr(o, "event_participants");
            for (int i = 0; i < eps.length(); i++) {
                JSONObject x = eps.getJSONObject(i);
                String ne = evMap.get(x.optString("event_id")), nc = charMap.get(x.optString("character_id"));
                String role = "witness".equals(x.optString("role")) ? "witness" : "participant";
                if (ne == null || nc == null) continue;
                db.execSQL("INSERT OR IGNORE INTO event_participants(event_id,character_id,role) VALUES(?,?,?)", new Object[]{ne, nc, role});
            }
            java.util.Set<String> srcTypes = set("witnessed", "participated", "told", "document", "external", "rumor", "assumption", "inference");
            java.util.Set<String> statuses = set("confirmed", "assumption", "rumor", "refuted");
            Map<String, String> pendingSummary = new HashMap<>();
            JSONArray ks = arr(o, "knowledge");
            for (int i = 0; i < ks.length(); i++) {
                JSONObject x = ks.getJSONObject(i);
                String nc = charMap.get(x.optString("character_id"));
                if (nc == null || !srcTypes.contains(x.optString("source_type")) || !statuses.contains(x.optString("status"))) continue;
                String ne = x.isNull("event_id") ? null : evMap.get(x.optString("event_id"));
                String nsrc = x.isNull("source_character_id") ? null : charMap.get(x.optString("source_character_id"));
                String nid = UUID.randomUUID().toString();
                db.execSQL("INSERT INTO knowledge(id,character_id,event_id,content,source_type,source_character_id,confidence,status,is_private,pinned,locked,note,acquired_at) " +
                                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        new Object[]{nid, nc, ne, str(x, "content", "Знание", 1000, true), x.getString("source_type"), nsrc, clamp(x.optInt("confidence", 100), 0, 100),
                                x.getString("status"), x.optInt("is_private", 0) == 1 ? 1 : 0, x.optInt("pinned", 0) == 1 ? 1 : 0, x.optInt("locked", 0) == 1 ? 1 : 0,
                                str(x, "note", "Заметка", 300, false), x.optLong("acquired_at", now)});
                kMap.put(x.getString("id"), nid);
                if (!x.isNull("summary_id")) pendingSummary.put(nid, x.optString("summary_id"));
                kCount++;
            }
            Map<String, String> sMap = new HashMap<>();
            JSONArray sm = arr(o, "memory_summaries");
            for (int i = 0; i < sm.length(); i++) {
                JSONObject x = sm.getJSONObject(i);
                String nc = charMap.get(x.optString("character_id"));
                String kind = x.optString("kind");
                if (nc == null || !("period".equals(kind) || "habit".equals(kind) || "state".equals(kind))) continue;
                JSONArray src = new JSONArray();
                JSONArray old = new JSONArray(x.optString("source_ids", "[]"));
                for (int j = 0; j < old.length(); j++) { String m = kMap.get(old.optString(j)); if (m != null) src.put(m); }
                String nid = UUID.randomUUID().toString();
                db.execSQL("INSERT INTO memory_summaries(id,character_id,kind,content,source_ids,version,pinned,created_at,updated_at) VALUES(?,?,?,?,?,1,?,?,?)",
                        new Object[]{nid, nc, kind, str(x, "content", "Сводка", 1000, true), src.toString(), x.optInt("pinned", 0) == 1 ? 1 : 0, now, now});
                db.execSQL("INSERT INTO memory_versions(id,summary_id,version,content,created_at) VALUES(?,?,?,?,?)",
                        new Object[]{UUID.randomUUID().toString(), nid, 1, str(x, "content", "Сводка", 1000, true), now});
                sMap.put(x.getString("id"), nid);
            }
            for (Map.Entry<String, String> e : pendingSummary.entrySet()) {
                String ns = sMap.get(e.getValue());
                if (ns != null) db.execSQL("UPDATE knowledge SET summary_id=? WHERE id=?", new Object[]{ns, e.getKey()});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return new JSONObject().put("worlds", w).put("characters", c).put("skipped", skipped).put("links", links).put("goals", goals).put("rules", rules).put("events", evCount).put("knowledge", kCount);
    }
}
