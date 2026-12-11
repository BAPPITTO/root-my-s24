# DZG1 ReSukiSU Plan Report

> Report date: 2026-08-22
> Target device: S9280ZCS6DZG1 (Mainland China S9280, One UI 8.5, kernel 6.1.145-android14-11-3254743)
> Plan source: https://github.com/ReSukiSU/ReSukiSU (based on SukiSU-Ultra → KernelSU)

---

## 1. What Is ReSukiSU?

[ReSukiSU](https://github.com/ReSukiSU/ReSukiSU) is a fork of SukiSU-Ultra and a KernelSU-based Android kernel-level root solution. Core features:

- **Full KernelSU UAPI compatibility**: `KSU_IOCTL_GET_INFO = _IOR('K', 2, struct ksu_get_info_cmd)` matches official KernelSU, as does the `KSU_GET_INFO_FLAG_LATE_LOAD = (1U << 2)` bit definition
- **LKM mode support** (loadable kernel module): `KSU` is `tristate` in `Kconfig`; selecting `m` builds `kernelsu.ko`
- **late-load support**: `kernel/core/init.c` has a `ksu_late_loaded` mechanism that automatically adapts to late-load when it detects `current->pid != 1`
- **android14-6.1 support**: the `KMIS` list in `build-all.sh` includes `android14-6.1`, matching the DZG1 kernel version
- **Built-in SuSFS management**: root hiding/anti-detection tool (backported to kernel 4.3+)
- **Multiple manager support**: official KernelSU / RKSU / MKSU / SukiSU managers can all be used
- **Dual hook modes**: Tracepoint Syscall Redirect (GKI 2.0, 5.10+) and Manual Hook (3.4–6.18), compatible with non-GKI kernels

---

## 2. DZG1 Status

### 2.1 Firmware and Adaptation

| Item | Status |
|---|---|
| Firmware | S9280ZCS6DZG1 (One UI 8.5), build number 3254743 |
| Kernel | 6.1.145-android14-11-3254743-abS9280ZCS6DZG1 |
| Relation to DZF2 | Same build number and identical function symbols; 3.43% byte difference in data region |
| Exploit payload | Adapted (`target.h` + `p0_fingerprint.h`; see `dzg1-target-complete.md`) |
| Device validation | Pending (Mainland China S9280ZCS6DZG1 device) |

### 2.2 Current Root Plan

```
CVE-2026-43499 exploit → temporary root (UMH) → su_daemon → SYS_reboot magic
  → ioctl (_IOR('K', 2, ...)) validation → exec ksud-s25u-kdp → load official KernelSU module
```

- su_daemon obtains the KernelSU driver fd via `SYS_reboot(0xDEADBEEF, 0xCAFEBABE, 0, &fd)`
- Uses `ioctl(fd, _IOR('K', 2, ...), &info)` to verify `info.flags & (1U<<0)` (LKM) + `(1U<<2)` (LATE_LOAD)
- After verification, execs ksud (KernelSU daemon, 4.8MB ELF) to complete late-load

---

## 3. Plan Feasibility Analysis

### 3.1 ReSukiSU Compatibility with DZG1

| Check | DZG1 requirement | ReSukiSU support | Assessment |
|---|---|---|---|
| Kernel version | 6.1.145 (GKI 2.0) | Supports 5.10+ GKI 2.0 | ✅ |
| Kernel series | android14-6.1 | `build-all.sh` includes `android14-6.1` | ✅ |
| LKM loading | Must build as .ko for late-load | `KSU` tristate → "m" → `kernelsu.ko` | ✅ |
| late-load mechanism | Recognizes `ksu_late_loaded` | `core/init.c` has complete late-load logic | ✅ |
| UAPI compatibility | `_IOR('K', 2, ...)` + `flags & 4` | `uapi/ksu.h` definitions match exactly | ✅ |
| Architecture | arm64 | Supports arm64-v8a | ✅ |

### 3.2 Impact on Existing Components

**su_daemon (root helper)**: No changes needed. ReSukiSU's UAPI is fully compatible with the existing `KSU_IOCTL_GET_INFO` and `KSU_GET_INFO_FLAG_LATE_LOAD` checks.

**ksud (daemon)**: The ReSukiSU repository includes a `userspace/ksud/` directory (with ksud source), or the official KernelSU ksud binary may be reused to load ReSukiSU's .ko. Verify supercall interface compatibility between ksud and the ReSukiSU kernel module.

**KernelSU Manager (manager APK)**: ReSukiSU supports multiple managers; the official KernelSU manager (`me.weishu.kernelsu`) can be used directly without replacement.

### 3.3 Build Procedure

```bash
# Clone the ReSukiSU kernel module
git clone https://github.com/ReSukiSU/ReSukiSU

# Prepare the GKI kernel source corresponding to DZG1 (Samsung open-source package)
# Requires an android14-6.1 kernel source tree + DZG1 defconfig + vmlinux

# Build kernelsu.ko
cd kernel
make KDIR=/path/to/android14-6.1/kernel KSU=m
# Output: kernelsu.ko

# Verify symbols (check_symbol tool)
make check_symbol KDIR=/path/to/android14-6.1/kernel
```

---

## 4. ReSukiSU vs. Official KernelSU

| Dimension | Official KernelSU | ReSukiSU |
|---|---|---|
| **Upstream** | tiann/KernelSU (mainline) | SukiSU-Ultra → ReSukiSU |
| **LKM module** | Supported (kernelsu.ko) | Supported (kernelsu.ko) |
| **late-load** | Supported | Supported (compatible) |
| **UAPI** | Standard | Compatible (`_IOR('K', 2, ...)` matches) |
| **SuSFS** | Requires separate build | Built in (includes management tools) |
| **Root hiding** | Depends on modules | Works out of the box (SuSFS) |
| **Non-GKI support** | Limited (primarily 5.10+) | Supported (Manual Hook 3.4–6.18) |
| **Manager compatibility** | Official only | Multiple managers (KernelSU/RKSU/MKSU/SukiSU) |
| **Stability** | Mature (mainline) | Newer fork, smaller community |
| **Samsung adaptation** | Verified (multiple S9280 versions) | Samsung use cases (rootmygalaxy ecosystem) |

---

## 5. Plan Steps

### 5.1 Preparation

1. **Obtain DZG1 GKI kernel source**: Download the kernel source package for `S9280ZCS6DZG1` from Samsung Open Source (opensource.samsung.com), and confirm the android14-6.1 branch
2. **Build ReSukiSU kernelsu.ko**: Use the Samsung kernel source tree as KDIR to build the ReSukiSU kernel module (`KSU=m`)
3. **Verify symbols**: Run `check_symbol` to verify symbol consistency between the .ko and DZG1 vmlinux
4. **Confirm ksud compatibility**: Test whether ReSukiSU's `userspace/ksud` can load this .ko correctly

### 5.2 Integration

5. **Replace the existing module**: Replace the App's `ksud-selected` (official KernelSU module loader) with the ReSukiSU equivalent, or keep the existing ksud and replace only the .ko
6. **Build the DZG1 payload**: Compile `cve-2026-43499-app.stable.so` using the adapted `target.h` + `p0_fingerprint.h`
7. **Build the APK**: `./gradlew :app:assembleDebug` (RootMyS9280)

### 5.3 Validation

8. **On-device testing**: Run on a Mainland China S9280ZCS6DZG1 device and validate the full chain: exploit temporary root → ReSukiSU late-load → SuSFS root hiding
9. **Comparative testing**: Run the official KernelSU module and the ReSukiSU module 5 times each; compare success rate and stability
10. **SuSFS validation**: Test root-detection evasion (SafetyNet/Play Integrity, Samsung KNOX detection)

---

## 6. Risks and Notes

### 6.1 Known Risks

- **ReSukiSU is newer**: Compared with official KernelSU (maintained by tiann), ReSukiSU is a fork with a smaller community and limited documentation/issue support
- **ksud compatibility needs verification**: Test whether official ksud can correctly load ReSukiSU's .ko (the supercall interface may report errors due to version differences)
- **Samsung GKI kernel patches**: Samsung kernels may include non-standard patches (KDP, RKP, cfi_clang, etc.) that could affect ReSukiSU's hook modes
- **Future upgrades**: If ReSukiSU is no longer maintained, migration back to official KernelSU will require a rebuild

### 6.2 Benefits

- **SuSFS works out of the box**: Provides root-hiding capability without separately building a kernel module (important for evading Samsung KNOX detection)
- **Multiple manager compatibility**: Users can choose the KernelSU Manager or RKSU/MKSU manager they are more familiar with
- **Manual Hook fallback**: If Samsung GKI tracepoints are disabled (intercepted by KDP), switch to Manual Hook mode

### 6.3 Notes

- DZG1 and DZF2 share a build number and symbols, but the DZG1 payload has a dedicated correction (`nfulnl_logger.name` offset `-0x7e`). Use the DZG1-specific kernel source when building the ReSukiSU module (not DZF2's)
- The compiler version should match the clang version used by the Samsung kernel (currently clang 17.0.2)
- The `android14-6.1` configuration in ReSukiSU's `build-all.sh` may default to an AOSP GKI kernel rather than Samsung's modified version; manually point KDIR to the Samsung kernel source

---

## 7. Conclusion and Recommendation

### 7.1 Feasibility Assessment

**Feasible, but with medium priority**. ReSukiSU's UAPI compatibility has been confirmed by code audit (`_IOR('K', 2, ...)` and `KSU_GET_INFO_FLAG_LATE_LOAD` match), with no technical blockers. Most of the work is in build adaptation and on-device validation.

### 7.2 Recommended Plan

```
Short term (before DZG1 device validation passes):
  Keep the existing official KernelSU plan (ksud-s25u-kdp) and first validate the DZG1 exploit payload
    
Medium term (after DZG1 validation passes):
  Build ReSukiSU kernelsu.ko and run A/B comparison tests on DZG1
  (official module vs. ReSukiSU module, 5 runs each to compare success rates)
    
Long term (if ReSukiSU is stable and SuSFS is needed):
  Migrate to ReSukiSU and publish an update
```

### 7.3 Key Dependencies

| Dependency | Status | How to obtain |
|---|---|---|
| DZG1 kernel source | Samsung Open Source (GPL) | opensource.samsung.com |
| ReSukiSU repository | Public on GitHub | Already cloned locally |
| Samsung clang compiler | NDK r29 | Available |
| check_symbol tool | Included with ReSukiSU | Available |

---

> References:
> - [ReSukiSU GitHub](https://github.com/ReSukiSU/ReSukiSU)
> - [SukiSU-Ultra](https://github.com/SukiSU-Ultra/SukiSU-Ultra)
> - [Official KernelSU](https://github.com/tiann/KernelSU)
> - [SuSFS](https://gitlab.com/simonpunk/susfs4ksu)
> - [DZG1 Adaptation Completion Report](dzg1-target-complete.md)
> - Local ReSukiSU repository: `/tmp/resukisu_probe/`