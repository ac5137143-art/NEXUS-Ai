package com.nexus.livingworlds;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONObject;

import java.util.TimeZone;

/**
 * Единый бюджет для всех сетевых вызовов ИИ. Проверка и резервирование выполняются ДО отправки запроса.
 * Достигнутый лимит включает глобальную остановку: новые запросы блокируются, пока пользователь не нажмёт «Продолжить».
 */
public final class BudgetManager {
    public static final class BudgetException extends Exception {
        public final boolean retryLater;
        BudgetException(String m, boolean retryLater) { super(m); this.retryLater = retryLater; }
    }

    public static final class Reservation {
        final long tokens;
        final double cost;
        Reservation(long t, double c) { tokens = t; cost = c; }
    }

    static final String[] KEYS = {"max_requests_day", "max_tokens_day", "max_cost_day", "min_interval_ms", "max_parallel", "max_request_tokens"};

    private final NexusDb helper;
    private long reservedTokens = 0;
    private double reservedCost = 0;
    private int inflight = 0;
    private long lastSlot = 0;

    public BudgetManager(NexusDb helper) { this.helper = helper; }

    private SQLiteDatabase db() { return helper.getWritableDatabase(); }

    private double num(String key, double def) {
        try { return Double.parseDouble(Q.getSetting(db(), "budget." + key, String.valueOf(def))); } catch (Exception e) { return def; }
    }

    static long dayStart(long now) {
        return now - ((now + TimeZone.getDefault().getOffset(now)) % 86400000L + 86400000L) % 86400000L;
    }

    private double[] usageToday(long now) {
        try (Cursor c = db().rawQuery("SELECT COUNT(*), COALESCE(SUM(tokens_in+tokens_out),0), COALESCE(SUM(cost),0) " +
                "FROM request_log WHERE ts>=? AND status<>'blocked'", new String[]{String.valueOf(dayStart(now))})) {
            c.moveToFirst();
            return new double[]{c.getLong(0), c.getLong(1), c.getDouble(2)};
        }
    }

    /** Возвращает задержку (мс), которую нужно выдержать до отправки, чтобы соблюсти минимальный интервал между запросами. */
    public synchronized long slotDelay(long now) {
        long interval = (long) num("min_interval_ms", 0);
        if (interval <= 0) return 0;
        long slot = Math.max(now, lastSlot + interval);
        lastSlot = slot;
        return slot - now;
    }

    public synchronized Reservation reserve(long estTokens, double estCost, long now) throws BudgetException {
        String stop = Q.getSetting(db(), "budget.stop", "");
        if (!stop.isEmpty()) throw new BudgetException(stop, false);
        double maxReq = num("max_requests_day", 0), maxTok = num("max_tokens_day", 0), maxCost = num("max_cost_day", 0);
        double perReq = num("max_request_tokens", 0);
        int maxPar = (int) Math.max(1, Math.min(6, num("max_parallel", 2)));
        if (perReq > 0 && estTokens > perReq) {
            throw new BudgetException("Запрос слишком большой: оценка " + estTokens + " токенов при лимите " + (long) perReq, false);
        }
        if (inflight >= maxPar) throw new BudgetException("Слишком много параллельных запросов", true);
        double[] u = usageToday(now);
        if (maxReq > 0 && u[0] + inflight >= maxReq) trip("Достигнут дневной лимит запросов (" + (long) maxReq + ")");
        if (maxTok > 0 && u[1] + reservedTokens + estTokens > maxTok) trip("Достигнут дневной лимит токенов (" + (long) maxTok + ")");
        if (maxCost > 0 && u[2] + reservedCost + estCost > maxCost) trip("Достигнут денежный бюджет (" + maxCost + ")");
        inflight++;
        reservedTokens += estTokens;
        reservedCost += estCost;
        return new Reservation(estTokens, estCost);
    }

    private void trip(String reason) throws BudgetException {
        Q.setSetting(db(), "budget.stop", reason);
        throw new BudgetException(reason, false);
    }

    public synchronized void release(Reservation r) {
        if (r == null) return;
        inflight = Math.max(0, inflight - 1);
        reservedTokens = Math.max(0, reservedTokens - r.tokens);
        reservedCost = Math.max(0, reservedCost - r.cost);
    }

    public synchronized void resume() { Q.setSetting(db(), "budget.stop", ""); }

    public synchronized JSONObject status(long now) throws Exception {
        double[] u = usageToday(now);
        JSONObject o = new JSONObject();
        o.put("requestsToday", (long) u[0]).put("tokensToday", (long) u[1]).put("costToday", u[2]);
        o.put("stopped", Q.getSetting(db(), "budget.stop", ""));
        o.put("inflight", inflight);
        JSONObject lim = new JSONObject();
        for (String k : KEYS) lim.put(k, num(k, k.equals("max_parallel") ? 2 : 0));
        o.put("limits", lim);
        return o;
    }

    public void setLimits(JSONObject a) throws Exception {
        for (String k : KEYS) {
            if (!a.has(k)) continue;
            double v = a.optDouble(k, -1);
            if (v < 0 || Double.isNaN(v) || Double.isInfinite(v)) throw new IllegalArgumentException("Недопустимое значение лимита: " + k);
            Q.setSetting(db(), "budget." + k, String.valueOf(v));
        }
    }

    static double estimateCost(Ai.Conn c, long tokensIn, long tokensOut) {
        return (tokensIn * c.priceIn + tokensOut * c.priceOut) / 1_000_000.0;
    }
}
