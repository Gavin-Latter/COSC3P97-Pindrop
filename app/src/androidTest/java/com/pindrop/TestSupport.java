package com.pindrop;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

final class TestSupport {
    private TestSupport() { }
    static Application app() { return (Application) InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext(); }

    static <T> T main(Callable<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try { result.set(action.call()); } catch (Throwable error) { failure.set(error); }
        });
        Throwable error = failure.get();
        if (error instanceof Error) throw (Error) error;
        if (error instanceof RuntimeException) throw (RuntimeException) error;
        if (error != null) throw new AssertionError(error);
        return result.get();
    }

    static void await(Callable<Boolean> condition, long timeoutMillis, String message) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMillis;
        do {
            try { if (condition.call()) return; }
            catch (RuntimeException | Error error) { throw error; }
            catch (Exception error) { throw new AssertionError(error); }
            SystemClock.sleep(20);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError(message);
    }

    /** Real app-store tests restore every preference value, including encrypted client tokens. */
    static final class PreferenceSnapshot implements AutoCloseable {
        private final Context context;
        private final Map<String, Map<String, Object>> snapshot = new HashMap<>();
        PreferenceSnapshot(Context context) {
            this.context = context;
            for (String name : names()) {
                Map<String, Object> copy = new HashMap<>();
                for (Map.Entry<String, ?> entry : preferences(name).getAll().entrySet()) {
                    Object value = entry.getValue();
                    copy.put(entry.getKey(), value instanceof Set ? new HashSet<>((Set<?>) value) : value);
                }
                snapshot.put(name, copy);
            }
        }
        @Override public void close() {
            Set<String> allNames = names();
            allNames.addAll(snapshot.keySet());
            for (String name : allNames) {
                SharedPreferences.Editor editor = preferences(name).edit().clear();
                Map<String, Object> values = snapshot.get(name);
                if (values != null) for (Map.Entry<String, Object> entry : values.entrySet()) restore(editor, entry.getKey(), entry.getValue());
                if (!editor.commit()) throw new AssertionError("Could not restore app preferences after test.");
            }
        }
        private SharedPreferences preferences(String name) { return context.getSharedPreferences(name, Context.MODE_PRIVATE); }
        private Set<String> names() {
            Set<String> names = new HashSet<>();
            names.add("pindrop_settings");
            File[] files = new File(context.getApplicationInfo().dataDir, "shared_prefs").listFiles();
            if (files != null) for (File file : files) {
                String name = file.getName();
                if (name.endsWith(".xml")) names.add(name.substring(0, name.length() - 4));
            }
            return names;
        }
        @SuppressWarnings("unchecked")
        private static void restore(SharedPreferences.Editor editor, String key, Object value) {
            if (value == null) editor.remove(key);
            else if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Set) editor.putStringSet(key, (Set<String>) value);
        }
    }
}
