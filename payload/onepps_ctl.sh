#!/system/bin/sh
# OnePPS — Universal multi-device PPS & Charging Control Backend
# Auto-detects device adapter: pjx110 | opd2407 | generic
# Strictly isolates standalone Root state (/data/adb/onepps/state/) from KSU modules,
# and automatically manages boot-autostart mutual exclusion across channel switches.

ONEPPS_DIR="${0%/*}"
SHARED_ONEPPS_DIR="/data/adb/onepps"
CHANNEL_MODE_FILE="$SHARED_ONEPPS_DIR/channel_mode"
STANDALONE_STATE_ROOT="$SHARED_ONEPPS_DIR/state"
GENERIC_STATE_DIR="$STANDALONE_STATE_ROOT/generic"
GENERIC_UFCS_CFG="$GENERIC_STATE_DIR/ufcs.conf"
LEGACY_GENERIC_UFCS_CFG="$SHARED_ONEPPS_DIR/ufcs.conf"
SERVICE_DIR="/data/adb/service.d"
SERVICE_HOOK="$SERVICE_DIR/onepps_boot.sh"
LEGACY_OPD_HOOK="$SERVICE_DIR/opd2407_pps_boot.sh"
UFCS_ROOT="/proc/oplus-votable/UFCS_DISABLE"

PJX_KSU_MOD_DIR="/data/adb/modules/PJX110_PPS_KSU"
PJX_KSU_STATE_DIR="/data/adb/PJX110_PPS_KSU"
OPD_KSU_MOD_DIR="/data/adb/modules/opd2407_pps"
OPD_KSU_STATE_DIR="/data/adb/opd2407_pps"
STATIC_CACHE_FILE="/dev/.onepps_static_cache_v2"

CR="$(printf '\r')"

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

extract_bracket_var() {
  case "$2" in
    *'['*']'*)
      _eb="${2#*'['}"
      _eb="${_eb%%']'*}"
      ;;
    *)
      _eb=""
      ;;
  esac
  eval "$1=\$_eb"
}

extract_bracket() {
  extract_bracket_var _eb_out "$1"
  printf '%s\n' "$_eb_out"
}

read_saved_channel_mode() {
  read_var _cm "$CHANNEL_MODE_FILE"
  case "$_cm" in
    root|ksu|auto) printf '%s\n' "$_cm" ;;
    *) printf 'auto\n' ;;
  esac
}

pjx110_ksu_installed_active() {
  [ -f "$PJX_KSU_MOD_DIR/bin/zeroflash_control.sh" ] && \
  [ ! -f "$PJX_KSU_MOD_DIR/disable" ] && \
  [ ! -f "$PJX_KSU_MOD_DIR/remove" ]
}

opd2407_ksu_installed_active() {
  [ -x "$OPD_KSU_MOD_DIR/ctl.sh" ] && \
  [ ! -f "$OPD_KSU_MOD_DIR/disable" ] && \
  [ ! -f "$OPD_KSU_MOD_DIR/remove" ]
}

detect_adapter_uncached() {
  vals="$(
    for k in ro.product.device ro.product.vendor.device ro.product.odm.device ro.build.product ro.product.model; do
      getprop "$k" 2>/dev/null
    done
  )"
  if printf '%s\n' "$vals" | grep -Eiq 'corvette|PJX110'; then
    echo "pjx110"
  elif printf '%s\n' "$vals" | grep -Eiq 'OPD2407|OP615AL1|k6897v1_64'; then
    echo "opd2407"
  else
    echo "generic"
  fi
}

load_static_cache() {
  C_VER=""
  C_ADAPTER=""
  C_MODEL=""
  C_DEV=""
  C_BUILD=""
  C_OTA=""
  C_KVER=""
  C_BTYPE=""
  C_DESIGN=""
  if [ -r "$STATIC_CACHE_FILE" ] && [ ! -L "$STATIC_CACHE_FILE" ]; then
    while IFS='=' read -r _ck _cv; do
      _cv="${_cv%"$CR"}"
      case "$_ck" in
        C_VER)     C_VER="$_cv" ;;
        C_ADAPTER) C_ADAPTER="$_cv" ;;
        C_MODEL)   C_MODEL="$_cv" ;;
        C_DEV)     C_DEV="$_cv" ;;
        C_BUILD)   C_BUILD="$_cv" ;;
        C_OTA)     C_OTA="$_cv" ;;
        C_KVER)    C_KVER="$_cv" ;;
        C_BTYPE)   C_BTYPE="$_cv" ;;
        C_DESIGN)  C_DESIGN="$_cv" ;;
      esac
    done < "$STATIC_CACHE_FILE"
    if [ "$C_VER" = "2" ] && [ -n "$C_ADAPTER" ] && [ -n "$C_KVER" ]; then
      return 0
    fi
  fi

  C_VER="2"
  C_ADAPTER="$(detect_adapter_uncached)"
  C_MODEL="$(getprop ro.product.model 2>/dev/null)"
  C_DEV="$(getprop ro.product.device 2>/dev/null)"
  C_BUILD="$(getprop ro.build.display.id 2>/dev/null)"
  C_OTA="$(getprop ro.build.version.ota 2>/dev/null)"
  [ -z "$C_OTA" ] && C_OTA="$(getprop ro.oplus.version.ota 2>/dev/null)"
  C_KVER="$(uname -r 2>/dev/null)"
  read_var C_BTYPE /sys/class/oplus_chg/battery/battery_type
  read_var C_DESIGN /sys/class/oplus_chg/battery/design_capacity
  if [ -z "$C_DESIGN" ]; then
    read_var _cfd /sys/class/power_supply/battery/charge_full_design
    case "$_cfd" in ''|*[!0-9]*) ;; *) [ "$_cfd" -gt 50000 ] && C_DESIGN="$((_cfd / 1000))" || C_DESIGN="$_cfd" ;; esac
  fi

  # Only persist cache once boot_completed=1 AND oplus battery nodes (if present) have settled,
  # preventing early-boot service.d invocations from poisoning C_BTYPE / C_DESIGN for the whole boot.
  _allow_write=0
  if [ "${ONEPPS_NO_CACHE_WRITE:-0}" != "1" ] && [ -n "$C_ADAPTER" ] && [ -n "$C_KVER" ]; then
    if [ "$(getprop sys.boot_completed 2>/dev/null)" = "1" ]; then
      if [ ! -d /sys/class/oplus_chg/battery ] || [ -n "$C_DESIGN" ] || [ -n "$C_BTYPE" ]; then
        _allow_write=1
      fi
    fi
  fi
  if [ "$_allow_write" = "1" ]; then
    _ctmp="${STATIC_CACHE_FILE}.tmp.$$"
    if (umask 022; printf 'C_VER=2\nC_ADAPTER=%s\nC_MODEL=%s\nC_DEV=%s\nC_BUILD=%s\nC_OTA=%s\nC_KVER=%s\nC_BTYPE=%s\nC_DESIGN=%s\n' \
        "$C_ADAPTER" "$C_MODEL" "$C_DEV" "$C_BUILD" "$C_OTA" "$C_KVER" "$C_BTYPE" "$C_DESIGN" > "$_ctmp" 2>/dev/null); then
      mv -f "$_ctmp" "$STATIC_CACHE_FILE" 2>/dev/null || rm -f "$_ctmp" 2>/dev/null || true
    fi
  fi
}

