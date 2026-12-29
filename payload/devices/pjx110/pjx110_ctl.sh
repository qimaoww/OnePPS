#!/system/bin/sh
# OnePPS — PJX110 (OnePlus Ace 3 Pro / corvette) Zero-Flash PPS & UFCS Controller
# Strictly isolated dual-mode:
#   1. KSU Module Linkage: delegates to /data/adb/modules/PJX110_PPS_KSU & /data/adb/PJX110_PPS_KSU
#   2. Standalone Root: uses bundled verified .ko + isolated /data/adb/onepps/state/pjx110/
# Standalone Root NEVER writes to KSU module configs, fuse, pending, logs, or live KSU-loaded .ko.

DEV_DIR="${ONEPPS_INPROC_DEV_DIR:-${0%/*}}"
SHARED_ONEPPS_DIR="/data/adb/onepps"
CHANNEL_MODE_FILE="$SHARED_ONEPPS_DIR/channel_mode"
KSU_MOD_DIR="/data/adb/modules/PJX110_PPS_KSU"
KSU_STATE_DIR="/data/adb/PJX110_PPS_KSU"
STANDALONE_STATE_DIR="$SHARED_ONEPPS_DIR/state/pjx110"
SERVICE_DIR="/data/adb/service.d"
SERVICE_HOOK="$SERVICE_DIR/onepps_boot.sh"
LEGACY_OPD_HOOK="$SERVICE_DIR/opd2407_pps_boot.sh"
BOOT_LOCK="/dev/.onepps_standalone_pjx110_boot.lock"
PJX_ENV_CACHE="/dev/.onepps_pjx110_env_cache_v2"

ZF_KO="$DEV_DIR/pjx110_pps_runtime.ko"
ZF_PROFILES="$DEV_DIR/zeroflash_profiles.tsv"
ZF_EXPECTED_KO_SHA="df1f06371abf0d8901296caa360f2b2a72223380ab3b85e1b1ee2f41ecaeb3d7"
ZF_EXPECTED_PROFILES_SHA="7b04bf659ffe910a3d0ce5861fef40c3a17e162902d84f53614acfa4c33823de"
ZF_EXPECTED_KO_REV="8"

ZF_MOD_PARAMS="/sys/module/pjx110_pps_runtime/parameters"
ZF_DT_PPS="/sys/firmware/devicetree/base/soc/oplus,pps_charge"
UFCS_ROOT="/proc/oplus-votable/UFCS_DISABLE"

[ -n "${CR:-}" ] || CR="$(printf '\r')"

kv() { printf '%s=%s\n' "$1" "$2"; }

read_var() {
  _rv=""
  if [ -r "$2" ]; then
    IFS= read -r _rv < "$2" 2>/dev/null || true
    _rv="${_rv%"$CR"}"
  fi
  eval "$1=\$_rv"
}

read_node() {
  _rv=""
  if [ -r "$1" ]; then
    IFS= read -r _rv < "$1" 2>/dev/null || true
    _rv="${_rv%"$CR"}"
  fi
  printf '%s\n' "$_rv"
}

read_saved_channel_mode() {
  read_var _cm "$CHANNEL_MODE_FILE"
  case "$_cm" in
    root|ksu|auto) printf '%s\n' "$_cm" ;;
    *) printf 'auto\n' ;;
  esac
}

# For boot_run/boot_watch invoked directly without env, honor persisted channel_mode.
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

# Bind state & runtime marker paths strictly to the active channel (ZERO cross-channel sharing)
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

# Pure-standalone migration ONLY when no KSU module directory exists on the device.
migrate_pure_standalone_once() {
  [ "$STATE_DIR" = "$STANDALONE_STATE_DIR" ] || return 0
  [ ! -d "$KSU_MOD_DIR" ] || return 0
  [ ! -f "$STANDALONE_STATE_DIR/.migrated" ] || return 0
  mkdir -p "$STANDALONE_STATE_DIR" 2>/dev/null || return 0
  for _mf in zeroflash.conf ufcs.conf zeroflash.fuse; do
    if [ ! -e "$STANDALONE_STATE_DIR/$_mf" ] && [ -f "$KSU_STATE_DIR/$_mf" ] && [ ! -L "$KSU_STATE_DIR/$_mf" ]; then
      cp -f "$KSU_STATE_DIR/$_mf" "$STANDALONE_STATE_DIR/$_mf" 2>/dev/null || true
    fi
  done
  printf '1\n' > "$STANDALONE_STATE_DIR/.migrated" 2>/dev/null || true
}
migrate_pure_standalone_once

log_msg() {
  mkdir -p "$STANDALONE_STATE_DIR" 2>/dev/null || true
  printf '%s %s\n' "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)" "$*" >> "$LOG_FILE" 2>/dev/null || true
}

hash_file() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" 2>/dev/null | awk '{print tolower($1)}'
  elif command -v toybox >/dev/null 2>&1; then
    toybox sha256sum "$1" 2>/dev/null | awk '{print tolower($1)}'
  else
    return 1
  fi
}

zf_driver_path() {
  for p in \
    /vendor_dlkm/lib/modules/oplus_chg_v2.ko \
    /vendor/lib/modules/oplus_chg_v2.ko \
    /odm/lib/modules/oplus_chg_v2.ko
  do
    if [ -f "$p" ] && [ ! -L "$p" ]; then
      printf '%s\n' "$p"
      return 0
    fi
  done
  return 1
}

zf_module_loaded() {
  [ -d "$ZF_MOD_PARAMS" ] && [ -r "$ZF_MOD_PARAMS/profile" ] && [ -r "$ZF_MOD_PARAMS/status" ]
}

zf_dtbo_has_pps() {
  [ -d "$ZF_DT_PPS" ]
}

zf_fast_charge_active() {
  _usb_on="$(read_node /sys/class/power_supply/usb/online)"
  _ac_on="$(read_node /sys/class/power_supply/ac/online)"
  if [ "$_usb_on" != "1" ] && [ "$_ac_on" != "1" ]; then
    return 1
  fi
  _pps_ing="$(read_node /sys/class/oplus_chg/battery/ppschg_ing)"
  case "$_pps_ing" in 1|2|3|4) return 0 ;; esac
  _vooc_ing="$(read_node /sys/class/oplus_chg/battery/voocchg_ing)"
  [ "$_vooc_ing" = "1" ] && return 0
  _ufast="$(read_node /sys/class/oplus_chg/usb/fast_chg_type)"
  case "$_ufast" in 1|2|3|4|5|6) return 0 ;; esac
  _bfast="$(read_node /sys/class/oplus_chg/battery/fast_charge)"
  [ "$_bfast" = "1" ] && return 0
  _utype_raw="$(read_node /sys/class/power_supply/usb/usb_type)"
  _utype="$(printf '%s\n' "$_utype_raw" | sed -n 's/.*\[\([^]]*\)\].*/\1/p')"
  [ -z "$_utype" ] && _utype="$(read_node /sys/class/power_supply/usb/real_type)"
  case "$_utype" in
    PD|PD_DRP|PD_PPS|PPS|UFCS|VOOC|SUPERVOOC|SVOOC|QC*|HVDCP*) return 0 ;;
  esac
  return 1
}

zf_deferred_label() {
  _dp="$1"; _db="${2:-0}"
  case "$_db" in
    2) printf '%sW · 极速' "$_dp" ;;
    1) printf '%sW · 均衡' "$_dp" ;;
    *) printf '%sW' "$_dp" ;;
  esac
}

zf_config_read() {
  ZF_CFG_PROFILE=0
  ZF_CFG_BOOT_APPLY=0
  ZF_CFG_PPS_FIRST=0
  ZF_CFG_BOOST=0
  [ -f "$ZF_CONFIG" ] && [ ! -L "$ZF_CONFIG" ] || return 0
  _p=""; _b=""; _f=""; _bs=""
  while IFS='=' read -r _zk _zv; do
    _zv="${_zv%"$CR"}"
    case "$_zk" in
      profile)    [ -z "$_p" ] && _p="$_zv" ;;
      boot_apply) [ -z "$_b" ] && _b="$_zv" ;;
      pps_first)  [ -z "$_f" ] && _f="$_zv" ;;
      boost)      [ -z "$_bs" ] && _bs="$_zv" ;;
    esac
  done < "$ZF_CONFIG"
  case "$_p" in 0|33|55) ZF_CFG_PROFILE="$_p" ;; esac
  case "$_b" in 0|1) ZF_CFG_BOOT_APPLY="$_b" ;; esac
  case "$_f" in 0|1) ZF_CFG_PPS_FIRST="$_f" ;; esac
  case "$_bs" in 0|1|2) ZF_CFG_BOOST="$_bs" ;; esac
  [ "$ZF_CFG_PROFILE" != "0" ] || ZF_CFG_BOOT_APPLY=0
}

zf_config_write() {
  _p="$1"; _b="$2"; _f="$3"; _bs="$4"
  mkdir -p "$STATE_DIR" || return 1
  _tmp="$ZF_CONFIG.tmp.$$"
  (umask 077; printf 'format=1\nprofile=%s\nboot_apply=%s\npps_first=%s\nboost=%s\n' "$_p" "$_b" "$_f" "$_bs" > "$_tmp") || { rm -f "$_tmp"; return 1; }
  mv -f "$_tmp" "$ZF_CONFIG" || { rm -f "$_tmp"; return 1; }
  sync
}

