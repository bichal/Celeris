import net.bichal.mods.celeris.util.LoadFailures;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;

import static org.junit.jupiter.api.Assertions.*;

class LoadFailuresTest {

    @Test
    void saysWhatWentWrongAndNotWhoWrappedIt() {
        LoadFailures failures = new LoadFailures();
        assertTrue(failures.isEmpty());
        Throwable missing = new UnsatisfiedLinkError("no library");
        failures.add("jni", new InvocationTargetException(new ExceptionInInitializerError(missing)));
        failures.add("ffm: not here");
        assertFalse(failures.isEmpty());
        assertEquals("jni: UnsatisfiedLinkError: no library; ffm: not here", failures.toString());

        InvocationTargetException empty = new InvocationTargetException(null);
        assertSame(empty, LoadFailures.cause(empty));
    }
}
