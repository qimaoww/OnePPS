#!/system/bin/sh
# OnePPS — Universal multi-device PPS & Charging Control Backend Facade
# Auto-detects device adapter: pjx110 | opd2407 | generic
# Preserves zero-fork in-process status path for PJX110 and standalone OPD2407.

ONEPPS_DIR="${0%/*}"
# shellcheck disable=SC1091
. "$ONEPPS_DIR/lib/common.sh"

opd2407_ksu_active() {
  [ "${ONEPPS_FORCE_STANDALONE:-0}" != "1" ] && opd2407_ksu_installed_active
}

opd2407_ctl_path() {
  if opd2407_ksu_active; then
    echo "$OPD_KSU_MOD_DIR/ctl.sh"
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
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      printf 'adapter=opd2407\ndevice_name=一加平板 · OPD2407\ncap_pps=1\ncap_power_mode=slider\ncap_power_min=18\ncap_power_max=55\ncap_power_presets=33,45,55\ncap_boost_max=1\ncap_pps_first=0\ncap_dual_cell=0\ncap_dtbo=0\nko_name=opd2407_pps_cpa.ko\ndtbo_active=0\n'
      if ! opd2407_ksu_active; then
        ONEPPS_INPROC_MODDIR="$ONEPPS_DIR/devices/opd2407"
        ONEPPS_OPD_STATUS_INPROC=1
        set -- status
        # shellcheck disable=SC1090
        . "$ONEPPS_DIR/devices/opd2407/ctl.sh"
        _boost_live=0
        if [ "${OPD_ST_LOADED:-0}" = "1" ] && [ "${OPD_ST_BOOST_PARAM:-0}" = "1" ] && { [ "${OPD_ST_BOOST_ACTIVE:-0}" = "1" ] || [ "${OPD_ST_BOOST:-0}" = "1" ]; }; then
          _boost_live=1
        fi
        printf 'active_boost=%s\npps_first=0\nmatched_firmware=%s\nhardware_tested=1\n' "$_boost_live" "${OPD_ST_KVER%%-*}"
      else
        _loaded=""; _bp=""; _ba=""; _bc=""; _kver=""
        _raw="$(/system/bin/sh "$_ctl" status 2>/dev/null)"
        _rem="${_raw}
"
        while [ -n "$_rem" ]; do
          _ln="${_rem%%
*}"
          _rem="${_rem#*
}"
          _ln="${_ln%"$CR"}"
          [ -n "$_ln" ] || continue
          case "$_ln" in
            adapter=*|device_name=*|cap_*=*|ko_name=*|dtbo_active=*) continue ;;
            loaded=*)       _loaded="${_ln#loaded=}" ;;
            boost_param=*)  _bp="${_ln#boost_param=}" ;;
            boost_active=*) _ba="${_ln#boost_active=}" ;;
            boost=*)        _bc="${_ln#boost=}" ;;
            kver=*)         _kver="${_ln#kver=}" ;;
          esac
          printf '%s\n' "$_ln"
        done
        _boost_live=0
        if [ "$_loaded" = "1" ] && [ "$_bp" = "1" ] && { [ "$_ba" = "1" ] || [ "$_bc" = "1" ]; }; then
          _boost_live=1
        fi
        printf 'active_boost=%s\npps_first=0\nmatched_firmware=%s\nhardware_tested=1\n' "$_boost_live" "${_kver%%-*}"
      fi
      ufcs_snapshot_emit opd2407
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/batt_unlock.sh"
      batt_unlock_emit_status
      ;;
    apply)        /system/bin/sh "$_ctl" apply "$_arg1" ;;
    disable)      /system/bin/sh "$_ctl" disable ;;
    set_boost)    /system/bin/sh "$_ctl" set_boost "$_arg1" ;;
    set_autoboot) /system/bin/sh "$_ctl" set_autoboot "$_arg1" ;;
    clear_fuse)
      if opd2407_ksu_active; then
        rm -f "$OPD_KSU_STATE_DIR/boot_tripped" "$OPD_KSU_STATE_DIR/boot_pending" 2>/dev/null || true
      else
        rm -f "$STANDALONE_STATE_ROOT/opd2407/boot_tripped" "$STANDALONE_STATE_ROOT/opd2407/boot_pending" \
          "/dev/.onepps_standalone_opd2407_boot_deferred" 2>/dev/null || true
      fi
      sync
      echo "已清除开机熔断标记"
      ;;
    set_ufcs)
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/channel.sh"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      ufcs_apply_generic opd2407 "$_arg1" "${_arg2:-0}"
      ;;
    boot_run)
      if opd2407_ksu_active; then
        exit 0
      fi
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/channel.sh"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      /system/bin/sh "$ONEPPS_DIR/devices/opd2407/ctl.sh" boot_run
      ufcs_read_cfg "$STANDALONE_STATE_ROOT/opd2407/ufcs.conf"
      if [ "$UFCS_CFG_DISABLE" = "1" ] && [ "$UFCS_CFG_BOOT" = "1" ]; then
        ufcs_apply_generic opd2407 1 1 >/dev/null 2>&1 || true
      fi
      ;;
    logs)         /system/bin/sh "$_ctl" logs ;;
    diag)
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/diag.sh"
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
        [ -r "$STANDALONE_STATE_ROOT/opd2407/runtime.log" ] && tail -n 120 "$STANDALONE_STATE_ROOT/opd2407/runtime.log" 2>/dev/null
        [ -r "$OPD_KSU_STATE_DIR/runtime.log" ] && tail -n 120 "$OPD_KSU_STATE_DIR/runtime.log" 2>/dev/null
      }
      ;;
    *)            echo "OPD2407 不支持的操作: $_act" >&2; exit 22 ;;
  esac
}