disable_ksu_zf_boot_only() {
  _kcfg="$KSU_STATE_DIR/zeroflash.conf"
  if [ -f "$_kcfg" ] && [ ! -L "$_kcfg" ]; then
    _kp="$(sed -n 's/^profile=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _kb="$(sed -n 's/^boot_apply=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _kf="$(sed -n 's/^pps_first=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _kbs="$(sed -n 's/^boost=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    if [ "$_kb" = "1" ]; then
      case "$_kp" in 0|33|55) ;; *) _kp=0 ;; esac
      case "$_kf" in 0|1) ;; *) _kf=0 ;; esac
      case "$_kbs" in 0|1|2) ;; *) _kbs=0 ;; esac
      _ktmp="${_kcfg}.onepps.$$"
      if (umask 077; printf 'format=1\nprofile=%s\nboot_apply=0\npps_first=%s\nboost=%s\n' "$_kp" "$_kf" "$_kbs" > "$_ktmp"); then
        mv -f "$_ktmp" "$_kcfg" 2>/dev/null || rm -f "$_ktmp"
        sync
      fi
    fi
  fi
  rm -f "/dev/.onepps_boot_deferred" 2>/dev/null || true
}

disable_ksu_ufcs_boot_only() {
  _kucfg="$KSU_STATE_DIR/ufcs.conf"
  if [ -f "$_kucfg" ] && [ ! -L "$_kucfg" ]; then
    _kd="$(sed -n 's/^disable=//p' "$_kucfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _kb="$(sed -n 's/^boot_apply=//p' "$_kucfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    if [ "$_kb" = "1" ]; then
      case "$_kd" in 0|1) ;; *) _kd=0 ;; esac
      _ktmp="${_kucfg}.onepps.$$"
      if (umask 077; printf 'format=1\ndisable=%s\nboot_apply=0\n' "$_kd" > "$_ktmp"); then
        mv -f "$_ktmp" "$_kucfg" 2>/dev/null || rm -f "$_ktmp"
        sync
      fi
    fi
  fi
}

disable_standalone_zf_boot_only() {
  _scfg="$STANDALONE_STATE_DIR/zeroflash.conf"
  if [ -f "$_scfg" ] && [ ! -L "$_scfg" ]; then
    _sp="$(sed -n 's/^profile=//p' "$_scfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _sb="$(sed -n 's/^boot_apply=//p' "$_scfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _sf="$(sed -n 's/^pps_first=//p' "$_scfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _sbs="$(sed -n 's/^boost=//p' "$_scfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    if [ "$_sb" = "1" ]; then
      case "$_sp" in 0|33|55) ;; *) _sp=0 ;; esac
      case "$_sf" in 0|1) ;; *) _sf=0 ;; esac
      case "$_sbs" in 0|1|2) ;; *) _sbs=0 ;; esac
      _stmp="${_scfg}.onepps.$$"
      if (umask 077; printf 'format=1\nprofile=%s\nboot_apply=0\npps_first=%s\nboost=%s\n' "$_sp" "$_sf" "$_sbs" > "$_stmp"); then
        mv -f "$_stmp" "$_scfg" 2>/dev/null || rm -f "$_stmp"
        sync
      fi
    fi
  fi
  rm -f "/dev/.onepps_standalone_pjx110_boot_deferred" 2>/dev/null || true
}

disable_standalone_ufcs_boot_only() {
  _sucfg="$STANDALONE_STATE_DIR/ufcs.conf"
  if [ -f "$_sucfg" ] && [ ! -L "$_sucfg" ]; then
    _sd="$(sed -n 's/^disable=//p' "$_sucfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _sb="$(sed -n 's/^boot_apply=//p' "$_sucfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    if [ "$_sb" = "1" ]; then
      case "$_sd" in 0|1) ;; *) _sd=0 ;; esac
      _stmp="${_sucfg}.onepps.$$"
      if (umask 077; printf 'format=1\ndisable=%s\nboot_apply=0\n' "$_sd" > "$_stmp"); then
        mv -f "$_stmp" "$_sucfg" 2>/dev/null || rm -f "$_stmp"
        sync
      fi
    fi
  fi
}

zf_lookup_profile() {
  _want_sha="$1"
  ZF_MATCH_FAMILY=""; ZF_MATCH_FIRMWARE=""; ZF_MATCH_TESTED="0"
  ZF_P_CPA_CURR=""; ZF_P_CPA_DIS=""; ZF_P_CPA_DEF=""; ZF_P_CPA_RDY=""
  ZF_P_CPA_SUP=""; ZF_P_CPA_XDEF=""; ZF_P_CPA_PRIO=""; ZF_P_CPA_STRIDE=""
  ZF_P_CPA_LOCK=""; ZF_P_VC_LOCK=""; ZF_P_PPS_OSTRAT=""; ZF_P_PPS_FO=""
  [ -n "$_want_sha" ] && [ -f "$ZF_PROFILES" ] || return 1
  while IFS='|' read -r _sha _fam _fw _tst _kmin _curr _dis _def _rdy _sup _xdef _prio _stride _lock _vclk _ostrat _fo; do
    case "$_sha" in ''|'#'*) continue ;; esac
    if [ "$_sha" = "$_want_sha" ]; then
      ZF_MATCH_FAMILY="$_fam"
      ZF_MATCH_FIRMWARE="$_fw"
      ZF_MATCH_TESTED="$_tst"
      ZF_P_CPA_CURR="$_curr"; ZF_P_CPA_DIS="$_dis"; ZF_P_CPA_DEF="$_def"
      ZF_P_CPA_RDY="$_rdy"; ZF_P_CPA_SUP="$_sup"; ZF_P_CPA_XDEF="$_xdef"
      ZF_P_CPA_PRIO="$_prio"; ZF_P_CPA_STRIDE="$_stride"; ZF_P_CPA_LOCK="$_lock"
      ZF_P_VC_LOCK="$_vclk"; ZF_P_PPS_OSTRAT="$_ostrat"; ZF_P_PPS_FO="$_fo"
      return 0
    fi
  done < "$ZF_PROFILES"
  return 1
}

install_service_hook() {
  if [ -d /data/adb ]; then
    mkdir -p "$SERVICE_DIR"
    cat > "$SERVICE_HOOK" <<'EOF'
#!/system/bin/sh
# OnePPS standalone anti-brick boot hook (channel-aware)
CHAN="$(head -n 1 /data/adb/onepps/channel_mode 2>/dev/null | tr -d '\r\n')"
case "$CHAN" in
  ksu)
    exit 0
    ;;
  root)
    export ONEPPS_FORCE_STANDALONE=1
    ;;
  *)
    if [ -f /data/adb/modules/PJX110_PPS_KSU/bin/zeroflash_control.sh ] && \
       [ ! -f /data/adb/modules/PJX110_PPS_KSU/disable ] && \
       [ ! -f /data/adb/modules/PJX110_PPS_KSU/remove ]; then
      exit 0
    fi
    if [ -x /data/adb/modules/opd2407_pps/ctl.sh ] && \
       [ ! -f /data/adb/modules/opd2407_pps/disable ] && \
       [ ! -f /data/adb/modules/opd2407_pps/remove ]; then
      exit 0
    fi
    export ONEPPS_FORCE_STANDALONE=1
    ;;
esac
CTL="/data/adb/onepps/onepps_ctl.sh"
if [ -f "$CTL" ]; then
  /system/bin/sh "$CTL" boot_run >/dev/null 2>&1 &
fi
exit 0
EOF
    chmod 755 "$SERVICE_HOOK"
    if [ -f "$LEGACY_OPD_HOOK" ] && grep -q 'OPD2407-PPS standalone' "$LEGACY_OPD_HOOK" 2>/dev/null; then
      rm -f "$LEGACY_OPD_HOOK" 2>/dev/null || true
    fi
    return 0
  fi
  return 1
}

remove_service_hook() {
  rm -f "$SERVICE_HOOK" 2>/dev/null || true
}

sync_standalone_service_hook() {
  _zb="$(sed -n 's/^boot_apply=//p' "$STANDALONE_STATE_DIR/zeroflash.conf" 2>/dev/null | head -n 1 | tr -d '\r')"
  _ub="$(sed -n 's/^boot_apply=//p' "$STANDALONE_STATE_DIR/ufcs.conf" 2>/dev/null | head -n 1 | tr -d '\r')"
  if [ "$_zb" = "1" ] || [ "$_ub" = "1" ]; then
    install_service_hook >/dev/null 2>&1 || true
  else
    remove_service_hook
  fi
}

