#!/system/bin/sh
# OnePPS — Universal multi-device PPS & Charging Control Backend
# Auto-detects device adapter: pjx110 | opd2407 | generic
# Supports KSU module linkage + standalone Root mode with zero partition flashing.

ONEPPS_DIR="${0%/*}"
SHARED_ONEPPS_DIR="/data/adb/onepps"
SERVICE_DIR="/data/adb/service.d"
SERVICE_HOOK="$SERVICE_DIR/onepps_boot.sh"
GENERIC_UFCS_CFG="$SHARED_ONEPPS_DIR/ufcs.conf"
UFCS_ROOT="/proc/oplus-votable/UFCS_DISABLE"

kv() { printf '%s=%s\n' "$1" "$2"; }

read_node() {
  if [ -r "$1" ]; then
    head -n 1 "$1" 2>/dev/null | tr -d '\r'
  fi
}

extract_bracket() {
  printf '%s\n' "$1" | sed -n 's/.*\[\([^]]*\)\].*/\1/p'
}

detect_adapter() {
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

# ---- Universal UFCS helper (works on any OPlus device exposing UFCS_DISABLE votable) ----

ufcs_cfg_path() {
  case "$1" in
    pjx110) echo "/data/adb/PJX110_PPS_KSU/ufcs.conf" ;;
    opd2407) echo "/data/adb/opd2407_pps/ufcs.conf" ;;
    *) echo "$GENERIC_UFCS_CFG" ;;
  esac
}

ufcs_read_cfg() {
  _cfg="$1"
  UFCS_CFG_DISABLE=0
  UFCS_CFG_BOOT=0
  [ -f "$_cfg" ] && [ ! -L "$_cfg" ] || return 0
  _d="$(sed -n 's/^disable=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  _b="$(sed -n 's/^boot_apply=//p' "$_cfg" 2>/dev/null | head -n 1 | tr -d '\r')"
  case "$_d" in 0|1) UFCS_CFG_DISABLE="$_d" ;; esac
  case "$_b" in 0|1) UFCS_CFG_BOOT="$_b" ;; esac
  [ "$UFCS_CFG_DISABLE" = "1" ] || UFCS_CFG_BOOT=0
}

ufcs_snapshot_emit() {
  _adapter="$1"
  _cfg="$(ufcs_cfg_path "$_adapter")"
  ufcs_read_cfg "$_cfg"
  if [ -r "$UFCS_ROOT/status" ] && [ -r "$UFCS_ROOT/force_active" ] && [ -r "$UFCS_ROOT/force_val" ]; then
    _act="$(read_node "$UFCS_ROOT/force_active")"
    _val="$(read_node "$UFCS_ROOT/force_val")"
    _eff="$(sed -n 's/^UFCS_DISABLE: effective=.* type=Set_any v=\([01]\)$/\1/p' "$UFCS_ROOT/status" 2>/dev/null | head -n 1)"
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
  printf 'format=1\ndisable=%s\nboot_apply=%s\n' "$_dis" "$_boot" > "$_cfg" 2>/dev/null || true
  chmod 644 "$_cfg" 2>/dev/null || true
  if [ "$_boot" = "1" ] && [ -d /data/adb ]; then
    mkdir -p "$SERVICE_DIR" 2>/dev/null || true
    cat > "$SERVICE_HOOK" <<'EOF'
#!/system/bin/sh
CTL="/data/adb/onepps/onepps_ctl.sh"
if [ -f "$CTL" ]; then
  /system/bin/sh "$CTL" boot_run >/dev/null 2>&1 &
fi
exit 0
EOF
    chmod 755 "$SERVICE_HOOK" 2>/dev/null || true
  fi
  if [ "$_dis" = "1" ]; then
    echo "已关闭 UFCS 协议"
  else
    echo "已恢复系统默认 UFCS"
  fi
}

# ---- Universal OPlus / Android Charging Telemetry ----

