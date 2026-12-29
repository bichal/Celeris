package net.bichal.mods.celeris.core.memory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.util.Arrays;
import java.util.Objects;
import java.util.zip.InflaterInputStream;

/**
 * Streams over {@link NativeDeflate}, which only takes whole buffers: a writer
 * that compresses when it is closed, and a reader that decompresses everything
 * at once. For data that is in memory as a whole anyway, like a chunk.
 */
public final class DeflateStreams {

    /** Data that expands to more than this is left to the JDK, which streams it. */
    private static final int MAX_INFLATED = 64 << 20;

    private DeflateStreams() {
    }

    /** What is written goes to {@code out}, compressed, once this stream is closed; that closes {@code out} too. */
    public static OutputStream deflating(OutputStream out, int level) {
        return new Deflating(out, level);
    }

    /** Not synchronized, unlike {@code ByteArrayOutputStream}: a chunk is written a few bytes at a time. */
    private static final class Deflating extends OutputStream {

        private final OutputStream out;
        private final int level;
        private byte[] data = new byte[32 << 10];
        private int size;
        private boolean closed;

        Deflating(OutputStream out, int level) {
            this.out = out;
            this.level = level;
        }

        @Override
        public void write(int b) {
            if (size == data.length) {
                grow(1);
            }
            data[size++] = (byte) b;
        }

        @Override
        public void write(byte[] source, int offset, int length) {
            if (length > data.length - size) {
                grow(length);
            }
            System.arraycopy(source, offset, data, size, length);
            size += length;
        }

        private void grow(int more) {
            data = Arrays.copyOf(data, Math.max(Math.addExact(size, more), (int) Math.min(Integer.MAX_VALUE - 8, data.length * 2L)));
        }

        /** {@code out} is not even closed if this fails: closing it is what saves a chunk. */
        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            int room = NativeDeflate.bound(size);
            byte[] packed = HeapDeflate.state().out(room); // kept for the next chunk; `out` has its own copy after the write
            int written = NativeDeflate.compress(data, 0, size, packed, 0, room, level);
            if (written == 0) {
                throw new IOException("Celeris: " + size + " bytes did not compress into " + room);
            }
            out.write(packed, 0, written);
            out.close();
        }
    }

    /**
     * What {@code in} holds, decompressed. Damaged data, and data too large to hold in memory twice, is read
     * through the JDK's {@link InflaterInputStream}: it gives what can be read, and then its usual exception.
     */
    public static InputStream inflating(InputStream in) throws IOException {
        try {
            return inflated(in);
        } catch (IOException | RuntimeException | Error e) {
            try {
                in.close(); // the caller has nothing to close
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    private static InputStream inflated(InputStream in) throws IOException {
        byte[] packed = in.readAllBytes();
        for (long capacity = Math.max(16 << 10, packed.length * 8L); capacity <= MAX_INFLATED; capacity *= 4) {
            byte[] data = new byte[(int) capacity];
            int size = NativeDeflate.decompress(packed, 0, packed.length, data, 0, data.length);
            if (size >= 0) {
                in.close();
                return new Inflated(data, size);
            }
            if (size != NativeDeflate.NO_SPACE) {
                break;
            }
        }
        // Closing it closes `in`, which has nothing left to give.
        return new InflaterInputStream(new SequenceInputStream(new ByteArrayInputStream(packed), in));
    }

    /** Not synchronized, unlike {@code ByteArrayInputStream}. */
    private static final class Inflated extends InputStream {

        private final byte[] data;
        private final int size;
        private int position;

        Inflated(byte[] data, int size) {
            this.data = data;
            this.size = size;
        }

        @Override
        public int read() {
            return position < size ? data[position++] & 0xFF : -1;
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            Objects.checkFromIndexSize(offset, length, target.length);
            if (length == 0) {
                return 0;
            }
            int count = Math.min(length, size - position);
            if (count <= 0) {
                return -1;
            }
            System.arraycopy(data, position, target, offset, count);
            position += count;
            return count;
        }

        @Override
        public long skip(long count) {
            int skipped = (int) Math.max(0, Math.min(count, size - position));
            position += skipped;
            return skipped;
        }

        @Override
        public int available() {
            return size - position;
        }
    }
}