zf_check_env() {
  ZF_COMPAT=0; ZF_REASON=""; ZF_KERNEL="$(uname -r)"
  ZF_KO_OK=0; ZF_PROFILES_OK=0; ZF_DRV_OK=0
  ZF_DTBO_ACTIVE=0; ZF_LOADED=0
  ZF_ACTIVE_PROFILE=0; ZF_ACTIVE_PPS_FIRST=0; ZF_ACTIVE_BOOST=0
  ZF_PPS_FULL_VBAT=""; ZF_FUSED=0
  ZF_MATCH_FIRMWARE=""; ZF_MATCH_TESTED="0"

  [ -f "$ZF_FUSE" ] && ZF_FUSED=1
  if zf_module_loaded; then
    ZF_LOADED=1
    ZF_ACTIVE_PROFILE="$(read_node "$ZF_MOD_PARAMS/profile")"
    ZF_ACTIVE_PPS_FIRST="$(read_node "$ZF_MOD_PARAMS/pps_first")"
    ZF_ACTIVE_BOOST="$(read_node "$ZF_MOD_PARAMS/active_boost")"
    [ -z "$ZF_ACTIVE_BOOST" ] && ZF_ACTIVE_BOOST="$(read_node "$ZF_MOD_PARAMS/boost")"
    ZF_PPS_FULL_VBAT="$(read_node "$ZF_MOD_PARAMS/pps_full_vbat_now")"
    case "$ZF_ACTIVE_PROFILE" in 0|33|55) ;; *) ZF_ACTIVE_PROFILE=0 ;; esac
    case "$ZF_ACTIVE_PPS_FIRST" in 0|1) ;; *) ZF_ACTIVE_PPS_FIRST=0 ;; esac
    case "$ZF_ACTIVE_BOOST" in 0|1|2) ;; *) ZF_ACTIVE_BOOST=0 ;; esac
  fi

  if [ "$ZF_LOADED" = "0" ] && zf_dtbo_has_pps; then
    ZF_DTBO_ACTIVE=1
  fi

  if [ -f "$ZF_KO" ] && [ ! -L "$ZF_KO" ]; then
    [ "$(hash_file "$ZF_KO")" = "$ZF_EXPECTED_KO_SHA" ] && ZF_KO_OK=1
  fi
  if [ -f "$ZF_PROFILES" ] && [ ! -L "$ZF_PROFILES" ]; then
    [ "$(hash_file "$ZF_PROFILES")" = "$ZF_EXPECTED_PROFILES_SHA" ] && ZF_PROFILES_OK=1
  fi
  _drv="$(zf_driver_path 2>/dev/null || true)"
  if [ -n "$_drv" ] && [ "$ZF_PROFILES_OK" = "1" ]; then
    _drv_sha="$(hash_file "$_drv")"
    zf_lookup_profile "$_drv_sha" && ZF_DRV_OK=1
  fi

  if [ "$ZF_DTBO_ACTIVE" = "1" ]; then
    ZF_REASON="当前已运行 DTBO 模式，请先恢复原厂 DTBO 并重启后再用动态模式"
    return 0
  fi
  if [ "$ZF_KO_OK" != "1" ] || [ "$ZF_PROFILES_OK" != "1" ]; then
    ZF_REASON="动态模式内核模块或适配表校验失败"
    return 0
  fi
  case "$ZF_KERNEL" in
    6.1.*-android14-11*) ;;
    *) ZF_REASON="当前内核（$ZF_KERNEL）非 Android 14 GKI 6.1"; return 0 ;;
  esac
  if [ "$ZF_DRV_OK" != "1" ]; then
    ZF_REASON="当前驱动（oplus_chg_v2.ko）未在 21 个已适配版本表中"
    return 0
  fi
  ZF_COMPAT=1
}

# Fast read-only status check using boot-scoped /dev tmpfs cache for immutable SHA-256 verification.
# Write/insmod paths (apply_state / boot_run) ALWAYS call full zf_check_env (never this cache).
zf_check_env_status_fast() {
  ZF_COMPAT=0; ZF_REASON=""
  ZF_DTBO_ACTIVE=0; ZF_LOADED=0
  ZF_ACTIVE_PROFILE=0; ZF_ACTIVE_PPS_FIRST=0; ZF_ACTIVE_BOOST=0
  ZF_PPS_FULL_VBAT=""; ZF_FUSED=0
  ZF_MATCH_FIRMWARE=""; ZF_MATCH_TESTED="0"

  [ -f "$ZF_FUSE" ] && ZF_FUSED=1
  if zf_module_loaded; then
    ZF_LOADED=1
    read_var ZF_ACTIVE_PROFILE "$ZF_MOD_PARAMS/profile"
    read_var ZF_ACTIVE_PPS_FIRST "$ZF_MOD_PARAMS/pps_first"
    read_var ZF_ACTIVE_BOOST "$ZF_MOD_PARAMS/active_boost"
    [ -z "$ZF_ACTIVE_BOOST" ] && read_var ZF_ACTIVE_BOOST "$ZF_MOD_PARAMS/boost"
    read_var ZF_PPS_FULL_VBAT "$ZF_MOD_PARAMS/pps_full_vbat_now"
    case "$ZF_ACTIVE_PROFILE" in 0|33|55) ;; *) ZF_ACTIVE_PROFILE=0 ;; esac
    case "$ZF_ACTIVE_PPS_FIRST" in 0|1) ;; *) ZF_ACTIVE_PPS_FIRST=0 ;; esac
    case "$ZF_ACTIVE_BOOST" in 0|1|2) ;; *) ZF_ACTIVE_BOOST=0 ;; esac
  fi

  if [ "$ZF_LOADED" = "0" ] && zf_dtbo_has_pps; then
    ZF_DTBO_ACTIVE=1
  fi

  read_var _apk_stamp "$SHARED_ONEPPS_DIR/.apk_ver"
  _want_key="2|${ZF_EXPECTED_KO_SHA}|${ZF_EXPECTED_PROFILES_SHA}|${ZF_EXPECTED_KO_REV}|${_apk_stamp}|${DEV_DIR}"
  _hit=0
  if [ -r "$PJX_ENV_CACHE" ] && [ ! -L "$PJX_ENV_CACHE" ]; then
    _ec_key=""
    _ec_compat=""; _ec_reason=""; _ec_fw=""; _ec_tst=""
    while IFS='=' read -r _ek _ev; do
      _ev="${_ev%"$CR"}"
      case "$_ek" in
        KEY)    _ec_key="$_ev" ;;
        COMPAT) _ec_compat="$_ev" ;;
        REASON) _ec_reason="$_ev" ;;
        FW)     _ec_fw="$_ev" ;;
        TESTED) _ec_tst="$_ev" ;;
      esac
    done < "$PJX_ENV_CACHE"
    # Strictly honor positive compatibility cache hits only (never lock in transient failures)
    if [ "$_ec_key" = "$_want_key" ] && [ "$_ec_compat" = "1" ]; then
      ZF_COMPAT="1"
      ZF_REASON=""
      ZF_MATCH_FIRMWARE="$_ec_fw"
      ZF_MATCH_TESTED="$_ec_tst"
      _hit=1
    fi
  fi

  if [ "$_hit" != "1" ]; then
    zf_check_env
    if [ "$ZF_COMPAT" = "1" ] && [ "$ZF_DTBO_ACTIVE" = "0" ]; then
      _etmp="${PJX_ENV_CACHE}.tmp.$$"
      if (umask 022; printf 'KEY=%s\nCOMPAT=1\nREASON=\nFW=%s\nTESTED=%s\n' \
          "$_want_key" "$ZF_MATCH_FIRMWARE" "$ZF_MATCH_TESTED" > "$_etmp" 2>/dev/null); then
        mv -f "$_etmp" "$PJX_ENV_CACHE" 2>/dev/null || rm -f "$_etmp" 2>/dev/null || true
      fi
    fi
  elif [ "$ZF_DTBO_ACTIVE" = "1" ]; then
    ZF_COMPAT=0
    ZF_REASON="当前已运行 DTBO 模式，请先恢复原厂 DTBO 并重启后再用动态模式"
  fi
}

ufcs_emit_pjx() {
  _u_cfg_dis=0; _u_cfg_boot=0
  if [ -f "$UFCS_CONFIG" ] && [ ! -L "$UFCS_CONFIG" ]; then
    _d=""; _b=""
    while IFS='=' read -r _uk _uv; do
      _uv="${_uv%"$CR"}"
      case "$_uk" in
        disable)    [ -z "$_d" ] && _d="$_uv" ;;
        boot_apply) [ -z "$_b" ] && _b="$_uv" ;;
      esac
    done < "$UFCS_CONFIG"
    case "$_d" in 0|1) _u_cfg_dis="$_d" ;; esac
    case "$_b" in 0|1) _u_cfg_boot="$_b" ;; esac
    [ "$_u_cfg_dis" = "1" ] || _u_cfg_boot=0
  fi
  if [ -r "$UFCS_ROOT/status" ] && [ -r "$UFCS_ROOT/force_active" ] && [ -r "$UFCS_ROOT/force_val" ]; then
    read_var _act "$UFCS_ROOT/force_active"
    read_var _val "$UFCS_ROOT/force_val"
    _eff=""
    while IFS= read -r _uln; do
      _uln="${_uln%"$CR"}"
      case "$_uln" in
        UFCS_DISABLE:\ effective=*type=Set_any\ v=*)
          _eff="${_uln##*v=}"
          break
          ;;
      esac
    done < "$UFCS_ROOT/status"
    case "$_eff" in 0|1) ;; *) _eff="0" ;; esac
    _dis=0
    [ "$_act" = "1" ] && [ "$_val" != "0" ] && _dis=1
    printf 'cap_ufcs=1\nufcs_available=1\nufcs_disabled=%s\nufcs_effective=%s\nufcs_boot=%s\n' "$_dis" "${_eff:-0}" "$_u_cfg_boot"
  else
    printf 'cap_ufcs=0\nufcs_available=0\nufcs_disabled=0\nufcs_effective=0\nufcs_boot=0\n'
  fi
}

