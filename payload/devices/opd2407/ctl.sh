#!/system/bin/sh
# OPD2407-PPS control backend for OnePPS Standalone Root APK
# Strictly isolated under /data/adb/onepps/state/opd2407/ when running standalone
# (NEVER mutates /data/adb/opd2407_pps/ or KSU module config.sh).
# Zero partition flashing; 4-layer anti-brick boot protection + SHA-256 verification.

MODDIR="${0%/*}"
SHARED_ONEPPS_DIR="/data/adb/onepps"
CHANNEL_MODE_FILE="$SHARED_ONEPPS_DIR/channel_mode"
KSU_STATE_DIR="/data/adb/opd2407_pps"
STANDALONE_STATE_DIR="$SHARED_ONEPPS_DIR/state/opd2407"
KSU_MOD_DIR="/data/adb/modules/opd2407_pps"
SHA_FILE="$MODDIR/ko.sha256"
SERVICE_DIR="/data/adb/service.d"
SERVICE_HOOK="$SERVICE_DIR/onepps_boot.sh"
LEGACY_OPD_HOOK="$SERVICE_DIR/opd2407_pps_boot.sh"
KO_META_FILE="/dev/.onepps_opd2407_ko_meta"
MODULE_NAME="opd2407_pps_cpa"

BOOT_SETTLE_SEC=15
WATCH_WINDOW_SEC=20

PPS_MAX_W=55
AUTO_START=0
BOOST=0

[ -n "${CR:-}" ] || CR="$(printf '\r')"

read_node() {
  _rv=""
  if [ -r "$1" ]; then
    IFS= read -r _rv < "$1" 2>/dev/null || true
    _rv="${_rv%"$CR"}"
  fi
  printf '%s\n' "$_rv"
}

read_saved_channel_mode() {
  _cm=""
  if [ -r "$CHANNEL_MODE_FILE" ]; then
    IFS= read -r _cm < "$CHANNEL_MODE_FILE" 2>/dev/null || true
    _cm="${_cm%"$CR"}"
  fi
  case "$_cm" in
    root|ksu|auto) printf '%s\n' "$_cm" ;;
    *) printf 'auto\n' ;;
  esac
}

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

get_run_mode() {
  if ksu_module_active; then
    echo "ksu_linked"
  else
    echo "apk_standalone"
  fi
}

ensure_state_dir() {
  mkdir -p "$STATE_DIR" 2>/dev/null || true
  # One-time migration for pure-standalone users ONLY when KSU module is NOT installed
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
  grep -q "^${MODULE_NAME} " /proc/modules 2>/dev/null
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

extract_bracket() {
  case "$1" in
    *'['*']'*)
      _eb="${1#*'['}"
      printf '%s\n' "${_eb%%']'*}"
      ;;
  esac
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
  if [ -f "$LEGACY_OPD_HOOK" ] && grep -q 'OPD2407-PPS standalone' "$LEGACY_OPD_HOOK" 2>/dev/null; then
    rm -f "$LEGACY_OPD_HOOK" 2>/dev/null || true
  fi
}

