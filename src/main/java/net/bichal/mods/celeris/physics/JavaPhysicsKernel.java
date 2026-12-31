package net.bichal.mods.celeris.physics;

/**
 * Reference implementation of the physics kernel, in plain Java over a
 * {@link HeapBodyBatch}. It is both the engine on JVMs without FFM and the
 * specification: {@code native/src/cp_kernel.inc} and {@code
 * cp_broadphase.inc} are ports of it, and the parity tests
 * require bit-identical results. Keep the three in lock-step.
 *
 * <p>Semantics: Minecraft 1.21 {@code Entity.move} + {@code ItemEntity.tick}
 * restricted to terrain of full cubes (see {@link CellClass}); constants keep
 * vanilla's float literals widened to double exactly as javac does. No
 * {@code Math.fma} outside {@link PhysicsMode#FUSED}, so results match the
 * native kernel compiled with {@code -ffp-contract=off}.
 */
final class JavaPhysicsKernel {

    static final String NAME = "java";

    static final double EPS = 1.0e-7;
    static final double MTH_EQUAL_EPS = 1.0E-5F;
    static final double HOLD_SPEED_SQR = 1.0E-5F;
    static final double SUPPORT_EPS = 1.0e-6;
    static final double ON_POS_LEGACY = 0.2F;
    static final double MIN_MOVE_SQR = 1.0e-7;
    static final int MAX_CELLS = 512;
    static final int NO_RANK = Integer.MAX_VALUE;
    static final double MIN_CELL = 0.0625;
    static final double CELL_SLACK = 1.000001;

    /** Per-thread scratch (one per worker, created once). */
    private static final ThreadLocal<Local> LOCALS = ThreadLocal.withInitial(Local::new);

    private JavaPhysicsKernel() {
    }

    // ------------------------------------------------------------------ step

    static int step(HeapBodyBatch b, HeapTerrain terrain, int begin, int end, int mode) {
        boolean fused = (mode & 0xFF) == PhysicsMode.FUSED.nativeMode();
        double[] vx = b.vx, vy = b.vy, vz = b.vz, g = b.gravity;
        Local local = LOCALS.get();
        local.bind(terrain);
        int deferred = 0;
        try {
            for (int i = begin; i < end; i++) {
                if (!fused) {
                    vy[i] -= g[i];
                }
                // Held and deferred bodies keep unit drag.
                local.factorH = local.factorV = 1.0;
                if (collideBody(b, i, mode, local)) {
                    b.deferredList[begin + deferred++] = i;
                }
                vx[i] *= local.factorH;
                vy[i] = fused ? Math.fma(vy[i], local.factorV, -g[i]) : vy[i] * local.factorV;
                vz[i] *= local.factorH;
            }
        } finally {
            local.unbind();
        }
        return deferred;
    }

    /** Cells of the expanded box, z-major / y / x like vanilla's Cursor3D. */
    static final class Local {
        final byte[] cell = new byte[MAX_CELLS];
        final int[] lo = new int[3];
        final int[] n = new int[3];
        final int[] c = new int[3];
        final int[] support = new int[3];
        final double[] boxLo = new double[3];
        final double[] boxHi = new double[3];
        final TerrainQuery.Cells cells = this::at;
        int lastRank;
        double factorH, factorV;
        int[] directory;
        byte[] pages;
        float[] friction;
        int ox, oy, oz, sx, sy, sz;

        void bind(HeapTerrain t) {
            directory = t.directory;
            pages = t.pages;
            friction = t.friction;
            ox = t.originX;
            oy = t.originY;
            oz = t.originZ;
            sx = t.sizeX();
            sy = t.sizeY();
            sz = t.sizeZ();
        }

        /** This outlives the terrain, whose megabytes of pages would stay with every thread that has stepped on it. */
        void unbind() {
            directory = null;
            pages = null;
            friction = null;
        }

