package com.nexus.livingworlds;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Адаптеры провайдеров: общий внутренний запрос -> формат конкретного API. Без внешних библиотек. */
public final class Ai {
    private Ai() { }

    public static final String NO_NETWORK = "NO_NETWORK", AUTH = "AUTH", NO_ACCESS = "NO_ACCESS", RATE_LIMIT = "RATE_LIMIT",
            TIMEOUT = "TIMEOUT", SERVER = "SERVER", FORMAT = "FORMAT", BAD_RESPONSE = "BAD_RESPONSE",
            BUDGET = "BUDGET", NO_CONNECTION = "NO_CONNECTION", NO_KEY = "NO_KEY";
    public static final String F_OPENAI = "openai_chat", F_ANTHROPIC = "anthropic", F_GEMINI = "gemini";

    public static final class Conn {
        public String id = "", name = "", provider = "custom", format = F_OPENAI, baseUrl = "", authType = "bearer", authHeader = "", model = "";
        public JSONObject extraHeaders = new JSONObject();
        public int timeoutMs = 60000;
        public double priceIn, priceOut;
        public String apiKey = "";
    }

    public static final class Msg {
        public final String role, content;
        public Msg(String role, String content) { this.role = role; this.content = content; }
    }

    public static final class Request {
        public String system = "";
        public List<Msg> messages = new ArrayList<>();
        public int maxTokens = 512;
        public Double temperature;
        public String model;
        public boolean jsonMode; // просить провайдера вернуть JSON (где поддерживается)
    }

    public static final class Result {
        public boolean ok;
        public String text = "";
        public int tokensIn = -1, tokensOut = -1, http, retries;
        public String errorKind = "", errorMessage = "";
        public long ms, retryAfterMs;
        public boolean truncated;

        static Result fail(String kind, String msg) {
            Result r = new Result();
            r.errorKind = kind;
            r.errorMessage = msg;
            return r;
        }
    }

    private static final class Resp {
        int code;
        String body = "", retryAfter;
    }

    // ---------- публичные операции ----------

    public static Result call(Conn c, Request req) {
        long t0 = System.currentTimeMillis();
        Result r;
        try {
            String model = (req.model != null && !req.model.isEmpty()) ? req.model : c.model;
            if (model.isEmpty()) return Result.fail(FORMAT, "Не выбрана модель");
            String base = base(c);
            String url;
            String body;
            switch (c.format) {
                case F_ANTHROPIC: url = base + "/messages"; body = anthropicBody(req, model); break;
                case F_GEMINI: url = base + "/models/" + stripModels(model) + ":generateContent"; body = geminiBody(req); break;
                case F_OPENAI: url = base + "/chat/completions"; body = openaiBody(req, model); break;
                default: return Result.fail(FORMAT, "Неподдерживаемый формат API: " + c.format);
            }
            Resp resp = exchange("POST", url, c, body);
            r = (resp.code >= 200 && resp.code < 300) ? parse(c, resp.body) : fromHttp(c, resp);
            r.http = resp.code;
            if (!r.ok && req.jsonMode && F_OPENAI.equals(c.format) && resp.code == 400) { // не все OpenAI-совместимые серверы знают response_format
                Request plain = new Request();
                plain.system = req.system; plain.messages = req.messages; plain.maxTokens = req.maxTokens; plain.temperature = req.temperature; plain.model = req.model;
                return call(c, plain);
            }
        } catch (IllegalArgumentException e) {
            r = Result.fail(FORMAT, redact(c, e.getMessage()));
        } catch (SocketTimeoutException e) {
            r = Result.fail(TIMEOUT, "Таймаут ожидания ответа");
        } catch (IOException e) {
            r = Result.fail(NO_NETWORK, "Нет соединения с сервером (" + e.getClass().getSimpleName() + ")");
        } catch (Exception e) {
            r = Result.fail(BAD_RESPONSE, redact(c, String.valueOf(e.getMessage())));
        }
        r.ms = System.currentTimeMillis() - t0;
        return r;
    }