detect_adapter_ro() {
  if [ -r "$STATIC_CACHE_FILE" ] && [ ! -L "$STATIC_CACHE_FILE" ]; then
    _ro_v=""; _ro_a=""
    while IFS='=' read -r _ck _cv; do
      _cv="${_cv%"$CR"}"
      case "$_ck" in
        C_VER)     _ro_v="$_cv" ;;
        C_ADAPTER) _ro_a="$_cv" ;;
      esac
    done < "$STATIC_CACHE_FILE"
    if [ "$_ro_v" = "2" ] && [ -n "$_ro_a" ]; then
      printf '%s\n' "$_ro_a"
      return 0
    fi
  fi
  detect_adapter_uncached
}

detect_adapter() {
  detect_adapter_ro
}

# ---- Channel-Aware Standalone Boot Hook & Mutual-Exclusion Helpers ----

install_unified_service_hook() {
  [ -d /data/adb ] || return 1
  mkdir -p "$SERVICE_DIR" 2>/dev/null || return 1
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
  chmod 755 "$SERVICE_HOOK" 2>/dev/null || true
  if [ -f "$LEGACY_OPD_HOOK" ] && grep -q 'OPD2407-PPS standalone' "$LEGACY_OPD_HOOK" 2>/dev/null; then
    rm -f "$LEGACY_OPD_HOOK" 2>/dev/null || true
  fi
  return 0
}

remove_unified_service_hook() {
  rm -f "$SERVICE_HOOK" 2>/dev/null || true
  if [ -f "$LEGACY_OPD_HOOK" ] && grep -q 'OPD2407-PPS standalone' "$LEGACY_OPD_HOOK" 2>/dev/null; then
    rm -f "$LEGACY_OPD_HOOK" 2>/dev/null || true
  fi
}

cfg_has_boot_apply_1() {
  [ -f "$1" ] && [ ! -L "$1" ] || return 1
  _b="$(sed -n 's/^boot_apply=//p' "$1" 2>/dev/null | head -n 1 | tr -d '\r')"
  [ "$_b" = "1" ]
}

opd_cfg_has_autostart_1() {
  [ -f "$1" ] && [ ! -L "$1" ] || return 1
  _a="$(sed -n 's/^AUTO_START=//p' "$1" 2>/dev/null | head -n 1 | tr -d '\r')"
  [ "$_a" = "1" ]
}

standalone_any_boot_enabled() {
  cfg_has_boot_apply_1 "$STANDALONE_STATE_ROOT/pjx110/zeroflash.conf" && return 0
  cfg_has_boot_apply_1 "$STANDALONE_STATE_ROOT/pjx110/ufcs.conf" && return 0
  opd_cfg_has_autostart_1 "$STANDALONE_STATE_ROOT/opd2407/config.sh" && return 0
  cfg_has_boot_apply_1 "$STANDALONE_STATE_ROOT/opd2407/ufcs.conf" && return 0
  cfg_has_boot_apply_1 "$GENERIC_UFCS_CFG" && return 0
  return 1
}

refresh_standalone_boot_hook() {
  if standalone_any_boot_enabled; then
    install_unified_service_hook >/dev/null 2>&1 || true
  else
    remove_unified_service_hook
  fi
}

kill_watch_lock() {
  _lock="$1"
  _pat="$2"
  [ -d "$_lock" ] || return 1
  _pid="$(cat "$_lock/pid" 2>/dev/null | tr -d '\r\n')"
  _killed=0
  case "$_pid" in
    ''|*[!0-9]*) ;;
    *)
      if [ -r "/proc/$_pid/cmdline" ] && tr '\0' ' ' < "/proc/$_pid/cmdline" 2>/dev/null | grep -Fq "$_pat"; then
        kill "$_pid" 2>/dev/null || true
        _killed=1
      fi
      ;;
  esac
  rm -rf "$_lock" 2>/dev/null || true
  [ "$_killed" = "1" ]
}

disable_zeroflash_conf_boot() {
  _cfg="$1"
  [ -f "$_cfg" ] && [ ! -L "$_cfg" ] || return 1
  _p="$(sed -n 's/^profile=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  _b="$(sed -n 's/^boot_apply=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  _f="$(sed -n 's/^pps_first=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  _bs="$(sed -n 's/^boost=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  [ "$_b" = "1" ] || return 1
  case "$_p" in 0|33|55) ;; *) _p=0 ;; esac
  case "$_f" in 0|1) ;; *) _f=0 ;; esac
  case "$_bs" in 0|1|2) ;; *) _bs=0 ;; esac
  _tmp="${_cfg}.onepps.$$"
  (umask 077; printf 'format=1\nprofile=%s\nboot_apply=0\npps_first=%s\nboost=%s\n' "$_p" "$_f" "$_bs" > "$_tmp") || { rm -f "$_tmp"; return 1; }
  mv -f "$_tmp" "$_cfg" || { rm -f "$_tmp"; return 1; }
  sync
  return 0
}

disable_ufcs_conf_boot() {
  _cfg="$1"
  [ -f "$_cfg" ] && [ ! -L "$_cfg" ] || return 1
  _d="$(sed -n 's/^disable=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  _b="$(sed -n 's/^boot_apply=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  [ "$_b" = "1" ] || return 1
  case "$_d" in 0|1) ;; *) _d=0 ;; esac
  _tmp="${_cfg}.onepps.$$"
  (umask 077; printf 'format=1\ndisable=%s\nboot_apply=0\n' "$_d" > "$_tmp") || { rm -f "$_tmp"; return 1; }
  mv -f "$_tmp" "$_cfg" || { rm -f "$_tmp"; return 1; }
  sync
  return 0
}

