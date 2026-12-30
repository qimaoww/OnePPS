#!/system/bin/sh
# OnePPS PJX110: Environment detection, 21-firmware TSV matching, config I/O & UFCS snapshot
[ -n "${_ONEPPS_PJX_ENV_LOADED:-}" ] && return 0
_ONEPPS_PJX_ENV_LOADED=1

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

sync_standalone_service_hook() {
  _zb="$(sed -n 's/^boot_apply=//p' "$STANDALONE_STATE_DIR/zeroflash.conf" 2>/dev/null | head -n 1 | tr -d '\r')"
  _ub="$(sed -n 's/^boot_apply=//p' "$STANDALONE_STATE_DIR/ufcs.conf" 2>/dev/null | head -n 1 | tr -d '\r')"
  if [ "$_zb" = "1" ] || [ "$_ub" = "1" ]; then
    install_unified_service_hook >/dev/null 2>&1 || true
  else
    remove_unified_service_hook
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