emit_common_telemetry() {
  _ps="/sys/class/power_supply"
  _oplus="/sys/class/oplus_chg/battery"
  _bat="$_ps/battery"
  [ -d "$_bat" ] || _bat="$_ps/bms"
  _usb="$_ps/usb"
  [ -d "$_usb" ] || _usb="$_ps/usb_port"
  _ac="$_ps/ac"
  [ -d "$_ac" ] || _ac="$_ps/mains"
  _main="$_ps/usb-main"

  _oplus_drv=0
  _bat_i_unit="uA"
  if [ -d "$_oplus" ] || [ "$(read_node "$_bat/model_name")" = "oplus battery" ]; then
    _oplus_drv=1
    _bat_i_unit="mA"
  fi

  _model="$(getprop ro.product.model)"
  _dev="$(getprop ro.product.device)"
  _build="$(getprop ro.build.display.id)"
  _ota="$(getprop ro.build.version.ota)"
  [ -z "$_ota" ] && _ota="$(getprop ro.oplus.version.ota)"
  _kver="$(uname -r)"

  _cd_val=""
  _cd_voter=""
  if [ -r /proc/oplus-votable/COOL_DOWN/status ]; then
    _cd_line="$(grep 'effective=' /proc/oplus-votable/COOL_DOWN/status 2>/dev/null | head -n 1 | tr -d '\r')"
    _cd_voter="$(printf '%s\n' "$_cd_line" | sed -n 's/.*effective=\([^ ]*\).*/\1/p')"
    _cd_val="$(printf '%s\n' "$_cd_line" | sed -n 's/.*v=\([-0-9]*\).*/\1/p')"
  fi

  _soc="$(read_node "$_bat/capacity")"
  _chg_st="$(read_node "$_bat/status")"
  _temp="$(read_node "$_bat/temp")"
  _batt_v="$(read_node "$_bat/voltage_now")"
  _batt_i="$(read_node "$_bat/current_now")"

  _cell1=""
  _cell2=""
  if [ -r "$_bat/voltage_cell1" ]; then _cell1="$(read_node "$_bat/voltage_cell1")"; fi
  if [ -r "$_bat/voltage_cell2" ]; then _cell2="$(read_node "$_bat/voltage_cell2")"; fi
  if [ -z "$_cell1" ] && [ -r "$_oplus/voltage_cell1" ]; then _cell1="$(read_node "$_oplus/voltage_cell1")"; fi
  if [ -z "$_cell2" ] && [ -r "$_oplus/voltage_cell2" ]; then _cell2="$(read_node "$_oplus/voltage_cell2")"; fi
  if [ -z "$_cell1" ] && [ "$_oplus_drv" = "1" ] && [ -r "$_bat/voltage_min" ]; then
    _cell1="$_batt_v"
    _cell2="$(read_node "$_bat/voltage_min")"
  fi

  _usb_on="$(read_node "$_usb/online")"
  _ac_on="$(read_node "$_ac/online")"
  if [ "$_usb_on" = "1" ] || [ "$_ac_on" = "1" ]; then
    _usb_on=1
  elif [ "$_usb_on" = "0" ] || [ "$_ac_on" = "0" ]; then
    _usb_on=0
  fi
  if [ "$_usb_on" = "0" ]; then
    _usb_v=""
    _usb_i=""
  else
    _usb_v="$(read_node "$_usb/voltage_now")"
    [ -z "$_usb_v" ] && _usb_v="$(read_node "$_main/voltage_now")"
    _usb_i="$(read_node "$_usb/current_now")"
    [ -z "$_usb_i" ] && _usb_i="$(read_node "$_main/current_now")"
  fi
  _usb_type_raw="$(read_node "$_usb/usb_type")"
  _usb_proto="$(extract_bracket "$_usb_type_raw")"
  [ -z "$_usb_proto" ] && _usb_proto="$(read_node "$_usb/real_type")"
  [ -z "$_usb_proto" ] && _usb_proto="$(read_node "$_usb/type")"
  _wls_on="$(read_node "$_ps/wireless/online")"
  _pps_ing="$(read_node "$_oplus/ppschg_ing")"
  _vooc_ing="$(read_node "$_oplus/voocchg_ing")"
  _usb_fast_chg="$(read_node /sys/class/oplus_chg/usb/fast_chg_type)"
  _fast_chg="$_usb_fast_chg"
  [ -z "$_fast_chg" ] && _fast_chg="$(read_node "$_oplus/fast_charge")"
  _soh="$(read_node "$_oplus/battery_soh")"
  _cycle="$(read_node "$_oplus/battery_cc")"
  [ -z "$_cycle" ] && _cycle="$(read_node "$_bat/cycle_count")"
  _fcc="$(read_node "$_oplus/battery_fcc")"
  if [ -z "$_fcc" ]; then
    _cf="$(read_node "$_bat/charge_full")"
    case "$_cf" in ''|*[!0-9]*) ;; *) [ "$_cf" -gt 50000 ] && _fcc="$((_cf / 1000))" || _fcc="$_cf" ;; esac
  fi
  _design="$(read_node "$_oplus/design_capacity")"
  if [ -z "$_design" ]; then
    _cfd="$(read_node "$_bat/charge_full_design")"
    case "$_cfd" in ''|*[!0-9]*) ;; *) [ "$_cfd" -gt 50000 ] && _design="$((_cfd / 1000))" || _design="$_cfd" ;; esac
  fi
  _rm="$(read_node "$_oplus/battery_rm")"
  if [ -z "$_rm" ]; then
    _ccnt="$(read_node "$_bat/charge_counter")"
    case "$_ccnt" in ''|*[!0-9]*) ;; *) [ "$_ccnt" -gt 50000 ] && _rm="$((_ccnt / 1000))" || _rm="$_ccnt" ;; esac
  fi
  _btype="$(read_node "$_oplus/battery_type")"
  _bhealth="$(read_node "$_bat/health")"
  _shell_t=""
  _qmax=""
  if [ -r "$_oplus/battery_log_head" ] && [ -r "$_oplus/battery_log_content" ]; then
    _bl_h="$(read_node "$_oplus/battery_log_head")"
    _bl_c="$(read_node "$_oplus/battery_log_content")"
    if [ -n "$_bl_h" ] && [ -n "$_bl_c" ]; then
      _bl_parsed="$(awk -F, -v h="$_bl_h" -v c="$_bl_c" 'BEGIN {
        nh = split(h, ha, ","); nc = split(c, ca, ",");
        st = ""; qm = "";
        for (i = 1; i <= nh && i <= nc; i++) {
          if (ha[i] == "shell_temp") st = ca[i];
          else if (ha[i] == "batt_qmax") qm = ca[i];
        }
        printf "%s:%s\n", st, qm;
      }' 2>/dev/null || true)"
      case "$_bl_parsed" in
        *:*)
          _shell_t="${_bl_parsed%%:*}"
          _qmax="${_bl_parsed#*:}"
          ;;
      esac
      case "$_shell_t" in ''|*[!0-9-]*) _shell_t="" ;; esac
      case "$_qmax" in ''|*[!0-9]*) _qmax="" ;; esac
    fi
  fi
  _pps_ht="$(read_node /sys/module/pjx110_pps_runtime/parameters/pps_high_temp_now)"

  kv model "$_model"
  kv device "$_dev"
  kv build "$_build"
  kv ota_ver "$_ota"
  kv kver "$_kver"
  kv cooldown_voter "$_cd_voter"
  kv cooldown_val "$_cd_val"
  kv soc "$_soc"
  kv chg_status "$_chg_st"
  kv temp_x10 "$_temp"
  kv shell_temp_x10 "$_shell_t"
  kv batt_v "$_batt_v"
  kv cell1_v "$_cell1"
  kv cell2_v "$_cell2"
  kv batt_i "$_batt_i"
  kv batt_i_unit "$_bat_i_unit"
  kv usb_online "${_usb_on:-0}"
  kv wireless_online "${_wls_on:-0}"
  kv usb_v "$_usb_v"
  kv usb_i "$_usb_i"
  kv usb_proto "$_usb_proto"
  kv ppschg_ing "$_pps_ing"
  kv vooc_active "$_vooc_ing"
  kv usb_fast_chg_type "$_usb_fast_chg"
  kv fast_charge "$_fast_chg"
  kv soh "$_soh"
  kv batt_cycle "$_cycle"
  kv batt_fcc_mah "$_fcc"
  kv batt_design_mah "$_design"
  kv batt_rm_mah "$_rm"
  kv batt_qmax_mah "$_qmax"
  kv batt_type "$_btype"
  kv batt_health "$_bhealth"
  kv pps_high_temp_now "$_pps_ht"
  _bg_xml="/data/user_de/0/com.oplus.battery/shared_prefs/power_settings_is_changed.xml"
  _bg_raw="$(cat "$_bg_xml" 2>/dev/null || true)"
  if [ -n "$_bg_raw" ]; then
    if printf '%s\n' "$_bg_raw" | grep -Fq 'name="io.github.qimaoww.oneppsbackground" value="true"'; then
      kv coloros_bg_allow 1
    else
      kv coloros_bg_allow 0
    fi
  fi
}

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
    cool_down cpa_current_type cpa_supported_type parallel_chg_mos_status smart_charging_screenoff
}