sync_standalone_service_hook() {
  _ab="$(sed -n 's/^AUTO_START=//p' "$STANDALONE_STATE_DIR/config.sh" 2>/dev/null | head -n 1 | tr -d '\r')"
  _ub="$(sed -n 's/^boot_apply=//p' "$STANDALONE_STATE_DIR/ufcs.conf" 2>/dev/null | head -n 1 | tr -d '\r')"
  if [ "$_ab" = "1" ] || [ "$_ub" = "1" ]; then
    install_service_hook >/dev/null 2>&1 || true
  else
    remove_service_hook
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

cmd_status() {
  load_cfg
  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  KO_OK=0
  if verify_ko_hash "$KVER" "$KO_FILE"; then
    KO_OK=1
  fi

  LOADED=0
  ACTIVE_W=""
  BOOST_PARAM=0
  BOOST_ACTIVE=0
  LED_FILTER_OK=0
  if is_loaded; then
    LOADED=1
    ACTIVE_W="$(read_node "/sys/module/${MODULE_NAME}/parameters/pps_max_w")"
    BOOST_PARAM="$(read_node "/sys/module/${MODULE_NAME}/parameters/boost")"
    BOOST_ACTIVE="$(read_node "/sys/module/${MODULE_NAME}/parameters/boost_active")"
    LED_FILTER_OK="$(read_node "/sys/module/${MODULE_NAME}/parameters/led_filter_ok")"
  fi

  FUSE_TRIPPED=0
  FUSE_REASON=""
  if [ -f "$TRIPPED_FILE" ]; then
    FUSE_TRIPPED=1
    FUSE_REASON="$(head -n 1 "$TRIPPED_FILE" 2>/dev/null | tr -d '\r')"
  fi

  RUN_MODE="$(get_run_mode)"
  MOD_ACTIVE=0
  MOD_VERSION=""
  if ksu_module_active; then
    MOD_ACTIVE=1
    if [ -r "$KSU_MOD_DIR/module.prop" ]; then
      MOD_VERSION="$(sed -n 's/^version=//p' "$KSU_MOD_DIR/module.prop" 2>/dev/null | head -n 1 | tr -d '\r')"
    fi
  fi
  COOLDOWN_VAL=""
  COOLDOWN_VOTER=""
  if [ -r /proc/oplus-votable/COOL_DOWN/status ]; then
    CD_LINE="$(grep 'effective=' /proc/oplus-votable/COOL_DOWN/status 2>/dev/null | head -n 1 | tr -d '\r')"
    COOLDOWN_VOTER="$(printf '%s\n' "$CD_LINE" | sed -n 's/.*effective=\([^ ]*\).*/\1/p')"
    COOLDOWN_VAL="$(printf '%s\n' "$CD_LINE" | sed -n 's/.*v=\([-0-9]*\).*/\1/p')"
  fi
  MODEL="$(getprop ro.product.model)"
  DEVICE="$(getprop ro.product.device)"
  BUILD_VER="$(getprop ro.build.display.id)"
  SOC="$(read_node /sys/class/power_supply/battery/capacity)"
  CHG_STATUS="$(read_node /sys/class/power_supply/battery/status)"
  TEMP_X10="$(read_node /sys/class/power_supply/battery/temp)"
  BATT_V="$(read_node /sys/class/power_supply/battery/voltage_now)"
  BATT_I="$(read_node /sys/class/power_supply/battery/current_now)"
  BATT_I_UNIT="uA"
  if [ -d /sys/class/oplus_chg/battery ] || [ "$(read_node /sys/class/power_supply/battery/model_name)" = "oplus battery" ]; then
    BATT_I_UNIT="mA"
  fi
  USB_ON="$(read_node /sys/class/power_supply/usb/online)"
  AC_ON="$(read_node /sys/class/power_supply/ac/online)"
  if [ "$USB_ON" = "1" ] || [ "$AC_ON" = "1" ]; then
    USB_ON=1
  elif [ "$USB_ON" = "0" ] || [ "$AC_ON" = "0" ]; then
    USB_ON=0
  fi
  WLS_ON="$(read_node /sys/class/power_supply/wireless/online)"
  if [ "$USB_ON" = "0" ]; then
    USB_V=""
    USB_I=""
  else
    USB_V="$(read_node /sys/class/power_supply/usb/voltage_now)"
    USB_I="$(read_node /sys/class/power_supply/usb/current_now)"
  fi
  USB_TYPE_RAW="$(read_node /sys/class/power_supply/usb/usb_type)"
  USB_PROTO="$(extract_bracket "$USB_TYPE_RAW")"
  [ -z "$USB_PROTO" ] && USB_PROTO="$(read_node /sys/class/power_supply/usb/real_type)"
  [ -z "$USB_PROTO" ] && USB_PROTO="$(read_node /sys/class/power_supply/usb/type)"
  PPS_ING="$(read_node /sys/class/oplus_chg/battery/ppschg_ing)"
  PPS_PWR="$(read_node /sys/class/oplus_chg/battery/ppschg_power)"
  VOOC_ING="$(read_node /sys/class/oplus_chg/battery/voocchg_ing)"
  USB_FAST_CHG="$(read_node /sys/class/oplus_chg/usb/fast_chg_type)"
  FAST_CHG="$USB_FAST_CHG"
  [ -z "$FAST_CHG" ] && FAST_CHG="$(read_node /sys/class/oplus_chg/battery/fast_charge)"
  SOH="$(read_node /sys/class/oplus_chg/battery/battery_soh)"

  printf 'model=%s\n' "$MODEL"
  printf 'device=%s\n' "$DEVICE"
  printf 'build=%s\n' "$BUILD_VER"
  printf 'kver=%s\n' "$KVER"
  printf 'run_mode=%s\n' "$RUN_MODE"
  printf 'mod_active=%s\n' "$MOD_ACTIVE"
  printf 'mod_version=%s\n' "$MOD_VERSION"
  printf 'cooldown_voter=%s\n' "$COOLDOWN_VOTER"
  printf 'cooldown_val=%s\n' "$COOLDOWN_VAL"
  printf 'ko_supported=%s\n' "$KO_OK"
  printf 'loaded=%s\n' "$LOADED"
  printf 'active_w=%s\n' "$ACTIVE_W"
  printf 'config_w=%s\n' "$PPS_MAX_W"
  printf 'auto_start=%s\n' "$AUTO_START"
  printf 'boost=%s\n' "$BOOST"
  printf 'boost_param=%s\n' "${BOOST_PARAM:-0}"
  printf 'boost_active=%s\n' "${BOOST_ACTIVE:-0}"
  printf 'led_filter_ok=%s\n' "${LED_FILTER_OK:-0}"
  printf 'fuse_tripped=%s\n' "$FUSE_TRIPPED"
  printf 'fuse_reason=%s\n' "$FUSE_REASON"
  printf 'soc=%s\n' "$SOC"
  printf 'chg_status=%s\n' "$CHG_STATUS"
  printf 'temp_x10=%s\n' "$TEMP_X10"
  printf 'batt_v=%s\n' "$BATT_V"
  printf 'batt_i=%s\n' "$BATT_I"
  printf 'batt_i_unit=%s\n' "$BATT_I_UNIT"
  printf 'usb_online=%s\n' "${USB_ON:-0}"
  printf 'wireless_online=%s\n' "${WLS_ON:-0}"
  printf 'usb_v=%s\n' "$USB_V"
  printf 'usb_i=%s\n' "$USB_I"
  printf 'usb_proto=%s\n' "$USB_PROTO"
  printf 'ppschg_ing=%s\n' "$PPS_ING"
  printf 'ppschg_power=%s\n' "$PPS_PWR"
  printf 'vooc_active=%s\n' "$VOOC_ING"
  printf 'usb_fast_chg_type=%s\n' "$USB_FAST_CHG"
  printf 'fast_charge=%s\n' "$FAST_CHG"
  KO_LOADED_SRC="none"
  KO_LOADED_REV="0"
  KO_IS_LATEST="1"
  KO_CHANNEL_MATCH="1"
  KO_NEED_REBOOT="0"
  KO_REBOOT_REASON=""
  if [ "$LOADED" = "1" ]; then
    KO_LOADED_SRC="legacy"
    _meta_sha=""
    if [ -r "$KO_META_FILE" ]; then
      _ms="$(sed -n 's/^source=//p' "$KO_META_FILE" 2>/dev/null | head -n 1 | tr -d '\r')"
      _meta_sha="$(sed -n 's/^ko_sha=//p' "$KO_META_FILE" 2>/dev/null | head -n 1 | tr -d '\r')"
      case "$_ms" in ksu|apk) KO_LOADED_SRC="$_ms" ;; esac
    fi
    _disk_sha=""
    if [ -f "$KO_FILE" ] && command -v sha256sum >/dev/null 2>&1; then
      _disk_sha="$(sha256sum "$KO_FILE" 2>/dev/null | awk '{print tolower($1)}')"
    fi
    if [ "$KO_LOADED_SRC" = "legacy" ]; then
      KO_IS_LATEST="0"
      KO_LOADED_REV="0"
      KO_CHANNEL_MATCH="0"
      KO_REBOOT_REASON="内存中驱动来源未知或较旧，点击「应用设置」即可热重载为最新驱动"
    else
      KO_LOADED_REV="1"
      if [ -n "$_disk_sha" ] && [ -n "$_meta_sha" ] && [ "$_disk_sha" != "$_meta_sha" ]; then
        KO_IS_LATEST="0"
        KO_LOADED_REV="0"
        KO_REBOOT_REASON="内存中驱动与当前最新文件不一致，点击「应用设置」即可热重载更新"
      fi
      _want_src="apk"
      [ "$RUN_MODE" = "ksu_linked" ] && _want_src="ksu"
      if [ "$KO_LOADED_SRC" != "$_want_src" ]; then
        KO_CHANNEL_MATCH="0"
        if [ -z "$KO_REBOOT_REASON" ]; then
          if [ "$_want_src" = "apk" ]; then
            KO_REBOOT_REASON="当前为独立 Root，但内存仍运行 KSU 模块驱动，点击「应用设置」即可热切换"
          else
            KO_REBOOT_REASON="当前为 KSU 联动，但内存仍运行 APK 内置驱动，点击「应用设置」即可热切换"
          fi
        fi
      fi
    fi
  fi

  printf 'ko_loaded_source=%s\n' "$KO_LOADED_SRC"
  printf 'ko_loaded_rev=%s\n' "$KO_LOADED_REV"
  printf 'ko_expected_rev=1\n'
  printf 'ko_is_latest=%s\n' "$KO_IS_LATEST"
  printf 'ko_channel_match=%s\n' "$KO_CHANNEL_MATCH"
  printf 'ko_need_reboot=%s\n' "$KO_NEED_REBOOT"
  printf 'ko_hot_reloadable=1\n'
  printf 'ko_reboot_reason=%s\n' "$KO_REBOOT_REASON"
  BOOT_DEF="0"
  BOOT_DEF_REASON=""
  if [ "$LOADED" = "0" ] && [ "$FUSE_TRIPPED" = "0" ] && [ "$AUTO_START" = "1" ] && [ -f "$BOOT_DEFERRED" ]; then
    BOOT_DEF="1"
    BOOT_DEF_REASON="开机时正在快充，拔线后自动启用 ${PPS_MAX_W}W"
  fi
  printf 'boot_deferred=%s\n' "$BOOT_DEF"
  printf 'boot_deferred_reason=%s\n' "$BOOT_DEF_REASON"
  printf 'soh=%s\n' "$SOH"
  _bg_xml="/data/user_de/0/com.oplus.battery/shared_prefs/power_settings_is_changed.xml"
  _bg_raw="$(cat "$_bg_xml" 2>/dev/null || true)"
  if [ -n "$_bg_raw" ]; then
    if printf '%s\n' "$_bg_raw" | grep -Fq 'name="io.github.qimaoww.oneppsbackground" value="true"'; then
      printf 'coloros_bg_allow=1\n'
    else
      printf 'coloros_bg_allow=0\n'
    fi
  fi
}

