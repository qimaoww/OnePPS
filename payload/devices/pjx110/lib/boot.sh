#!/system/bin/sh
# OnePPS PJX110: Standalone boot auto-apply & unplug watcher
[ -n "${_ONEPPS_PJX_BOOT_LOADED:-}" ] && return 0
_ONEPPS_PJX_BOOT_LOADED=1

cmd_boot_run() {
  if ksu_module_active; then
    exit 0
  fi
  if ! mkdir "$BOOT_LOCK" 2>/dev/null; then
    exit 0
  fi
  trap 'rmdir "$BOOT_LOCK" 2>/dev/null || true' EXIT

  if [ "$(getprop persist.sys.safemode)" = "1" ] || [ "$(getprop ro.sys.safemode)" = "1" ]; then
    log_msg "BOOT SKIP: Android safe mode"
    exit 0
  fi

  if [ -e "$ZF_PENDING" ]; then
    mkdir -p "$STATE_DIR" 2>/dev/null || true
    (umask 077; printf 'tripped=1\nreason=previous_boot_incomplete\n' > "$ZF_FUSE") || true
    rm -f "$ZF_PENDING"
    zf_config_read
    zf_config_write "$ZF_CFG_PROFILE" 0 "$ZF_CFG_PPS_FIRST" "$ZF_CFG_BOOST" || true
    sync_standalone_service_hook
    sync
    log_msg "FUSE TRIPPED: previous boot did not clear pending sentinel"
    exit 0
  fi

  i=0
  while [ "$i" -lt 90 ]; do
    if [ "$(getprop sys.boot_completed)" = "1" ] && [ -r "$UFCS_ROOT/status" ]; then
      break
    fi
    sleep 1
    i=$((i + 1))
  done
  [ "$(getprop sys.boot_completed)" = "1" ] || exit 0
  sleep 2

  if [ -f "$UFCS_CONFIG" ] && [ ! -L "$UFCS_CONFIG" ]; then
    _ud="$(sed -n 's/^disable=//p' "$UFCS_CONFIG" 2>/dev/null | head -n 1 | tr -d '\r')"
    _ub="$(sed -n 's/^boot_apply=//p' "$UFCS_CONFIG" 2>/dev/null | head -n 1 | tr -d '\r')"
    if [ "$_ud:$_ub" = "1:1" ]; then
      cmd_set_ufcs 1 1 >/dev/null 2>&1 || true
    fi
  fi

  [ ! -e "$ZF_FUSE" ] || exit 0
  zf_config_read
  [ "$ZF_CFG_BOOT_APPLY" = "1" ] || exit 0
  case "$ZF_CFG_PROFILE" in 33|55) ;; *) exit 0 ;; esac

  zf_check_env
  [ "$ZF_COMPAT" = "1" ] && [ "$ZF_DTBO_ACTIVE" = "0" ] && [ "$ZF_LOADED" = "0" ] || exit 0

  if zf_fast_charge_active; then
    (umask 022; printf 'state=waiting_unplug\nprofile=%s\nboost=%s\nsource=apk\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_DEFERRED") 2>/dev/null || true
    log_msg "BOOT DEFERRED: fast charge active, spawning boot_watch"
    ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    exit 0
  fi

  mkdir -p "$STATE_DIR" 2>/dev/null || exit 0
  (umask 077; printf 'profile=%s\nboost=%s\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_PENDING") || exit 0
  sync
  log_msg "BOOT INSMOD: profile=${ZF_CFG_PROFILE} pps_first=${ZF_CFG_PPS_FIRST} boost=${ZF_CFG_BOOST}"
  if insmod "$ZF_KO" \
      "activate=1" "profile=$ZF_CFG_PROFILE" "pps_first=$ZF_CFG_PPS_FIRST" "boost=$ZF_CFG_BOOST" "ko_source=2" \
      "cpa_curr_off=$ZF_P_CPA_CURR" "cpa_dis_off=$ZF_P_CPA_DIS" \
      "cpa_def_off=$ZF_P_CPA_DEF" "cpa_rdy_off=$ZF_P_CPA_RDY" \
      "cpa_sup_off=$ZF_P_CPA_SUP" "cpa_xdef_off=$ZF_P_CPA_XDEF" \
      "cpa_prio_off=$ZF_P_CPA_PRIO" "cpa_stride=$ZF_P_CPA_STRIDE" \
      "cpa_lock_off=$ZF_P_CPA_LOCK" "vc_lock_off=$ZF_P_VC_LOCK" \
      "pps_ostrat_off=$ZF_P_PPS_OSTRAT" "pps_fo_off=$ZF_P_PPS_FO" >> "$LOG_FILE" 2>&1; then
    sleep 3
    rm -f "$ZF_PENDING" "$ZF_DEFERRED"; sync
    log_msg "BOOT VERIFIED: sentinel cleared"
  else
    rm -f "$ZF_PENDING"; sync
    if zf_fast_charge_active || dmesg 2>/dev/null | tail -n 30 | grep -q 'fast charge active'; then
      (umask 022; printf 'state=waiting_unplug\nprofile=%s\nboost=%s\nsource=apk\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_DEFERRED") 2>/dev/null || true
      log_msg "BOOT DEFERRED (race): fast charge active during insmod, spawning boot_watch"
      ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    else
      log_msg "BOOT INSMOD FAILED"
    fi
  fi
}

cmd_boot_watch() {
  if ! mkdir "$ZF_WATCH_LOCK" 2>/dev/null; then
    _old_pid="$(cat "$ZF_WATCH_LOCK/pid" 2>/dev/null || true)"
    if [ -n "$_old_pid" ] && kill -0 "$_old_pid" 2>/dev/null; then
      exit 0
    fi
    rm -rf "$ZF_WATCH_LOCK" 2>/dev/null || true
    mkdir "$ZF_WATCH_LOCK" 2>/dev/null || exit 0
  fi
  printf '%s\n' "$$" > "$ZF_WATCH_LOCK/pid" 2>/dev/null || true
  trap 'rm -rf "$ZF_WATCH_LOCK" 2>/dev/null || true' EXIT INT TERM HUP

  _i=0
  while [ "$_i" -lt 28800 ]; do
    if [ "$(read_saved_channel_mode)" = "ksu" ] || ksu_module_active; then
      rm -f "$ZF_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if [ -e "$ZF_FUSE" ] || zf_module_loaded || zf_dtbo_has_pps; then
      rm -f "$ZF_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    zf_config_read
    if [ "$ZF_CFG_BOOT_APPLY" != "1" ] || [ "$ZF_CFG_PROFILE" = "0" ]; then
      rm -f "$ZF_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if ! zf_fast_charge_active; then
      sleep 2
      if ! zf_fast_charge_active && ! zf_module_loaded; then
        zf_check_env
        if [ "$ZF_COMPAT" != "1" ] || [ "$ZF_DTBO_ACTIVE" = "1" ]; then
          rm -f "$ZF_DEFERRED" 2>/dev/null || true
          exit 0
        fi
        mkdir -p "$STATE_DIR" 2>/dev/null || exit 0
        (umask 077; printf 'profile=%s\nboost=%s\n' "$ZF_CFG_PROFILE" "$ZF_CFG_BOOST" > "$ZF_PENDING") || exit 0
        sync
        if insmod "$ZF_KO" \
            "activate=1" "profile=$ZF_CFG_PROFILE" "pps_first=$ZF_CFG_PPS_FIRST" "boost=$ZF_CFG_BOOST" "ko_source=2" \
            "cpa_curr_off=$ZF_P_CPA_CURR" "cpa_dis_off=$ZF_P_CPA_DIS" \
            "cpa_def_off=$ZF_P_CPA_DEF" "cpa_rdy_off=$ZF_P_CPA_RDY" \
            "cpa_sup_off=$ZF_P_CPA_SUP" "cpa_xdef_off=$ZF_P_CPA_XDEF" \
            "cpa_prio_off=$ZF_P_CPA_PRIO" "cpa_stride=$ZF_P_CPA_STRIDE" \
            "cpa_lock_off=$ZF_P_CPA_LOCK" "vc_lock_off=$ZF_P_VC_LOCK" \
            "pps_ostrat_off=$ZF_P_PPS_OSTRAT" "pps_fo_off=$ZF_P_PPS_FO" >> "$LOG_FILE" 2>&1; then
          sleep 3
          rm -f "$ZF_PENDING" "$ZF_DEFERRED"; sync
          log_msg "BOOT WATCH OK: auto-applied profile=${ZF_CFG_PROFILE} boost=${ZF_CFG_BOOST} after unplug"
          exit 0
        else
          rm -f "$ZF_PENDING"; sync
          if ! zf_fast_charge_active; then
            rm -f "$ZF_DEFERRED" 2>/dev/null || true
            log_msg "BOOT WATCH FAILED: non-charging insmod error"
            exit 0
          fi
        fi
      fi
    fi
    sleep 3
    _i=$((_i + 1))
  done
  rm -f "$ZF_DEFERRED" 2>/dev/null || true
}