# ---- OPD2407 Adapter Wrapper ----

opd2407_ksu_active() {
  [ "${ONEPPS_FORCE_STANDALONE:-0}" != "1" ] && \
  [ -x /data/adb/modules/opd2407_pps/ctl.sh ] && \
  [ ! -f /data/adb/modules/opd2407_pps/disable ] && \
  [ ! -f /data/adb/modules/opd2407_pps/remove ]
}

opd2407_ctl_path() {
  if opd2407_ksu_active; then
    echo "/data/adb/modules/opd2407_pps/ctl.sh"
  else
    echo "$ONEPPS_DIR/devices/opd2407/ctl.sh"
  fi
}

handle_opd2407() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  if [ "$_act" != "boot_run" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ] && ! opd2407_ksu_active; then
    echo "未检测到 OPD2407-PPS 模块，请先启用或切至「独立 Root」" >&2
    exit 14
  fi
  _ctl="$(opd2407_ctl_path)"
  case "$_act" in
    status)
      kv adapter opd2407
      kv device_name "一加平板 · OPD2407"
      kv cap_pps 1
      kv cap_power_mode slider
      kv cap_power_min 18
      kv cap_power_max 55
      kv cap_power_presets "33,45,55"
      kv cap_boost_max 1
      kv cap_pps_first 0
      kv cap_dual_cell 0
      kv cap_dtbo 0
      kv ko_name "opd2407_pps_cpa.ko"
      kv dtbo_active 0
      _raw="$(/system/bin/sh "$_ctl" status 2>/dev/null)"
      printf '%s\n' "$_raw" | grep -v -E '^(adapter|device_name|cap_|ko_name|dtbo_active)='
      _boost_live=0
      _loaded="$(printf '%s\n' "$_raw" | sed -n 's/^loaded=//p' | head -n 1)"
      _bp="$(printf '%s\n' "$_raw" | sed -n 's/^boost_param=//p' | head -n 1)"
      _ba="$(printf '%s\n' "$_raw" | sed -n 's/^boost_active=//p' | head -n 1)"
      _bc="$(printf '%s\n' "$_raw" | sed -n 's/^boost=//p' | head -n 1)"
      if [ "$_loaded" = "1" ] && [ "$_bp" = "1" ] && { [ "$_ba" = "1" ] || [ "$_bc" = "1" ]; }; then
        _boost_live=1
      fi
      kv active_boost "$_boost_live"
      kv pps_first 0
      _kver="$(printf '%s\n' "$_raw" | sed -n 's/^kver=//p' | head -n 1)"
      kv matched_firmware "${_kver%%-*}"
      kv hardware_tested 1
      ufcs_snapshot_emit opd2407
      ;;
    apply)        /system/bin/sh "$_ctl" apply "$_arg1" ;;
    disable)      /system/bin/sh "$_ctl" disable ;;
    set_boost)    /system/bin/sh "$_ctl" set_boost "$_arg1" ;;
    set_autoboot) /system/bin/sh "$_ctl" set_autoboot "$_arg1" ;;
    clear_fuse)
      rm -f /data/adb/opd2407_pps/boot_tripped /data/adb/opd2407_pps/boot_pending 2>/dev/null || true
      sync
      echo "已清除开机熔断标记"
      ;;
    set_ufcs)     ufcs_apply_generic opd2407 "$_arg1" "${_arg2:-0}" ;;
    boot_run)
      /system/bin/sh "$_ctl" boot_run
      ufcs_read_cfg "$(ufcs_cfg_path opd2407)"
      if [ "$UFCS_CFG_DISABLE" = "1" ] && [ "$UFCS_CFG_BOOT" = "1" ]; then
        ufcs_apply_generic opd2407 1 1 >/dev/null 2>&1 || true
      fi
      ;;
    logs)         /system/bin/sh "$_ctl" logs ;;
    diag)
      emit_common_diag_sections opd2407_ctl
      /system/bin/sh "$_ctl" diag_ext 2>/dev/null || /system/bin/sh "$_ctl" diag 2>/dev/null || {
        echo ""
        echo "=== DIAG_KERNEL_DRIVER ==="
        grep -Ei '^(opd2407_pps_cpa|oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa)' /proc/modules 2>/dev/null || echo "none"
        echo ""
        echo "=== DIAG_DMESG ==="
        dmesg 2>/dev/null | tail -n 8000 | grep -E 'opd2407_pps_cpa|OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|CHG_WIRED|MMS_WIRED|BATT|GAUGE)\]|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 300
        echo ""
        echo "=== DIAG_RUNTIME_LOG ==="
        [ -r /data/adb/opd2407_pps/runtime.log ] && tail -n 120 /data/adb/opd2407_pps/runtime.log 2>/dev/null
      }
      ;;
    *)            echo "OPD2407 不支持的操作: $_act" >&2; exit 22 ;;
  esac
}

