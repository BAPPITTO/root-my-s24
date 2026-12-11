# Run-log analysis: S9280 DZF2 success vs OneUI7 BYH7 failure

> Analysis date: 2026-08-22
> Original logs: <code>07_&#x53D1;&#x5E03;&#x7269;/run_logs/</code> (S9280_DZF2_success.txt / BYH7_e1q_fail.txt)
> Summary: The complete S9280 DZF2 chain was verified (attempt 2/30 succeeded); BYH7 fails at **`anon_pipe_buf_ops` feature matching within the pipe page (cache gate)**. The `pipe_buffer` structure layout differs from DZF2; verify structure offsets against 6.1.99 BTF.

---

## 1. S9280 DZF2 success log (baseline)

Device: mainland China SM-S9280, `S9280ZCS6DZF2`, kernel 6.1.145-android14-11-3254743
Result: **attempt 2/30 succeeded**, completing KernelSU late-load with exit=0

### 1.1 Success chain (mapped line by line to the ADAPTATION_GUIDE stage map)

```
[+] preload supervisor pid=12953 attempts=30 base_delay=20000 p0_timeout=45 timeout=120
[+] exploit attempt=1/30 pid=18763 delay=50000 p0_offset=scan
    → slide-kaslr-ok source=tracefs slide=000a0000
    → pipe page / mm leak normal
    → app fops slide attempt=1/1 triggered=0 verified=0   ← probabilistic race failure (expected)
[-] exploit attempt=1/30 failed status=1

[+] exploit attempt=2/30 pid=29171 delay=50000 p0_offset=0xa0000
    → slide-kaslr-ok source=forced (reusing KASLR result from attempt1)
    → [*] mm leaked=ffffff8a6b6dc400 object_index=17
    → [*] S928 bank bucket=17 lock=0x52a0 task=0x1000 mode=0
    → [*] sk_buff reclaim sends=16/16 mode=0
    → [*] kernel page prepare mode=0 attempt=1/2 elapsed_ms=9483
    → [*] stage=verifying-kernel-access
    → [*] cfi write ret=35 / cfi read ret=35            ← CFI verification passed
    → [*] pipe caches normal1k/2k cgroup1k/2k selected=cgroup2k 0xffffff8001cf7100
    → [*] pipe page idx=0 ... cache18=0xffffff8001cf6800 type=ffffffff match=1  ← feature match
    → [*] phys step pipe probe found=1 pipebuf=... idx=90
    → [*] phys step probed read/write done ok=1
    → [*] root direct start uid=2000 fd=3
    → [*] root umh queued wq=... work=... writes=1/1/1/1/1
    → [*] root umh result wake=1 complete=1 retval=0 socket=1   ← ★ root succeeded
    → [+] pipe physrw pid=29171 done=1 root=1 rw64=1/1 uid=2000->0
    → [+] stability keeper pid=10314 retaining reclaimed kernel pages
    → [+] exploit completed attempt=2/30
✔ Temporary root obtained!
ksud late-load: exit=0 → KernelSU driver loaded
```

### 1.2 Key findings

1. **The first failure was a race, not a configuration error**: attempt 1's `app fops slide triggered=0` is a probabilistic race failure. The KASLR result (slide=0xa0000) is reused in attempt 2 (`source=forced`), as designed.
2. **S9280 pipe page signature**: `cache18=0xffffff8001cf6800` (the normal2k address in pipe caches), `cache10=dead000000000122` (poison value), `type=ffffffff`, and `match=1`—these features locate the `pipe_buffer` array within a 4K page.
3. **Bank location from the mm leak**: `object_index=17` → `S928 bank bucket=17 lock=0x52a0`, matching the bank configuration in `target.h`.
4. **The root stage completed successfully**: workqueue injection (`writes=1/1/1/1/1`) → UMH result `retval=0 socket=1` → `uid=2000->0`; **no worklist race panic occurred** (the screen turned off automatically during the run).

