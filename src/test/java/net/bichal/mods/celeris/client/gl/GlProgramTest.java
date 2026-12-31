package net.bichal.mods.celeris.client.gl;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

class GlProgramTest {
    @Test
    void aBrokenShaderResourceIsClosed() {
        var broken = new InputStream() {
            boolean closed;

            public int read() throws IOException {
                throw new IOException("broken");
            }

            public void close() {
                closed = true;
            }
        };
        assertThrows(IllegalStateException.class, () -> GlProgram.source(broken, "broken.vert"));
        assertTrue(broken.closed);
        assertThrows(IllegalStateException.class, () -> GlProgram.source(null, "missing.vert"));
    }
}