cmd_apply() {
  TARGET_W="$1"
  load_cfg
  if [ -n "$TARGET_W" ]; then
    case "$TARGET_W" in
      ''|*[!0-9]*)
        echo "功率参数无效 ($TARGET_W)" >&2
        exit 2
        ;;
    esac
    if [ "$TARGET_W" -lt 18 ] || [ "$TARGET_W" -gt 55 ]; then
      echo "功率必须在 18~55W 之间" >&2
      exit 2
    fi
    PPS_MAX_W="$TARGET_W"
    save_cfg
  fi

  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  verify_ko_hash "$KVER" "$KO_FILE"
  vrc=$?
  if [ "$vrc" -eq 1 ]; then
    echo "当前内核 ($KVER) 无匹配 .ko" >&2
    exit 3
  elif [ "$vrc" -eq 2 ]; then
    echo ".ko 文件 SHA-256 校验失败，已中止加载" >&2
    exit 5
  fi

  set_cooldown_force 0

  if is_loaded; then
    if ! rmmod "$MODULE_NAME" 2>&1; then
      echo "卸载旧模块失败" >&2
      exit 4
    fi
  fi

  if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" 2>&1; then
    record_ko_meta "$KO_FILE"
    rm -f "$BOOT_DEFERRED" 2>/dev/null || true
    log "APPLY OK: pps_max_w=${PPS_MAX_W} boost=${BOOST}"
    if [ "$BOOST" = "1" ]; then
      echo "已生效 ${PPS_MAX_W}W（充电加速已开）"
    else
      echo "已生效 ${PPS_MAX_W}W"
    fi
    exit 0
  else
    rc=$?
    log "APPLY ERR: rc=${rc} pps_max_w=${PPS_MAX_W} boost=${BOOST}"
    echo "加载失败 (rc=${rc})，如正在快充中请先拔掉快充线再试" >&2
    exit "$rc"
  fi
}

