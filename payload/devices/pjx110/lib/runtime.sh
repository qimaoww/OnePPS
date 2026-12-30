#!/system/bin/sh
# OnePPS PJX110: State mutations (apply / disable / boost / pps_first / autoboot / fuse / ufcs)
[ -n "${_ONEPPS_PJX_RUNTIME_LOADED:-}" ] && return 0
_ONEPPS_PJX_RUNTIME_LOADED=1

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
      remove_unified_service_hook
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
    disable_ksu_zf_boot_only
    install_unified_service_hook >/dev/null 2>&1 || true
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
    install_unified_service_hook >/dev/null 2>&1 || true
  else
    sync_standalone_service_hook
  fi
  log_msg "STANDALONE UFCS SET: disable=${_dis} boot=${_boot}"
  if [ "$_dis" = "1" ]; then echo "已关闭 UFCS 协议"; else echo "已恢复系统默认 UFCS"; fi
}
