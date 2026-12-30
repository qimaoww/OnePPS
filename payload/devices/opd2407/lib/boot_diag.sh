#!/system/bin/sh
# OnePPS OPD2407: Standalone 4-layer boot fuse, unplug watcher, logs & diagnostic extension
[ -n "${_ONEPPS_OPD_BOOT_DIAG_LOADED:-}" ] && return 0
_ONEPPS_OPD_BOOT_DIAG_LOADED=1

cmd_boot_run() {
  if ksu_module_active; then
    exit 0
  fi
  if ! mkdir "$BOOT_LOCK" 2>/dev/null; then
    exit 0
  fi
  trap 'rmdir "$BOOT_LOCK" 2>/dev/null || true' EXIT

  if [ "$(getprop persist.sys.safemode)" = "1" ] || [ "$(getprop ro.sys.safemode)" = "1" ]; then
    log "BOOT SKIP: Android safe mode active"
    exit 0
  fi

  if [ -f "$TRIPPED_FILE" ]; then
    log "BOOT SKIP: anti-brick fuse already tripped"
    exit 0
  fi

  if [ -f "$PENDING_FILE" ]; then
    PREV="$(head -n 1 "$PENDING_FILE" 2>/dev/null | tr -d '\r')"
    printf '%s 上次开机加载未通过稳定期 (%s)\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$PREV" > "$TRIPPED_FILE"
    rm -f "$PENDING_FILE"
    load_cfg
    AUTO_START=0
    save_cfg
    sync_standalone_service_hook
    sync
    log "FUSE TRIPPED: previous boot did not clear pending sentinel ($PREV); AUTO_START=0"
    exit 0
  fi

  load_cfg
  if [ "$AUTO_START" != "1" ]; then
    exit 0
  fi

  i=0
  while [ "$i" -lt 90 ]; do
    boot_done="$(getprop sys.boot_completed)"
    chg_state="$(cat /sys/module/oplus_chg_v2/initstate 2>/dev/null)"
    if [ "$boot_done" = "1" ] && [ "$chg_state" = "live" ] && [ -d /sys/bus/platform/devices/soc:oplus,cpa ]; then
      break
    fi
    sleep 1
    i=$((i + 1))
  done

  if [ "$(getprop sys.boot_completed)" != "1" ]; then
    log "BOOT SKIP: sys.boot_completed timeout"
    exit 0
  fi

  sleep "$BOOT_SETTLE_SEC"

  load_cfg
  if [ "$AUTO_START" != "1" ] || [ -f "$TRIPPED_FILE" ]; then
    exit 0
  fi

  if is_loaded; then
    log "BOOT SKIP: ${MODULE_NAME} already loaded"
    exit 0
  fi

  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  verify_ko_hash "$KVER" "$KO_FILE"
  vrc=$?
  if [ "$vrc" -ne 0 ]; then
    log "BOOT SKIP: kernel '$KVER' mismatch or SHA-256 verify failed (rc=$vrc)"
    exit 0
  fi

  if fast_charge_active; then
    printf 'state=waiting_unplug\nw=%s\nboost=%s\n' "$PPS_MAX_W" "$BOOST" > "$BOOT_DEFERRED" 2>/dev/null || true
    log "BOOT DEFERRED: fast charge active, spawning boot_watch"
    ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    exit 0
  fi

  printf '%s kver=%s w=%s boost=%s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$KVER" "$PPS_MAX_W" "$BOOST" > "$PENDING_FILE"
  sync

  log "BOOT LOAD: insmod $KO_FILE pps_max_w=${PPS_MAX_W} boost=${BOOST}"
  if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" >> "$LOG" 2>&1; then
    record_ko_meta "$KO_FILE"
    rm -f "$BOOT_DEFERRED" 2>/dev/null || true
    log "BOOT OK: loaded, watching ${WATCH_WINDOW_SEC}s before clearing sentinel"
    sleep "$WATCH_WINDOW_SEC"
    rm -f "$PENDING_FILE"
    sync
    log "BOOT VERIFIED: sentinel cleared, system stable"
  else
    rc=$?
    rm -f "$PENDING_FILE"
    sync
    if fast_charge_active; then
      printf 'state=waiting_unplug\nw=%s\nboost=%s\n' "$PPS_MAX_W" "$BOOST" > "$BOOT_DEFERRED" 2>/dev/null || true
      log "BOOT DEFERRED (race): rc=${rc} while fast charging, spawning boot_watch"
      ONEPPS_FORCE_STANDALONE=1 /system/bin/sh "$0" boot_watch </dev/null >/dev/null 2>&1 &
    else
      log "BOOT ERR: insmod returned rc=${rc} (kernel untouched)"
    fi
  fi
  exit 0
}