        /** Where the page of the section with this block starts, or -1 if it is outside or not loaded. As section_page in the native kernel. */
        private int page(int x, int y, int z) {
            int dx = (x >> 4) - ox, dy = (y >> 4) - oy, dz = (z >> 4) - oz;
            if (Integer.compareUnsigned(dx, sx) >= 0 | Integer.compareUnsigned(dy, sy) >= 0
                    | Integer.compareUnsigned(dz, sz) >= 0) {
                return -1;
            }
            int page = directory[(dy * sz + dz) * sx + dx];
            return page < 0 ? -1 : page * TerrainView.SECTION_BYTES;
        }

        int terrain(int x, int y, int z) {
            int page = page(x, y, z);
            return page < 0 ? CellClass.COMPLEX : pages[page + HeapTerrain.local(x, y, z)] & 0xFF;
        }

        /**
         * Offset of the page every block of the box lies in, when the box fits in
         * one loaded section (an item's box nearly always does), else -1: lets
         * the scans index the page directly instead of resolving the section for
         * every block. Same lookups as {@link #terrain}, so the same results.
         */
        int singlePage(int x0, int y0, int z0, int x1, int y1, int z1) {
            return (((x0 ^ x1) | (y0 ^ y1) | (z0 ^ z1)) & ~15) != 0 ? -1 : page(x0, y0, z0);
        }

