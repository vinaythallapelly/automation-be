package com.automationhub.orderoperations.batch;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Thread-local OCC request/response sink used by place-order batch evidence.
 */
public final class OccTraffic {

    private static final ThreadLocal<Consumer<OccCall>> SINK = new ThreadLocal<>();
    private static final int MAX_BODY = 32_000;

    private OccTraffic() {
    }

    public static void bind(Consumer<OccCall> sink) {
        SINK.set(sink);
    }

    public static void unbind() {
        SINK.remove();
    }

    public static void emit(String method, String url, Object request, String response, int status, long durationMs, String error) {
        Consumer<OccCall> sink = SINK.get();
        if (sink == null) {
            return;
        }
        OccCall call = new OccCall();
        call.setMethod(method);
        call.setUrl(redactUrl(url));
        call.setRequest(redactValue(request));
        call.setResponse(clip(response));
        call.setStatus(status);
        call.setDurationMs(durationMs);
        call.setError(error);
        sink.accept(call);
    }

    public static String redactUrl(String url) {
        if (url == null) {
            return "";
        }
        return url
                .replaceAll("(?i)(client_secret=)[^&]+", "$1***")
                .replaceAll("(?i)(code=)[^&]+", "$1***")
                .replaceAll("(?i)(password=)[^&]+", "$1***");
    }

    static Object redactValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> copy.put(String.valueOf(key), redactKey(String.valueOf(key), item)));
            return copy;
        }
        return clip(String.valueOf(value));
    }

    private static Object redactKey(String key, Object value) {
        String lower = key.toLowerCase();
        if (lower.contains("password") || lower.contains("secret") || lower.contains("encrypted")
                || lower.contains("cardnumber") || lower.contains("cvv") || lower.contains("token")) {
            return "***";
        }
        return value;
    }

    private static String clip(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() <= MAX_BODY) {
            return value;
        }
        return value.substring(0, MAX_BODY) + "…[truncated]";
    }

    @lombok.Getter
    @lombok.Setter
    public static class OccCall {
        private String method;
        private String url;
        private Object request;
        private String response;
        private int status;
        private long durationMs;
        private String error;
        private String at = java.time.Instant.now().toString();
    }
}
