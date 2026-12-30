#!/system/bin/sh
# OPD2407-PPS control backend facade for OnePPS Standalone Root APK.
# Preserves zero-fork in-process status sourcing (ONEPPS_INPROC_MODDIR / ONEPPS_OPD_STATUS_INPROC).

MODDIR="${ONEPPS_INPROC_MODDIR:-${0%/*}}"
# shellcheck disable=SC1091
. "$MODDIR/../../lib/common.sh"

KSU_STATE_DIR="/data/adb/opd2407_pps"
STANDALONE_STATE_DIR="$SHARED_ONEPPS_DIR/state/opd2407"
KSU_MOD_DIR="/data/adb/modules/opd2407_pps"
SHA_FILE="$MODDIR/ko.sha256"
KO_META_FILE="/dev/.onepps_opd2407_ko_meta"
OPD_KO_CACHE="/dev/.onepps_opd2407_ko_cache_v1"
OPD_STATIC_CACHE="/dev/.onepps_static_cache_v2"
MODULE_NAME="opd2407_pps_cpa"

BOOT_SETTLE_SEC=15
WATCH_WINDOW_SEC=20

PPS_MAX_W=55
AUTO_START=0
BOOST=0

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
  [ -x "$KSU_MOD_DIR/ctl.sh" ] && [ ! -f "$KSU_MOD_DIR/disable" ] && [ ! -f "$KSU_MOD_DIR/remove" ]
}

if ksu_module_active; then
  STATE_DIR="$KSU_STATE_DIR"
  BOOT_LOCK="/dev/.opd2407_pps_boot.lock"
  BOOT_DEFERRED="/dev/.onepps_opd2407_boot_deferred"
  BOOT_WATCH_LOCK="/dev/.onepps_opd2407_boot_watch.lock"
else
  STATE_DIR="$STANDALONE_STATE_DIR"
  BOOT_LOCK="/dev/.onepps_standalone_opd2407_boot.lock"
  BOOT_DEFERRED="/dev/.onepps_standalone_opd2407_boot_deferred"
  BOOT_WATCH_LOCK="/dev/.onepps_standalone_opd2407_boot_watch.lock"
fi

CFG="$STATE_DIR/config.sh"
LOG="$STATE_DIR/runtime.log"
PENDING_FILE="$STATE_DIR/boot_pending"
TRIPPED_FILE="$STATE_DIR/boot_tripped"
UFCS_CFG="$STATE_DIR/ufcs.conf"

# shellcheck disable=SC1091
. "$MODDIR/lib/env.sh"

case "$1" in
  status)
    # shellcheck disable=SC1091
    . "$MODDIR/lib/status.sh"
    cmd_status
    ;;
  apply|disable|set_boost|dry_run|set_autoboot)
    # shellcheck disable=SC1091
    . "$MODDIR/lib/runtime.sh"
    case "$1" in
      apply)        cmd_apply "$2" ;;
      disable)      cmd_disable ;;
      set_boost)    cmd_set_boost "$2" ;;
      dry_run)      cmd_dry_run ;;
      set_autoboot) cmd_set_autoboot "$2" ;;
    esac
    ;;
  boot_run|boot_watch|logs|diag_ext)
    # shellcheck disable=SC1091
    . "$MODDIR/lib/boot_diag.sh"
    case "$1" in
      boot_run)   cmd_boot_run ;;
      boot_watch) cmd_boot_watch ;;
      logs)       cmd_logs ;;
      diag_ext)   cmd_diag_ext ;;
    esac
    ;;
  *)
    echo "Usage: $0 {status|apply [18..55]|disable|set_boost <0|1>|dry_run|set_autoboot <0|1>|boot_run|logs}" >&2
    exit 1
    ;;
esac