---

## 2. OneUI7 BYH7 failure log (comparison)

Device: mainland China SM-S9210, `S9210ZCU4BYH7`, kernel 6.1.99-android14-11-2370239
Result: attempt 1 failed due to a race; attempt 2 passed CFI but **failed the pipe page cache gate**, so root was not obtained.

### 2.1 Failure chain

```
[+] exploit attempt=1/30 pid=15135 p0_offset=scan
    → slide-kaslr-ok source=tracefs slide=00000000
    → app fops slide triggered=0 verified=0   ← race failure (expected)
[-] exploit attempt=1/30 failed

[+] exploit attempt=2/30 pid=24149 p0_offset=0x0
    → slide-kaslr-ok source=forced
    → [*] mm leaked=... object_index=28
    → [-] S928 lock bucket rejected=28 max=27 mode=0   ← Note: out-of-range object_index was rejected
    → [-] prepare_kernel_page retry 1/2
    → [*] mm leaked=... object_index=5 → S928 bank bucket=5 lock=0x22a0
    → [*] kernel page prepare attempt=2/2 elapsed_ms=6373
    → [*] stage=verifying-kernel-access
    → [*] cfi write ret=35 / cfi read ret=35          ← CFI passed (same as DZF2)
    → [*] pipe caches ... selected=0xffffff8001cf7100
    → [*] pipe page idx=0..7 cache08/cache18 unexpected, type=ffffff7f/ffffffff match=0
    → [-] phys step cache gate failed slab=0000000000000000 want=0xffffff8001cf7100
    → [*] app fops slide attempt=1/1 triggered=1 verified=0 step=8
[-] exploit attempt=2/30 failed status=1
```

### 2.2 Failure root-cause analysis

**The failure is in `pipe_buffer` feature matching within the pipe page, not in the CFI/root stage**:

| Checkpoint | S9280 (6.1.145) | BYH7 (6.1.99) | Conclusion |
|---|---|---|---|
| KASLR slide | 0xa0000 | 0x0 | Normal (0 is valid) |
| CFI write/read | ret=35 | ret=35 | **Match** |
| pipe caches selected | cgroup2k 0xffffff8001cf7100 | Same | Match |
| pipe page idx=0 cache18 | 0xffffff8001cf6800 (=normal2k) | 0x0 | **BYH7 mismatch** |
| pipe page idx=0 cache10 | dead000000000122 (poison) | fffffffe... garbage value | **BYH7 offset read is incorrect** |
| pipe page idx=0 type | ffffffff (match=1) | ffffffff (match=0) | **No matches in all 8 BYH7 page scan indices** |

**Initial assessment**: The **field offsets/array stride of `pipe_buffer` within the page differ between BYH7 and DZF2** (6.1.99 vs 6.1.145). The exploit reads the BYH7 pipe page using the DZF2 layout, treating unrelated memory as `cache18`/`cache10`, which causes feature matching to fail. This agrees with the prediction in section 5 of `byh7-target-complete.md` ("the structure layout may differ between 6.1.99 and 6.1.145; if a real device does not reach the expected stage, check BTF layout first").

**Secondary point**: The first `mm leaked object_index=28` in attempt 2 was rejected as out of range (`max=27`), indicating a slight difference in mm allocation layout between BYH7 and DZF2 (this may simply have been an allocation that landed in a higher-order slab). Retrying succeeded with `object_index=5`. This is a non-fatal difference that can be bypassed by retrying.

### 2.3 Root-cause correction (2026-08-22, cross-check with SM-S9380 porting experience)

**More precise assessment: incorrect `struct page` field offsets (vmemmap address signature), rather than a general `pipe_buffer` layout mismatch.**