cmd_disable() {
  set_cooldown_force 0
  if is_loaded; then
    if rmmod "$MODULE_NAME" 2>&1; then
      clear_ko_meta
      log "DISABLE OK: stock CPA restored"
      echo "已还原原厂协议表与温控"
      exit 0
    else
      echo "卸载失败" >&2
      exit 1
    fi
  else
    echo "当前已为原厂状态"
    exit 0
  fi
}

cmd_set_boost() {
  VAL="$1"
  case "$VAL" in
    0|1) ;;
    *)
      echo "无效开关值：$VAL" >&2
      exit 2
      ;;
  esac
  load_cfg
  BOOST="$VAL"
  save_cfg

  if ! is_loaded; then
    log "BOOST=${VAL} saved (module not loaded yet)"
    if [ "$VAL" = "1" ]; then
      echo "已开启充电加速（点击应用后生效）"
    else
      echo "已关闭充电加速"
    fi
    exit 0
  fi

  if [ -w "/sys/module/${MODULE_NAME}/parameters/boost" ]; then
    echo "$VAL" > "/sys/module/${MODULE_NAME}/parameters/boost" 2>/dev/null || true
  fi

  PPS_ING="$(read_node /sys/class/oplus_chg/battery/ppschg_ing)"
  FAST_CHG="$(read_node /sys/class/oplus_chg/battery/fast_charge)"
  if [ "${PPS_ING:-0}" = "0" ] && [ "${FAST_CHG:-0}" = "0" ]; then
    set_cooldown_force 0
    KVER="$(uname -r)"
    KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
    if verify_ko_hash "$KVER" "$KO_FILE" && rmmod "$MODULE_NAME" 2>/dev/null; then
      if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" 2>/dev/null; then
        record_ko_meta "$KO_FILE"
        log "BOOST=${VAL} applied cleanly via reload"
        if [ "$VAL" = "1" ]; then
          echo "已开启充电加速（COOL_DOWN=0 + 亮屏不降流）"
        else
          echo "已关闭充电加速（恢复原厂温控与亮屏策略）"
        fi
        exit 0
      fi
    fi
  fi

  set_cooldown_force "$VAL"
  log "BOOST=${VAL} applied live while charging"
  if [ "$VAL" = "1" ]; then
    echo "已开启充电加速（实时生效）"
  else
    echo "已关闭充电加速（实时恢复原厂）"
  fi
}