cmd_status() {
  _run_mode="apk_standalone"
  _mod_active=0
  _mod_ver=""
  _cap_dtbo=0
  _disk_rev="$ZF_EXPECTED_KO_REV"
  if ksu_module_active; then
    _run_mode="ksu_linked"
    _mod_active=1
    [ -f "$KSU_MOD_DIR/bin/dtbo_state.sh" ] && _cap_dtbo=1
    if [ -r "$KSU_MOD_DIR/module.prop" ]; then
      while IFS='=' read -r _mk _mv; do
        if [ "$_mk" = "version" ]; then
          _mod_ver="${_mv%"$CR"}"
          break
        fi
      done < "$KSU_MOD_DIR/module.prop"
    fi
    _ksu_turbo=0
    _ksu_has_err=0
    _ksu_disk_rev=""
    if [ -r "$KSU_MOD_DIR/bin/zeroflash_control.sh" ]; then
      while IFS= read -r _kln; do
        case "$_kln" in
          *'55:0:0:2'*) _ksu_turbo=1 ;;
          *'ZF_APPLY_ERR="boost='*) _ksu_has_err=1 ;;
          ZF_EXPECTED_KO_REV=\"*\"*)
            _tmp_r="${_kln#ZF_EXPECTED_KO_REV=\"}"
            _ksu_disk_rev="${_tmp_r%%\"*}"
            ;;
        esac
      done < "$KSU_MOD_DIR/bin/zeroflash_control.sh"
    fi
    if [ "$_ksu_turbo" != "1" ] || [ "$_ksu_has_err" != "1" ]; then
      _mod_ver="${_mod_ver:-旧版} · 需升级"
    fi
    case "$_ksu_disk_rev" in
      ''|*[!0-9]*)
        if [ "$_ksu_turbo" = "1" ] && [ "$_ksu_has_err" = "1" ]; then _disk_rev="2"; else _disk_rev="1"; fi
        ;;
      *) _disk_rev="$_ksu_disk_rev" ;;
    esac
  fi

  zf_config_read
  zf_check_env_status_fast

  _eff_profile=0
  [ "$ZF_LOADED" = "1" ] && _eff_profile="$ZF_ACTIVE_PROFILE"
  _eff_first="$ZF_CFG_PPS_FIRST"
  [ "$ZF_LOADED" = "1" ] && _eff_first="$ZF_ACTIVE_PPS_FIRST"
  _eff_boost=0
  if [ "$ZF_LOADED" = "1" ] && [ "$_eff_profile" != "0" ]; then
    _eff_boost="$ZF_ACTIVE_BOOST"
  fi
  _led_ok=0
  [ "$_eff_boost" != "0" ] && _led_ok=1
  _fuse_reason=""
  [ "$ZF_FUSED" = "1" ] && _fuse_reason="上次开机加载未正常完成，已自动熔断"

  _ko_src="none"
  _ko_rev="0"
  _ko_is_latest="1"
  _ko_match="1"
  _ko_need_reboot="0"
  _ko_reboot_reason=""

  if [ "$ZF_LOADED" = "1" ]; then
    read_var _raw_src "$ZF_MOD_PARAMS/ko_source"
    case "$_raw_src" in
      1) _ko_src="ksu" ;;
      2) _ko_src="apk" ;;
      *) _ko_src="legacy" ;;
    esac
    read_var _raw_rev "$ZF_MOD_PARAMS/ko_rev"
    case "$_raw_rev" in
      ''|*[!0-9]*)
        if [ -r "$ZF_MOD_PARAMS/turbo_ready" ]; then _ko_rev="2"; else _ko_rev="1"; fi
        ;;
      *) _ko_rev="$_raw_rev" ;;
    esac
    if [ "$_ko_rev" -lt "$ZF_EXPECTED_KO_REV" ]; then
      _ko_is_latest="0"
    else
      _ko_is_latest="1"
    fi
    _want_src="apk"
    [ "$_run_mode" = "ksu_linked" ] && _want_src="ksu"
    if [ "$_ko_src" = "$_want_src" ]; then
      _ko_match="1"
    else
      _ko_match="0"
    fi

    if [ "$_ko_is_latest" != "1" ]; then
      if [ "$_run_mode" = "ksu_linked" ] && [ "$_disk_rev" -lt "$ZF_EXPECTED_KO_REV" ] && [ "$_ko_rev" -ge "$_disk_rev" ]; then
        _ko_need_reboot="0"
        _ko_reboot_reason="当前 KSU 模块驱动非最新（r${_disk_rev}），请升级模块至 v1.3.0-rc9+ 并重启，或切至独立 Root"
      else
        _ko_need_reboot="1"
        if [ "$_ko_rev" = "1" ]; then
          _ko_reboot_reason="内存驻留旧版驱动 (r1，不支持极速)，请重启生效最新"
        elif [ "$_run_mode" = "apk_standalone" ]; then
          _ko_reboot_reason="内存驻留旧版驱动 (r${_ko_rev})，重启生效 APK 最新 (r${ZF_EXPECTED_KO_REV})"
        else
          _ko_reboot_reason="内存驻留旧版驱动 (r${_ko_rev})，重启生效最新 (r${ZF_EXPECTED_KO_REV})"
        fi
      fi
    elif [ "$_ko_match" != "1" ]; then
      _ko_need_reboot="1"
      if [ "$_run_mode" = "apk_standalone" ] && [ "$_ko_src" = "ksu" ]; then
        _ko_reboot_reason="内存仍运行 KSU 驱动，请重启后由独立 Root 独立接管"
      elif [ "$_run_mode" = "ksu_linked" ] && [ "$_ko_src" = "apk" ]; then
        _ko_reboot_reason="内存仍运行 APK 驱动，请重启后切回 KSU 模块"
      else
        _ko_reboot_reason="内核驱动来源与通道不一致，请重启重新加载"
      fi
    fi
  elif [ "$_run_mode" = "ksu_linked" ] && [ "$_disk_rev" -lt "$ZF_EXPECTED_KO_REV" ]; then
    _ko_is_latest="0"
    _ko_reboot_reason="KSU 模块驱动版本较旧（r${_disk_rev}），建议升级模块至 v1.3.0-rc9+ 或切至独立 Root"
  fi

  _boot_def="0"
  _boot_def_reason=""
  if [ "$ZF_LOADED" = "0" ] && [ "$ZF_FUSED" = "0" ] && [ "$ZF_CFG_BOOT_APPLY" = "1" ] && [ "$ZF_CFG_PROFILE" != "0" ] && [ -f "$ZF_DEFERRED" ]; then
    _boot_def="1"
    _boot_def_reason="开机时正在快充，拔线后自动启用 $(zf_deferred_label "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST")"
  fi

  printf 'adapter=pjx110\ndevice_name=一加 Ace 3 Pro · PJX110\ncap_pps=1\ncap_power_mode=discrete\ncap_power_min=0\ncap_power_max=55\ncap_power_presets=0,33,55\ncap_boost_max=2\ncap_pps_first=1\ncap_dual_cell=1\nko_name=pjx110_pps_runtime.ko\ncap_dtbo=%s\nrun_mode=%s\nmod_active=%s\nmod_version=%s\nko_supported=%s\ndtbo_active=%s\nloaded=%s\nactive_w=%s\nconfig_w=%s\nboost=%s\nactive_boost=%s\npps_first=%s\nled_filter_ok=%s\npps_full_vbat=%s\nauto_start=%s\nfuse_tripped=%s\nfuse_reason=%s\nmatched_firmware=%s\nhardware_tested=%s\nincompat_reason=%s\nko_loaded_source=%s\nko_loaded_rev=%s\nko_expected_rev=%s\nko_is_latest=%s\nko_channel_match=%s\nko_need_reboot=%s\nko_reboot_reason=%s\nboot_deferred=%s\nboot_deferred_reason=%s\n' \
    "$_cap_dtbo" "$_run_mode" "$_mod_active" "$_mod_ver" \
    "$ZF_COMPAT" "$ZF_DTBO_ACTIVE" "$ZF_LOADED" "$_eff_profile" "$ZF_CFG_PROFILE" \
    "$ZF_CFG_BOOST" "$_eff_boost" "$_eff_first" "$_led_ok" "${ZF_PPS_FULL_VBAT:-}" \
    "$ZF_CFG_BOOT_APPLY" "$ZF_FUSED" "$_fuse_reason" "$ZF_MATCH_FIRMWARE" \
    "$ZF_MATCH_TESTED" "$ZF_REASON" "$_ko_src" "$_ko_rev" "$ZF_EXPECTED_KO_REV" \
    "$_ko_is_latest" "$_ko_match" "$_ko_need_reboot" "$_ko_reboot_reason" \
    "$_boot_def" "$_boot_def_reason"

  ufcs_emit_pjx
}

