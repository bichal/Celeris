package net.bichal.mods.celeris.physics;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * {@link TerrainView} on off-heap memory: the shared terrain model in
 * {@code MemorySegment}s, plus a {@code cp_terrain} header struct pointing at
 * the directory, pages and friction table, which is what the native kernel receives.
 */
@SuppressWarnings({"Since15", "preview", "RedundantSuppression"})
final class SegmentTerrain extends NativeTerrain {

    private final Arena arena = Arena.ofShared();
    final MemorySegment header;
    final MemorySegment directory;
    final MemorySegment friction;
    MemorySegment pages;
    private Arena pagesArena;

    SegmentTerrain(int sizeX, int sizeY, int sizeZ) {
        super(sizeX, sizeY, sizeZ);
        try {
            MemorySegment tables = arena.allocate(DIRECTORY + (long) sections * Integer.BYTES, 64);
            header = tables.asSlice(0, FRICTION);
            friction = tables.asSlice(FRICTION, 256L * Float.BYTES);
            directory = tables.asSlice(DIRECTORY);
            header.set(ValueLayout.ADDRESS, H_DIRECTORY, directory);
            header.set(ValueLayout.ADDRESS, H_FRICTION, friction);
            initTables();
        } catch (Throwable t) {
            close();
            throw t;
        }
    }

    @Override
    void checkOpen() {
        if (!arena.scope().isAlive()) {
            throw new IllegalStateException("terrain closed");
        }
    }

    @Override
    int directory(int index) {
        return directory.getAtIndex(ValueLayout.JAVA_INT, index);
    }

    @Override
    void setDirectory(int index, int page) {
        directory.setAtIndex(ValueLayout.JAVA_INT, index, page);
    }

    @Override
    void clearDirectory() {
        directory.fill((byte) 0xFF); // every entry -1: unloaded
    }

    @Override
    void copyToPage(int page, byte[] cells, int offset) {
        MemorySegment.copy(cells, offset, pages, ValueLayout.JAVA_BYTE, (long) page * PAGE, PAGE);
    }

    @Override
    int pageByte(int page, int local) {
        return pages.get(ValueLayout.JAVA_BYTE, (long) page * PAGE + local);
    }

    @Override
    void setPageByte(int page, int local, byte value) {
        pages.set(ValueLayout.JAVA_BYTE, (long) page * PAGE + local, value);
    }

    @Override
    void fillPage(int page, byte value) {
        pages.asSlice((long) page * PAGE, PAGE).fill(value);
    }

    @Override
    float frictionAt(int cellClass) {
        return friction.getAtIndex(ValueLayout.JAVA_FLOAT, cellClass);
    }

    @Override
    void setFrictionAt(int cellClass, float value) {
        friction.setAtIndex(ValueLayout.JAVA_FLOAT, cellClass, value);
    }

    @Override
    void resizePages(int oldCapacity, int newCapacity) {
        Arena next = Arena.ofShared();
        MemorySegment grown;
        try {
            grown = next.allocate((long) newCapacity * PAGE, 64);
            if (pages != null) {
                MemorySegment.copy(pages, 0, grown, 0, (long) oldCapacity * PAGE);
            }
            header.set(ValueLayout.ADDRESS, H_PAGES, grown);
        } catch (Throwable t) {
            next.close();
            throw t;
        }
        if (pagesArena != null) {
            pagesArena.close();
        }
        pages = grown;
        pagesArena = next;
    }

    @Override
    void headerInt(long offset, int value) {
        header.set(ValueLayout.JAVA_INT, offset, value);
    }

    @Override
    public void close() {
        if (arena.scope().isAlive()) { // idempotent, like the heap and JNI terrains
            if (pagesArena != null) {
                pagesArena.close();
            }
            arena.close();
        }
    }
}