# ---- PJX110 Adapter Wrapper ----

handle_pjx110() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  _pctl="$ONEPPS_DIR/devices/pjx110/pjx110_ctl.sh"
  case "$_act" in
    status)
      emit_common_telemetry
      /system/bin/sh "$_pctl" status
      ;;
    apply)         /system/bin/sh "$_pctl" apply "$_arg1" ;;
    disable)       /system/bin/sh "$_pctl" disable ;;
    set_boost)     /system/bin/sh "$_pctl" set_boost "$_arg1" ;;
    set_pps_first) /system/bin/sh "$_pctl" set_pps_first "$_arg1" ;;
    set_autoboot)  /system/bin/sh "$_pctl" set_autoboot "$_arg1" ;;
    clear_fuse)    /system/bin/sh "$_pctl" clear_fuse ;;
    set_ufcs)      /system/bin/sh "$_pctl" set_ufcs "$_arg1" "${_arg2:-0}" ;;
    boot_run)      /system/bin/sh "$_pctl" boot_run ;;
    logs)          /system/bin/sh "$_pctl" logs ;;
    diag)
      emit_common_diag_sections pjx110_ctl
      /system/bin/sh "$_pctl" diag_ext
      ;;
    dtbo_status)   /system/bin/sh "$_pctl" dtbo_status ;;
    dtbo_mode)     /system/bin/sh "$_pctl" dtbo_mode "$_arg1" ;;
    dtbo_apply)    /system/bin/sh "$_pctl" dtbo_apply "$_arg1" ;;
    reboot)        /system/bin/sh "$_pctl" reboot ;;
    *)             echo "PJX110 不支持的操作: $_act" >&2; exit 22 ;;
  esac
}

