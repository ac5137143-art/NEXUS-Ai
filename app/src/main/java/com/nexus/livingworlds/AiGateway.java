package com.nexus.livingworlds;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Единственная точка выхода в сеть для ИИ: маршрутизация, бюджет, повторы, журнал. */
public final class AiGateway {
    public interface Sink { void emit(String json); }

    private final NexusDb helper;
    private final SecretStore secrets;
    private final BudgetManager budget;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "nexus-ai"); t.setDaemon(true); return t; });
    /** Для тестов: отключает реальные паузы между повторами. */
    boolean fastRetries = false;

    public AiGateway(NexusDb helper, SecretStore secrets, BudgetManager budget) {
        this.helper = helper;
        this.secrets = secrets;
        this.budget = budget;
    }

    private SQLiteDatabase db() { return helper.getWritableDatabase(); }

    // ---------- подключения и маршрутизация ----------

    Ai.Conn load(String id) throws Exception {
        try (Cursor c = db().rawQuery("SELECT id,name,provider,format,base_url,auth_type,auth_header,extra_headers,model,timeout_ms,price_in,price_out,enabled,group_id " +
                "FROM api_connections WHERE id=?", new String[]{id})) {
            if (!c.moveToFirst()) return null;
            Ai.Conn x = new Ai.Conn();
            x.id = c.getString(0); x.name = c.getString(1); x.provider = c.getString(2); x.format = c.getString(3);
            x.baseUrl = c.getString(4); x.authType = c.getString(5); x.authHeader = c.getString(6);
            try { x.extraHeaders = new JSONObject(c.getString(7)); } catch (Exception e) { x.extraHeaders = new JSONObject(); }
            x.model = c.getString(8); x.timeoutMs = (int) c.getLong(9); x.priceIn = c.getDouble(10); x.priceOut = c.getDouble(11);
            if (c.getLong(12) == 0) return null;
            String grp = c.getString(13);
            String k = "none".equals(x.authType) ? "" : secrets.get(grp == null || grp.isEmpty() ? id : grp);
            x.apiKey = k == null ? "" : k;
            return x;
        }
    }

    /** ModelRouter: персонаж -> задача -> общее подключение по умолчанию. Автоматического переключения между провайдерами нет. */
    String route(String task, String characterId) {
        SQLiteDatabase db = db();
        if (characterId != null && !characterId.isEmpty() && ("dialogue".equals(task) || "decision".equals(task))) {
            try (Cursor c = db.rawQuery("SELECT a.id FROM characters ch JOIN api_connections a ON a.id=ch.ai_connection_id " +
                    "WHERE ch.id=? AND a.enabled=1", new String[]{characterId})) {
                if (c.moveToFirst()) return c.getString(0);
            }
        }
        try (Cursor c = db.rawQuery("SELECT a.id FROM task_routing t JOIN api_connections a ON a.id=t.connection_id WHERE t.task=? AND a.enabled=1", new String[]{task})) {
            if (c.moveToFirst()) return c.getString(0);
        }
        String def = Q.getSetting(db, "ai.default_connection", "");
        if (!def.isEmpty() && Q.count(db, "SELECT COUNT(*) FROM api_connections WHERE id=? AND enabled=1", def) > 0) return def;
        return null;
    }

    // ---------- выполнение ----------

    private static boolean retryable(String kind) {
        return Ai.RATE_LIMIT.equals(kind) || Ai.SERVER.equals(kind) || Ai.TIMEOUT.equals(kind);
    }

    /** Синхронный запрос через бюджет и журнал. Вызывать только из фонового потока. */
    public Ai.Result run(Ai.Conn c, String task, String characterId, Ai.Request req) {
        long estIn = 1;
        estIn += req.system.length() / 3;
        for (Ai.Msg m : req.messages) estIn += m.content.length() / 3;
        long est = estIn + req.maxTokens;
        double estCost = BudgetManager.estimateCost(c, estIn, req.maxTokens);
        try { Thread.sleep(budget.slotDelay(System.currentTimeMillis())); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        BudgetManager.Reservation res = null;
        long waitUntil = System.currentTimeMillis() + 60000;
        while (res == null) {
            try {
                res = budget.reserve(est, estCost, System.currentTimeMillis());
            } catch (BudgetManager.BudgetException e) {
                if (e.retryLater && System.currentTimeMillis() < waitUntil) {
                    try { Thread.sleep(100); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    continue;
                }
                Ai.Result r = Ai.Result.fail(Ai.BUDGET, e.getMessage());
                log(c, task, characterId, "blocked", r, 0, 0, false, 0);
                return r;
            }
        }
        Ai.Result r = null;
        int retries = 0;
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                r = Ai.call(c, req);
                if (r.ok || attempt == 1 || !retryable(r.errorKind)) break;
                retries++;
                if (!fastRetries) {
                    try { Thread.sleep(Math.min(Math.max(r.retryAfterMs, 1000), 8000)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                }
            }
        } finally {
            budget.release(res);
        }
        r.retries = retries;
        boolean known = r.tokensIn >= 0 && r.tokensOut >= 0;
        long tin = known ? r.tokensIn : estIn, tout = known ? r.tokensOut : (r.ok ? Math.max(1, r.text.length() / 3) : 0);
        log(c, task, characterId, r.ok ? "ok" : "error", r, tin, tout, !known, retries);
        return r;
    }

    private void log(Ai.Conn c, String task, String characterId, String status, Ai.Result r, long tin, long tout, boolean est, int retries) {
        try {
            db().execSQL("INSERT INTO request_log(id,ts,connection_id,model,task,character_id,status,error_kind,http_code,ms,tokens_in,tokens_out,est,cost,retries) " +
                            "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    new Object[]{Q.id(), System.currentTimeMillis(), c.id, c.model, task, characterId, status, r.errorKind, r.http, r.ms, tin, tout,
                            est ? 1 : 0, BudgetManager.estimateCost(c, tin, tout), retries});
            if (!"blocked".equals(status)) {
                ContentValues cv = new ContentValues();
                cv.put("last_status", r.ok ? "ok" : r.errorKind);
                cv.put("last_error", r.ok ? "" : r.errorMessage);
                db().update("api_connections", cv, "id=?", new String[]{c.id});
            }
        } catch (Exception ignored) { /* журнал не должен ломать работу */ }
    }

    // ---------- асинхронный интерфейс для WebView ----------

    public void submit(String reqId, Ai.Conn c, String task, String characterId, Ai.Request req, Sink sink) {
        pool.execute(() -> {
            Ai.Result r = run(c, task, characterId, req);
            emitResult(sink, "ai", reqId, r);
        });
    }

    /** Асинхронный запрос с обратным вызовом (для симуляции). Проходит через тот же бюджет и журнал. */
    public void submitCallback(Ai.Conn c, String task, String characterId, Ai.Request req, java.util.function.Consumer<Ai.Result> cb) {
        pool.execute(() -> cb.accept(run(c, task, characterId, req)));
    }

    public void submitModels(String reqId, Ai.Conn c, Sink sink) {
        pool.execute(() -> emitResult(sink, "models", reqId, Ai.listModels(c)));
    }

    private static void emitResult(Sink sink, String type, String reqId, Ai.Result r) {
        try {
            JSONObject o = new JSONObject().put("type", type).put("id", reqId).put("ok", r.ok).put("text", r.text)
                    .put("kind", r.errorKind).put("error", r.errorMessage).put("tokensIn", r.tokensIn).put("tokensOut", r.tokensOut)
                    .put("ms", r.ms).put("truncated", r.truncated);
            sink.emit(o.toString());
        } catch (Exception ignored) { }
    }
}
