# iOS 12.5.8 (iPhone7,1, 16H88) port plan (WIP)

Target: iPhone 6 Plus (`iPhone7,1`, board `n56ap`), iOS 12.5.8 (`16H88`).
IPSW: `iPhone_5.5_12.5.8_16H88_Restore.ipsw`.

This is a porting plan for the `tiann/iDroid` codebase. It does **not** claim a working boot.

## What was added (scaffolding)

- `app/src/dev/idroid/panel/Device.java`: `IPHONE6P_IOS12` device entry (URL/members/sizes).
- `tools/fwprep/identity.go`: `iPhone7,1` panel + hostname.
- `tools/fwprep/install.go`: `iPhone7,1` firmwareSet metadata (legacy DMG layout).
- `tools/ios12_prepare.py`: validates IPSW (SHA-256/manifest) and extracts components.
- `kernel/ios12_compat.h`: syscall/Mach-trap routing skeleton (numbers must come from XNU 4903.x).

## Real differences vs current modern targets

- **Filesystem/image format**: iOS 12 uses HFS+ root DMG (not modern AEA+APFS cryptex flow).
- **No cryptex**: `OS` is the rootfs DMG; no OS/App cryptex split.
- **dyld cache**: `dyld_shared_cache_arm64` (arm64, non-arm64e, non-dyld4 split cache), inside RootFS.
- **CPU**: A8 arm64 (no PAC/arm64e). Disable PAC-specific assumptions.
- **XNU**: 4903.x (Darwin 18). BSD syscall/Mach trap numbers and behavior must be verified against XNU 4903.x sources.
- **Boot chain**: launchd -> daemons -> backboardd -> SpringBoard (iOS 12 service graph differs).
- **GPU**: A8/GX6450 era Metal; start with software framebuffer/headless.

## Next code work (by file)

1. `tools/fwprep/install.go` / image open path
   - add HFS+ DMG handling for legacy IPSW (`038-87140-057.dmg` is OS).
   - keep APFS path for existing targets.
2. `tools/fwprep/cache.go`
   - iOS 12 arm64 cache prep (no PAC rewrite, no arm64e).
   - select patches by cache UUID for 16H88.
3. `tools/fwprep/registry.go` / `data.go` / `job.go`
   - verify device-tree/registry for `n56ap`.
   - data volume creation for legacy layout.
   - launchd job compatibility.
4. `kernel/bsd.cpp` + Mach trap dispatch
   - add unknown-syscall/trap logging (nr, name, pid, pc, binary).
   - map missing syscalls against XNU 4903.x.
5. `kernel/isa_compat.cpp`
   - A8 has no PAC; ensure no PAC-only path is required.
6. `gpu/`
   - start with software renderer; only then Metal/Vulkan bringup.

## Validation commands

```sh
python3 tools/ios12_prepare.py /path/to/iPhone_5.5_12.5.8_16H88_Restore.ipsw /tmp/ios12-out
```

Expected manifest: Product=iPhone7,1, Build=16H88, Version=12.5.8, Board=n56ap, OS=038-87140-057.dmg.
