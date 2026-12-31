package net.bichal.mods.celeris.health;

import net.bichal.mods.celeris.platform.Mods;
import net.bichal.mods.celeris.settings.Setting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

/**
 * Keeps what does not work from taking the game with it. The parts of a mod are the constants of an enum. Each is tried before it is
 * used, and runs guarded: the first time it fails it is turned off, its settings count as off whatever they say, and the game goes on
 * without it. One that crashed the game the last time, by its report, starts turned off ({@link #start}).
 *
 * <pre>{@code
 * enum Part implements Failsafe.Part { ... }
 * static final Failsafe<Part> SAFE = new Failsafe<>("mymod", "My Mod", "my.package.", "my.package.health.", Part.class);
 * SAFE.guard(Part.LIGHTS, () -> lights.tick());
 * }</pre>
 *
 * <p>To see what happens then, {@code -D<mod>.health.fail=LIGHTS} has a part fail its test, {@code -D<mod>.health.break=LIGHTS} has it
 * throw after a while, and {@code -D<mod>.health.trust=LIGHTS} is for the mod to ask whether not to try it.
 *
 * @param <P> the enum
 */
public final class Failsafe<P extends Enum<P> & Failsafe.Part> {

    /** What can be turned off by itself. */
    public interface Part {

        /** What is wrong with it, or null. Asked once, right before it is used first: something quick. */
        default String check() throws Exception {
            return null;
        }

        /** Whether a class, by its name without packages, is its own: whose fault a crash was. */
        boolean owns(String simpleClassName);

        /** What its settings count as while it is off, whatever they say. */
        default Map<Setting<?>, Object> off() {
            return Map.of();
        }
    }

    /**
     * @param why     for the player, in English: what an exception says, or what a test found
     * @param crashed whether it was the last run that failed
     */
    public record Failure<P>(P part, String why, boolean crashed) {
    }

    @FunctionalInterface
    public interface Task {
        void run() throws Exception;
    }

    private static final Object WORKS = new Object(), RESETTING = new Object();
    /** Uses after which what was told to break does. */
    private static final int BREAKS_AFTER = 20;

    private final Logger log;
    private final String mod, name, root, guards;
    private final P[] parts;
    private final CrashReports<P> crashes;
    // One publication per transition. Null means untried, a Failure carries its own reason.
    private final AtomicReferenceArray<Object> states;
    private final Object[] checks;
    private volatile boolean everFailed;
    private final List<String> toFail, toBreak, toTrust;
    private final AtomicInteger uses = new AtomicInteger();
    private volatile boolean changed;

    /**
     * @param mod    its id
     * @param name   what it is called, for the log
     * @param root   the package that all of its classes are in, with a dot at the end
     * @param guards the one that calls this, with a dot at the end: no part is to blame for being there
     */
    public Failsafe(String mod, String name, String root, String guards, Class<P> parts) {
        this.mod = mod;
        this.name = name;
        this.root = root;
        this.guards = guards;
        this.parts = parts.getEnumConstants();
        this.log = LoggerFactory.getLogger(name + "/Health");
        this.states = new AtomicReferenceArray<>(this.parts.length);
        this.checks = new Object[this.parts.length];
        Arrays.setAll(checks, i -> new Object());
        this.toFail = told("fail");
        this.toBreak = told("break");
        this.toTrust = told("trust");
        this.crashes = new CrashReports<>(mod, name, root, this.parts);
    }

    private List<String> told(String what) {
        String names = System.getProperty(mod + ".health." + what, "");
        return names.isEmpty() ? List.of() : Arrays.asList(names.split(","));
    }

    /** As the game starts: turns off what crashed it the last time. */
    public void start() {
        try {
            crashes.read(Mods.gameDir(), Mods.versionOf(mod)).forEach((part, report) -> {
                states.set(part.ordinal(), new Failure<>(part, report, true));
                everFailed = true;
                log.warn("{} stays off: the game crashed in it the last time ({}). {}'s settings can turn it on again.", part, report, name);
            });
        } catch (Exception | LinkageError e) {
            log.debug("The last crash could not be looked at", e);
        }
    }

    // ---- what is off ----

