#!/system/bin/sh
# OnePPS payload: Universal diagnostic bundle collection helpers
[ -n "${_ONEPPS_LIB_DIAG_LOADED:-}" ] && return 0
_ONEPPS_LIB_DIAG_LOADED=1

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
    cool_down cpa_current_type cpa_supported_type parallel_chg_mos_status smart_charging_screenoff \
    dec_delta deep_dischg_counts deep_dischg_count_cali deep_dischg_ratio_thr
  diag_dump_sysfs_nodes /proc/charger proc/charger dec_cv_cc reserve_soc_debug
  diag_dump_sysfs_nodes /sys/module/oplus_batt_unlock/parameters oplus_batt_unlock \
    ko_rev status failure_code cfi_hashes_match param_cfi_match module_pinned \
    has_term has_shutdown has_fv_max has_fv_min \
    active_term_mv active_shutdown_mv active_fv_max_mv active_fv_min_mv \
    eff_term_mv eff_shutdown_mv eff_fv_max_mv eff_fv_min_mv
}