apply_state() {
  _target="$1"; _boot="$2"; _first="$3"; _boost="$4"
  [ "$_target" = "0" ] && { _boot=0; _boost=0; }

  # 1. KSU Module Linkage path (strictly isolated from standalone state)
  if ksu_module_active; then
    if zf_module_loaded && [ "$(read_node "$ZF_MOD_PARAMS/ko_source")" = "2" ]; then
      echo "当前内存仍驻留 APK 独立驱动，请先重启手机后再切回 KSU 模块" >&2
      return 1
    fi
    if [ "$_boot" = "1" ]; then
      disable_standalone_zf_boot_only
      disable_standalone_ufcs_boot_only
      remove_service_hook
    fi
    if [ "$_boost" = "2" ] && ! ksu_module_supports_turbo; then
      echo "当前 KSU 模块版本过旧（rc1–rc5 不支持极速热切），请升级模块至 v1.3.0-rc6+ 并重启手机，或卸载旧模块" >&2
      return 1
    fi
    _out="$(/system/bin/sh "$KSU_MOD_DIR/bin/zeroflash_control.sh" set "$_target" "$_boot" "$_first" "$_boost" 2>&1)"
    _rc=$?
    _res="$(printf '%s\n' "$_out" | sed -n 's/^result=//p' | head -n 1)"
    _msg="$(printf '%s\n' "$_out" | sed -n 's/^message=//p' | head -n 1)"
    if [ "$_rc" -ne 0 ] || [ "$_res" != "applied" ]; then
      if [ "$_boost" = "2" ] && [ "$_msg" = "无效的动态模式参数" ]; then
        echo "当前 KSU 模块版本过旧（rc1–rc5 不支持极速热切），请升级模块至 v1.3.0-rc6+ 并重启手机，或卸载旧模块" >&2
      else
        case "$_msg" in
          *"boost=2:"*"Invalid argument"*)
            echo "当前内核内存仍驻留旧版模块（不支持极速档），请重启手机后再切换" >&2
            ;;
          *)
            echo "${_msg:-动态模式切换失败，请拔掉充电线后重试}" >&2
            ;;
        esac
      fi
      return 1
    fi
    log_msg "KSU_SET OK: profile=${_target} boot=${_boot} pps_first=${_first} boost=${_boost}"
    if [ "$_target" = "0" ]; then
      echo "已热切回原厂状态"
    else
      case "$_boost" in
        2) echo "已生效 ${_target}W · 极速加速" ;;
        1) echo "已生效 ${_target}W · 均衡加速" ;;
        *) echo "已生效 ${_target}W" ;;
      esac
    fi
    return 0
  fi

  # 2. Standalone Root path (strictly isolated under /data/adb/onepps/state/pjx110/)
  zf_check_env
  if [ "$ZF_DTBO_ACTIVE" = "1" ] || [ "$ZF_COMPAT" != "1" ]; then
    echo "${ZF_REASON:-当前固件不适用动态模式}" >&2
    return 1
  fi

  if [ "$ZF_LOADED" = "1" ]; then
    # Strict runtime isolation: refuse mutating a KSU-loaded or legacy .ko from standalone Root!
    _loaded_src="$(read_node "$ZF_MOD_PARAMS/ko_source")"
    if [ "$_loaded_src" = "1" ]; then
      echo "当前内存仍驻留 KSU 模块驱动，为避免影响模块，请先重启手机后再由独立 Root 启用" >&2
      return 1
    elif [ "$_loaded_src" != "2" ]; then
      echo "当前内存仍驻留旧版驱动，请先重启手机后再由独立 Root 启用" >&2
      return 1
    fi

    _cur_p="$(read_node "$ZF_MOD_PARAMS/profile")"
    _cur_f="$(read_node "$ZF_MOD_PARAMS/pps_first")"
    _cur_b="$(read_node "$ZF_MOD_PARAMS/boost")"
    _cur_ab="$(read_node "$ZF_MOD_PARAMS/active_boost")"
    _eb=0
    if [ "$_target" != "0" ]; then
      _eb="$_boost"
      if [ "$_eb" = "2" ] && [ "$(read_node "$ZF_MOD_PARAMS/turbo_ready")" = "0" ]; then
        _eb=1
      fi
    fi

    _wfail=""
    if [ "$_cur_p" != "$_target" ]; then
      if ! _werr="$({ printf '%s\n' "$_target" > "$ZF_MOD_PARAMS/profile"; } 2>&1)"; then
        _wfail="profile=$_target: ${_werr}"
      fi
    fi
    if [ -z "$_wfail" ] && [ -w "$ZF_MOD_PARAMS/pps_first" ] && [ "$_cur_f" != "$_first" ]; then
      if ! _werr="$({ printf '%s\n' "$_first" > "$ZF_MOD_PARAMS/pps_first"; } 2>&1)"; then
        _wfail="pps_first=$_first: ${_werr}"
      fi
    fi
    if [ -z "$_wfail" ] && [ -w "$ZF_MOD_PARAMS/boost" ] && { [ "$_cur_b" != "$_boost" ] || [ "$_cur_ab" != "$_eb" ]; }; then
      if ! _werr="$({ printf '%s\n' "$_boost" > "$ZF_MOD_PARAMS/boost"; } 2>&1)"; then
        _wfail="boost=$_boost: ${_werr}"
      fi
    fi
    if [ -n "$_wfail" ]; then
      _aerr="$(printf '%s' "$_wfail" | tr '\r\n' '  ' | sed 's/^[[:space:]]*//;s/[[:space:]]*$//' | cut -c 1-140)"
      log_msg "HOTSWITCH ERR: aerr=${_aerr}"
      case "$_aerr" in
        *"Resource busy"*|*"busy"*)
          echo "当前正在快充，请先拔掉充电线再切换档位" >&2
          ;;
        *"boost=2:"*"Invalid argument"*)
          echo "当前内核内存仍驻留旧版模块（不支持极速档），请重启手机后再切换" >&2
          ;;
        *"Invalid argument"*)
          echo "参数被内核拒绝（${_aerr}），请重启手机后重试" >&2
          ;;
        *)
          _kerr="$(dmesg 2>/dev/null | grep 'PJX110_PPS_RUNTIME:' | grep -E 'failed|mismatch|unplug|missing|invalid|expected|partial|not found' | tail -n 1 | sed 's/.*PJX110_PPS_RUNTIME:[[:space:]]*//' | tr '\r\n' '  ' | cut -c 1-140)"
          _detail="${_aerr:-$_kerr}"
          echo "档位切换失败（${_detail}），请拔线后重试" >&2
          ;;
      esac
      return 2
    fi
    if [ "$(read_node "$ZF_MOD_PARAMS/profile")" != "$_target" ]; then
      echo "热切换回读校验失败，请刷新状态" >&2
      return 1
    fi
    if [ -r "$ZF_MOD_PARAMS/active_boost" ]; then
      _rb="$(read_node "$ZF_MOD_PARAMS/active_boost")"
      if [ "$_rb" != "$_eb" ]; then
        echo "热切换加速档位回读校验失败（expect=${_eb}, got=${_rb:-?}），请刷新状态" >&2
        return 1
      fi
    fi
  elif [ "$_target" != "0" ]; then
    mkdir -p "$STATE_DIR" || return 1
    (umask 077; printf 'profile=%s\nboost=%s\n' "$_target" "$_boost" > "$ZF_PENDING") || return 1
    sync
    if ! _insmod_out="$(insmod "$ZF_KO" \
        "activate=1" "profile=$_target" "pps_first=$_first" "boost=$_boost" "ko_source=2" \
        "cpa_curr_off=$ZF_P_CPA_CURR" "cpa_dis_off=$ZF_P_CPA_DIS" \
        "cpa_def_off=$ZF_P_CPA_DEF" "cpa_rdy_off=$ZF_P_CPA_RDY" \
        "cpa_sup_off=$ZF_P_CPA_SUP" "cpa_xdef_off=$ZF_P_CPA_XDEF" \
        "cpa_prio_off=$ZF_P_CPA_PRIO" "cpa_stride=$ZF_P_CPA_STRIDE" \
        "cpa_lock_off=$ZF_P_CPA_LOCK" "vc_lock_off=$ZF_P_VC_LOCK" \
        "pps_ostrat_off=$ZF_P_PPS_OSTRAT" "pps_fo_off=$ZF_P_PPS_FO" 2>&1)"; then
      rm -f "$ZF_PENDING"; sync
      _kerr="$(dmesg 2>/dev/null | grep 'PJX110_PPS_RUNTIME:' | grep -E 'failed|mismatch|unplug|missing|invalid|expected|partial|not found' | tail -n 1 | sed 's/.*PJX110_PPS_RUNTIME:[[:space:]]*//' | tr '\r\n' '  ' | cut -c 1-160)"
      _ierr="$(printf '%s' "$_insmod_out" | tr '\r\n' '  ' | sed 's/^[[:space:]]*//;s/[[:space:]]*$//' | cut -c 1-140)"
      _detail="${_kerr:-$_ierr}"
      log_msg "INSMOD ERR: profile=${_target} boost=${_boost} detail=${_detail}"
      if [ -n "$_detail" ]; then
        echo "内核模块加载失败（${_detail}），请拔线后重试" >&2
      else
        echo "内核模块加载失败（可能正在快充），请拔线后重试" >&2
      fi
      return 1
    fi
    _st="$(read_node "$ZF_MOD_PARAMS/status")"
    _pf="$(read_node "$ZF_MOD_PARAMS/profile")"
    rm -f "$ZF_PENDING"; sync
    if [ "$_st" != "2" ] || [ "$_pf" != "$_target" ]; then
      _fc="$(read_node "$ZF_MOD_PARAMS/failure_code")"
      _kerr="$(dmesg 2>/dev/null | grep 'PJX110_PPS_RUNTIME:' | grep -E 'failed|mismatch|unplug|missing|invalid|expected|partial|not found' | tail -n 1 | sed 's/.*PJX110_PPS_RUNTIME:[[:space:]]*//' | tr '\r\n' '  ' | cut -c 1-160)"
      log_msg "INSMOD BAD STATUS: st=${_st} fc=${_fc} pf=${_pf} detail=${_kerr}"
      echo "模块加载状态异常（status=${_st:-?} fc=${_fc:-?}${_kerr:+：$_kerr}），建议重启恢复原厂" >&2
      return 1
    fi
  fi

  rm -f "$ZF_FUSE" "$ZF_DEFERRED"
  zf_config_write "$_target" "$_boot" "$_first" "$_boost" || { echo "保存配置失败" >&2; return 1; }
  if [ "$_boot" = "1" ]; then
    # Enforce boot mutual exclusion: KSU module must not also auto-load on reboot.
    disable_ksu_zf_boot_only
    install_service_hook >/dev/null 2>&1 || true
  else
    sync_standalone_service_hook
  fi
  log_msg "STANDALONE_SET OK: profile=${_target} boot=${_boot} pps_first=${_first} boost=${_boost}"
  if [ "$_target" = "0" ]; then
    echo "已热切回原厂状态"
  else
    case "$_boost" in
      2) echo "已生效 ${_target}W · 极速加速" ;;
      1) echo "已生效 ${_target}W · 均衡加速" ;;
      *) echo "已生效 ${_target}W" ;;
    esac
  fi
}

