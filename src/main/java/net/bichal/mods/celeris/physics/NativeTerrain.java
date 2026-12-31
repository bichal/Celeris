package net.bichal.mods.celeris.physics;

/** Layout and initialisation shared by the two bindings of cp_terrain. */
abstract class NativeTerrain extends AbstractTerrain {

    // struct cp_terrain on the 64-bit targets Celeris ships natives for: three pointers, then six int32.
    static final long H_DIRECTORY = 0;
    static final long H_PAGES = 8;
    static final long H_FRICTION = 16;
    static final long H_ORIGIN_X = 24;
    static final long H_SIZE_X = 36;

    // The header, the friction table and the directory share one block, each on its own cache lines.
    static final long FRICTION = 64;
    static final long DIRECTORY = FRICTION + 256L * Float.BYTES;

    NativeTerrain(int sizeX, int sizeY, int sizeZ) {
        super(sizeX, sizeY, sizeZ);
    }

    abstract void headerInt(long offset, int value);

    final void initTables() {
        clearDirectory();
        for (int c = 0; c < 256; c++) {
            setFrictionAt(c, DEFAULT_FRICTION);
        }
        headerInt(H_SIZE_X, sizeX());
        headerInt(H_SIZE_X + 4, sizeY());
        headerInt(H_SIZE_X + 8, sizeZ());
        initPages();
    }

    @Override
    final void originChanged() {
        headerInt(H_ORIGIN_X, originX);
        headerInt(H_ORIGIN_X + 4, originY);
        headerInt(H_ORIGIN_X + 8, originZ);
    }
}
