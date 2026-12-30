#!/system/bin/sh
# OnePPS payload: Shared constants, zero-fork sysfs readers & static boot cache
[ -n "${_ONEPPS_LIB_COMMON_LOADED:-}" ] && return 0
_ONEPPS_LIB_COMMON_LOADED=1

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