cmd_apply() {
  _w="$1"
  case "$_w" in 0|33|55) ;; *) echo "PJX110 仅支持 0 / 33 / 55 档位" >&2; exit 2 ;; esac
  zf_config_read
  zf_check_env
  _first="$ZF_CFG_PPS_FIRST"
  [ "$ZF_LOADED" = "1" ] && _first="$ZF_ACTIVE_PPS_FIRST"
  _boost="$ZF_CFG_BOOST"
  [ "$ZF_LOADED" = "1" ] && [ "$ZF_ACTIVE_PROFILE" != "0" ] && _boost="$ZF_ACTIVE_BOOST"
  _boot="$ZF_CFG_BOOT_APPLY"
  apply_state "$_w" "$_boot" "$_first" "$_boost"
}

cmd_disable() {
  zf_config_read
  zf_check_env
  _first="$ZF_CFG_PPS_FIRST"
  [ "$ZF_LOADED" = "1" ] && _first="$ZF_ACTIVE_PPS_FIRST"
  apply_state 0 0 "$_first" 0
}

cmd_set_boost() {
  _lv="$1"
  case "$_lv" in 0|1|2) ;; *) echo "充电加速档位无效：$_lv（应为 0/1/2）" >&2; exit 2 ;; esac
  zf_config_read
  zf_check_env
  _cur="$ZF_CFG_PROFILE"
  [ "$ZF_LOADED" = "1" ] && _cur="$ZF_ACTIVE_PROFILE"
  if [ "$_cur" = "0" ]; then
    echo "请先启用 33W 或 55W 动态模式后再调节充电加速" >&2
    exit 2
  fi
  _first="$ZF_CFG_PPS_FIRST"
  [ "$ZF_LOADED" = "1" ] && _first="$ZF_ACTIVE_PPS_FIRST"
  apply_state "$_cur" "$ZF_CFG_BOOT_APPLY" "$_first" "$_lv"
}

cmd_set_pps_first() {
  _v="$1"
  case "$_v" in 0|1) ;; *) echo "参数无效：$_v" >&2; exit 2 ;; esac
  zf_config_read
  zf_check_env
  _cur="$ZF_CFG_PROFILE"
  [ "$ZF_LOADED" = "1" ] && _cur="$ZF_ACTIVE_PROFILE"
  _boost="$ZF_CFG_BOOST"
  [ "$ZF_LOADED" = "1" ] && [ "$_cur" != "0" ] && _boost="$ZF_ACTIVE_BOOST"
  apply_state "$_cur" "$ZF_CFG_BOOT_APPLY" "$_v" "$_boost"
}

cmd_set_autoboot() {
  _v="$1"
  case "$_v" in 0|1) ;; *) echo "参数无效：$_v" >&2; exit 2 ;; esac
  zf_config_read
  zf_check_env
  _cur="$ZF_CFG_PROFILE"
  [ "$ZF_LOADED" = "1" ] && _cur="$ZF_ACTIVE_PROFILE"
  if [ "$_v" = "1" ] && [ "$_cur" = "0" ]; then
    echo "请先开启 33W 或 55W 档位后再启用开机自启" >&2
    exit 2
  fi
  _first="$ZF_CFG_PPS_FIRST"
  [ "$ZF_LOADED" = "1" ] && _first="$ZF_ACTIVE_PPS_FIRST"
  _boost="$ZF_CFG_BOOST"
  [ "$ZF_LOADED" = "1" ] && [ "$_cur" != "0" ] && _boost="$ZF_ACTIVE_BOOST"
  apply_state "$_cur" "$_v" "$_first" "$_boost"
}

cmd_clear_fuse() {
  if ksu_module_active; then
    /system/bin/sh "$KSU_MOD_DIR/bin/zeroflash_control.sh" clear_fuse >/dev/null 2>&1 || true
    log_msg "KSU FUSE CLEARED"
    echo "已清除开机熔断标记"
    return 0
  fi
  rm -f "$ZF_FUSE" "$ZF_PENDING" "$ZF_DEFERRED" 2>/dev/null || true
  sync
  log_msg "STANDALONE FUSE CLEARED"
  echo "已清除开机熔断标记"
}

cmd_set_ufcs() {
  _dis="$1"; _boot="${2:-0}"
  case "$_dis:$_boot" in
    0:0|1:0|1:1) ;;
    0:1) _boot=0 ;;
    *) echo "UFCS 参数无效" >&2; exit 2 ;;
  esac
  if ksu_module_active && [ -f "$KSU_MOD_DIR/bin/ufcs_control.sh" ]; then
    _out="$(/system/bin/sh "$KSU_MOD_DIR/bin/ufcs_control.sh" set "$_dis" "$_boot" 2>&1)"
    _rc=$?
    _res="$(printf '%s\n' "$_out" | sed -n 's/^result=//p' | head -n 1)"
    _msg="$(printf '%s\n' "$_out" | sed -n 's/^message=//p' | head -n 1)"
    if [ "$_rc" -ne 0 ] || [ "$_res" != "applied" ]; then
      echo "${_msg:-UFCS 设置失败}" >&2
      return 1
    fi
    if [ "$_dis" = "1" ]; then echo "已关闭 UFCS 协议"; else echo "已恢复系统默认 UFCS"; fi
    return 0
  fi

  if [ ! -w "$UFCS_ROOT/force_active" ] || [ ! -w "$UFCS_ROOT/force_val" ]; then
    echo "UFCS_DISABLE 接口不可写" >&2
    return 1
  fi
  if [ "$_dis" = "1" ]; then
    printf '0\n' > "$UFCS_ROOT/force_active" || return 1
    printf '1\n' > "$UFCS_ROOT/force_val" || return 1
    printf '1\n' > "$UFCS_ROOT/force_active" || return 1
  else
    printf '0\n' > "$UFCS_ROOT/force_active" || return 1
  fi
  mkdir -p "$STATE_DIR" 2>/dev/null || true
  _utmp="$UFCS_CONFIG.tmp.$$"
  (umask 077; printf 'format=1\ndisable=%s\nboot_apply=%s\n' "$_dis" "$_boot" > "$_utmp") || { rm -f "$_utmp"; return 1; }
  mv -f "$_utmp" "$UFCS_CONFIG" || { rm -f "$_utmp"; return 1; }
  sync
  if [ "$_boot" = "1" ]; then
    disable_ksu_ufcs_boot_only
    install_service_hook >/dev/null 2>&1 || true
  else
    sync_standalone_service_hook
  fi
  log_msg "STANDALONE UFCS SET: disable=${_dis} boot=${_boot}"
  if [ "$_dis" = "1" ]; then echo "已关闭 UFCS 协议"; else echo "已恢复系统默认 UFCS"; fi
}