    /** Список идентификаторов моделей (по одному в строке в Result.text). */
    public static Result listModels(Conn c) {
        long t0 = System.currentTimeMillis();
        Result r;
        try {
            String base = base(c);
            Resp resp = exchange("GET", base + "/models", c, null);
            if (resp.code < 200 || resp.code >= 300) {
                r = fromHttp(c, resp);
            } else {
                JSONObject j = new JSONObject(resp.body);
                JSONArray arr = j.optJSONArray(F_GEMINI.equals(c.format) ? "models" : "data");
                if (arr == null) return Result.fail(BAD_RESPONSE, "Провайдер не вернул список моделей");
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject m = arr.optJSONObject(i);
                    if (m == null) continue;
                    String id = F_GEMINI.equals(c.format) ? stripModels(m.optString("name")) : m.optString("id");
                    if (!id.isEmpty()) sb.append(id).append('\n');
                }
                r = new Result();
                r.ok = true;
                r.text = sb.toString().trim();
            }
            r.http = resp.code;
        } catch (IllegalArgumentException e) {
            r = Result.fail(FORMAT, redact(c, e.getMessage()));
        } catch (SocketTimeoutException e) {
            r = Result.fail(TIMEOUT, "Таймаут ожидания ответа");
        } catch (IOException e) {
            r = Result.fail(NO_NETWORK, "Нет соединения с сервером (" + e.getClass().getSimpleName() + ")");
        } catch (Exception e) {
            r = Result.fail(BAD_RESPONSE, redact(c, String.valueOf(e.getMessage())));
        }
        r.ms = System.currentTimeMillis() - t0;
        return r;
    }

    // ---------- формирование запросов ----------

    private static String stripModels(String m) { return m.startsWith("models/") ? m.substring(7) : m; }

    private static String base(Conn c) {
        String b = c.baseUrl == null ? "" : c.baseUrl.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (!(b.startsWith("https://") || b.startsWith("http://"))) throw new IllegalArgumentException("Адрес должен начинаться с https:// или http://");
        return b;
    }

    private static String openaiBody(Request r, String model) throws Exception {
        JSONObject o = new JSONObject().put("model", model);
        JSONArray ms = new JSONArray();
        if (!r.system.isEmpty()) ms.put(new JSONObject().put("role", "system").put("content", r.system));
        for (Msg m : r.messages) ms.put(new JSONObject().put("role", m.role).put("content", m.content));
        o.put("messages", ms).put("max_tokens", r.maxTokens);
        if (r.jsonMode) o.put("response_format", new JSONObject().put("type", "json_object"));
        if (r.temperature != null) o.put("temperature", r.temperature.doubleValue());
        return o.toString();
    }

    private static String anthropicBody(Request r, String model) throws Exception {
        JSONObject o = new JSONObject().put("model", model).put("max_tokens", r.maxTokens);
        if (!r.system.isEmpty()) o.put("system", r.system);
        JSONArray ms = new JSONArray();
        for (Msg m : r.messages) ms.put(new JSONObject().put("role", m.role).put("content", m.content));
        o.put("messages", ms);
        if (r.temperature != null) o.put("temperature", r.temperature.doubleValue());
        return o.toString();
    }

    private static String geminiBody(Request r) throws Exception {
        JSONObject o = new JSONObject();
        if (!r.system.isEmpty()) {
            o.put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", r.system))));
        }
        JSONArray cs = new JSONArray();
        for (Msg m : r.messages) {
            cs.put(new JSONObject().put("role", "assistant".equals(m.role) ? "model" : "user")
                    .put("parts", new JSONArray().put(new JSONObject().put("text", m.content))));
        }
        o.put("contents", cs);
        JSONObject gc = new JSONObject().put("maxOutputTokens", r.maxTokens);
        if (r.jsonMode) gc.put("responseMimeType", "application/json");
        if (r.temperature != null) gc.put("temperature", r.temperature.doubleValue());
        o.put("generationConfig", gc);
        return o.toString();
    }

    // ---------- разбор ответов ----------

    private static Result parse(Conn c, String body) {
        try {
            JSONObject j = new JSONObject(body);
            Result r = new Result();
            if (F_ANTHROPIC.equals(c.format)) {
                JSONArray blocks = j.optJSONArray("content");
                if (blocks == null) return Result.fail(BAD_RESPONSE, "В ответе нет поля content");
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < blocks.length(); i++) {
                    JSONObject b = blocks.optJSONObject(i);
                    if (b != null && "text".equals(b.optString("type"))) sb.append(b.optString("text"));
                }
                r.text = sb.toString();
                r.truncated = "max_tokens".equals(j.optString("stop_reason"));
                JSONObject u = j.optJSONObject("usage");
                if (u != null) { r.tokensIn = u.optInt("input_tokens", -1); r.tokensOut = u.optInt("output_tokens", -1); }
            } else if (F_GEMINI.equals(c.format)) {
                JSONArray cands = j.optJSONArray("candidates");
                if (cands == null || cands.length() == 0) {
                    JSONObject pf = j.optJSONObject("promptFeedback");
                    return Result.fail(BAD_RESPONSE, "Ответ не получен" + (pf != null && !pf.optString("blockReason").isEmpty() ? ": заблокирован (" + pf.optString("blockReason") + ")" : ""));
                }
                JSONObject cand = cands.getJSONObject(0);
                JSONObject content = cand.optJSONObject("content");
                JSONArray parts = content == null ? null : content.optJSONArray("parts");
                StringBuilder sb = new StringBuilder();
                if (parts != null) for (int i = 0; i < parts.length(); i++) {
                    JSONObject p = parts.optJSONObject(i);
                    if (p != null) sb.append(p.optString("text"));
                }
                r.text = sb.toString();
                r.truncated = "MAX_TOKENS".equals(cand.optString("finishReason"));
                JSONObject u = j.optJSONObject("usageMetadata");
                if (u != null) { r.tokensIn = u.optInt("promptTokenCount", -1); r.tokensOut = u.optInt("candidatesTokenCount", -1); }
            } else {
                JSONArray ch = j.optJSONArray("choices");
                if (ch == null || ch.length() == 0) return Result.fail(BAD_RESPONSE, "В ответе нет choices");
                JSONObject first = ch.getJSONObject(0);
                JSONObject msg = first.optJSONObject("message");
                Object content = msg == null ? null : msg.opt("content");
                if (!(content instanceof String)) return Result.fail(BAD_RESPONSE, "Модель не вернула текст");
                r.text = (String) content;
                r.truncated = "length".equals(first.optString("finish_reason"));
                JSONObject u = j.optJSONObject("usage");
                if (u != null) { r.tokensIn = u.optInt("prompt_tokens", -1); r.tokensOut = u.optInt("completion_tokens", -1); }
            }
            r.ok = true;
            return r;
        } catch (Exception e) {
            return Result.fail(BAD_RESPONSE, "Не удалось разобрать ответ провайдера");
        }
    }

    private static Result fromHttp(Conn c, Resp resp) {
        String msg = "HTTP " + resp.code;
        try {
            JSONObject j = new JSONObject(resp.body);
            Object e = j.opt("error");
            if (e instanceof JSONObject && !((JSONObject) e).optString("message").isEmpty()) msg += ": " + ((JSONObject) e).optString("message");
            else if (e instanceof String) msg += ": " + e;
        } catch (Exception ignored) { }
        if (msg.length() > 300) msg = msg.substring(0, 300);
        msg = redact(c, msg);
        String kind;
        int code = resp.code;
        if (code == 401) kind = AUTH;
        else if (code == 403 || code == 404) kind = NO_ACCESS;
        else if (code == 429) kind = RATE_LIMIT;
        else if (code == 408 || code == 504) kind = TIMEOUT;
        else if (code >= 500) kind = SERVER;
        else kind = FORMAT;
        Result r = Result.fail(kind, msg);
        r.http = code;
        if (code == 429 && resp.retryAfter != null) {
            try { r.retryAfterMs = (long) (Double.parseDouble(resp.retryAfter.trim()) * 1000); } catch (Exception ignored) { }
        }
        return r;
    }

    static String redact(Conn c, String s) {
        if (s == null) return "";
        if (c.apiKey != null && c.apiKey.length() >= 4) s = s.replace(c.apiKey, "***");
        return s;
    }

    // ---------- HTTP ----------

    private static Resp exchange(String method, String urlStr, Conn c, String body) throws IOException {
        if ("query".equals(c.authType) && !c.apiKey.isEmpty()) {
            urlStr += (urlStr.contains("?") ? "&" : "?") + "key=" + java.net.URLEncoder.encode(c.apiKey, "UTF-8");
        }
        HttpURLConnection h = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            h.setConnectTimeout(Math.min(c.timeoutMs, 15000));
            h.setReadTimeout(c.timeoutMs);
            h.setRequestMethod(method);
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("Accept", "application/json");
            if (F_ANTHROPIC.equals(c.format)) h.setRequestProperty("anthropic-version", "2023-06-01");
            if (!c.apiKey.isEmpty()) {
                if ("bearer".equals(c.authType)) h.setRequestProperty("Authorization", "Bearer " + c.apiKey);
                else if ("header".equals(c.authType)) {
                    String name = c.authHeader.isEmpty() ? (F_ANTHROPIC.equals(c.format) ? "x-api-key" : F_GEMINI.equals(c.format) ? "x-goog-api-key" : "api-key") : c.authHeader;
                    h.setRequestProperty(name, c.apiKey);
                }
            }
            for (Iterator<String> it = c.extraHeaders.keys(); it.hasNext(); ) {
                String k = it.next();
                h.setRequestProperty(k, c.extraHeaders.optString(k));
            }
            if (body != null) {
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                // Без потокового режима: иначе JDK теряет тело ответа при 401/407, а нам нужно сообщение провайдера.
                try (OutputStream os = h.getOutputStream()) { os.write(b); }
            }
            Resp r = new Resp();
            r.code = h.getResponseCode();
            InputStream is = r.code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (is != null) {
                try (InputStream in = is) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 2_000_000) throw new IOException("Ответ слишком большой");
                    }
                    r.body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            r.retryAfter = h.getHeaderField("Retry-After");
            return r;
        } finally {
            h.disconnect();
        }
    }
}