    /** What a setting counts as because a part has failed, or null. Any thread, often. */
    @SuppressWarnings("unchecked")
    public <T> T override(Setting<T> setting) {
        if (!everFailed) {
            return null;
        }
        for (P part : parts) {
            if (!failed(part)) continue;
            Object value = part.off().get(setting);
            if (value != null) {
                return (T) value;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public List<Failure<P>> failures() {
        if (!everFailed) return List.of();
        List<Failure<P>> failures = new ArrayList<>();
        for (P part : parts) {
            if (states.get(part.ordinal()) instanceof Failure<?> f) failures.add((Failure<P>) f);
        }
        return List.copyOf(failures);
    }

    /** Whether a part can be used: the first time, this tries it. Any thread. */
    public boolean ok(P part) {
        Object state = states.get(part.ordinal());
        return state == WORKS || state == null && check(part);
    }

    private boolean check(P part) {
        int i = part.ordinal();
        synchronized (checks[i]) {
            if (states.get(i) == null) {
                try {
                    String wrong = toFail.contains(part.name()) ? "it was told to fail" : part.check();
                    if (wrong != null) {
                        turnOff(part, wrong, null);
                    }
                } catch (Throwable e) {
                    turnOff(part, "its test failed", e);
                }
                states.compareAndSet(i, null, WORKS);
            }
            return states.get(i) == WORKS;
        }
    }

    /** Whether it has failed, without trying it. */
    public boolean failed(P part) {
        return states.get(part.ordinal()) instanceof Failure<?>;
    }

    /** Tries all that has not been, but for these. */
    @SafeVarargs
    public final void tryAll(P... but) {
        List<P> later = List.of(but);
        for (P part : parts) {
            if (!later.contains(part)) {
                ok(part);
            }
        }
    }

    // ---- failing ----

    /** Something threw while a part worked: turns off the one whose code it was. {@link #changed()} says so. Any thread. */
    public void fail(P part, String why, Throwable cause) {
        P culprit = cause == null ? null : blame(cause);
        turnOff(culprit == null || failed(culprit) ? part : culprit, why, cause);
        changed = true;
    }

    /** A part has given up, and has already left its work to something else. Any thread. */
    public void report(P part, String why, Throwable cause) {
        turnOff(part, why, cause);
    }

    private void turnOff(P part, String why, Throwable cause) {
        String said = cause == null ? why : why + ": " + describe(cause);
        int i = part.ordinal();
        Failure<P> failure = new Failure<>(part, said, false);
        Object previous;
        do {
            previous = states.get(i);
            if (previous instanceof Failure<?>) return;
        } while (!states.compareAndSet(i, previous, failure));
        everFailed = true;
        log.error("{} has been turned off: {}. The game goes on without it; {}'s settings can turn it on again.", part, said, name, cause);
    }

    private P blame(Throwable cause) {
        var seen = new IdentityHashMap<Throwable, Boolean>();
        for (Throwable one = cause; one != null && seen.put(one, true) == null; one = one.getCause()) {
            for (StackTraceElement frame : one.getStackTrace()) {
                String in = frame.getClassName();
                P part = in.startsWith(root) && !in.startsWith(guards) ? owner(in.substring(in.lastIndexOf('.') + 1)) : null;
                if (part != null) {
                    return part;
                }
            }
        }
        return null;
    }

    /** The part that a class belongs to, by its name without packages, or null. A nested one is of its outer one's. */
    public P owner(String simpleClassName) {
        return owner(parts, simpleClassName);
    }

    static <P extends Part> P owner(P[] parts, String simpleClassName) {
        int nested = simpleClassName.indexOf('$');
        String outer = nested < 0 ? simpleClassName : simpleClassName.substring(0, nested);
        for (P part : parts) {
            if (part.owns(outer)) {
                return part;
            }
        }
        return null;
    }

    /** The part that the stack of a crash report is in, or null when it is not one of these. */
    public P blame(String report) {
        return crashes.blame(report);
    }

    /** What went wrong and where in the mod, without the message: it may have the player's folders in it. */
    private String describe(Throwable cause) {
        var seen = new IdentityHashMap<Throwable, Boolean>();
        for (Throwable one = cause; one != null && seen.put(one, true) == null; one = one.getCause()) {
            for (StackTraceElement frame : one.getStackTrace()) {
                String in = frame.getClassName();
                if (in.startsWith(root) && !in.startsWith(guards)) {
                    return one.getClass().getSimpleName() + " at " + in.substring(root.length()) + "." + frame.getMethodName() + ":" + frame.getLineNumber();
                }
            }
        }
        return cause.getClass().getSimpleName();
    }

    // ---- guarding ----

    /** Whether the player has told something to break ({@code -D<mod>.health.break}). */
    public boolean breaks(String what) {
        return !toBreak.isEmpty() && toBreak.contains(what);
    }

    /** Whether the player has told not to try a part first ({@code -D<mod>.health.trust}). */
    public boolean trusts(P part) {
        return toTrust.contains(part.name());
    }

    private void breakIfTold(P part) {
        if (breaks(part.name()) && uses.incrementAndGet() > BREAKS_AFTER) {
            throw new IllegalStateException("told to break");
        }
    }

    /** What has to be done whether a part is on or not, as forgetting what it had. */
    public void always(P part, Task task) {
        try {
            task.run();
        } catch (Throwable e) {
            if (!failed(part)) {
                fail(part, "it stopped working", e);
            }
        }
    }

    /** Runs what belongs to a part, if it is on; false when it is not, or is not any more. */
    public boolean guard(P part, Task task) {
        if (!ok(part)) {
            return false;
        }
        try {
            breakIfTold(part);
            task.run();
            return true;
        } catch (Throwable e) {
            fail(part, "it stopped working", e);
            return false;
        }
    }

    /** What a part says, or {@code otherwise} when it is off or fails. */
    public <T> T guard(P part, Supplier<T> task, T otherwise) {
        if (!ok(part)) {
            return otherwise;
        }
        try {
            breakIfTold(part);
            return task.get();
        } catch (Throwable e) {
            fail(part, "it stopped working", e);
            return otherwise;
        }
    }

    // ---- while the game runs ----

    /** Whether a part has failed, or is back, since {@link #taken()}: what it had made has to be made without it, or with it. */
    public boolean changed() {
        return changed;
    }

    /** What had to be made again is being made. */
    public void taken() {
        changed = false;
    }

    /**
     * The player wants it back: tries it again, and says whether it is on.
     *
     * @param forget drops what the part remembers of its failure, before it is tried
     */
    public boolean retry(P part, Runnable forget) {
        int i = part.ordinal();
        Object old;
        synchronized (checks[i]) {
            old = states.getAndSet(i, RESETTING);
            if (old == RESETTING) return false;
        }
        try {
            forget.run();
            crashes.forgive(part);
        } catch (RuntimeException | Error failure) {
            states.compareAndSet(i, RESETTING, old);
            throw failure;
        }
        // Keep a failure reported during cleanup.
        if (!states.compareAndSet(i, RESETTING, null) || !ok(part)) return false;
        changed = true;
        return true;
    }
}
