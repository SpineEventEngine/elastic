# Retained-heap footprint (JOL), n = 229376 entries

Bytes per entry (rounded to 0.1 for display) — each map pre-sized in its own units for the same entry count `n` (loads differ by each map's resize policy; capacity slack is included in the footprint).
Ratio is versus the boxed `HashMap` baseline, computed from the **exact** retained byte totals (higher = more compact), so display rounding never inflates it.

| impl     | Long→Long B/entry | vs HashMap | Int→Int B/entry | vs HashMap |
|----------|-------------------|------------|-----------------|------------|
| OURS     | 19.4              | 4.59x      | 10.3            | 7.11x      |
| HASH_MAP | 89.1              | 1.00x      | 73.1            | 1.00x      |
| FASTUTIL | 36.6              | 2.44x      | 18.3            | 4.00x      |
| HPPC     | 36.6              | 2.44x      | 18.3            | 4.00x      |
| ECLIPSE  | 36.6              | 2.44x      | 18.3            | 4.00x      |
| AGRONA   | 36.6              | 2.44x      | 18.3            | 4.00x      |