The SM-S9380 findings (<code>03_&#x53C2;&#x8003;&#x7814;&#x7A76;/SM-S9380_RMG_root_experience.md</code> §6) give a failure signature for the FOPS cache gate:

> Typical failure 2: `cache08=fffffffe24997a08` — a **vmemmap address** was read, indicating an incorrect struct page offset.

Compare with the BYH7 failure log:

```
[*] pipe page idx=0 page=ffffff889bb38000 head=fffffffe226ece00
    cache08=fffffffe208aac08 cache10=fffffffe2919de08 cache18=0 cache20=0 type=ffffff7f match=0
```

- `cache08=fffffffe208aac08` and `cache10=fffffffe2919de08` both **start with `fffffffe`, indicating vmemmap region addresses** → incorrect struct page field offset (vmemmap contents are being read as a slab_cache pointer)
- S9280 success comparison: `cache08=0000000000000000`, `cache18=ffffff8001cf6800` (normal kernel address) → correct offset

**Four offsets to check** (from the SM-S9380 ZG1 porting findings; verify independently for BYH7/6.1.99):

```
STRUCT_PAGE_SIZE              = 0x40
STRUCT_PAGE_COMPOUND_HEAD_OFF = 0x08
STRUCT_SLAB_CACHE_OFF         = 0x18
STRUCT_PAGE_TYPE_OFF          = 0x30
```

> **Note (disassembly verified 2026-08-22)**: Disassembly confirms that `STRUCT_SLAB_CACHE_OFF` is the same in **BYH7 and DZF2 (0x18, not the 0x08 used by SM-S9380 ZG1)**—both kernels use the identical instruction to write `page->slab_cache` in `new_slab` (`str x19, [x20, #0x18]`), and the sets of struct page offsets accessed by `new_slab`/`__slab_free` are nearly identical. SM-S9380 uses a different platform (pa3q) and kernel version, so its offsets cannot be applied directly to BYH7.

### 2.4 Further root-cause correction (after disassembly verification on 2026-08-22)

**BYH7 does not fail because of incorrect struct page offsets, but because of pipe-page reclamation state: the pipe page is not in the SLUB slab cache.**

Disassembly evidence: DZF2 and BYH7 use the same `new_slab` instruction to write `page->slab_cache` (`str x19, [x20, #0x18]`); the struct page layout is the same.

Log evidence (key observations):
- **BYH7 failure**: `cache08=fffffffe208aac08 cache10=fffffffe2919de08 cache18=0 type=ffffff7f match=0`
  - `cache08/cache10` start with `fffffffe` = **vmemmap region addresses** (the struct page array is in vmemmap) → characteristic of **buddy free-list pointers** (struct page addresses of adjacent pages on free_list)
  - `cache18=0` = the page's **slab_cache field is empty** → the page has been released to the buddy system and is **not in any kmalloc cache**
- **S9280 success**: `cache08=0 cache10=dead000000000122 cache18=ffffff8001cf6800 type=ffffffff match=1`
  - `cache10=dead000000000122` = SLUB poison value (filled by CONFIG_SLUB_DEBUG)
  - `cache18=normal2k cache address` = the page is a SLUB slab page ✓

**Conclusion**: After being released, the BYH7 pipe page returned to the buddy free list (or did not enter the target kmalloc-2k cache). The exploit cannot find a slab_cache match in the pipe page → cache gate failure. This is not an incorrect offset constant, but a **difference in the pipe-page reclaim/allocation path from DZF2** (possible causes: different pipe capacity causing the pipe_buffer array to land in a different kmalloc bucket; reclaim timing/allocator behavior; or cgroup cache ownership).

**Additional observation**: In BYH7 attempt2, the first `mm leaked object_index=28` was rejected as out of range (max=27), then retry succeeded with `object_index=5`—the mm allocation layout in 6.1.99 differs slightly from 6.1.145 (different slab bucket), but this is non-fatal and can be bypassed by retrying.

**Next verification steps** (in priority order):
1. Check which bucket the BYH7 `pipe_buffer` array actually uses: do settings such as `pipe-buffer-max` or the default pipe capacity (`PIPE_DEF_BUFFERS`) differ, and does the 32×64B=2KB pipe_buffer array still use kmalloc-2k?
2. Check whether BYH7 enables `CONFIG_SLUB_DEBUG`/poison (the logs show a poison value on S9280 but not on the BYH7 page) → possible reclaim/allocation path difference
3. Compare the actual allocation size in `kcalloc(pipe_bufs, sizeof(struct pipe_buffer))` within `alloc_pipe_info` (pipe initialization) on both kernels

> **Disassembly-verified findings** (2026-08-22):
> - `STRUCT_SLAB_CACHE_OFF=0x18` is the same in both kernels (the `new_slab` instruction that writes `page->slab_cache`, `str x19, [x20, #0x18]`, is identical)
> - `new_slab`/`__slab_free` access the same struct page offsets; the struct page layout is identical
> - The instruction sequence that allocates the pipe_buffer array in `alloc_pipe_info` is identical (same pipe_buffer size)
> - The kmalloc_caches addresses (normal1k/2k, cgroup1k/2k) are exactly the same in both kernels
> - **Rule out struct page offset and pipe allocation-path differences**; identify pipe-page reclaim state as the issue (page returned to buddy rather than SLUB slab)

**Additional factor**: SM-S9380 findings also indicate a **Shell vs App domain difference** (cgroup ownership affects whether kmalloc uses cgroup or normal caches, which is relevant to FOPS matching `kmalloc_cgroup_2k_cache`). BYH7 testing runs through the App (Shizuku), so in addition to offsets, consider how the runtime environment affects cache ownership.

---

## 3. Recommendations

1. **BYH7 investigation has narrowed down** (2026-08-22): Disassembly ruled out three suspects: struct page offsets (`0x18` matches), pipe allocation path (`alloc_pipe_info` matches), and kmalloc_caches (addresses match). **Main remaining suspect: pipe-page reclaim state**—the BYH7 pipe page returned to the buddy free list (cache08/10=vmemmap list pointers, cache18=0), while the S9280 pipe page is a SLUB slab page (cache18=normal2k).
2. **Prioritize real-device verification of pipe reclamation**: On a BYH7 device (or by comparison with a successful S9280 run), check whether drain/reclaim before the `pipe page` scan actually keeps the pipe_buffer array page in SLUB. Temporarily increase `PIPE_DRAIN/PIPE_RECLAIM` or adjust `sk_buff reclaim sends` and observe whether the page state changes.
3. **Alternative direction**: If pipe-page reclaim state really differs on 6.1.99 (for example, if CONFIG_SLUB_DEBUG differences change poison semantics), consider adjusting `PIPE_DRAIN_SLABS/PIPE_RECLAIM_SLABS` in BYH7 target.h or relaxing candidate matching in the pipe page scan logic (`pipe_reclaim_cache_gate`).
4. **App-domain verification**: SM-S9380 findings indicate Shell domain ≠ App domain (cgroup ownership affects kmalloc cache matching); after fixing BYH7, complete verification through the App (Shizuku).
5. **Timing**: Keep `APP_MIN_BOOT_UPTIME_SEC=120` (already set); do not reduce it (SM-S9380 tests consistently failed at 60 seconds).

---

## 4. Reproduction and verification commands

```sh
# Inspect pipe_buffer layout (BYH7 ELF)
llvm-nm vmlinux_byh7.elf | grep -E "pipe_buf|anon_pipe_buf_ops"
llvm-objdump -d --start-address=<near pipe_fcntl> vmlinux_byh7.elf | grep -A20 "pipe_buffer"

# Retest on device (install the app, run with screen off, export logs after reboot)
# Expected key log lines (success):
#   [*] pipe page idx=0 ... match=1
#   [*] root umh result wake=1 complete=1 retval=0 socket=1
```

---

> Back to [Documentation Center](README.md) · [Root README](../README.md)
