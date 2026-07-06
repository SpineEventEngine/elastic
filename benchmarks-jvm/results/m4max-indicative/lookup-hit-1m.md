# `lookupHit` at 1M — indicative (NOT authoritative)

**Indicative single-machine numbers, unpinned hardware, 1–2 JMH forks.** Absolute
values are not citable (Apple Silicon turbo / P-E scheduling is not controllable —
see `environment.txt`). What is robust here is the **ratio between distributions**,
whose effect dwarfs the run-to-run noise. Regenerate absolute numbers on pinned
hardware with `../../run-matrix.sh`.

`LongLongMatrixBenchmark.lookupHit`, `size=1000000`, `AverageTime` (ns per full sweep
of 1M random-access lookups):

| `dist`      |  `OURS` | `FASTUTIL` | `HPPC` | `ECLIPSE` | `AGRONA` | `HASH_MAP` |
|-------------|--------:|-----------:|-------:|----------:|---------:|-----------:|
| `DENSE`     |  9.9 ms |     7.7 ms | 8.7 ms |    2.0 ms |   8.4 ms |    14.3 ms |
| `CLUSTERED` | 10.2 ms |      36 ms |      — |     13 ms |        — |          — |

**Reading it.** On dense keys Eclipse's weak spread keeps `0..n-1` contiguous and
cache-resident, so it wins; on clustered keys (low bits zeroed) that same weak spread
produces long probe chains and it degrades ~6×, and fastutil ~5×. `OURS` is flat
across distributions (its `fmix64` finalizer scatters strided keys as well as dense
ones) and becomes the **fastest** map under adversarial keys. A dense-only benchmark
would have inverted this conclusion.

The `—` cells were not run in this indicative slice; the full matrix
(`run-matrix.sh`) sweeps every `impl × dist × op × size`.
