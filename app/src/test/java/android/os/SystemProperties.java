package android.os;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** JVM replacement for the native property service; never packaged in the APK. */
public final class SystemProperties {
    private static final Map<String, String> VALUES = new ConcurrentHashMap<>();

    public static String get(String key, String fallback) {
        String value = VALUES.get(key);
        return value == null ? fallback : value;
    }

    public static void set(String key, String value) {
        VALUES.put(key, value);
    }

    public static void clear() {
        VALUES.clear();
    }
}