disable_opd_conf_boot() {
  _cfg="$1"
  _force_create="${2:-0}"
  _fallback_cfg="${3:-}"
  _w="55"; _a=""; _bs="0"
  if [ -f "$_cfg" ] && [ ! -L "$_cfg" ]; then
    _w="$(sed -n 's/^PPS_MAX_W=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _a="$(sed -n 's/^AUTO_START=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _bs="$(sed -n 's/^BOOST=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    [ "$_a" = "1" ] || return 1
  elif [ "$_force_create" = "1" ]; then
    # Preserve any existing module-dir PPS_MAX_W / BOOST settings before writing AUTO_START=0
    if [ -n "$_fallback_cfg" ] && [ -f "$_fallback_cfg" ] && [ ! -L "$_fallback_cfg" ]; then
      _fw="$(sed -n 's/^PPS_MAX_W=//p' "$_fallback_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
      _fa="$(sed -n 's/^AUTO_START=//p' "$_fallback_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
      _fbs="$(sed -n 's/^BOOST=//p' "$_fallback_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
      [ -n "$_fw" ] && _w="$_fw"
      [ -n "$_fbs" ] && _bs="$_fbs"
      [ "$_fa" = "0" ] && return 1
    fi
    # OPD2407 KSU module defaults AUTO_START=1 when config.sh does not exist yet
    _a="1"
  else
    return 1
  fi
  case "$_w" in ''|*[!0-9]*) _w="55" ;; esac
  case "$_bs" in 0|1) ;; *) _bs="0" ;; esac
  mkdir -p "${_cfg%/*}" 2>/dev/null || return 1
  _tmp="${_cfg}.onepps.$$"
  printf '# OPD2407-PPS runtime config\nPPS_MAX_W=%s\nAUTO_START=0\nBOOST=%s\n' "$_w" "$_bs" > "$_tmp" || { rm -f "$_tmp"; return 1; }
  chmod 644 "$_tmp" 2>/dev/null || true
  mv -f "$_tmp" "$_cfg" || { rm -f "$_tmp"; return 1; }
  sync
  return 0
}

disable_ksu_autoboot() {
  KSU_BOOT_DISABLED=0

  # 1. PJX110-PPS-KSU module boot autostart (zeroflash.conf + ufcs.conf + deferred watch)
  if disable_zeroflash_conf_boot "$PJX_KSU_STATE_DIR/zeroflash.conf"; then
    KSU_BOOT_DISABLED=1
  fi
  if disable_ufcs_conf_boot "$PJX_KSU_STATE_DIR/ufcs.conf"; then
    KSU_BOOT_DISABLED=1
  fi
  if kill_watch_lock "/dev/.onepps_boot_watch.lock" "boot_watch"; then
    KSU_BOOT_DISABLED=1
  fi
  if [ -e "/dev/.onepps_boot_deferred" ]; then
    rm -f "/dev/.onepps_boot_deferred" 2>/dev/null || true
    KSU_BOOT_DISABLED=1
  fi

  # 2. OPD2407-PPS KSU module boot autostart (config.sh + module mirror + ufcs.conf + watch)
  _opd_force=0
  opd2407_ksu_installed_active && _opd_force=1
  if disable_opd_conf_boot "$OPD_KSU_STATE_DIR/config.sh" "$_opd_force" "$OPD_KSU_MOD_DIR/config.sh"; then
    KSU_BOOT_DISABLED=1
    if [ -d "$OPD_KSU_MOD_DIR" ]; then
      cp -f "$OPD_KSU_STATE_DIR/config.sh" "$OPD_KSU_MOD_DIR/config.sh" 2>/dev/null || true
    fi
  elif [ -f "$OPD_KSU_MOD_DIR/config.sh" ] && disable_opd_conf_boot "$OPD_KSU_MOD_DIR/config.sh" 0; then
    KSU_BOOT_DISABLED=1
  fi
  if disable_ufcs_conf_boot "$OPD_KSU_STATE_DIR/ufcs.conf"; then
    KSU_BOOT_DISABLED=1
  fi
  if kill_watch_lock "/dev/.onepps_opd2407_boot_watch.lock" "boot_watch"; then
    KSU_BOOT_DISABLED=1
  fi
  if [ -e "/dev/.onepps_opd2407_boot_deferred" ]; then
    rm -f "/dev/.onepps_opd2407_boot_deferred" 2>/dev/null || true
    KSU_BOOT_DISABLED=1
  fi
}

disable_standalone_autoboot() {
  STANDALONE_BOOT_DISABLED=0

  if disable_zeroflash_conf_boot "$STANDALONE_STATE_ROOT/pjx110/zeroflash.conf"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if disable_ufcs_conf_boot "$STANDALONE_STATE_ROOT/pjx110/ufcs.conf"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if kill_watch_lock "/dev/.onepps_standalone_pjx110_boot_watch.lock" "boot_watch"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if [ -e "/dev/.onepps_standalone_pjx110_boot_deferred" ]; then
    rm -f "/dev/.onepps_standalone_pjx110_boot_deferred" 2>/dev/null || true
    STANDALONE_BOOT_DISABLED=1
  fi

  if disable_opd_conf_boot "$STANDALONE_STATE_ROOT/opd2407/config.sh" 0; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if disable_ufcs_conf_boot "$STANDALONE_STATE_ROOT/opd2407/ufcs.conf"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if kill_watch_lock "/dev/.onepps_standalone_opd2407_boot_watch.lock" "boot_watch"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if [ -e "/dev/.onepps_standalone_opd2407_boot_deferred" ]; then
    rm -f "/dev/.onepps_standalone_opd2407_boot_deferred" 2>/dev/null || true
    STANDALONE_BOOT_DISABLED=1
  fi

  if disable_ufcs_conf_boot "$GENERIC_UFCS_CFG"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if disable_ufcs_conf_boot "$LEGACY_GENERIC_UFCS_CFG"; then
    STANDALONE_BOOT_DISABLED=1
  fi

  remove_unified_service_hook
}