# ---- Generic OPlus / OnePlus Fallback Adapter ----

handle_generic() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  if [ "$_act" != "boot_run" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ]; then
    echo "当前机型无 KSU 联动模块，请切至「独立 Root」或「自动选择」" >&2
    exit 14
  fi
  case "$_act" in
    status)
      emit_common_telemetry
      _model="$(getprop ro.product.model)"
      kv adapter generic
      kv device_name "${_model:-通用设备}（监测模式）"
      kv run_mode apk_standalone
      kv mod_active 0
      kv mod_version ""
      kv cap_pps 0
      kv cap_power_mode none
      kv cap_power_min 0
      kv cap_power_max 0
      kv cap_power_presets ""
      kv cap_boost_max 0
      kv cap_pps_first 0
      kv cap_dual_cell 0
      kv cap_dtbo 0
      kv ko_name ""
      kv ko_supported 0
      kv dtbo_active 0
      kv loaded 0
      kv active_w 0
      kv config_w 0
      kv boost 0
      kv active_boost 0
      kv pps_first 0
      kv led_filter_ok 0
      kv auto_start 0
      kv fuse_tripped 0
      kv incompat_reason "当前机型（${_model:-未知}）暂未内置动态 PPS 内核模块，已自动启用通用充电遥测与 UFCS 控制模式"
      ufcs_snapshot_emit generic
      ;;
    set_ufcs)
      ufcs_apply_generic generic "$_arg1" "${_arg2:-0}"
      ;;
    boot_run)
      ufcs_read_cfg "$GENERIC_UFCS_CFG"
      if [ "$UFCS_CFG_DISABLE" = "1" ] && [ "$UFCS_CFG_BOOT" = "1" ]; then
        i=0
        while [ "$i" -lt 60 ]; do
          [ "$(getprop sys.boot_completed)" = "1" ] && [ -w "$UFCS_ROOT/force_active" ] && break
          sleep 1
          i=$((i + 1))
        done
        ufcs_apply_generic generic 1 1 >/dev/null 2>&1 || true
      fi
      ;;
    logs)
      echo "=== OnePPS 通用监测日志 ==="
      echo "model=$(getprop ro.product.model) device=$(getprop ro.product.device) kernel=$(uname -r)"
      dmesg 2>/dev/null | grep -Ei 'OPLUS_CHG\[(CPA|PPS|UFCS)\]|ppschg|oplus_cpa' | tail -n 30
      ;;
    diag)
      emit_common_diag_sections generic_ctl
      echo ""
      echo "=== DIAG_KERNEL_DRIVER ==="
      grep -Ei '^(oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa|pjx110|opd2407)' /proc/modules 2>/dev/null || echo "none"
      kv apk_payload_stamp "$(read_node "$SHARED_ONEPPS_DIR/.apk_ver")"
      if [ -f "$GENERIC_UFCS_CFG" ]; then
        echo "--- generic_ufcs_conf ---"
        cat "$GENERIC_UFCS_CFG" 2>/dev/null | tr -d '\r'
      fi
      echo ""
      echo "=== DIAG_DMESG ==="
      dmesg 2>/dev/null | tail -n 8000 | grep -E 'OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|CHG_WIRED|MMS_WIRED|BATT|GAUGE)\]|oplus_third_pps|ppschg|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 260
      echo ""
      echo "=== DIAG_RUNTIME_LOG ==="
      echo "(generic monitoring mode: no dedicated runtime log)"
      ;;
    *)
      echo "当前机型暂不支持动态 PPS 写入操作（仅支持实时监测与 UFCS 控制）" >&2
      exit 3
      ;;
  esac
}

ADAPTER="$(detect_adapter)"
ACTION="${1:-status}"
ARG1="${2:-}"
ARG2="${3:-}"

case "$ADAPTER" in
  pjx110)  handle_pjx110 "$ACTION" "$ARG1" "$ARG2" ;;
  opd2407) handle_opd2407 "$ACTION" "$ARG1" "$ARG2" ;;
  *)       handle_generic "$ACTION" "$ARG1" "$ARG2" ;;
esac
