#!/system/bin/sh
# OnePPS PJX110: Zero-fork status reporting hot path
[ -n "${_ONEPPS_PJX_STATUS_LOADED:-}" ] && return 0
_ONEPPS_PJX_STATUS_LOADED=1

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
