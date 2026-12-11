# SM-S721B (Galaxy S24 FE) 98260 Payload Calibration

> Status: **Static calibration complete, awaiting real-device verification** (issue #49). The payload has been released in the alpha channel.

## Target

| Item | Value |
|---|---|
| Model | SM-S721B (Galaxy S24 FE, `r12s`, Exynos 2400e, OXM) |
| Firmware | `S721BXXUEEZIF` (One UI 9.0 / Android 17, security patch 2026-09-05) |
| Kernel | `6.1.162-android14-11` (**without** the `-<build>-ab<suffix>` suffix), built 2026-09-19 |
| Payload | Engine 98260 (posix-cpu-timers UAF); the CVE was fixed only in 6.1.191, so it remains present in this kernel |

## Key Findings

1. **S24 payload cannot be reused**: the S24 kernel release is
   `6.1.162-android14-11-34343818-abS9280ZHS6EZJ1`; the FE kernel is `6.1.162-android14-11`,
   and is a different kernel (previous attempts to use the GhostLock payload on S721B all ended in `failed@stage3`).
2. **Structure layouts exactly match EZIF**: field-by-field diffing the BTF of both kernels shows that
   `k_itimer / cred / task_struct / pipe_inode_info / pipe_buffer / work_struct /
   pool_workqueue / workqueue_struct / worker_pool / posix_cputimers / signal_struct /
   page / user_struct / ucounts / user_namespace` have **identical sizes and member offsets**.
   Therefore, only the per-build **symbol addresses** and 3 `kmem_cache_alloc` call sites need to be replaced.

## Calibration Method (replayed and verified on EZIF)

1. Use `unpack_bootimg` to extract `kernel` (ARM64 Image);
2. Use `vmlinux-to-elf` to recover symbols from kallsyms (r12s: 115,698 symbols, base `0xffffffc008000000`);
3. Locate BTF in the kernel Image (magic `0x9feb`, `__start_BTF`/`__stop_BTF`) and parse structures;
4. Disassemble and use the **return addresses** of `kmem_cache_alloc*` calls as sites:
   | Object | Function | call | site |
   |---|---|---|---|
   | `k_itimer` | `do_timer_create` | +0xa4 | **do_timer_create+0xa8 = `0xffffffc008194fe0`** |
   | `cred` | `prepare_creds` | +0x1c | **prepare_creds+0x20 = `0xffffffc0080e5e70`** |
   | `task_struct` | `dup_task_struct` | +0x50 | **dup_task_struct+0x54 = `0xffffffc0080acb7c`** |
5. The remaining symbols come directly from kallsyms (`selinux_state`, `panic_on_warn`, `kdp_enable`,
   `system_unbound_wq`、`call_usermodehelper_exec_work`、`anon_pipe_buf_ops`、
   `creds_fast_hash`、`root_user`、`init_user_ns`、`init_ucounts`、`init_groups`）。

> Recalculating the EZIF kernel with the same scripts yields `…193940 / …0e5308 / …0ac27c`,
> **exactly matching** the constants in the existing EZIF payload, confirming the method.

See `app/src/main/cpp/targets/S721BXXUEEZIF/offsets.h` for the complete constants table.

## Artifacts

- `app/src/main/assets/samtimer/targets/S721BXXUEEZIF/libtimer`
  (static aarch64 ELF, NDK r29 / API 34, 2,337,456 B)
- Reuses the shared `samtimer/uhexec`, `umh_action*.sh`, and `ksud-32525`

## Verification Checklist

- [ ] Confirm whether the alpha package can stage and run `libtimer umhpipe` successfully on this model
- [ ] Confirm whether `KERNELSU_LIVE` and `su` work correctly
- [ ] Confirm whether `CRED_ALLOC_KDP` (0xd0, KDP-specific cred slab) matches this kernel
      — this value comes from EZIF experience; if it differs, failure will be logged during KDP credential installation
- [ ] If it fails, capture the runtime log ID and compare stage output to locate the incorrect constant