cmd_dry_run() {
  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  if ! verify_ko_hash "$KVER" "$KO_FILE"; then
    echo "当前内核 ($KVER) 无匹配 .ko 或校验失败" >&2
    exit 3
  fi
  if is_loaded; then
    dmesg | grep "${MODULE_NAME}:" | tail -n 16
    exit 0
  fi
  if insmod "$KO_FILE" dry_run=1 2>&1; then
    dmesg | grep "${MODULE_NAME}:" | tail -n 12
    rmmod "$MODULE_NAME" 2>/dev/null || true
    exit 0
  else
    rc=$?
    echo "dry_run 失败 (rc=${rc})" >&2
    exit "$rc"
  fi
}

cmd_set_autoboot() {
  VAL="$1"
  case "$VAL" in
    0|1) ;;
    *)
      echo "无效开关值：$VAL" >&2
      exit 2
      ;;
  esac
  load_cfg
  AUTO_START="$VAL"
  save_cfg
  if [ "$VAL" = "1" ]; then
    rm -f "$TRIPPED_FILE" "$PENDING_FILE" 2>/dev/null || true
    if ksu_module_active; then
      remove_service_hook
      log "AUTOBOOT ON (ksu_linked + 4-layer fuse)"
      echo "已开启开机自启（KSU 模块联动 + 熔断保护）"
    else
      disable_ksu_opd_autostart_only
      if install_service_hook; then
        log "AUTOBOOT ON (standalone service.d + 4-layer fuse)"
        echo "已开启开机自启（独立 Root + 熔断保护）"
      else
        log "AUTOBOOT ON (standalone receiver + 4-layer fuse)"
        echo "已开启开机自启（独立 Root 广播触发 + 熔断保护）"
      fi
    fi
  else
    if ! ksu_module_active; then
      sync_standalone_service_hook
    fi
    rm -f "$PENDING_FILE" "$BOOT_DEFERRED" 2>/dev/null || true
    log "AUTOBOOT OFF"
    echo "已关闭开机自启"
  fi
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
    log "BOOT SKIP: Android safe mode active"
    exit 0
  fi

  if [ -f "$TRIPPED_FILE" ]; then
    log "BOOT SKIP: anti-brick fuse already tripped"
    exit 0
  fi

  if [ -f "$PENDING_FILE" ]; then
    PREV="$(head -n 1 "$PENDING_FILE" 2>/dev/null | tr -d '\r')"
    printf '%s 上次开机加载未通过稳定期 (%s)\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$PREV" > "$TRIPPED_FILE"
    rm -f "$PENDING_FILE"
    load_cfg
    AUTO_START=0
    save_cfg
    sync_standalone_service_hook
    sync
    log "FUSE TRIPPED: previous boot did not clear pending sentinel ($PREV); AUTO_START=0"
    exit 0
  fi

  load_cfg
  if [ "$AUTO_START" != "1" ]; then
    exit 0
  fi

  i=0
  while [ "$i" -lt 90 ]; do
    boot_done="$(getprop sys.boot_completed)"
    chg_state="$(cat /sys/module/oplus_chg_v2/initstate 2>/dev/null)"
    if [ "$boot_done" = "1" ] && [ "$chg_state" = "live" ] && [ -d /sys/bus/platform/devices/soc:oplus,cpa ]; then
      break
    fi
    sleep 1
    i=$((i + 1))
  done

  if [ "$(getprop sys.boot_completed)" != "1" ]; then
    log "BOOT SKIP: sys.boot_completed timeout"
    exit 0
  fi

  sleep "$BOOT_SETTLE_SEC"

  load_cfg
  if [ "$AUTO_START" != "1" ] || [ -f "$TRIPPED_FILE" ]; then
    exit 0
  fi

  if is_loaded; then
    log "BOOT SKIP: ${MODULE_NAME} already loaded"
    exit 0
  fi

  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  verify_ko_hash "$KVER" "$KO_FILE"
  vrc=$?
  if [ "$vrc" -ne 0 ]; then
    log "BOOT SKIP: kernel '$KVER' mismatch or SHA-256 verify failed (rc=$vrc)"
    exit 0
  fi

  if fast_charge_active; then
    printf 'state=waiting_unplug\nw=%s\nboost=%s\n' "$PPS_MAX_W" "$BOOST" > "$BOOT_DEFERRED" 2>/dev/null || true
    log "BOOT DEFERRED: fast charge active, spawning boot_watch"
    ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    exit 0
  fi

  printf '%s kver=%s w=%s boost=%s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$KVER" "$PPS_MAX_W" "$BOOST" > "$PENDING_FILE"
  sync

  log "BOOT LOAD: insmod $KO_FILE pps_max_w=${PPS_MAX_W} boost=${BOOST}"
  if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" >> "$LOG" 2>&1; then
    record_ko_meta "$KO_FILE"
    rm -f "$BOOT_DEFERRED" 2>/dev/null || true
    log "BOOT OK: loaded, watching ${WATCH_WINDOW_SEC}s before clearing sentinel"
    sleep "$WATCH_WINDOW_SEC"
    rm -f "$PENDING_FILE"
    sync
    log "BOOT VERIFIED: sentinel cleared, system stable"
  else
    rc=$?
    rm -f "$PENDING_FILE"
    sync
    if fast_charge_active; then
      printf 'state=waiting_unplug\nw=%s\nboost=%s\n' "$PPS_MAX_W" "$BOOST" > "$BOOT_DEFERRED" 2>/dev/null || true
      log "BOOT DEFERRED (race): rc=${rc} while fast charging, spawning boot_watch"
      ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    else
      log "BOOT ERR: insmod returned rc=${rc} (kernel untouched)"
    fi
  fi
  exit 0
}

