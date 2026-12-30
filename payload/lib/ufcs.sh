#!/system/bin/sh
# OnePPS payload: Universal UFCS_DISABLE votable control & snapshot helpers
[ -n "${_ONEPPS_LIB_UFCS_LOADED:-}" ] && return 0
_ONEPPS_LIB_UFCS_LOADED=1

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