cmd_sync_channel() {
  _mode="$1"
  case "$_mode" in
    auto|ksu|root) ;;
    *) echo "无效的运行通道参数: $_mode" >&2; exit 22 ;;
  esac

  mkdir -p "$SHARED_ONEPPS_DIR" 2>/dev/null || { echo "无法创建 OnePPS 目录" >&2; exit 1; }
  _tmp="$CHANNEL_MODE_FILE.tmp.$$"
  printf '%s\n' "$_mode" > "$_tmp" || { rm -f "$_tmp"; exit 1; }
  chmod 644 "$_tmp" 2>/dev/null || true
  mv -f "$_tmp" "$CHANNEL_MODE_FILE" || { rm -f "$_tmp"; exit 1; }
  sync

  KSU_BOOT_DISABLED=0
  STANDALONE_BOOT_DISABLED=0

  _adapter="$(detect_adapter)"
  _ksu_present=0
  case "$_adapter" in
    pjx110)  pjx110_ksu_installed_active && _ksu_present=1 ;;
    opd2407) opd2407_ksu_installed_active && _ksu_present=1 ;;
    *)       (pjx110_ksu_installed_active || opd2407_ksu_installed_active) && _ksu_present=1 ;;
  esac

  case "$_mode" in
    root)
      disable_ksu_autoboot
      refresh_standalone_boot_hook
      ;;
    ksu)
      disable_standalone_autoboot
      ;;
    auto)
      if [ "$_ksu_present" = "1" ]; then
        disable_standalone_autoboot
      else
        refresh_standalone_boot_hook
      fi
      ;;
  esac

  kv channel_mode "$_mode"
  kv ksu_boot_disabled "$KSU_BOOT_DISABLED"
  kv standalone_boot_disabled "$STANDALONE_BOOT_DISABLED"
}

# ---- Universal UFCS helper (works on any OPlus device exposing UFCS_DISABLE votable) ----

migrate_generic_ufcs_once() {
  if [ ! -f "$GENERIC_UFCS_CFG" ] && [ -f "$LEGACY_GENERIC_UFCS_CFG" ] && [ ! -L "$LEGACY_GENERIC_UFCS_CFG" ]; then
    mkdir -p "$GENERIC_STATE_DIR" 2>/dev/null || true
    cp -f "$LEGACY_GENERIC_UFCS_CFG" "$GENERIC_UFCS_CFG" 2>/dev/null || true
  fi
}

ufcs_cfg_path() {
  case "$1" in
    pjx110)
      if [ "${ONEPPS_FORCE_STANDALONE:-0}" != "1" ] && pjx110_ksu_installed_active; then
        echo "$PJX_KSU_STATE_DIR/ufcs.conf"
      else
        echo "$STANDALONE_STATE_ROOT/pjx110/ufcs.conf"
      fi
      ;;
    opd2407)
      if opd2407_ksu_active; then
        echo "$OPD_KSU_STATE_DIR/ufcs.conf"
      else
        echo "$STANDALONE_STATE_ROOT/opd2407/ufcs.conf"
      fi
      ;;
    *)
      migrate_generic_ufcs_once
      echo "$GENERIC_UFCS_CFG"
      ;;
  esac
}

ufcs_read_cfg() {
  _cfg="$1"
  UFCS_CFG_DISABLE=0
  UFCS_CFG_BOOT=0
  [ -f "$_cfg" ] && [ ! -L "$_cfg" ] || return 0
  _d=""; _b=""
  while IFS='=' read -r _uk _uv; do
    _uv="${_uv%"$CR"}"
    case "$_uk" in
      disable)    [ -z "$_d" ] && _d="$_uv" ;;
      boot_apply) [ -z "$_b" ] && _b="$_uv" ;;
    esac
  done < "$_cfg"
  case "$_d" in 0|1) UFCS_CFG_DISABLE="$_d" ;; esac
  case "$_b" in 0|1) UFCS_CFG_BOOT="$_b" ;; esac
  [ "$UFCS_CFG_DISABLE" = "1" ] || UFCS_CFG_BOOT=0
}

ufcs_snapshot_emit() {
  _adapter="$1"
  _cfg="$(ufcs_cfg_path "$_adapter")"
  ufcs_read_cfg "$_cfg"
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
    kv cap_ufcs 1
    kv ufcs_available 1
    kv ufcs_disabled "$_dis"
    kv ufcs_effective "${_eff:-0}"
    kv ufcs_boot "$UFCS_CFG_BOOT"
  else
    kv cap_ufcs 0
    kv ufcs_available 0
    kv ufcs_disabled 0
    kv ufcs_effective 0
    kv ufcs_boot 0
  fi
}

ufcs_apply_generic() {
  _adapter="$1"
  _dis="$2"
  _boot="$3"
  case "$_dis:$_boot" in
    0:0|1:0|1:1) ;;
    0:1) _boot=0 ;;
    *) echo "无效的 UFCS 参数" >&2; return 2 ;;
  esac
  if [ ! -w "$UFCS_ROOT/force_active" ] || [ ! -w "$UFCS_ROOT/force_val" ]; then
    echo "当前设备未暴露可写的 UFCS_DISABLE 接口" >&2
    return 3
  fi
  if [ "$_dis" = "1" ]; then
    printf '0\n' > "$UFCS_ROOT/force_active" || return 1
    printf '1\n' > "$UFCS_ROOT/force_val" || return 1
    printf '1\n' > "$UFCS_ROOT/force_active" || return 1
  else
    printf '0\n' > "$UFCS_ROOT/force_active" || return 1
  fi
  _cfg="$(ufcs_cfg_path "$_adapter")"
  mkdir -p "${_cfg%/*}" 2>/dev/null || true
  _tmp="${_cfg}.tmp.$$"
  (umask 077; printf 'format=1\ndisable=%s\nboot_apply=%s\n' "$_dis" "$_boot" > "$_tmp") || { rm -f "$_tmp"; return 1; }
  mv -f "$_tmp" "$_cfg" || { rm -f "$_tmp"; return 1; }
  sync

  # Standalone boot hook management (isolated from KSU module configs)
  _is_standalone=1
  if [ "$_adapter" = "opd2407" ] && opd2407_ksu_active; then
    _is_standalone=0
  fi
  if [ "$_is_standalone" = "1" ]; then
    if [ "$_boot" = "1" ]; then
      if [ "$_adapter" = "opd2407" ]; then
        disable_ufcs_conf_boot "$OPD_KSU_STATE_DIR/ufcs.conf" >/dev/null 2>&1 || true
      fi
      install_unified_service_hook >/dev/null 2>&1 || true
    else
      refresh_standalone_boot_hook
    fi
  fi

  if [ "$_dis" = "1" ]; then
    echo "已关闭 UFCS 协议"
  else
    echo "已恢复系统默认 UFCS"
  fi
}

# ---- Universal OPlus / Android Charging Telemetry (Zero-Fork Hot Path) ----

