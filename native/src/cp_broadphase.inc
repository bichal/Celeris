// Same chains and visit order as JavaPhysicsKernel.broadphase. Included per
// ISA so the hash can use single-instruction floors where available.
// Arguments are validated by cp_broadphase (cp_api.cpp).

constexpr double MIN_CELL = 0.0625;

constexpr double CELL_SLACK = 1.000001;

// The high bits are folded in: a bucket is the low ones, which cells a power of two apart would all share.
inline uint32_t hash_cell(int32_t x, int32_t y, int32_t z) {
    const uint32_t h = ((uint32_t) x * 73856093u) ^ ((uint32_t) y * 19349663u) ^ ((uint32_t) z * 83492791u);
    return h ^ (h >> 15);
}

// For small scattered batches, ruling out every pair costs less than 27 probes per body.
inline bool possible_pair(const double* x, const double* z, const double* hw, int32_t count, double margin) {
    for (int32_t i = 0; i < count - 1; i++) {
        const double x0 = x[i] - hw[i] - margin, x1 = x[i] + hw[i] + margin;
        const double z0 = z[i] - hw[i] - margin, z1 = z[i] + hw[i] + margin;
        for (int32_t j = i + 1; j < count; j++) {
            if (x0 < x[j] + hw[j] && x1 > x[j] - hw[j] && z0 < z[j] + hw[j] && z1 > z[j] - hw[j]) return true;
        }
    }
    return false;
}

inline int32_t broadphase_impl(void* bodies, int32_t capacity, int32_t count, int32_t* buckets, int32_t buckets_n,
                               double margin, int32_t* pairs, int32_t pair_capacity, int32_t flags) {
    const Columns C = columns(bodies, capacity);
    const double* px = C.f[CP_POS_X];
    const double* py = C.f[CP_POS_Y];
    const double* pz = C.f[CP_POS_Z];
    const double* hw = C.f[CP_HALF_WIDTH];
    const double* hh = C.f[CP_HEIGHT];
    uint32_t* next = C.u[CP_CELL_HASH];
    uint32_t* seen = C.u[CP_SORTED];

    // Cell edge >= largest extent + margin: two overlapping bodies then have
    // min corners less than one cell apart, so the 27-cell neighbourhood of
    // the min corner is enough.
    double max_ext = 0.0;
    for (int32_t i = 0; i < count; i++) {
        const double w = hw[i] + hw[i];
        const double e = w > hh[i] ? w : hh[i];
        max_ext = e > max_ext ? e : max_ext;
    }
    double cell = max_ext + margin;
    if (!(cell > 0.0)) {
        return 0;
    }
    if (cell < MIN_CELL) cell = MIN_CELL;
    // Neighbours are at most one cell apart, but only if rounding does not push one of them over an edge: at
    // the 2^30 cells that a coordinate can have, that is some 2^-22 of a cell.
    const double inv = 1.0 / (cell * CELL_SLACK);

    if (count <= 32 && !possible_pair(px, pz, hw, count, margin)) return 0;

    // Prepend in reverse slot order. Links are slot + 1, zero ends the chain.
    const uint32_t mask = (uint32_t) buckets_n - 1u;
    std::memset(buckets, 0, sizeof(int32_t) * (size_t) buckets_n);
    for (int32_t i = count - 1; i >= 0; i--) {
        const uint32_t h = hash_cell(ifloor((px[i] - hw[i]) * inv), ifloor(py[i] * inv), ifloor((pz[i] - hw[i]) * inv)) & mask;
        next[i] = (uint32_t) buckets[h];
        buckets[h] = i + 1;
        seen[i] = UINT32_MAX;
    }

    // With STOP_AT_CAPACITY the scan ends at the (pair_capacity + 1)-th pair:
    // one past what fits, so the caller still learns the list was cut.
    const int64_t stop_at = (flags & CP_BROADPHASE_STOP_AT_CAPACITY) ? (int64_t) pair_capacity + 1 : INT64_MAX;
    int64_t found = 0;
    for (int32_t i = 0; i < count - 1; i++) {
        const double ax0 = px[i] - hw[i] - margin, ax1 = px[i] + hw[i] + margin;
        const double ay0 = py[i] - margin, ay1 = py[i] + hh[i] + margin;
        const double az0 = pz[i] - hw[i] - margin, az1 = pz[i] + hw[i] + margin;
        const int32_t cx = ifloor((px[i] - hw[i]) * inv), cy = ifloor(py[i] * inv), cz = ifloor((pz[i] - hw[i]) * inv);
        // Drop i so only j > i remain. Each nonempty bucket has a unique head.
        buckets[hash_cell(cx, cy, cz) & mask] = (int32_t) next[i];
        for (int32_t dz = -1; dz <= 1; dz++) {
            for (int32_t dy = -1; dy <= 1; dy++) {
                for (int32_t dx = -1; dx <= 1; dx++) {
                    const uint32_t b = hash_cell(cx + dx, cy + dy, cz + dz) & mask;
                    const int32_t head = buckets[b] - 1;
                    if (head < 0 || seen[head] == (uint32_t) i) continue;
                    seen[head] = (uint32_t) i;
                    for (int32_t j = head; j >= 0; j = (int32_t) next[j] - 1) {
                        const double bx0 = px[j] - hw[j], bx1 = px[j] + hw[j];
                        const double bz0 = pz[j] - hw[j], bz1 = pz[j] + hw[j];
                        const bool overlap = (ax0 < bx1) & (ax1 > bx0) & (ay0 < py[j] + hh[j]) & (ay1 > py[j])
                                & (az0 < bz1) & (az1 > bz0);
                        if (overlap) {
                            if (found < pair_capacity) {
                                pairs[2 * found] = i;
                                pairs[2 * found + 1] = j;
                            }
                            if (++found == stop_at) {
                                return found > 0x7FFFFFFF ? 0x7FFFFFFF : (int32_t) found;
                            }
                        }
                    }
                }
            }
        }
    }
    return found > 0x7FFFFFFF ? 0x7FFFFFFF : (int32_t) found;
}
