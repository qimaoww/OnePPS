#!/system/bin/sh
# OnePPS OPD2407: Channel-isolated state/config, KO meta/hash verification & service hook
[ -n "${_ONEPPS_OPD_ENV_LOADED:-}" ] && return 0
_ONEPPS_OPD_ENV_LOADED=1

get_run_mode() {
  if ksu_module_active; then
    echo "ksu_linked"
  else
    echo "apk_standalone"
  fi
}

ensure_state_dir() {
  mkdir -p "$STATE_DIR" 2>/dev/null || true
  if [ "$STATE_DIR" = "$STANDALONE_STATE_DIR" ] && [ ! -d "$KSU_MOD_DIR" ] && [ ! -f "$STANDALONE_STATE_DIR/.migrated" ]; then
    for _mf in config.sh ufcs.conf boot_tripped; do
      if [ ! -e "$STANDALONE_STATE_DIR/$_mf" ] && [ -f "$KSU_STATE_DIR/$_mf" ] && [ ! -L "$KSU_STATE_DIR/$_mf" ]; then
        cp -f "$KSU_STATE_DIR/$_mf" "$STANDALONE_STATE_DIR/$_mf" 2>/dev/null || true
      fi
    done
    printf '1\n' > "$STANDALONE_STATE_DIR/.migrated" 2>/dev/null || true
  elif [ "$STATE_DIR" = "$KSU_STATE_DIR" ] && [ ! -f "$CFG" ] && [ -f "$KSU_MOD_DIR/config.sh" ]; then
    cp -f "$KSU_MOD_DIR/config.sh" "$CFG" 2>/dev/null || true
  fi
}

log() {
  ensure_state_dir
  echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$LOG"
}

load_cfg() {
  ensure_state_dir
  PPS_MAX_W=55
  if ksu_module_active; then
    AUTO_START=1
  else
    AUTO_START=0
  fi
  BOOST=0
  if [ -f "$CFG" ]; then
    # shellcheck disable=SC1090
    . "$CFG"
  fi
  case "$PPS_MAX_W" in
    ''|*[!0-9]*) PPS_MAX_W=55 ;;
  esac
  if [ "$PPS_MAX_W" -lt 18 ] || [ "$PPS_MAX_W" -gt 55 ]; then
    PPS_MAX_W=55
  fi
  case "$AUTO_START" in
    0|1) ;;
    *) AUTO_START=0 ;;
  esac
  case "$BOOST" in
    0|1) ;;
    *) BOOST=0 ;;
  esac
}

save_cfg() {
  ensure_state_dir
  _tmp="$CFG.tmp.$$"
  cat > "$_tmp" <<EOF
# OPD2407-PPS runtime config ($(get_run_mode))
PPS_MAX_W=${PPS_MAX_W}
AUTO_START=${AUTO_START}
BOOST=${BOOST}
EOF
  chmod 644 "$_tmp" 2>/dev/null || true
  mv -f "$_tmp" "$CFG" 2>/dev/null || { rm -f "$_tmp"; return 1; }
  sync
  if ksu_module_active && [ -d "$KSU_MOD_DIR" ]; then
    cp -f "$CFG" "$KSU_MOD_DIR/config.sh" 2>/dev/null || true
  fi
}

disable_ksu_opd_autostart_only() {
  _kcfg="$KSU_STATE_DIR/config.sh"
  _kw="55"; _ka=""; _kbs="0"
  _need=0
  if [ -f "$_kcfg" ] && [ ! -L "$_kcfg" ]; then
    _kw="$(sed -n 's/^PPS_MAX_W=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _ka="$(sed -n 's/^AUTO_START=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    _kbs="$(sed -n 's/^BOOST=//p' "$_kcfg" 2>/dev/null | head -n 1 | tr -d '\r')"
    [ "$_ka" = "1" ] && _need=1
  elif [ -x "$KSU_MOD_DIR/ctl.sh" ] && [ ! -f "$KSU_MOD_DIR/disable" ] && [ ! -f "$KSU_MOD_DIR/remove" ]; then
    _need=1
  fi
  if [ "$_need" = "1" ]; then
    case "$_kw" in ''|*[!0-9]*) _kw="55" ;; esac
    case "$_kbs" in 0|1) ;; *) _kbs="0" ;; esac
    mkdir -p "$KSU_STATE_DIR" 2>/dev/null || true
    _ktmp="${_kcfg}.onepps.$$"
    if printf '# OPD2407-PPS runtime config\nPPS_MAX_W=%s\nAUTO_START=0\nBOOST=%s\n' "$_kw" "$_kbs" > "$_ktmp"; then
      chmod 644 "$_ktmp" 2>/dev/null || true
      mv -f "$_ktmp" "$_kcfg" 2>/dev/null || rm -f "$_ktmp"
      if [ -d "$KSU_MOD_DIR" ]; then
        cp -f "$_kcfg" "$KSU_MOD_DIR/config.sh" 2>/dev/null || true
      fi
      sync
    fi
  fi
  rm -f "/dev/.onepps_opd2407_boot_deferred" 2>/dev/null || true
}