cmd_boot_run() {
  if ksu_module_active; then
    exit 0
  fi
  if ! mkdir "$BOOT_LOCK" 2>/dev/null; then
    exit 0
  fi
  trap 'rmdir "$BOOT_LOCK" 2>/dev/null || true' EXIT

  if [ "$(getprop persist.sys.safemode)" = "1" ] || [ "$(getprop ro.sys.safemode)" = "1" ]; then
    log_msg "BOOT SKIP: Android safe mode"
    exit 0
  fi

  if [ -e "$ZF_PENDING" ]; then
    mkdir -p "$STATE_DIR" 2>/dev/null || true
    (umask 077; printf 'tripped=1\nreason=previous_boot_incomplete\n' > "$ZF_FUSE") || true
    rm -f "$ZF_PENDING"
    zf_config_read
    zf_config_write "$ZF_CFG_PROFILE" 0 "$ZF_CFG_PPS_FIRST" "$ZF_CFG_BOOST" || true
    sync_standalone_service_hook
    sync
    log_msg "FUSE TRIPPED: previous boot did not clear pending sentinel"
    exit 0
  fi

  i=0
  while [ "$i" -lt 90 ]; do
    if [ "$(getprop sys.boot_completed)" = "1" ] && [ -r "$UFCS_ROOT/status" ]; then
      break
    fi
    sleep 1
    i=$((i + 1))
  done
  [ "$(getprop sys.boot_completed)" = "1" ] || exit 0
  sleep 2

  # Apply saved standalone UFCS disable if requested
  if [ -f "$UFCS_CONFIG" ] && [ ! -L "$UFCS_CONFIG" ]; then
    _ud="$(sed -n 's/^disable=//p' "$UFCS_CONFIG" 2>/dev/null | head -n 1 | tr -d '\r')"
    _ub="$(sed -n 's/^boot_apply=//p' "$UFCS_CONFIG" 2>/dev/null | head -n 1 | tr -d '\r')"
    if [ "$_ud:$_ub" = "1:1" ]; then
      cmd_set_ufcs 1 1 >/dev/null 2>&1 || true
    fi
  fi

  [ ! -e "$ZF_FUSE" ] || exit 0
  zf_config_read
  [ "$ZF_CFG_BOOT_APPLY" = "1" ] || exit 0
  case "$ZF_CFG_PROFILE" in 33|55) ;; *) exit 0 ;; esac

  zf_check_env
  [ "$ZF_COMPAT" = "1" ] && [ "$ZF_DTBO_ACTIVE" = "0" ] && [ "$ZF_LOADED" = "0" ] || exit 0

  if zf_fast_charge_active; then
    (umask 022; printf 'state=waiting_unplug\nprofile=%s\nboost=%s\nsource=apk\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_DEFERRED") 2>/dev/null || true
    log_msg "BOOT DEFERRED: fast charge active, spawning boot_watch"
    ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    exit 0
  fi

  mkdir -p "$STATE_DIR" 2>/dev/null || exit 0
  (umask 077; printf 'profile=%s\nboost=%s\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_PENDING") || exit 0
  sync
  log_msg "BOOT INSMOD: profile=${ZF_CFG_PROFILE} pps_first=${ZF_CFG_PPS_FIRST} boost=${ZF_CFG_BOOST}"
  if insmod "$ZF_KO" \
      "activate=1" "profile=$ZF_CFG_PROFILE" "pps_first=$ZF_CFG_PPS_FIRST" "boost=$ZF_CFG_BOOST" "ko_source=2" \
      "cpa_curr_off=$ZF_P_CPA_CURR" "cpa_dis_off=$ZF_P_CPA_DIS" \
      "cpa_def_off=$ZF_P_CPA_DEF" "cpa_rdy_off=$ZF_P_CPA_RDY" \
      "cpa_sup_off=$ZF_P_CPA_SUP" "cpa_xdef_off=$ZF_P_CPA_XDEF" \
      "cpa_prio_off=$ZF_P_CPA_PRIO" "cpa_stride=$ZF_P_CPA_STRIDE" \
      "cpa_lock_off=$ZF_P_CPA_LOCK" "vc_lock_off=$ZF_P_VC_LOCK" \
      "pps_ostrat_off=$ZF_P_PPS_OSTRAT" "pps_fo_off=$ZF_P_PPS_FO" >> "$LOG_FILE" 2>&1; then
    sleep 3
    rm -f "$ZF_PENDING" "$ZF_DEFERRED"; sync
    log_msg "BOOT VERIFIED: sentinel cleared"
  else
    rm -f "$ZF_PENDING"; sync
    if zf_fast_charge_active || dmesg 2>/dev/null | tail -n 30 | grep -q 'fast charge active'; then
      (umask 022; printf 'state=waiting_unplug\nprofile=%s\nboost=%s\nsource=apk\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_DEFERRED") 2>/dev/null || true
      log_msg "BOOT DEFERRED (race): fast charge active during insmod, spawning boot_watch"
      ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    else
      log_msg "BOOT INSMOD FAILED"
    fi
  fi
}

cmd_boot_watch() {
  if ! mkdir "$ZF_WATCH_LOCK" 2>/dev/null; then
    _old_pid="$(cat "$ZF_WATCH_LOCK/pid" 2>/dev/null || true)"
    if [ -n "$_old_pid" ] && kill -0 "$_old_pid" 2>/dev/null; then
      exit 0
    fi
    rm -rf "$ZF_WATCH_LOCK" 2>/dev/null || true
    mkdir "$ZF_WATCH_LOCK" 2>/dev/null || exit 0
  fi
  printf '%s\n' "$$" > "$ZF_WATCH_LOCK/pid" 2>/dev/null || true
  trap 'rm -rf "$ZF_WATCH_LOCK" 2>/dev/null || true' EXIT INT TERM HUP

  _i=0
  while [ "$_i" -lt 28800 ]; do
    if [ "$(read_saved_channel_mode)" = "ksu" ] || ksu_module_active; then
      rm -f "$ZF_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if [ -e "$ZF_FUSE" ] || zf_module_loaded || zf_dtbo_has_pps; then
      rm -f "$ZF_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    zf_config_read
    if [ "$ZF_CFG_BOOT_APPLY" != "1" ] || [ "$ZF_CFG_PROFILE" = "0" ]; then
      rm -f "$ZF_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if ! zf_fast_charge_active; then
      sleep 2
      if ! zf_fast_charge_active && ! zf_module_loaded; then
        zf_check_env
        if [ "$ZF_COMPAT" != "1" ] || [ "$ZF_DTBO_ACTIVE" = "1" ]; then
          rm -f "$ZF_DEFERRED" 2>/dev/null || true
          exit 0
        fi
        mkdir -p "$STATE_DIR" 2>/dev/null || exit 0
        (umask 077; printf 'profile=%s\nboost=%s\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_PENDING") || exit 0
        sync
        if insmod "$ZF_KO" \
            "activate=1" "profile=$ZF_CFG_PROFILE" "pps_first=$ZF_CFG_PPS_FIRST" "boost=$ZF_CFG_BOOST" "ko_source=2" \
            "cpa_curr_off=$ZF_P_CPA_CURR" "cpa_dis_off=$ZF_P_CPA_DIS" \
            "cpa_def_off=$ZF_P_CPA_DEF" "cpa_rdy_off=$ZF_P_CPA_RDY" \
            "cpa_sup_off=$ZF_P_CPA_SUP" "cpa_xdef_off=$ZF_P_CPA_XDEF" \
            "cpa_prio_off=$ZF_P_CPA_PRIO" "cpa_stride=$ZF_P_CPA_STRIDE" \
            "cpa_lock_off=$ZF_P_CPA_LOCK" "vc_lock_off=$ZF_P_VC_LOCK" \
            "pps_ostrat_off=$ZF_P_PPS_OSTRAT" "pps_fo_off=$ZF_P_PPS_FO" >> "$LOG_FILE" 2>&1; then
          sleep 3
          rm -f "$ZF_PENDING" "$ZF_DEFERRED"; sync
          log_msg "BOOT WATCH OK: auto-applied profile=${ZF_CFG_PROFILE} boost=${ZF_CFG_BOOST} after unplug"
          exit 0
        else
          rm -f "$ZF_PENDING"; sync
          if ! zf_fast_charge_active; then
            rm -f "$ZF_DEFERRED" 2>/dev/null || true
            log_msg "BOOT WATCH FAILED: non-charging insmod error"
            exit 0
          fi
        fi
      fi
    fi
    sleep 3
    _i=$((_i + 1))
  done
  rm -f "$ZF_DEFERRED" 2>/dev/null || true
}

cmd_logs() {
  echo "=== PJX110 内核与 PPS 日志 ==="
  dmesg 2>/dev/null | grep -Ei 'pjx110_pps_runtime|OPLUS_CHG\[(CPA|PPS|UFCS)\]|oplus_third_pps_target_voltage_check|voltage_cell1' | tail -n 32
  if [ -f "$LOG_FILE" ]; then
    echo ""
    echo "=== OnePPS 独立运行记录 ==="
    tail -n 20 "$LOG_FILE"
  fi
}

diag_dump_file() {
  _label="$1"; _path="$2"; _max="${3:-80}"
  if [ -f "$_path" ] && [ -r "$_path" ]; then
    printf -- '--- %s (%s) ---\n' "$_label" "$_path"
    tail -n "$_max" "$_path" 2>/dev/null | tr -d '\r'
  else
    printf -- '--- %s (%s): missing ---\n' "$_label" "$_path"
  fi
}

cmd_diag_ext() {
  echo ""
  echo "=== DIAG_KERNEL_DRIVER ==="
  echo "--- loaded_modules ---"
  grep -Ei '^(pjx110_pps_runtime|opd2407_pps_cpa|oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa)' /proc/modules 2>/dev/null || echo "none"

  echo "--- pjx110_pps_runtime_params ---"
  if [ -d "$ZF_MOD_PARAMS" ]; then
    for _pf in "$ZF_MOD_PARAMS"/*; do
      [ -r "$_pf" ] || continue
      printf '%s=%s\n' "${_pf##*/}" "$(head -n 1 "$_pf" 2>/dev/null | tr -d '\r\n')"
    done
  else
    echo "module_not_loaded=1"
  fi

  echo "--- integrity_and_symbols ---"
  if zf_dtbo_has_pps; then
    kv dt_pps_node_exists 1
  else
    kv dt_pps_node_exists 0
  fi

  _drv="$(zf_driver_path 2>/dev/null || true)"
  if [ -n "$_drv" ]; then
    _drv_sha="$(hash_file "$_drv" 2>/dev/null || echo err)"
    _drv_sz="$(wc -c < "$_drv" 2>/dev/null | tr -d ' ')"
    kv oplus_chg_v2_path "$_drv"
    kv oplus_chg_v2_size "$_drv_sz"
    kv oplus_chg_v2_sha256 "$_drv_sha"
    if [ -f "$ZF_PROFILES" ]; then
      _mrow="$(grep "^${_drv_sha}|" "$ZF_PROFILES" 2>/dev/null | head -n 1 | cut -d'|' -f2-4)"
      kv oplus_chg_v2_profile_match "${_mrow:-UNMATCHED}"
    fi
  else
    kv oplus_chg_v2_path missing
  fi

  kv ksu_ko_sha256 "$([ -f "$KSU_MOD_DIR/ko/pjx110_pps_runtime.ko" ] && hash_file "$KSU_MOD_DIR/ko/pjx110_pps_runtime.ko" || echo missing)"
  kv ksu_profiles_sha256 "$([ -f "$KSU_MOD_DIR/ko/zeroflash_profiles.tsv" ] && hash_file "$KSU_MOD_DIR/ko/zeroflash_profiles.tsv" || echo missing)"
  kv apk_ko_sha256 "$([ -f "$ZF_KO" ] && hash_file "$ZF_KO" || echo missing)"
  kv apk_profiles_sha256 "$([ -f "$ZF_PROFILES" ] && hash_file "$ZF_PROFILES" || echo missing)"
  kv apk_payload_stamp "$(read_node "$SHARED_ONEPPS_DIR/.apk_ver")"
  kv channel_mode_file "$(read_saved_channel_mode)"
  kv ksu_mod_disable "$([ -f "$KSU_MOD_DIR/disable" ] && echo 1 || echo 0)"
  kv ksu_mod_remove "$([ -f "$KSU_MOD_DIR/remove" ] && echo 1 || echo 0)"
  kv service_hook_exists "$([ -f "$SERVICE_HOOK" ] && echo 1 || echo 0)"
  kv ctld_running "$(ps -A 2>/dev/null | grep '[o]nepps_ctld' | head -n 2 | awk '{print $2 ":" $NF}' | tr '\n' ' ')"

  if [ ! -r "$ZF_MOD_PARAMS/ko_rev" ] && [ -r /proc/kallsyms ] && [ "$(read_node /proc/sys/kernel/kptr_restrict)" != "2" ]; then
    _ks="$(grep -F -e pjx110_boost_set -e apply_boost_state /proc/kallsyms 2>/dev/null | head -n 4)"
    _a="$(printf '%s\n' "$_ks" | awk '$3=="pjx110_boost_set"{print $1; exit}')"
    _b="$(printf '%s\n' "$_ks" | awk '$3=="apply_boost_state"{print $1; exit}')"
    if [ -n "$_a" ] && [ -n "$_b" ]; then
      if [ "$_a" = "0000000000000000" ] || [ "$_b" = "0000000000000000" ]; then
        kv kallsyms_boost_delta present_masked
      else
        kv kallsyms_boost_delta "$(printf '0x%x' "$((0x$_b - 0x$_a))")"
      fi
    else
      kv kallsyms_boost_delta none
    fi
  fi

  diag_dump_file "ksu_module_prop" "$KSU_MOD_DIR/module.prop" 20
  diag_dump_file "standalone_zeroflash_conf" "$STANDALONE_STATE_DIR/zeroflash.conf" 20
  diag_dump_file "standalone_ufcs_conf" "$STANDALONE_STATE_DIR/ufcs.conf" 20
  diag_dump_file "standalone_zeroflash_fuse" "$STANDALONE_STATE_DIR/zeroflash.fuse" 20
  diag_dump_file "standalone_zeroflash_pending" "$STANDALONE_STATE_DIR/zeroflash.pending" 20
  diag_dump_file "standalone_boot_deferred" "/dev/.onepps_standalone_pjx110_boot_deferred" 20
  diag_dump_file "ksu_zeroflash_conf" "$KSU_STATE_DIR/zeroflash.conf" 20
  diag_dump_file "ksu_ufcs_conf" "$KSU_STATE_DIR/ufcs.conf" 20
  diag_dump_file "ksu_zeroflash_fuse" "$KSU_STATE_DIR/zeroflash.fuse" 20
  diag_dump_file "ksu_zeroflash_pending" "$KSU_STATE_DIR/zeroflash.pending" 20
  diag_dump_file "ksu_boot_deferred" "/dev/.onepps_boot_deferred" 20

  echo ""
  echo "=== DIAG_DMESG ==="
  _dm="$(dmesg 2>/dev/null | tail -n 8000 | grep -E 'PJX110_PPS_RUNTIME|opd2407_pps_cpa|OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|sc8517|VIRTUAL_CP|CHG_WIRED|MMS_WIRED|BATT|GAUGE|WLS|COMMON)\]|oplus_third_pps|cp not work|pdo set|pps config|voltage_cell|PPS_BOOST_VOTER|HIDL_VOTER|LED_ON_VOTER|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 300)"
  if [ -n "$_dm" ]; then
    printf '%s\n' "$_dm"
  else
    echo "(no targeted charging/driver dmesg lines)"
    dmesg 2>/dev/null | tail -n 4000 | grep -E 'oplus_chg|pps|ufcs|vooc|typec|tcpc|pd_engine' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 60
  fi

  echo ""
  echo "=== DIAG_RUNTIME_LOG ==="
  diag_dump_file "standalone_runtime_log" "$LOG_FILE" 120
  diag_dump_file "ksu_zeroflash_log" "$KSU_STATE_DIR/zeroflash.log" 80
}

cmd_dtbo_require() {
  if ! ksu_module_active || [ ! -f "$KSU_MOD_DIR/bin/dtbo_state.sh" ]; then
    echo "DTBO 模式仅在刷入 PJX110-PPS-KSU 模块联动时可用" >&2
    return 1
  fi
  return 0
}

cmd_dtbo_status() {
  cmd_dtbo_require || exit 1
  /system/bin/sh "$KSU_MOD_DIR/bin/dtbo_state.sh"
}

cmd_dtbo_mode() {
  cmd_dtbo_require || exit 1
  case "${1:-}" in
    enable)
      /system/bin/sh "$KSU_MOD_DIR/bin/patch_mode.sh" enable
      ;;
    recheck)
      /system/bin/sh "$KSU_MOD_DIR/bin/patch_mode.sh" recheck
      ;;
    promote)
      /system/bin/sh "$KSU_MOD_DIR/bin/promote_full.sh"
      ;;
    select_static)
      _snap="$(/system/bin/sh "$KSU_MOD_DIR/bin/dtbo_state.sh" 2>/dev/null || true)"
      _slot="$(printf '%s\n' "$_snap" | sed -n 's/^slot_suffix=//p' | head -n 1 | tr -d '\r')"
      _sha="$(printf '%s\n' "$_snap" | sed -n 's/^sha256=//p' | head -n 1 | tr -d '\r')"
      if [ -z "$_slot" ] || [ -z "$_sha" ]; then
        echo "无法读取当前槽位或 DTBO 哈希，请先校验 DTBO" >&2
        exit 1
      fi
      /system/bin/sh "$KSU_MOD_DIR/bin/select_static_full.sh" "$_slot" "$_sha"
      ;;
    *)
      echo "不支持的 DTBO 模式操作: ${1:-}" >&2
      exit 22
      ;;
  esac
}