cmd_boot_watch() {
  if ! mkdir "$BOOT_WATCH_LOCK" 2>/dev/null; then
    _old_pid="$(cat "$BOOT_WATCH_LOCK/pid" 2>/dev/null || true)"
    if [ -n "$_old_pid" ] && kill -0 "$_old_pid" 2>/dev/null; then
      exit 0
    fi
    rm -rf "$BOOT_WATCH_LOCK" 2>/dev/null || true
    mkdir "$BOOT_WATCH_LOCK" 2>/dev/null || exit 0
  fi
  printf '%s\n' "$$" > "$BOOT_WATCH_LOCK/pid" 2>/dev/null || true
  trap 'rm -rf "$BOOT_WATCH_LOCK" 2>/dev/null || true' EXIT INT TERM HUP

  _i=0
  while [ "$_i" -lt 28800 ]; do
    if [ "$(read_saved_channel_mode)" = "ksu" ] || ksu_module_active; then
      rm -f "$BOOT_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if [ -f "$TRIPPED_FILE" ] || is_loaded; then
      rm -f "$BOOT_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    load_cfg
    if [ "$AUTO_START" != "1" ]; then
      rm -f "$BOOT_DEFERRED" 2>/dev/null || true
      exit 0
    fi
    if ! fast_charge_active; then
      sleep 2
      if ! fast_charge_active && ! is_loaded; then
        KVER="$(uname -r)"
        KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
        if ! verify_ko_hash "$KVER" "$KO_FILE"; then
          rm -f "$BOOT_DEFERRED" 2>/dev/null || true
          exit 0
        fi
        printf '%s kver=%s w=%s boost=%s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$KVER" "$PPS_MAX_W" "$BOOST" > "$PENDING_FILE"
        sync
        if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" >> "$LOG" 2>&1; then
          record_ko_meta "$KO_FILE"
          rm -f "$BOOT_DEFERRED" 2>/dev/null || true
          sleep 5
          rm -f "$PENDING_FILE"
          sync
          log "BOOT WATCH OK: auto-loaded ${PPS_MAX_W}W after unplug"
          exit 0
        else
          rm -f "$PENDING_FILE"
          sync
          if ! fast_charge_active; then
            rm -f "$BOOT_DEFERRED" 2>/dev/null || true
            exit 0
          fi
        fi
      fi
    fi
    sleep 3
    _i=$((_i + 1))
  done
  rm -f "$BOOT_DEFERRED" 2>/dev/null || true
}

cmd_logs() {
  echo "=== 内核日志 ==="
  dmesg | grep -E "opd2407_pps_cpa:|OPLUS_CHG\[(CPA|PPS)\]" | tail -n 30
  if [ -f "$LOG" ]; then
    echo ""
    echo "=== 独立运行记录 ==="
    tail -n 20 "$LOG"
  fi
}

cmd_diag_ext() {
  echo ""
  echo "=== DIAG_KERNEL_DRIVER ==="
  echo "--- loaded_modules ---"
  grep -Ei '^(opd2407_pps_cpa|oplus_chg|oplus_pps|oplus_ufcs|oplus_vooc|oplus_cpa)' /proc/modules 2>/dev/null || echo "none"

  echo "--- opd2407_pps_cpa_params ---"
  if [ -d "/sys/module/${MODULE_NAME}/parameters" ]; then
    for _pf in "/sys/module/${MODULE_NAME}/parameters"/*; do
      [ -r "$_pf" ] || continue
      printf '%s=%s\n' "${_pf##*/}" "$(head -n 1 "$_pf" 2>/dev/null | tr -d '\r\n')"
    done
  else
    echo "module_not_loaded=1"
  fi

  echo "--- integrity_and_config ---"
  _kver="$(uname -r)"
  _ko="$MODDIR/ko/${_kver}/${MODULE_NAME}.ko"
  printf 'expected_ko_path=%s\n' "$_ko"
  if [ -f "$_ko" ] && command -v sha256sum >/dev/null 2>&1; then
    printf 'disk_ko_sha256=%s\n' "$(sha256sum "$_ko" 2>/dev/null | awk '{print tolower($1)}')"
  else
    printf 'disk_ko_sha256=missing\n'
  fi
  printf 'apk_payload_stamp=%s\n' "$(read_node "$SHARED_ONEPPS_DIR/.apk_ver")"
  printf 'channel_mode_file=%s\n' "$(read_saved_channel_mode)"
  printf 'ksu_mod_active=%s\n' "$(ksu_module_active && echo 1 || echo 0)"
  printf 'service_hook_exists=%s\n' "$([ -f "$SERVICE_HOOK" ] && echo 1 || echo 0)"
  for _cf in "$KSU_MOD_DIR/module.prop" "$STANDALONE_STATE_DIR/config.sh" "$STANDALONE_STATE_DIR/ufcs.conf" \
      "$STANDALONE_STATE_DIR/boot_tripped" "$STANDALONE_STATE_DIR/boot_pending" \
      "/dev/.onepps_standalone_opd2407_boot_deferred" \
      "$KSU_STATE_DIR/config.sh" "$KSU_STATE_DIR/ufcs.conf" "$KSU_STATE_DIR/boot_tripped" \
      "$KO_META_FILE"; do
    if [ -f "$_cf" ] && [ -r "$_cf" ]; then
      printf -- '--- %s ---\n' "$_cf"
      tail -n 30 "$_cf" 2>/dev/null | tr -d '\r'
    fi
  done

  echo ""
  echo "=== DIAG_DMESG ==="
  _dm="$(dmesg 2>/dev/null | tail -n 8000 | grep -E 'opd2407_pps_cpa|OPLUS_CHG\[(PPS|CPA|UFCS|VOOC|ADSP|CHG_WIRED|MMS_WIRED|BATT|GAUGE)\]|oplus_third_pps|cp not work|pdo set|pps config|HIDL_VOTER|LED_ON_VOTER|COOL_DOWN|UFCS_DISABLE' | grep -Fv 'oplus_chg_8350_reg_dump' | tail -n 300)"
  if [ -n "$_dm" ]; then
    printf '%s\n' "$_dm"
  else
    dmesg 2>/dev/null | tail -n 4000 | grep -E 'oplus_chg|pps|ufcs|vooc|typec|tcpc' | tail -n 60
  fi

  echo ""
  echo "=== DIAG_RUNTIME_LOG ==="
  if [ -f "$LOG" ] && [ -r "$LOG" ]; then
    tail -n 120 "$LOG" 2>/dev/null | tr -d '\r'
  else
    echo "runtime_log=missing"
  fi
}