parse_battery_log_fast() {
  _shell_t=""
  _qmax=""
  [ -r "$1" ] && [ -r "$2" ] || return 0
  read_var _bl_h "$1"
  read_var _bl_c "$2"
  [ -n "$_bl_h" ] && [ -n "$_bl_c" ] || return 0
  _hrem="$_bl_h,"
  _crem="$_bl_c,"
  while [ -n "$_hrem" ] && [ -n "$_crem" ]; do
    _hf="${_hrem%%,*}"
    _hrem="${_hrem#*,}"
    _cf="${_crem%%,*}"
    _crem="${_crem#*,}"
    case "$_hf" in
      shell_temp) _shell_t="$_cf" ;;
      batt_qmax)  _qmax="$_cf" ;;
    esac
    [ -n "$_shell_t" ] && [ -n "$_qmax" ] && break
  done
  case "$_shell_t" in ''|*[!0-9-]*) _shell_t="" ;; esac
  case "$_qmax" in ''|*[!0-9]*) _qmax="" ;; esac
}

emit_common_telemetry() {
  load_static_cache

  _ps="/sys/class/power_supply"
  _oplus="/sys/class/oplus_chg/battery"
  _bat="$_ps/battery"
  [ -d "$_bat" ] || _bat="$_ps/bms"
  _usb="$_ps/usb"
  [ -d "$_usb" ] || _usb="$_ps/usb_port"
  _ac="$_ps/ac"
  [ -d "$_ac" ] || _ac="$_ps/mains"
  _main="$_ps/usb-main"

  _oplus_drv=0
  _bat_i_unit="uA"
  if [ -d "$_oplus" ]; then
    _oplus_drv=1
    _bat_i_unit="mA"
  else
    read_var _bm "$_bat/model_name"
    if [ "$_bm" = "oplus battery" ]; then
      _oplus_drv=1
      _bat_i_unit="mA"
    fi
  fi

  _model="$C_MODEL"
  _dev="$C_DEV"
  _build="$C_BUILD"
  _ota="$C_OTA"
  _kver="$C_KVER"

  _cd_val=""
  _cd_voter=""
  if [ -r /proc/oplus-votable/COOL_DOWN/status ]; then
    while IFS= read -r _cd_ln; do
      _cd_ln="${_cd_ln%"$CR"}"
      case "$_cd_ln" in
        *effective=*)
          _tmp_v="${_cd_ln#*effective=}"
          _cd_voter="${_tmp_v%% *}"
          case "$_cd_ln" in
            *v=*)
              _tmp_n="${_cd_ln##*v=}"
              _cd_val="${_tmp_n%% *}"
              ;;
          esac
          break
          ;;
      esac
    done < /proc/oplus-votable/COOL_DOWN/status
  fi

  read_var _soc "$_bat/capacity"
  read_var _chg_st "$_bat/status"
  read_var _temp "$_bat/temp"
  read_var _batt_v "$_bat/voltage_now"
  read_var _batt_i "$_bat/current_now"

  _cell1=""
  _cell2=""
  [ -r "$_bat/voltage_cell1" ] && read_var _cell1 "$_bat/voltage_cell1"
  [ -r "$_bat/voltage_cell2" ] && read_var _cell2 "$_bat/voltage_cell2"
  [ -z "$_cell1" ] && [ -r "$_oplus/voltage_cell1" ] && read_var _cell1 "$_oplus/voltage_cell1"
  [ -z "$_cell2" ] && [ -r "$_oplus/voltage_cell2" ] && read_var _cell2 "$_oplus/voltage_cell2"
  if [ -z "$_cell1" ] && [ "$_oplus_drv" = "1" ] && [ -r "$_bat/voltage_min" ]; then
    _cell1="$_batt_v"
    read_var _cell2 "$_bat/voltage_min"
  fi

  read_var _usb_on "$_usb/online"
  read_var _ac_on "$_ac/online"
  if [ "$_usb_on" = "1" ] || [ "$_ac_on" = "1" ]; then
    _usb_on=1
  elif [ "$_usb_on" = "0" ] || [ "$_ac_on" = "0" ]; then
    _usb_on=0
  fi
  if [ "$_usb_on" = "0" ]; then
    _usb_v=""
    _usb_i=""
  else
    read_var _usb_v "$_usb/voltage_now"
    [ -z "$_usb_v" ] && read_var _usb_v "$_main/voltage_now"
    read_var _usb_i "$_usb/current_now"
    [ -z "$_usb_i" ] && read_var _usb_i "$_main/current_now"
  fi
  read_var _usb_type_raw "$_usb/usb_type"
  extract_bracket_var _usb_proto "$_usb_type_raw"
  [ -z "$_usb_proto" ] && read_var _usb_proto "$_usb/real_type"
  [ -z "$_usb_proto" ] && read_var _usb_proto "$_usb/type"
  read_var _wls_on "$_ps/wireless/online"
  read_var _pps_ing "$_oplus/ppschg_ing"
  read_var _vooc_ing "$_oplus/voocchg_ing"
  read_var _usb_fast_chg /sys/class/oplus_chg/usb/fast_chg_type
  _fast_chg="$_usb_fast_chg"
  [ -z "$_fast_chg" ] && read_var _fast_chg "$_oplus/fast_charge"
  read_var _soh "$_oplus/battery_soh"
  read_var _cycle "$_oplus/battery_cc"
  [ -z "$_cycle" ] && read_var _cycle "$_bat/cycle_count"
  read_var _fcc "$_oplus/battery_fcc"
  if [ -z "$_fcc" ]; then
    read_var _cf "$_bat/charge_full"
    case "$_cf" in ''|*[!0-9]*) ;; *) [ "$_cf" -gt 50000 ] && _fcc="$((_cf / 1000))" || _fcc="$_cf" ;; esac
  fi
  _design="$C_DESIGN"
  read_var _rm "$_oplus/battery_rm"
  if [ -z "$_rm" ]; then
    read_var _ccnt "$_bat/charge_counter"
    case "$_ccnt" in ''|*[!0-9]*) ;; *) [ "$_ccnt" -gt 50000 ] && _rm="$((_ccnt / 1000))" || _rm="$_ccnt" ;; esac
  fi
  _btype="$C_BTYPE"
  read_var _bhealth "$_bat/health"
  parse_battery_log_fast "$_oplus/battery_log_head" "$_oplus/battery_log_content"
  read_var _pps_ht /sys/module/pjx110_pps_runtime/parameters/pps_high_temp_now

  _bg_allow=""
  _bg_xml="/data/user_de/0/com.oplus.battery/shared_prefs/power_settings_is_changed.xml"
  if [ -r "$_bg_xml" ]; then
    _bg_allow="0"
    while IFS= read -r _xln; do
      case "$_xln" in
        *'name="io.github.qimaoww.oneppsbackground" value="true"'*)
          _bg_allow="1"
          break
          ;;
      esac
    done < "$_bg_xml"
  fi

  printf 'model=%s\ndevice=%s\nbuild=%s\nota_ver=%s\nkver=%s\ncooldown_voter=%s\ncooldown_val=%s\nsoc=%s\nchg_status=%s\ntemp_x10=%s\nshell_temp_x10=%s\nbatt_v=%s\ncell1_v=%s\ncell2_v=%s\nbatt_i=%s\nbatt_i_unit=%s\nusb_online=%s\nwireless_online=%s\nusb_v=%s\nusb_i=%s\nusb_proto=%s\nppschg_ing=%s\nvooc_active=%s\nusb_fast_chg_type=%s\nfast_charge=%s\nsoh=%s\nbatt_cycle=%s\nbatt_fcc_mah=%s\nbatt_design_mah=%s\nbatt_rm_mah=%s\nbatt_qmax_mah=%s\nbatt_type=%s\nbatt_health=%s\npps_high_temp_now=%s\n' \
    "$_model" "$_dev" "$_build" "$_ota" "$_kver" "$_cd_voter" "$_cd_val" \
    "$_soc" "$_chg_st" "$_temp" "$_shell_t" "$_batt_v" "$_cell1" "$_cell2" \
    "$_batt_i" "$_bat_i_unit" "${_usb_on:-0}" "${_wls_on:-0}" "$_usb_v" "$_usb_i" \
    "$_usb_proto" "$_pps_ing" "$_vooc_ing" "$_usb_fast_chg" "$_fast_chg" \
    "$_soh" "$_cycle" "$_fcc" "$_design" "$_rm" "$_qmax" "$_btype" "$_bhealth" "$_pps_ht"
  [ -n "$_bg_allow" ] && kv coloros_bg_allow "$_bg_allow"
}

