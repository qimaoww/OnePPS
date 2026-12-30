#!/system/bin/sh
# OnePPS PJX110: Logs, diagnostic bundle extension, KSU-linked DTBO delegation & reboot
[ -n "${_ONEPPS_PJX_DTBO_DIAG_LOADED:-}" ] && return 0
_ONEPPS_PJX_DTBO_DIAG_LOADED=1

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
