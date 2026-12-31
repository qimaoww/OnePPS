#!/system/bin/sh
# OnePPS payload: Channel-aware boot-autostart mutual exclusion & sync_channel
[ -n "${_ONEPPS_LIB_CHANNEL_LOADED:-}" ] && return 0
_ONEPPS_LIB_CHANNEL_LOADED=1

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

disable_batt_unlock_conf_boot() {
  _cfg="$1"
  [ -f "$_cfg" ] && [ ! -L "$_cfg" ] || return 1
  _b="$(sed -n 's/^boot_apply=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  [ "$_b" = "1" ] || return 1
  _tmp="${_cfg}.onepps.$$"
  (umask 077; sed 's/^boot_apply=.*/boot_apply=0/' "$_cfg" > "$_tmp") || { rm -f "$_tmp"; return 1; }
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
    if [ -n "$_fallback_cfg" ] && [ -f "$_fallback_cfg" ] && [ ! -L "$_fallback_cfg" ]; then
      _fw="$(sed -n 's/^PPS_MAX_W=//p' "$_fallback_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
      _fa="$(sed -n 's/^AUTO_START=//p' "$_fallback_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
      _fbs="$(sed -n 's/^BOOST=//p' "$_fallback_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
      [ -n "$_fw" ] && _w="$_fw"
      [ -n "$_fbs" ] && _bs="$_fbs"
      [ "$_fa" = "0" ] && return 1
    fi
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

  if disable_zeroflash_conf_boot "$PJX_KSU_STATE_DIR/zeroflash.conf"; then
    KSU_BOOT_DISABLED=1
  fi
  if disable_ufcs_conf_boot "$PJX_KSU_STATE_DIR/ufcs.conf"; then
    KSU_BOOT_DISABLED=1
  fi
  if disable_batt_unlock_conf_boot "$PJX_KSU_STATE_DIR/batt_unlock/config.conf"; then
    KSU_BOOT_DISABLED=1
  fi
  if kill_watch_lock "/dev/.onepps_boot_watch.lock" "boot_watch"; then
    KSU_BOOT_DISABLED=1
  fi
  if [ -e "/dev/.onepps_boot_deferred" ]; then
    rm -f "/dev/.onepps_boot_deferred" 2>/dev/null || true
    KSU_BOOT_DISABLED=1
  fi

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
  if disable_batt_unlock_conf_boot "$SHARED_ONEPPS_DIR/state/batt_unlock/config.conf"; then
    STANDALONE_BOOT_DISABLED=1
  fi
  if [ -e "$SERVICE_DIR/onepps_batt_unlock_boot.sh" ]; then
    rm -f "$SERVICE_DIR/onepps_batt_unlock_boot.sh" 2>/dev/null || true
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