cmd_boot_watch() {
  if ! mkdir "$BOOT_WATCH_LOCK" 2>/dev/null; then
    _old_pid="$(cat "$BOOT_WATCH_LOCK/pid" 2>/dev/null || true)"
    if [ -n "$_old_pid" ] && kill -0 "$_old_pid" 2>/dev/null; then
      exit 0
    fi
    rm -rf "$BOOT_WATCH_LOCK" 2>/dev/null || true
    mkdir "$BOOT_WATCH_LOCK" 2>/dev/null || exit 0
  fi
  printf '%s\n' "$$" > "$BOOT_WATCH_LOCK/pid" 2>/dev/null || true
  trap 'rm -rf "$BOOT_WATCH_LOCK" 2>/dev/null || true' EXIT INT TERM HUP

  _i=0
  while [ "$_i" -lt 28800 ]; do
    if [ "$(read_saved_channel_mode)" = "ksu" ] || ksu_module_active; then
      rm -f "$BOOT_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if [ -f "$TRIPPED_FILE" ] || is_loaded; then
      rm -f "$BOOT_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    load_cfg
    if [ "$AUTO_START" != "1" ]; then
      rm -f "$BOOT_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if ! fast_charge_active; then
      sleep 2
      if ! fast_charge_active && ! is_loaded; then
        KVER="$(uname -r)"
        KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
        if ! verify_ko_hash "$KVER" "$KO_FILE"; then
          rm -f "$BOOT_DEFERRED" 2>/dev/null || true
          exit 0
        fi
        printf '%s kver=%s w=%s boost=%s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$KVER" "$PPS_MAX_W" "$BOOST" > "$PENDING_FILE"
        sync
        if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" >> "$LOG" 2>&1; then
          record_ko_meta "$KO_FILE"
          rm -f "$BOOT_DEFERRED" 2>/dev/null || true
          sleep 5
          rm -f "$PENDING_FILE"
          sync
          log "BOOT WATCH OK: auto-loaded ${PPS_MAX_W}W after unplug"
          exit 0
        else
          rm -f "$PENDING_FILE"
          sync
          if ! fast_charge_active; then
            rm -f "$BOOT_DEFERRED" 2>/dev/null || true
            exit 0
          fi
        fi
      fi
    fi
    sleep 3
    _i=$((_i + 1))
  done
  rm -f "$BOOT_DEFERRED" 2>/dev/null || true
}

