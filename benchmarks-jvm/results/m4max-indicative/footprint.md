# Retained-heap footprint (JOL), n = 229376 entries

Bytes per entry — each map pre-sized in its own units for the same entry count `n` (loads differ by each map's resize policy; capacity slack is included in the footprint).
Ratio is versus the boxed `HashMap` baseline (higher = more compact).

| impl | Long→Long B/entry | vs HashMap | Int→Int B/entry | vs HashMap |
|------|-------------------|-----------|-----------------|-----------|
| OURS     |    19 | 4.68x |    10 | 7.30x |
| HASH_MAP |    89 | 1.00x |    73 | 1.00x |
| FASTUTIL |    36 | 2.47x |    18 | 4.06x |
| HPPC     |    36 | 2.47x |    18 | 4.06x |
| ECLIPSE  |    36 | 2.47x |    18 | 4.06x |
| AGRONA   |    36 | 2.47x |    18 | 4.06x |