diag_dump_sysfs_nodes() {
  _dir="$1"; _prefix="$2"; shift 2
  [ -d "$_dir" ] || return 0
  for _n in "$@"; do
    _p="$_dir/$_n"
    if [ -f "$_p" ] && [ -r "$_p" ]; then
      _v="$(head -n 1 "$_p" 2>/dev/null | tr -d '\r\n')"
      [ -n "$_v" ] && printf '%s/%s=%s\n' "$_prefix" "$_n" "$_v"
    fi
  done
}

emit_common_diag_sections() {
  _src="$1"
  _ota="$(getprop ro.build.version.ota)"
  [ -z "$_ota" ] && _ota="$(getprop ro.oplus.version.ota)"

  echo "=== DIAG_META ==="
  kv diag_schema 1
  kv diag_source "$_src"
  kv diag_time "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)"
  kv uptime "$(read_node /proc/uptime)"
  kv uname "$(uname -a 2>/dev/null)"
  kv model "$(getprop ro.product.model)"
  kv device "$(getprop ro.product.device)"
  kv build_display "$(getprop ro.build.display.id)"
  kv ota_ver "$_ota"
  kv android_rel "$(getprop ro.build.version.release)"
  kv sdk "$(getprop ro.build.version.sdk)"
  kv slot_suffix "$(getprop ro.boot.slot_suffix)"
  kv fingerprint "$(getprop ro.build.fingerprint)"
  kv safemode "$(getprop persist.sys.safemode)/$(getprop ro.sys.safemode)"
  kv boot_completed "$(getprop sys.boot_completed)"
  kv channel_mode_file "$(read_saved_channel_mode)"
  _app_uid="$(awk '$1=="io.github.qimaoww.onepps"{print $2; exit}' /data/system/packages.list 2>/dev/null)"
  if [ -n "$_app_uid" ]; then
    kv app_uid "$_app_uid"
    kv app_cgroup_freeze "$(read_node "/sys/fs/cgroup/apps/uid_${_app_uid}/cgroup.freeze")"
  fi
  _bg_xml="/data/user_de/0/com.oplus.battery/shared_prefs/power_settings_is_changed.xml"
  _bg_raw="$(cat "$_bg_xml" 2>/dev/null || true)"
  if [ -n "$_bg_raw" ]; then
    if printf '%s\n' "$_bg_raw" | grep -Fq 'name="io.github.qimaoww.oneppsbackground" value="true"'; then
      kv coloros_bg_allow 1
    else
      kv coloros_bg_allow 0
    fi
  fi

  echo ""
  echo "=== DIAG_VOTABLES ==="
  if [ -d /proc/oplus-votable ]; then
    for _vd in /proc/oplus-votable/*; do
      [ -d "$_vd" ] || continue
      _vn="${_vd##*/}"
      if [ -r "$_vd/status" ]; then
        _st="$(head -n 40 "$_vd/status" 2>/dev/null | tr -d '\r')"
        if [ -n "$_st" ]; then
          printf '[%s]\n%s\n' "$_vn" "$_st"
        fi
      fi
      case "$_vn" in
        COOL_DOWN|UFCS_DISABLE|PPS_CURR|PPS_DISABLE)
          _fa="$(read_node "$_vd/force_active")"
          _fv="$(read_node "$_vd/force_val")"
          [ -n "$_fa$_fv" ] && printf '%s.force: active=%s val=%s\n' "$_vn" "$_fa" "$_fv"
          ;;
      esac
    done
  else
    echo "votable_dir=missing"
  fi

  echo ""
  echo "=== DIAG_POWER_SYSFS ==="
  for _psn in battery bms usb usb_port ac mains usb-main wireless; do
    diag_dump_sysfs_nodes "/sys/class/power_supply/$_psn" "ps/$_psn" \
      status capacity capacity_level temp voltage_now voltage_min voltage_max voltage_ocv \
      voltage_cell1 voltage_cell2 current_now current_avg current_max charge_now charge_full \
      charge_full_design cycle_count health present online type real_type usb_type model_name \
      input_current_limit constant_charge_current constant_charge_voltage charge_type
  done
  diag_dump_sysfs_nodes /sys/class/oplus_chg/battery oplus/battery \
    battery_soh battery_fcc battery_cc battery_rm battery_notify_code fast_charge \
    fastchg_to_normal fastchg_to_warm ppschg_ing ppschg_power ppschg_type voocchg_ing \
    mmi_charging_enable cool_down ui_soc soc smooth_soc battery_temp shell_temp sub_temp \
    voltage_cell1 voltage_cell2 batt_vbus em_mode charge_technology charge_timeout \
    bcc_current smart_charging_screenoff
  diag_dump_sysfs_nodes /sys/class/oplus_chg/usb oplus/usb \
    fast_chg_type otg_online usb_status typec_cc_orientation water_detected connector_temp \
    usb_temp1 usb_temp2 pd_svooc pps_max_watt adapter_id real_type usb_type
  diag_dump_sysfs_nodes /sys/class/oplus_chg/common oplus/common \
    cool_down cpa_current_type cpa_supported_type parallel_chg_mos_status smart_charging_screenoff
}