cmd_logs() {
  echo "=== 内核日志 ==="
  dmesg | grep -E "opd2407_pps_cpa:|OPLUS_CHG\[(CPA|PPS)\]" | tail -n 30
  if [ -f "$LOG" ]; then
    echo ""
    echo "=== 独立运行记录 ==="
    tail -n 20 "$LOG"
  fi
}

cmd_diag_ext() {
  echo ""
  echo "=== DIAG_KERNEL_DRIVER ==="
  echo "--- loaded_modules ---"
  grep -Ei '^(opd2407_pps_cpa|oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa)' /proc/modules 2>/dev/null || echo "none"

  echo "--- opd2407_pps_cpa_params ---"
  if [ -d "/sys/module/${MODULE_NAME}/parameters" ]; then
    for _pf in "/sys/module/${MODULE_NAME}/parameters"/*; do
      [ -r "$_pf" ] || continue
      printf '%s=%s\n' "${_pf##*/}" "$(head -n 1 "$_pf" 2>/dev/null | tr -d '\r\n')"
    done
  else
    echo "module_not_loaded=1"
  fi

  echo "--- integrity_and_config ---"
  _kver="$(uname -r)"
  _ko="$MODDIR/ko/${_kver}/${MODULE_NAME}.ko"
  printf 'expected_ko_path=%s\n' "$_ko"
  if [ -f "$_ko" ] && command -v sha256sum >/dev/null 2>&1; then
    printf 'disk_ko_sha256=%s\n' "$(sha256sum "$_ko" 2>/dev/null | awk '{print tolower($1)}')"
  else
    printf 'disk_ko_sha256=missing\n'
  fi
  printf 'apk_payload_stamp=%s\n' "$(read_node "$SHARED_ONEPPS_DIR/.apk_ver")"
  printf 'channel_mode_file=%s\n' "$(read_saved_channel_mode)"
  printf 'ksu_mod_active=%s\n' "$(ksu_module_active && echo 1 || echo 0)"
  printf 'service_hook_exists=%s\n' "$([ -f "$SERVICE_HOOK" ] && echo 1 || echo 0)"
  for _cf in "$KSU_MOD_DIR/module.prop" "$STANDALONE_STATE_DIR/config.sh" "$STANDALONE_STATE_DIR/ufcs.conf" \
      "$STANDALONE_STATE_DIR/boot_tripped" "$STANDALONE_STATE_DIR/boot_pending" \
      "/dev/.onepps_standalone_opd2407_boot_deferred" \
      "$KSU_STATE_DIR/config.sh" "$KSU_STATE_DIR/ufcs.conf" "$KSU_STATE_DIR/boot_tripped" \
      "$KO_META_FILE"; do
    if [ -f "$_cf" ] && [ -r "$_cf" ]; then
      printf -- '--- %s ---\n' "$_cf"
      tail -n 30 "$_cf" 2>/dev/null | tr -d '\r'
    fi
  done

  echo ""
  echo "=== DIAG_DMESG ==="
  _dm="$(dmesg 2>/dev/null | tail -n 8000 | grep -E 'opd2407_pps_cpa|OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|CHG_WIRED|MMS_WIRED|BATT|GAUGE)\]|oplus_third_pps|cp not work|pdo set|pps config|HIDL_VOTER|LED_ON_VOTER|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 300)"
  if [ -n "$_dm" ]; then
    printf '%s\n' "$_dm"
  else
    dmesg 2>/dev/null | tail -n 4000 | grep -E 'oplus_chg|pps|ufcs|vooc|typec|tcpc' | tail -n 60
  fi

  echo ""
  echo "=== DIAG_RUNTIME_LOG ==="
  if [ -f "$LOG" ] && [ -r "$LOG" ]; then
    tail -n 120 "$LOG" 2>/dev/null | tr -d '\r'
  else
    echo "runtime_log=missing"
  fi
}

case "$1" in
  status)       cmd_status ;;
  apply)        cmd_apply "$2" ;;
  disable)      cmd_disable ;;
  set_boost)    cmd_set_boost "$2" ;;
  dry_run)      cmd_dry_run ;;
  set_autoboot) cmd_set_autoboot "$2" ;;
  boot_run)     cmd_boot_run ;;
  boot_watch)   cmd_boot_watch ;;
  logs)         cmd_logs ;;
  diag_ext)     cmd_diag_ext ;;
  *)
    echo "Usage: $0 {status|apply [18..55]|disable|set_boost <0|1>|dry_run|set_autoboot <0|1>|boot_run|logs}" >&2
    exit 1
    ;;
esac
