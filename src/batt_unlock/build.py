import hashlib
import json
import os
import shutil
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
CLANG = os.environ.get("CLANG", "clang")
LLD = os.environ.get("LLD", "ld.lld")
NAME = "oplus_batt_unlock"

# Reference vermagic suffix (Android 14 GKI 6.1 CONFIG_MODVERSIONS=y ignores release prefix
# before the first space and validates the 6 frozen GKI CRCs + vermagic suffix below).
VERMAGIC = "6.1.118-android14-11-o-g16ddc6ff732a SMP preempt mod_unload modversions aarch64"
MODULE_SIZE = 0x440

# 6 frozen Android 14 GKI 6.1 core kernel symbols (100% identical CRCs across all 21 PJX110 ROMs
# 6.1.75 / 6.1.118 / 6.1.141 / 6.1.157 and OPD2407 6.1.75..6.1.172). Zero oplus_chg_v2 dependency.
VERSIONS = {
    "module_layout": "ea759d7f",
    "_printk": "92997ed8",
    "register_kprobe": "0472cf3b",
    "unregister_kprobe": "eb78b1ed",
    "__module_get": "82f3eefb",
    "param_ops_int": "a3b1eb1d",
}


def main():
    out = HERE / "build"
    out.mkdir(parents=True, exist_ok=True)

    ver_entries = ", ".join(f'{{0x{crc}ULL, "{sym}"}}' for sym, crc in VERSIONS.items())
    (out / "batt_unlock_profile.h").write_text(
        f'#define BATT_UNLOCK_VERMAGIC "{VERMAGIC}"\n'
        f"#define BATT_UNLOCK_VERSIONS {ver_entries}\n",
        encoding="ascii",
    )

    flags = [
        "--target=aarch64-linux-gnu", "-O2", "-ffreestanding", "-fno-builtin",
        "-fno-stack-protector", "-fno-asynchronous-unwind-tables", "-fno-unwind-tables",
        "-fno-PIC", "-fno-PIE", "-fno-optimize-sibling-calls", "-fdirect-access-external-data",
        "-fsanitize=kcfi", "-fsanitize=shadow-call-stack", "-ffixed-x18",
        "-mbranch-protection=pac-ret+leaf", "-mgeneral-regs-only", "-mno-outline-atomics",
        "-Wall", "-Wextra", "-Werror",
    ]
    objs = []
    for src in ["oplus_batt_unlock.c", "module_meta.c"]:
        obj = out / (Path(src).stem + ".o")
        subprocess.run([CLANG, *flags, "-I", str(out), "-c", str(HERE / src), "-o", str(obj)], check=True)
        objs.append(str(obj))

    ko = out / f"{NAME}.ko"
    subprocess.run([LLD, "-r", "--build-id=sha1", "-z", "noexecstack", *objs, "-o", str(ko)], check=True)

    dst_ko = REPO / "payload" / "common" / f"{NAME}.ko"
    dst_ko.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(ko, dst_ko)

    sha = hashlib.sha256(dst_ko.read_bytes()).hexdigest()
    print(json.dumps({
        "ko": str(dst_ko),
        "bytes": dst_ko.stat().st_size,
        "sha256": sha,
        "vermagic": VERMAGIC,
        "module_size": MODULE_SIZE,
    }, indent=2))


if __name__ == "__main__":
    main()