handle_pjx110() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  _pctl="$ONEPPS_DIR/devices/pjx110/pjx110_ctl.sh"
  case "$_act" in
    status)
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/telemetry.sh"
      emit_common_telemetry
      ONEPPS_INPROC_DEV_DIR="$ONEPPS_DIR/devices/pjx110"
      set -- status
      # shellcheck disable=SC1090
      . "$_pctl"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/batt_unlock.sh"
      batt_unlock_emit_status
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
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/diag.sh"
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

handle_generic() {
  _act="$1"; _arg1="${2:-}"; _arg2="${3:-}"
  if [ "$_act" != "boot_run" ] && [ "${ONEPPS_FORCE_KSU:-0}" = "1" ]; then
    echo "当前机型无 KSU 联动模块，请切至「独立 Root」或「自动选择」" >&2
    exit 14
  fi
  case "$_act" in
    status)
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/telemetry.sh"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      emit_common_telemetry
      _model="$C_MODEL"
      [ -n "$_model" ] || _model="$(getprop ro.product.model)"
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
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/batt_unlock.sh"
      batt_unlock_emit_status
      ;;
    set_ufcs)
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/channel.sh"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      ufcs_apply_generic generic "$_arg1" "${_arg2:-0}"
      ;;
    boot_run)
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/channel.sh"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      migrate_generic_ufcs_once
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
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/diag.sh"
      # shellcheck disable=SC1091
      . "$ONEPPS_DIR/lib/ufcs.sh"
      emit_common_diag_sections generic_ctl
      echo ""
      echo "=== DIAG_KERNEL_DRIVER ==="
      grep -Ei '^(oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa|pjx110|opd2407)' /proc/modules 2>/dev/null || echo "none"
      kv apk_payload_stamp "$(read_node "$SHARED_ONEPPS_DIR/.apk_ver")"
      migrate_generic_ufcs_once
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

ACTION="${1:-status}"
ARG1="${2:-}"
ARG2="${3:-}"

if [ "$ACTION" = "sync_channel" ]; then
  # shellcheck disable=SC1091
  . "$ONEPPS_DIR/lib/channel.sh"
  cmd_sync_channel "$ARG1"
  exit $?
fi

case "$ACTION" in
  batt_unlock_status|batt_unlock_preset|batt_unlock_param|batt_unlock_batch|batt_unlock_boot)
    # shellcheck disable=SC1091
    . "$ONEPPS_DIR/lib/batt_unlock.sh"
    case "$ACTION" in
      batt_unlock_status) batt_unlock_emit_status ;;
      batt_unlock_preset) cmd_batt_unlock_preset "$ARG1" ;;
      batt_unlock_param)  cmd_batt_unlock_param "$ARG1" "$ARG2" ;;
      batt_unlock_batch)  cmd_batt_unlock_batch "$ARG1" ;;
      batt_unlock_boot)   cmd_batt_unlock_boot ;;
    esac
    exit $?
    ;;
esac

if [ "$ACTION" = "boot_run" ]; then
  if [ -z "${ONEPPS_FORCE_STANDALONE:-}" ] && [ -z "${ONEPPS_FORCE_KSU:-}" ]; then
    _saved_chan="$(read_saved_channel_mode)"
    case "$_saved_chan" in
      ksu)  exit 0 ;;
      root) export ONEPPS_FORCE_STANDALONE=1 ;;
    esac
  fi
  ADAPTER="$(detect_adapter_ro)"
else
  load_static_cache
  ADAPTER="$C_ADAPTER"
fi
case "$ADAPTER" in
  pjx110)  handle_pjx110 "$ACTION" "$ARG1" "$ARG2" ;;
  opd2407) handle_opd2407 "$ACTION" "$ARG1" "$ARG2" ;;
  *)       handle_generic "$ACTION" "$ARG1" "$ARG2" ;;
esac
