#!/usr/bin/env python3
"""Validate and extract components from an iOS 12.5.8 (16H88) iPhone7,1 IPSW.

This is a porting helper for iDroid's iOS 12 target. It does NOT decrypt Apple
images; it validates manifest metadata and extracts raw components from the IPSW zip.
"""
import argparse, hashlib, json, os, plistlib, shutil, zipfile
from pathlib import Path

TARGET = {
    "product": "iPhone7,1",
    "board": "n56ap",
    "build": "16H88",
    "version": "12.5.8",
    "sha256": "2fffa7ea14ff3ebbac6db8e3589a31f387a45b9ef2f2387767a529f62c122b74",
}

WANTED_MANIFEST_KEYS = [
    "OS", "KernelCache", "DeviceTree", "RestoreRamDisk", "RestoreTrustCache",
    "LLB", "iBoot", "iBEC", "iBSS", "SEP", "RestoreSEP", "StaticTrustCache",
]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def safe_extract(z: zipfile.ZipFile, member: str, dst: Path) -> Path:
    clean = member.lstrip("/")
    target = (dst / clean).resolve()
    root = dst.resolve()
    if not (str(target) == str(root) or str(target).startswith(str(root) + os.sep)):
        raise RuntimeError(f"unsafe zip path: {member}")
    target.parent.mkdir(parents=True, exist_ok=True)
    with z.open(member) as src, target.open("wb") as out:
        shutil.copyfileobj(src, out)
    return target


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ipsw", help="Path to iPhone_5.5_12.5.8_16H88_Restore.ipsw")
    ap.add_argument("out", help="Output directory")
    ap.add_argument("--skip-hash", action="store_true")
    args = ap.parse_args()

    ipsw = Path(args.ipsw)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)

    if not args.skip_hash:
        print("[1/4] verifying SHA-256...")
        got = sha256_file(ipsw)
        if got.lower() != TARGET["sha256"]:
            raise SystemExit(f"SHA-256 mismatch: {got} != {TARGET['sha256']}")
        print("  ok")
    else:
        print("[1/4] skipping hash check")

    print("[2/4] reading manifests...")
    with zipfile.ZipFile(ipsw) as z:
        bm = plistlib.load(z.open("BuildManifest.plist"))
        rs = plistlib.load(z.open("Restore.plist"))
        build = bm.get("ProductBuildVersion")
        version = bm.get("ProductVersion")
        products = bm.get("SupportedProductTypes") or []
        if build != TARGET["build"] or version != TARGET["version"] or TARGET["product"] not in products:
            raise SystemExit(f"manifest mismatch: {version} {build} {products}")

        identity = None
        for ident in bm.get("BuildIdentities", []):
            cls = (ident.get("Info") or {}).get("DeviceClass", "")
            if cls.lower() == TARGET["board"]:
                identity = ident
                break
        if identity is None:
            identity = (bm.get("BuildIdentities") or [None])[0]
        if identity is None:
            raise SystemExit("no BuildIdentity")

        manifest = identity.get("Manifest", {})
        components = {}
        for key in WANTED_MANIFEST_KEYS:
            comp = manifest.get(key) or {}
            path = ((comp.get("Info") or {}).get("Path"))
            if path:
                components[key] = path

        print(f"  product={TARGET['product']} build={build} version={version} board={TARGET['board']}")
        print(f"  components={len(components)}")

        print("[3/4] extracting components...")
        extracted = {}
        for key, member in components.items():
            dst = out / "components"
            p = safe_extract(z, member, dst)
            extracted[key] = {"zip_path": member, "local_path": str(p), "size": p.stat().st_size}
            print(f"  {key}: {member} ({p.stat().st_size} bytes)")

        # also copy manifests
        for name in ("BuildManifest.plist", "Restore.plist"):
            p = safe_extract(z, name, out / "manifests")
            extracted[name] = {"local_path": str(p), "size": p.stat().st_size}

    meta = {
        "target": TARGET,
        "build": build,
        "version": version,
        "products": products,
        "identity_class": (identity.get("Info") or {}).get("DeviceClass"),
        "extracted": extracted,
        "notes": [
            "OS is a DMG (iOS 12 / HFS+ era). Decryption/mounting is a separate step.",
            "dyld_shared_cache_arm64 is inside the mounted RootFS (not a standalone IPSW file).",
            "This script only validates and extracts raw IPSW members.",
        ],
    }
    (out / "meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2))
    print("[4/4] wrote", out / "meta.json")
    print("done")


if __name__ == "__main__":
    main()
