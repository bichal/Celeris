package net.bichal.mods.celeris.util;

import java.lang.reflect.InvocationTargetException;
import java.util.StringJoiner;

/**
 * Why the candidates for a role (memory backend, zstd binding, physics engine) did not load, collected for
 * the one log line that says what runs instead. Not API.
 */
public final class LoadFailures {

    private final StringJoiner reasons = new StringJoiner("; ");

    public void add(String reason) {
        reasons.add(reason);
    }

    /** Adds {@code what} with what it threw. */
    public void add(String what, Throwable thrown) {
        Throwable cause = cause(thrown);
        String reason = what + ": " + cause.getClass().getSimpleName() + ": " + cause.getMessage();
        add(cause instanceof IllegalCallerException && Runtime.version().feature() == 21
                ? reason + " (on Java 21 --enable-native-access blocks native calls from mods: remove it)" : reason);
    }

    public boolean isEmpty() {
        return reasons.length() == 0;
    }

    /** What went wrong, without the wrappers of reflection and of static initializers. */
    public static Throwable cause(Throwable thrown) {
        Throwable cause = thrown;
        while ((cause instanceof ExceptionInInitializerError || cause instanceof InvocationTargetException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    @Override
    public String toString() {
        return reasons.toString();
    }
}