# ---- OPD2407 Adapter Wrapper ----

opd2407_ksu_active() {
  [ "${ONEPPS_FORCE_STANDALONE:-0}" != "1" ] && opd2407_ksu_installed_active
}

opd2407_ctl_path() {
  if opd2407_ksu_active; then
    echo "$OPD_KSU_MOD_DIR/ctl.sh"
  else
    echo "$ONEPPS_DIR/devices/opd2407/ctl.sh"
  fi
}

handle_opd2407() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  if [ "$_act" != "boot_run" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ] && ! opd2407_ksu_active; then
    echo "未检测到 OPD2407-PPS 模块，请先启用或切至「独立 Root」" >&2
    exit 14
  fi
  _ctl="$(opd2407_ctl_path)"
  case "$_act" in
    status)
      printf 'adapter=opd2407\ndevice_name=一加平板 · OPD2407\ncap_pps=1\ncap_power_mode=slider\ncap_power_min=18\ncap_power_max=55\ncap_power_presets=33,45,55\ncap_boost_max=1\ncap_pps_first=0\ncap_dual_cell=0\ncap_dtbo=0\nko_name=opd2407_pps_cpa.ko\ndtbo_active=0\n'
      if ! opd2407_ksu_active; then
        # Zero-fork in-process status path for standalone OPD2407
        ONEPPS_INPROC_MODDIR="$ONEPPS_DIR/devices/opd2407"
        ONEPPS_OPD_STATUS_INPROC=1
        set -- status
        # shellcheck disable=SC1090
        . "$ONEPPS_DIR/devices/opd2407/ctl.sh"
        _boost_live=0
        if [ "${OPD_ST_LOADED:-0}" = "1" ] && [ "${OPD_ST_BOOST_PARAM:-0}" = "1" ] && { [ "${OPD_ST_BOOST_ACTIVE:-0}" = "1" ] || [ "${OPD_ST_BOOST:-0}" = "1" ]; }; then
          _boost_live=1
        fi
        printf 'active_boost=%s\npps_first=0\nmatched_firmware=%s\nhardware_tested=1\n' "$_boost_live" "${OPD_ST_KVER%%-*}"
      else
        _loaded=""; _bp=""; _ba=""; _bc=""; _kver=""
        _raw="$(/system/bin/sh "$_ctl" status 2>/dev/null)"
        _rem="${_raw}
"
        while [ -n "$_rem" ]; do
          _ln="${_rem%%
*}"
          _rem="${_rem#*
}"
          _ln="${_ln%"$CR"}"
          [ -n "$_ln" ] || continue
          case "$_ln" in
            adapter=*|device_name=*|cap_*=*|ko_name=*|dtbo_active=*) continue ;;
            loaded=*)       _loaded="${_ln#loaded=}" ;;
            boost_param=*)  _bp="${_ln#boost_param=}" ;;
            boost_active=*) _ba="${_ln#boost_active=}" ;;
            boost=*)        _bc="${_ln#boost=}" ;;
            kver=*)         _kver="${_ln#kver=}" ;;
          esac
          printf '%s\n' "$_ln"
        done
        _boost_live=0
        if [ "$_loaded" = "1" ] && [ "$_bp" = "1" ] && { [ "$_ba" = "1" ] || [ "$_bc" = "1" ]; }; then
          _boost_live=1
        fi
        printf 'active_boost=%s\npps_first=0\nmatched_firmware=%s\nhardware_tested=1\n' "$_boost_live" "${_kver%%-*}"
      fi
      ufcs_snapshot_emit opd2407
      ;;
    apply)        /system/bin/sh "$_ctl" apply "$_arg1" ;;
    disable)      /system/bin/sh "$_ctl" disable ;;
    set_boost)    /system/bin/sh "$_ctl" set_boost "$_arg1" ;;
    set_autoboot) /system/bin/sh "$_ctl" set_autoboot "$_arg1" ;;
    clear_fuse)
      if opd2407_ksu_active; then
        rm -f "$OPD_KSU_STATE_DIR/boot_tripped" "$OPD_KSU_STATE_DIR/boot_pending" 2>/dev/null || true
      else
        rm -f "$STANDALONE_STATE_ROOT/opd2407/boot_tripped" "$STANDALONE_STATE_ROOT/opd2407/boot_pending" \
          "/dev/.onepps_standalone_opd2407_boot_deferred" 2>/dev/null || true
      fi
      sync
      echo "已清除开机熔断标记"
      ;;
    set_ufcs)     ufcs_apply_generic opd2407 "$_arg1" "${_arg2:-0}" ;;
    boot_run)
      if opd2407_ksu_active; then
        exit 0
      fi
      /system/bin/sh "$ONEPPS_DIR/devices/opd2407/ctl.sh" boot_run
      ufcs_read_cfg "$STANDALONE_STATE_ROOT/opd2407/ufcs.conf"
      if [ "$UFCS_CFG_DISABLE" = "1" ] && [ "$UFCS_CFG_BOOT" = "1" ]; then
        ufcs_apply_generic opd2407 1 1 >/dev/null 2>&1 || true
      fi
      ;;
    logs)         /system/bin/sh "$_ctl" logs ;;
    diag)
      emit_common_diag_sections opd2407_ctl
      /system/bin/sh "$_ctl" diag_ext 2>/dev/null || /system/bin/sh "$_ctl" diag 2>/dev/null || {
        echo ""
        echo "=== DIAG_KERNEL_DRIVER ==="
        grep -Ei '^(opd2407_pps_cpa|oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa)' /proc/modules 2>/dev/null || echo "none"
        echo ""
        echo "=== DIAG_DMESG ==="
        dmesg 2>/dev/null | tail -n 8000 | grep -E 'opd2407_pps_cpa|OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|CHG_WIRED|MMS_WIRED|BATT|GAUGE)\]|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 300
        echo ""
        echo "=== DIAG_RUNTIME_LOG ==="
        [ -r "$STANDALONE_STATE_ROOT/opd2407/runtime.log" ] && tail -n 120 "$STANDALONE_STATE_ROOT/opd2407/runtime.log" 2>/dev/null
        [ -r "$OPD_KSU_STATE_DIR/runtime.log" ] && tail -n 120 "$OPD_KSU_STATE_DIR/runtime.log" 2>/dev/null
      }
      ;;
    *)            echo "OPD2407 不支持的操作: $_act" >&2; exit 22 ;;
  esac
}