        /** Whether any block of the box is solid or not modelled (COMPLEX), or there are too many to look at. */
        boolean boxBlocked(int x0, int y0, int z0, int x1, int y1, int z1) {
            if (x0 == x1 && y0 == y1 && z0 == z1) {
                return terrain(x0, y0, z0) != CellClass.AIR;
            }
            if (x0 > x1 || y0 > y1 || z0 > z1) {
                return false;
            }
            // Bounded as the box of a moving body is; larger ones are left to vanilla.
            if ((long) x1 - x0 >= MAX_CELLS || (long) y1 - y0 >= MAX_CELLS || (long) z1 - z0 >= MAX_CELLS
                    || (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > MAX_CELLS) {
                return true;
            }
            int base = singlePage(x0, y0, z0, x1, y1, z1);
            for (int cz = z0; cz <= z1; cz++) {
                for (int cy = y0; cy <= y1; cy++) {
                    for (int cx = x0; cx <= x1; cx++) {
                        int c = base >= 0 ? pages[base + HeapTerrain.local(cx, cy, cz)] & 0xFF : terrain(cx, cy, cz);
                        if (c != CellClass.AIR) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        int rank(int x, int y, int z) {
            return ((z - lo[2]) * n[1] + (y - lo[1])) * n[0] + (x - lo[0]);
        }

        int at(int x, int y, int z) {
            int lx = x - lo[0], ly = y - lo[1], lz = z - lo[2];
            if (Integer.compareUnsigned(lx, n[0]) < 0 & Integer.compareUnsigned(ly, n[1]) < 0
                    & Integer.compareUnsigned(lz, n[2]) < 0) {
                return cell[(lz * n[1] + ly) * n[0] + lx] & 0xFF;
            }
            return terrain(x, y, z);
        }

        int atC() {
            return at(c[0], c[1], c[2]);
        }
    }

    /**
     * Inputs a body may carry and still be simulated; anything else (NaN, +-Inf,
     * 1e300, +-3e9) is deferred before any arithmetic, as in the native kernel.
     */
    static final double POS_LIMIT = 1.0e8;
    static final double VEL_LIMIT = 1.0e7;
    static final double SIZE_LIMIT = 1.0e4;
    static final double INT_LO = -1073741824.0;
    static final double INT_HI = 1073741823.0;

    static boolean within(double v, double limit) {
        return Math.abs(v) <= limit; // false for NaN
    }

    /** Clamped to [INT_MIN/2, INT_MAX/2] before the cast (NaN -> INT_MIN/2), exactly like the native kernel. */
    static double clampInt(double v) {
        double lo = v > INT_LO ? v : INT_LO; // NaN -> INT_LO
        return lo < INT_HI ? lo : INT_HI;
    }

    static int ifloor(double v) {
        return (int) Math.floor(clampInt(v));
    }

    static int iceil(double v) {
        return (int) Math.ceil(clampInt(v));
    }

    static boolean solid(int cell) {
        return cell != CellClass.AIR && cell != CellClass.COMPLEX;
    }

    /**
     * VoxelShape.collide for every full cube in the list, along axis {@code a}.
     * Nearest layer first: the first layer with a solid cube in the footprint
     * decides (vanilla takes min/max over all cubes, the same value). The
     * |d| &lt; EPS snap reproduces Shapes.collide's check at the top of each
     * list iteration: it fires when any shape follows the first cube that
     * brought d within EPS of zero.
     */
    static double sweep(Local l, int a, double d, double[] lo, double[] hi) {
        if (Math.abs(d) < EPS) {
            return 0.0;
        }
        int p = a == 0 ? 1 : 0;
        int q = a == 2 ? 1 : 2;
        int p0 = (int) Math.floor(lo[p] + EPS), p1 = (int) Math.floor(hi[p] - EPS);
        int q0 = (int) Math.floor(lo[q] + EPS), q1 = (int) Math.floor(hi[q] - EPS);
        if (p0 > p1 | q0 > q1) {
            return d;
        }
        boolean up = d > 0.0;
        int cc = up ? (int) Math.floor(hi[a] - EPS) + 1 : (int) Math.floor(lo[a] + EPS) - 1;
        int stop = up ? l.lo[a] + l.n[a] - 1 : l.lo[a];
        int step = up ? 1 : -1;
        int[] c = l.c;
        for (; up ? cc <= stop : cc >= stop; cc += step) {
            int first = NO_RANK;
            c[a] = cc;
            for (int pp = p0; pp <= p1; pp++) {
                c[p] = pp;
                for (int qq = q0; qq <= q1; qq++) {
                    c[q] = qq;
                    if (solid(l.atC())) {
                        first = Math.min(l.rank(c[0], c[1], c[2]), first);
                    }
                }
            }
            if (first != NO_RANK) {
                double face = up ? (double) cc - hi[a] : (double) (cc + 1) - lo[a];
                double nd = up ? (face < d ? face : d) : (face > d ? face : d);
                if (Math.abs(nd) < EPS && first < l.lastRank) {
                    return 0.0;
                }
                return nd;
            }
        }
        return d;
    }

    /**
     * Level.findSupportingBlock over the full cubes strictly intersecting the
     * box: nearest block centre to the entity position, ties to the greatest
     * BlockPos (Vec3i.compareTo: y, then z, then x). Result in {@code l.support}.
     */
    static boolean findSupport(Local l, double bx0, double by0, double bz0, double bx1, double by1, double bz1,
                               double px, double py, double pz) {
        return TerrainQuery.nearestSolid(l.cells, false, bx0, by0, bz0, bx1, by1, bz1, px, py, pz, l.support)
                == TerrainQuery.FOUND;
    }

    private static boolean defer(HeapBodyBatch b, int i, int deferredFlags) {
        b.flags[i] = deferredFlags;
        return true;
    }

    /** One body, one tick, between gravity and drag. Returns true when deferred to vanilla. */
    static boolean collideBody(HeapBodyBatch b, int i, int mode, Local l) {
        int flags = b.flags[i];
        int phase = (flags >>> BodyFlags.PHASE_SHIFT) & 3;
        int nextPhase = ((phase + 1) & 3) << BodyFlags.PHASE_SHIFT;

        double x = b.px[i], y = b.py[i], z = b.pz[i];
        double vx = b.vx[i], vy = b.vy[i], vz = b.vz[i];
        double hw = b.halfWidth[i], h = b.height[i];
        boolean onGround = (flags & BodyFlags.ON_GROUND) != 0;
        boolean mayChange = vx != 0.0 | vy != 0.0 | vz != 0.0 | b.gravity[i] != 0.0;

        int deferredFlags = (flags & ~(BodyFlags.DEFERRED | BodyFlags.MOVED | BodyFlags.HELD | BodyFlags.PHASE_MASK))
                | BodyFlags.DEFERRED | nextPhase;

        // Non-finite or out-of-range state: vanilla handles it, nothing else is read.
        if (!(within(x, POS_LIMIT) & within(y, POS_LIMIT) & within(z, POS_LIMIT)
                & within(vx, VEL_LIMIT) & within(vy, VEL_LIMIT) & within(vz, VEL_LIMIT)
                & within(hw, SIZE_LIMIT) & within(h, SIZE_LIMIT))) {
            return defer(b, i, deferredFlags);
        }

        // After the range checks, only belowOffset can need a clamped floor.
        double x0 = x - hw, x1 = x + hw, y0 = y, y1 = y + h, z0 = z - hw, z1 = z + hw;

        // ItemEntity: moves only if !onGround || horizontalDistanceSqr() > 1.0E-5F || (tickCount + id) % 4 == 0
        if ((flags & BodyFlags.THROTTLE_RESTING) != 0 && onGround && !(vx * vx + vz * vz > HOLD_SPEED_SQR) && phase != 0) {
            // noPhysics is decided before that test: a box overlapping a block pushes the
            // item out (moveTowardsClosestSpace), which may make it move this tick.
            if (l.boxBlocked((int) Math.floor(x0 + EPS), (int) Math.floor(y0 + EPS), (int) Math.floor(z0 + EPS),
                    (int) Math.ceil(x1 - EPS) - 1, (int) Math.ceil(y1 - EPS) - 1, (int) Math.ceil(z1 - EPS) - 1)) {
                return defer(b, i, deferredFlags);
            }
            b.flags[i] = (flags & ~(BodyFlags.DEFERRED | BodyFlags.MOVED | BodyFlags.PHASE_MASK))
                    | BodyFlags.HELD | nextPhase | (mayChange ? BodyFlags.MOVED : 0);
            return false;
        }
        double mx = vx, my = vy, mz = vz;

        // AABB.expandTowards
        double e0x = x0 + (mx < 0.0 ? mx : 0.0), e0y = y0 + (my < 0.0 ? my : 0.0), e0z = z0 + (mz < 0.0 ? mz : 0.0);
        double e1x = x1 + (mx > 0.0 ? mx : 0.0), e1y = y1 + (my > 0.0 ? my : 0.0), e1z = z1 + (mz > 0.0 ? mz : 0.0);
        l.lo[0] = (int) Math.floor(e0x);
        l.lo[1] = (int) Math.floor(e0y);
        l.lo[2] = (int) Math.floor(e0z);
        // Each axis on its own BEFORE the product: three spans of a few million
        // blocks multiply past 2^63 and wrap (2^22 * 2^21 * 2^21 = 2^64 -> 0),
        // which passed the MAX_CELLS test and made the gather index past l.cell.
        int spanX = (int) Math.ceil(e1x) - l.lo[0];
        int spanY = (int) Math.ceil(e1y) - l.lo[1];
        int spanZ = (int) Math.ceil(e1z) - l.lo[2];
        if (spanX > MAX_CELLS | spanY > MAX_CELLS | spanZ > MAX_CELLS) {
            return defer(b, i, deferredFlags);
        }
        l.n[0] = Math.max(0, spanX);
        l.n[1] = Math.max(0, spanY);
        l.n[2] = Math.max(0, spanZ);
        // At most MAX_CELLS^3 here, so the product cannot overflow; the gather
        // below runs exactly `cells` <= MAX_CELLS iterations.
        int cells = l.n[0] * l.n[1] * l.n[2];
        if (cells > MAX_CELLS) {
            return defer(b, i, deferredFlags);
        }

        // Gather. Anything not modelled exactly in the swept region defers the body.
        l.lastRank = NO_RANK;
        int k = 0;
        int base = cells > 0
                ? l.singlePage(l.lo[0], l.lo[1], l.lo[2], l.lo[0] + l.n[0] - 1, l.lo[1] + l.n[1] - 1, l.lo[2] + l.n[2] - 1)
                : -1;
        if (base >= 0) {
            // Walk x, y, z in rank order through a page stored x, z, y.
            int index = base + HeapTerrain.local(l.lo[0], l.lo[1], l.lo[2]);
            int cx = 0, cy = 0;
            for (; k < cells; k++) {
                byte c = l.pages[index];
                if (c == (byte) CellClass.COMPLEX) {
                    return defer(b, i, deferredFlags);
                }
                l.cell[k] = c;
                l.lastRank = c != 0 ? k : l.lastRank;
                boolean wrapX = ++cx == l.n[0];
                cx = wrapX ? 0 : cx;
                cy += wrapX ? 1 : 0;
                boolean wrapY = cy == l.n[1];
                cy = wrapY ? 0 : cy;
                index += 1 + (wrapX ? 256 - l.n[0] : 0) + (wrapY ? 16 - 256 * l.n[1] : 0);
            }
        } else {
            for (int cz = 0; cz < l.n[2]; cz++) {
                for (int cy = 0; cy < l.n[1]; cy++) {
                    for (int cx = 0; cx < l.n[0]; cx++, k++) {
                        int c = l.terrain(l.lo[0] + cx, l.lo[1] + cy, l.lo[2] + cz);
                        if (c == CellClass.COMPLEX) {
                            return defer(b, i, deferredFlags);
                        }
                        l.cell[k] = (byte) c;
                        l.lastRank = c != 0 ? k : l.lastRank;
                    }
                }
            }
        }

        // ItemEntity: noPhysics = !level.noCollision(this, box.deflate(1.0E-7)) -> moveTowardsClosestSpace
        boolean anySolid = l.lastRank != NO_RANK;
        if (anySolid) {
            for (int cz = (int) Math.floor(z0 + EPS); cz <= (int) Math.ceil(z1 - EPS) - 1; cz++) {
                for (int cy = (int) Math.floor(y0 + EPS); cy <= (int) Math.ceil(y1 - EPS) - 1; cy++) {
                    for (int cx = (int) Math.floor(x0 + EPS); cx <= (int) Math.ceil(x1 - EPS) - 1; cx++) {
                        if (solid(l.at(cx, cy, cz))) {
                            return defer(b, i, deferredFlags);
                        }
                    }
                }
            }
        }

        // Entity.collideWithShapes: Y, then the larger horizontal axis last.
        double dx = mx, dy = my, dz = mz;
        if (anySolid && mx * mx + my * my + mz * mz != 0.0) {
            double[] lo = l.boxLo;
            double[] hi = l.boxHi;
            lo[0] = x0;
            lo[1] = y0;
            lo[2] = z0;
            hi[0] = x1;
            hi[1] = y1;
            hi[2] = z1;
            if (dy != 0.0) {
                dy = sweep(l, 1, dy, lo, hi);
                if (dy != 0.0) {
                    lo[1] += dy;
                    hi[1] += dy;
                }
            }
            boolean zFirst = Math.abs(dx) < Math.abs(dz);
            if (zFirst && dz != 0.0) {
                dz = sweep(l, 2, dz, lo, hi);
                if (dz != 0.0) {
                    lo[2] += dz;
                    hi[2] += dz;
                }
            }
            if (dx != 0.0) {
                dx = sweep(l, 0, dx, lo, hi);
                if (!zFirst && dx != 0.0) {
                    lo[0] += dx;
                    hi[0] += dx;
                }
            }
            if (!zFirst && dz != 0.0) {
                dz = sweep(l, 2, dz, lo, hi);
            }
        }

        // Entity.move
        double movedSqr = dx * dx + dy * dy + dz * dz;
        double nx = x, ny = y, nz = z;
        boolean apply = (mode & PhysicsMode.RULE_SMALL_MOVES) != 0
                ? movedSqr > MIN_MOVE_SQR || (mx * mx + my * my + mz * mz) - movedSqr < MIN_MOVE_SQR
                : movedSqr > MIN_MOVE_SQR;
        if (apply) {
            nx = x + dx;
            ny = y + dy;
            nz = z + dz;
        }
        boolean hitX = !(Math.abs(dx - mx) < MTH_EQUAL_EPS);
        boolean hitZ = !(Math.abs(dz - mz) < MTH_EQUAL_EPS);
        boolean vColl = my != dy;
        boolean ground = vColl && my < 0.0;

        // checkSupportingBlock / getOnPos, on the bounding box rebuilt by setPos
        double bx0 = nx - hw, bx1 = nx + hw, by0 = ny, bz0 = nz - hw, bz1 = nz + hw;
        int[] sup = l.support;
        sup[0] = 0;
        sup[1] = 0;
        sup[2] = 0;
        boolean hasSupport = false;
        boolean noBlocks = false;
        if (ground) {
            hasSupport = findSupport(l, bx0, by0 - SUPPORT_EPS, bz0, bx1, by0, bz1, nx, ny, nz);
            if (!hasSupport && (flags & BodyFlags.GROUND_NO_BLOCKS) == 0) {
                hasSupport = findSupport(l, bx0 - dx, by0 - SUPPORT_EPS, bz0 - dz, bx1 - dx, by0, bz1 - dz, nx, ny, nz);
            }
            noBlocks = !hasSupport;
        }

        // getOnPosLegacy: only the default updateEntityAfterFallOn / stepOn / fallOn is modelled.
        if (vColl) {
            int c = hasSupport
                    ? l.at(sup[0], (int) Math.floor(ny - ON_POS_LEGACY), sup[2])
                    : l.at((int) Math.floor(nx), (int) Math.floor(ny - ON_POS_LEGACY), (int) Math.floor(nz));
            if (c == CellClass.COMPLEX) {
                return defer(b, i, deferredFlags);
            }
        }

        // getBlockPosBelowThatAffectsMyMovement: its friction on the ground, and
        // its getSpeedFactor always -- Entity.move applies the speed factor of
        // the block below even mid-air (soul sand, honey: COMPLEX). Items look
        // almost a whole block down (getOnPos(0.999999F)).
        double belowY = ny - b.belowOffset[i];
        int below = hasSupport
                ? l.at(sup[0], ifloor(belowY), sup[2])
                : l.at((int) Math.floor(nx), ifloor(belowY), (int) Math.floor(nz));
        if (below == CellClass.COMPLEX) {
            return defer(b, i, deferredFlags);
        }
        double factorH = b.dragAirH[i];
        if (ground) {
            factorH = l.friction[below] * (float) b.groundScale[i];
        }

        // Commit
        b.px[i] = nx;
        b.py[i] = ny;
        b.pz[i] = nz;
        if (hitX | hitZ) {
            b.vx[i] = hitX ? 0.0 : vx;
            b.vz[i] = hitZ ? 0.0 : vz;
        }
        if (vColl) {
            b.vy[i] = vy * 0.0; // Block.updateEntityAfterFallOn: multiply(1.0, 0.0, 1.0)
        }
        l.factorH = factorH;
        l.factorV = b.dragV[i];
        int touching = (ground ? BodyFlags.ON_GROUND : 0)
                | ((hitX | hitZ) ? BodyFlags.H_COLLISION : 0)
                | (vColl ? BodyFlags.V_COLLISION : 0);
        // One that only stopped touching something has news for its entity too.
        boolean changed = nx != x | ny != y | nz != z | mayChange
                | (flags & (BodyFlags.ON_GROUND | BodyFlags.H_COLLISION | BodyFlags.V_COLLISION)) != touching;
        b.flags[i] = (flags & ~(BodyFlags.OUT_MASK | BodyFlags.ON_GROUND | BodyFlags.GROUND_NO_BLOCKS | BodyFlags.PHASE_MASK))
                | nextPhase
                | touching
                | (noBlocks ? BodyFlags.GROUND_NO_BLOCKS : 0)
                | (changed ? BodyFlags.MOVED : 0);
        return false;
    }

    // ------------------------------------------------------------ broadphase

    /** The high bits are folded in: a bucket is the low ones, which cells a power of two apart would all share. */
    static int hashCell(int x, int y, int z) {
        int h = (x * 73856093) ^ (y * 19349663) ^ (z * 83492791);
        return h ^ (h >>> 15);
    }

    // For small scattered batches, ruling out every pair costs less than 27 probes per body.
    private static boolean possiblePair(double[] x, double[] z, double[] hw, int count, double margin) {
        for (int i = 0; i < count - 1; i++) {
            double x0 = x[i] - hw[i] - margin, x1 = x[i] + hw[i] + margin;
            double z0 = z[i] - hw[i] - margin, z1 = z[i] + hw[i] + margin;
            for (int j = i + 1; j < count; j++) {
                if (x0 < x[j] + hw[j] && x1 > x[j] - hw[j] && z0 < z[j] + hw[j] && z1 > z[j] - hw[j]) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Same bucket chains and visiting order as cp_broadphase.inc. */
    static int broadphase(HeapBodyBatch b, int count, double margin, int[] pairs, int pairCapacity,
                          boolean stopAtCapacity) {
        if (count < 2) {
            return 0;
        }
        double[] px = b.px, py = b.py, pz = b.pz, hw = b.halfWidth, hh = b.height;
        int[] next = b.next, seen = b.seen, buckets = b.buckets;

        double maxExt = 0.0;
        for (int i = 0; i < count; i++) {
            double w = hw[i] + hw[i];
            double e = w > hh[i] ? w : hh[i];
            maxExt = e > maxExt ? e : maxExt;
        }
        double cell = maxExt + margin;
        if (!(cell > 0.0)) {
            return 0;
        }
        if (cell < MIN_CELL) {
            cell = MIN_CELL;
        }
        // Neighbours are at most one cell apart, but only if rounding does not push one of them over an edge: at
        // the 2^30 cells that a coordinate can have, that is some 2^-22 of a cell.
        double inv = 1.0 / (cell * CELL_SLACK);

        // For the bodies there are, not for all that there is room for: every call goes over all of it.
        int bucketsN = BodyLayout.bucketCount(count);
        int mask = bucketsN - 1;
        if (count <= 32 && !possiblePair(px, pz, hw, count, margin)) {
            return 0;
        }
        // Prepend in reverse slot order. Links are slot + 1, zero ends the chain.
        java.util.Arrays.fill(buckets, 0, bucketsN, 0);
        for (int i = count - 1; i >= 0; i--) {
            int h = hashCell(ifloor((px[i] - hw[i]) * inv), ifloor(py[i] * inv), ifloor((pz[i] - hw[i]) * inv)) & mask;
            next[i] = buckets[h];
            buckets[h] = i + 1;
            seen[i] = -1;
        }

        // Stopping: at the (pairCapacity + 1)-th pair, one past what fits, so
        // the caller still learns the list was cut (as cp_broadphase).
        long stopAt = stopAtCapacity ? (long) pairCapacity + 1 : Long.MAX_VALUE;
        long found = 0;
        for (int i = 0; i < count - 1; i++) {
            double ax0 = px[i] - hw[i] - margin, ax1 = px[i] + hw[i] + margin;
            double ay0 = py[i] - margin, ay1 = py[i] + hh[i] + margin;
            double az0 = pz[i] - hw[i] - margin, az1 = pz[i] + hw[i] + margin;
            int cx = ifloor((px[i] - hw[i]) * inv), cy = ifloor(py[i] * inv), cz = ifloor((pz[i] - hw[i]) * inv);
            // Drop i so only j > i remain. Each nonempty bucket has a unique head.
            buckets[hashCell(cx, cy, cz) & mask] = next[i];
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int bucket = hashCell(cx + dx, cy + dy, cz + dz) & mask;
                        int head = buckets[bucket] - 1;
                        if (head < 0 || seen[head] == i) {
                            continue;
                        }
                        seen[head] = i;
                        for (int j = head; j >= 0; j = next[j] - 1) {
                            double bx0 = px[j] - hw[j], bx1 = px[j] + hw[j];
                            double bz0 = pz[j] - hw[j], bz1 = pz[j] + hw[j];
                            boolean overlap = ax0 < bx1 & ax1 > bx0 & ay0 < py[j] + hh[j] & ay1 > py[j]
                                    & az0 < bz1 & az1 > bz0;
                            if (overlap) {
                                if (found < pairCapacity) {
                                    pairs[(int) (2 * found)] = i;
                                    pairs[(int) (2 * found + 1)] = j;
                                }
                                if (++found == stopAt) {
                                    return (int) Math.min(found, Integer.MAX_VALUE);
                                }
                            }
                        }
                    }
                }
            }
        }
        return (int) Math.min(found, Integer.MAX_VALUE);
    }
}