cmd_dtbo_apply() {
  cmd_dtbo_require || exit 1
  _target="${1:-}"
  case "$_target" in
    stock|pps33|pps55) ;;
    *)
      echo "不支持的 DTBO 档位: $_target" >&2
      exit 22
      ;;
  esac
  _snap="$(/system/bin/sh "$KSU_MOD_DIR/bin/dtbo_state.sh" 2>/dev/null || true)"
  _mm="$(printf '%s\n' "$_snap" | sed -n 's/^management_mode=//p' | head -n 1 | tr -d '\r')"
  if [ "$_mm" = "patch" ]; then
    /system/bin/sh "$KSU_MOD_DIR/bin/patch_toggle.sh" "$_target"
  else
    /system/bin/sh "$KSU_MOD_DIR/bin/toggle.sh" "$_target"
  fi
}

cmd_reboot() {
  sync
  /system/bin/svc power reboot 2>/dev/null || /system/bin/reboot
}

if [ "${1:-status}" != "boot_run" ] && [ "${1:-status}" != "boot_watch" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ] && ! ksu_module_active; then
  echo "未检测到 PJX110-PPS-KSU 模块，请先启用或切至「独立 Root」" >&2
  exit 14
fi

case "${1:-status}" in
  status)        cmd_status ;;
  apply)         cmd_apply "$2" ;;
  disable)       cmd_disable ;;
  set_boost)     cmd_set_boost "$2" ;;
  set_pps_first) cmd_set_pps_first "$2" ;;
  set_autoboot)  cmd_set_autoboot "$2" ;;
  clear_fuse)    cmd_clear_fuse ;;
  set_ufcs)      cmd_set_ufcs "$2" "$3" ;;
  boot_run)      cmd_boot_run ;;
  boot_watch)    cmd_boot_watch ;;
  logs)          cmd_logs ;;
  diag_ext)      cmd_diag_ext ;;
  dtbo_status)   cmd_dtbo_status ;;
  dtbo_mode)     cmd_dtbo_mode "$2" ;;
  dtbo_apply)    cmd_dtbo_apply "$2" ;;
  reboot)        cmd_reboot ;;
  *) echo "Usage: $0 {status|apply <0|33|55>|disable|set_boost <0|1|2>|set_pps_first <0|1>|set_autoboot <0|1>|clear_fuse|set_ufcs <0|1> [0|1]|boot_run|logs|dtbo_status|dtbo_mode <...>|dtbo_apply <stock|pps33|pps55>|reboot}" >&2; exit 1 ;;
esac