# ---- PJX110 Adapter Wrapper ----

handle_pjx110() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  _pctl="$ONEPPS_DIR/devices/pjx110/pjx110_ctl.sh"
  case "$_act" in
    status)
      emit_common_telemetry
      ONEPPS_INPROC_DEV_DIR="$ONEPPS_DIR/devices/pjx110"
      set -- status
      # shellcheck disable=SC1090
      . "$_pctl"
      ;;
    apply)         /system/bin/sh "$_pctl" apply "$_arg1" ;;
    disable)       /system/bin/sh "$_pctl" disable ;;
    set_boost)     /system/bin/sh "$_pctl" set_boost "$_arg1" ;;
    set_pps_first) /system/bin/sh "$_pctl" set_pps_first "$_arg1" ;;
    set_autoboot)  /system/bin/sh "$_pctl" set_autoboot "$_arg1" ;;
    clear_fuse)    /system/bin/sh "$_pctl" clear_fuse ;;
    set_ufcs)      /system/bin/sh "$_pctl" set_ufcs "$_arg1" "${_arg2:-0}" ;;
    boot_run)      /system/bin/sh "$_pctl" boot_run ;;
    logs)          /system/bin/sh "$_pctl" logs ;;
    diag)
      emit_common_diag_sections pjx110_ctl
      /system/bin/sh "$_pctl" diag_ext
      ;;
    dtbo_status)   /system/bin/sh "$_pctl" dtbo_status ;;
    dtbo_mode)     /system/bin/sh "$_pctl" dtbo_mode "$_arg1" ;;
    dtbo_apply)    /system/bin/sh "$_pctl" dtbo_apply "$_arg1" ;;
    reboot)        /system/bin/sh "$_pctl" reboot ;;
    *)             echo "PJX110 不支持的操作: $_act" >&2; exit 22 ;;
  esac
}

# ---- Generic OPlus / OnePlus Fallback Adapter ----

handle_generic() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  if [ "$_act" != "boot_run" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ]; then
    echo "当前机型无 KSU 联动模块，请切至「独立 Root」或「自动选择」" >&2
    exit 14
  fi
  case "$_act" in
    status)
      emit_common_telemetry
      _model="$(getprop ro.product.model)"
      kv adapter generic
      kv device_name "${_model:-通用设备}（监测模式）"
      kv run_mode apk_standalone
      kv mod_active 0
      kv mod_version ""
      kv cap_pps 0
      kv cap_power_mode none
      kv cap_power_min 0
      kv cap_power_max 0
      kv cap_power_presets ""
      kv cap_boost_max 0
      kv cap_pps_first 0
      kv cap_dual_cell 0
      kv cap_dtbo 0
      kv ko_name ""
      kv ko_supported 0
      kv dtbo_active 0
      kv loaded 0
      kv active_w 0
      kv config_w 0
      kv boost 0
      kv active_boost 0
      kv pps_first 0
      kv led_filter_ok 0
      kv auto_start 0
      kv fuse_tripped 0
      kv incompat_reason "当前机型（${_model:-未知}）暂未内置动态 PPS 内核模块，已自动启用通用充电遥测与 UFCS 控制模式"
      ufcs_snapshot_emit generic
      ;;
    set_ufcs)
      ufcs_apply_generic generic "$_arg1" "${_arg2:-0}"
      ;;
    boot_run)
      migrate_generic_ufcs_once
      ufcs_read_cfg "$GENERIC_UFCS_CFG"
      if [ "$UFCS_CFG_DISABLE" = "1" ] && [ "$UFCS_CFG_BOOT" = "1" ]; then
        i=0
        while [ "$i" -lt 60 ]; do
          [ "$(getprop sys.boot_completed)" = "1" ] && [ -w "$UFCS_ROOT/force_active" ] && break
          sleep 1
          i=$((i + 1))
        done
        ufcs_apply_generic generic 1 1 >/dev/null 2>&1 || true
      fi
      ;;
    logs)
      echo "=== OnePPS 通用监测日志 ==="
      echo "model=$(getprop ro.product.model) device=$(getprop ro.product.device) kernel=$(uname -r)"
      dmesg 2>/dev/null | grep -Ei 'OPLUS_CHG\[(CPA|PPS|UFCS)\]|ppschg|oplus_cpa' | tail -n 30
      ;;
    diag)
      emit_common_diag_sections generic_ctl
      echo ""
      echo "=== DIAG_KERNEL_DRIVER ==="
      grep -Ei '^(oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa|pjx110|opd2407)' /proc/modules 2>/dev/null || echo "none"
      kv apk_payload_stamp "$(read_node "$SHARED_ONEPPS_DIR/.apk_ver")"
      migrate_generic_ufcs_once
      if [ -f "$GENERIC_UFCS_CFG" ]; then
        echo "--- generic_ufcs_conf ---"
        cat "$GENERIC_UFCS_CFG" 2>/dev/null | tr -d '\r'
      fi
      echo ""
      echo "=== DIAG_DMESG ==="
      dmesg 2>/dev/null | tail -n 8000 | grep -E 'OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|CHG_WIRED|MMS_WIRED|BATT|GAUGE)\]|oplus_third_pps|ppschg|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 260
      echo ""
      echo "=== DIAG_RUNTIME_LOG ==="
      echo "(generic monitoring mode: no dedicated runtime log)"
      ;;
    *)
      echo "当前机型暂不支持动态 PPS 写入操作（仅支持实时监测与 UFCS 控制）" >&2
      exit 3
      ;;
  esac
}

ACTION="${1:-status}"
ARG1="${2:-}"
ARG2="${3:-}"

if [ "$ACTION" = "sync_channel" ]; then
  cmd_sync_channel "$ARG1"
  exit $?
fi

if [ "$ACTION" = "boot_run" ]; then
  if [ -z "${ONEPPS_FORCE_STANDALONE:-}" ] && [ -z "${ONEPPS_FORCE_KSU:-}" ]; then
    _saved_chan="$(read_saved_channel_mode)"
    case "$_saved_chan" in
      ksu)  exit 0 ;;
      root) export ONEPPS_FORCE_STANDALONE=1 ;;
    esac
  fi
  ADAPTER="$(detect_adapter_ro)"
else
  load_static_cache
  ADAPTER="$C_ADAPTER"
fi
case "$ADAPTER" in
  pjx110)  handle_pjx110 "$ACTION" "$ARG1" "$ARG2" ;;
  opd2407) handle_opd2407 "$ACTION" "$ARG1" "$ARG2" ;;
  *)       handle_generic "$ACTION" "$ARG1" "$ARG2" ;;
esac