is_loaded() {
  if [ -d "/sys/module/${MODULE_NAME}" ]; then
    return 0
  fi
  if [ -r /proc/modules ]; then
    while IFS=' ' read -r _mn _mrest; do
      [ "$_mn" = "$MODULE_NAME" ] && return 0
    done < /proc/modules
  fi
  return 1
}

read_ko_meta_source() {
  _ms=""
  if [ -r "$KO_META_FILE" ] && [ ! -L "$KO_META_FILE" ]; then
    while IFS='=' read -r _mk _mv; do
      _mv="${_mv%"$CR"}"
      if [ "$_mk" = "source" ]; then
        _ms="$_mv"
        break
      fi
    done < "$KO_META_FILE"
  fi
  case "$_ms" in ksu|apk) printf '%s\n' "$_ms" ;; *) printf 'legacy\n' ;; esac
}

opd_cross_channel_guard() {
  is_loaded || return 0
  _msrc="$(read_ko_meta_source)"
  if ksu_module_active; then
    if [ "$_msrc" = "apk" ]; then
      echo "当前内存仍运行 APK 独立驱动，请先点击「应用设置」热切换或切回「独立 Root」" >&2
      return 1
    fi
  else
    if [ "$_msrc" = "ksu" ]; then
      echo "当前内存仍运行 KSU 模块驱动，为避免影响模块，请点击「应用设置」热切换或切回「KSU 联动」" >&2
      return 1
    fi
  fi
  return 0
}

record_ko_meta() {
  _src="apk"
  ksu_module_active && _src="ksu"
  _sha=""
  if [ -f "$1" ] && command -v sha256sum >/dev/null 2>&1; then
    _sha="$(sha256sum "$1" 2>/dev/null | awk '{print tolower($1)}')"
  fi
  printf 'source=%s\nko_sha=%s\n' "$_src" "$_sha" > "$KO_META_FILE" 2>/dev/null || true
}

clear_ko_meta() {
  rm -f "$KO_META_FILE" 2>/dev/null || true
}

fast_charge_active() {
  _uon="$(read_node /sys/class/power_supply/usb/online)"
  _aon="$(read_node /sys/class/power_supply/ac/online)"
  if [ "$_uon" != "1" ] && [ "$_aon" != "1" ]; then
    return 1
  fi
  _pps="$(read_node /sys/class/oplus_chg/battery/ppschg_ing)"
  case "$_pps" in 1|2|3|4) return 0 ;; esac
  _vooc="$(read_node /sys/class/oplus_chg/battery/voocchg_ing)"
  [ "$_vooc" = "1" ] && return 0
  _ufast="$(read_node /sys/class/oplus_chg/usb/fast_chg_type)"
  case "$_ufast" in 1|2|3|4|5|6) return 0 ;; esac
  _bfast="$(read_node /sys/class/oplus_chg/battery/fast_charge)"
  [ "$_bfast" = "1" ] && return 0
  _utraw="$(read_node /sys/class/power_supply/usb/usb_type)"
  _ut="$(extract_bracket "$_utraw")"
  [ -z "$_ut" ] && _ut="$(read_node /sys/class/power_supply/usb/real_type)"
  case "$_ut" in
    PD|PD_DRP|PD_PPS|PPS|UFCS|VOOC|SUPERVOOC|SVOOC|QC*|HVDCP*) return 0 ;;
  esac
  return 1
}

verify_ko_hash() {
  KVER="$1"
  KO_FILE="$2"
  [ -f "$KO_FILE" ] || return 1
  [ -f "$SHA_FILE" ] || return 0
  EXPECTED="$(awk -v k="$KVER" '$2 == k {print tolower($1); exit}' "$SHA_FILE" 2>/dev/null)"
  [ -n "$EXPECTED" ] || return 0
  if command -v sha256sum >/dev/null 2>&1; then
    ACTUAL="$(sha256sum "$KO_FILE" 2>/dev/null | awk '{print tolower($1)}')"
    [ "$ACTUAL" = "$EXPECTED" ] || return 2
  fi
  return 0
}

sync_standalone_service_hook() {
  _ab="$(sed -n 's/^AUTO_START=//p' "$STANDALONE_STATE_DIR/config.sh" 2>/dev/null | head -n 1 | tr -d '\r')"
  _ub="$(sed -n 's/^boot_apply=//p' "$STANDALONE_STATE_DIR/ufcs.conf" 2>/dev/null | head -n 1 | tr -d '\r')"
  if [ "$_ab" = "1" ] || [ "$_ub" = "1" ]; then
    install_unified_service_hook >/dev/null 2>&1 || true
  else
    remove_unified_service_hook
  fi
}

set_cooldown_force() {
  if [ "$1" = "1" ]; then
    if [ -w /proc/oplus-votable/COOL_DOWN/force_val ] && [ -w /proc/oplus-votable/COOL_DOWN/force_active ]; then
      echo 0 > /proc/oplus-votable/COOL_DOWN/force_val 2>/dev/null || true
      echo 1 > /proc/oplus-votable/COOL_DOWN/force_active 2>/dev/null || true
    fi
  else
    if [ -w /proc/oplus-votable/COOL_DOWN/force_active ]; then
      echo 0 > /proc/oplus-votable/COOL_DOWN/force_active 2>/dev/null || true
    fi
  fi
}
