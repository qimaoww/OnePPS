#!/system/bin/sh
# OnePPS — PJX110 (OnePlus Ace 3 Pro / corvette) Zero-Flash PPS & UFCS Controller Facade
# Keeps ZF_EXPECTED_KO_SHA / ZF_EXPECTED_PROFILES_SHA in entry file for apk/build_apk.sh verification.

DEV_DIR="${ONEPPS_INPROC_DEV_DIR:-${0%/*}}"
# shellcheck disable=SC1091
. "$DEV_DIR/../../lib/common.sh"

KSU_MOD_DIR="/data/adb/modules/PJX110_PPS_KSU"
KSU_STATE_DIR="/data/adb/PJX110_PPS_KSU"
STANDALONE_STATE_DIR="$SHARED_ONEPPS_DIR/state/pjx110"
BOOT_LOCK="/dev/.onepps_standalone_pjx110_boot.lock"
PJX_ENV_CACHE="/dev/.onepps_pjx110_env_cache_v2"

ZF_KO="$DEV_DIR/pjx110_pps_runtime.ko"
ZF_PROFILES="$DEV_DIR/zeroflash_profiles.tsv"
ZF_EXPECTED_KO_SHA="df1f06371abf0d8901296caa360f2b2a72223380ab3b85e1b1ee2f41ecaeb3d7"
ZF_EXPECTED_PROFILES_SHA="7b04bf659ffe910a3d0ce5861fef40c3a17e162902d84f53614acfa4c33823de"
ZF_EXPECTED_KO_REV="8"

ZF_MOD_PARAMS="/sys/module/pjx110_pps_runtime/parameters"
ZF_DT_PPS="/sys/firmware/devicetree/base/soc/oplus,pps_charge"

if [ "${1:-}" = "boot_run" ] || [ "${1:-}" = "boot_watch" ]; then
  if [ -z "${ONEPPS_FORCE_STANDALONE:-}" ] && [ -z "${ONEPPS_FORCE_KSU:-}" ]; then
    case "$(read_saved_channel_mode)" in
      ksu)  exit 0 ;;
      root) ONEPPS_FORCE_STANDALONE=1; export ONEPPS_FORCE_STANDALONE ;;
    esac
  fi
fi

ksu_module_active() {
  [ "${ONEPPS_FORCE_STANDALONE:-0}" != "1" ] && \
  [ -f "$KSU_MOD_DIR/bin/zeroflash_control.sh" ] && \
  [ ! -f "$KSU_MOD_DIR/disable" ] && \
  [ ! -f "$KSU_MOD_DIR/remove" ]
}

ksu_module_supports_turbo() {
  [ -f "$KSU_MOD_DIR/bin/zeroflash_control.sh" ] && \
  grep -q '55:0:0:2' "$KSU_MOD_DIR/bin/zeroflash_control.sh" 2>/dev/null && \
  grep -q 'ZF_APPLY_ERR="boost=' "$KSU_MOD_DIR/bin/zeroflash_control.sh" 2>/dev/null
}

if ksu_module_active; then
  STATE_DIR="$KSU_STATE_DIR"
  ZF_DEFERRED="/dev/.onepps_boot_deferred"
  ZF_WATCH_LOCK="/dev/.onepps_boot_watch.lock"
else
  STATE_DIR="$STANDALONE_STATE_DIR"
  ZF_DEFERRED="/dev/.onepps_standalone_pjx110_boot_deferred"
  ZF_WATCH_LOCK="/dev/.onepps_standalone_pjx110_boot_watch.lock"
fi

LOG_FILE="$STANDALONE_STATE_DIR/runtime.log"
ZF_CONFIG="$STATE_DIR/zeroflash.conf"
ZF_PENDING="$STATE_DIR/zeroflash.pending"
ZF_FUSE="$STATE_DIR/zeroflash.fuse"
UFCS_CONFIG="$STATE_DIR/ufcs.conf"

# shellcheck disable=SC1091
. "$DEV_DIR/lib/env.sh"
migrate_pure_standalone_once

if [ "${1:-status}" != "boot_run" ] && [ "${1:-status}" != "boot_watch" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ] && ! ksu_module_active; then
  echo "未检测到 PJX110-PPS-KSU 模块，请先启用或切至「独立 Root」" >&2
  exit 14
fi

case "${1:-status}" in
  status)
    # shellcheck disable=SC1091
    . "$DEV_DIR/lib/status.sh"
    cmd_status
    ;;
  apply|disable|set_boost|set_pps_first|set_autoboot|clear_fuse|set_ufcs)
    # shellcheck disable=SC1091
    . "$DEV_DIR/lib/runtime.sh"
    case "$1" in
      apply)         cmd_apply "$2" ;;
      disable)       cmd_disable ;;
      set_boost)     cmd_set_boost "$2" ;;
      set_pps_first) cmd_set_pps_first "$2" ;;
      set_autoboot)  cmd_set_autoboot "$2" ;;
      clear_fuse)    cmd_clear_fuse ;;
      set_ufcs)      cmd_set_ufcs "$2" "$3" ;;
    esac
    ;;
  boot_run|boot_watch)
    # shellcheck disable=SC1091
    . "$DEV_DIR/lib/runtime.sh"
    # shellcheck disable=SC1091
    . "$DEV_DIR/lib/boot.sh"
    case "$1" in
      boot_run)   cmd_boot_run ;;
      boot_watch) cmd_boot_watch ;;
    esac
    ;;
  logs|diag_ext|dtbo_status|dtbo_mode|dtbo_apply|reboot)
    # shellcheck disable=SC1091
    . "$DEV_DIR/lib/dtbo_diag.sh"
    case "$1" in
      logs)        cmd_logs ;;
      diag_ext)    cmd_diag_ext ;;
      dtbo_status) cmd_dtbo_status ;;
      dtbo_mode)   cmd_dtbo_mode "$2" ;;
      dtbo_apply)  cmd_dtbo_apply "$2" ;;
      reboot)      cmd_reboot ;;
    esac
    ;;
  *)
    echo "Usage: $0 {status|apply <0|33|55>|disable|set_boost <0|1|2>|set_pps_first <0|1>|set_autoboot <0|1>|clear_fuse|set_ufcs <0|1> [0|1]|boot_run|logs|dtbo_status|dtbo_mode <...>|dtbo_apply <stock|pps33|pps55>|reboot}" >&2
    exit 1
    ;;
esac
