#!/system/bin/sh
# OnePPS OPD2407: Runtime mutations (apply / disable / set_boost / dry_run / set_autoboot)
[ -n "${_ONEPPS_OPD_RUNTIME_LOADED:-}" ] && return 0
_ONEPPS_OPD_RUNTIME_LOADED=1

cmd_apply() {
  TARGET_W="$1"
  load_cfg
  if [ -n "$TARGET_W" ]; then
    case "$TARGET_W" in
      ''|*[!0-9]*)
        echo "功率参数无效 ($TARGET_W)" >&2
        exit 2
        ;;
    esac
    if [ "$TARGET_W" -lt 18 ] || [ "$TARGET_W" -gt 55 ]; then
      echo "功率必须在 18~55W 之间" >&2
      exit 2
    fi
    PPS_MAX_W="$TARGET_W"
    save_cfg
  fi

  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  verify_ko_hash "$KVER" "$KO_FILE"
  vrc=$?
  if [ "$vrc" -eq 1 ]; then
    echo "当前内核 ($KVER) 无匹配 .ko" >&2
    exit 3
  elif [ "$vrc" -eq 2 ]; then
    echo ".ko 文件 SHA-256 校验失败，已中止加载" >&2
    exit 5
  fi

  set_cooldown_force 0

  if is_loaded; then
    if ! rmmod "$MODULE_NAME" 2>&1; then
      echo "卸载旧模块失败" >&2
      exit 4
    fi
  fi

  if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" 2>&1; then
    record_ko_meta "$KO_FILE"
    rm -f "$BOOT_DEFERRED" 2>/dev/null || true
    log "APPLY OK: pps_max_w=${PPS_MAX_W} boost=${BOOST}"
    if [ "$BOOST" = "1" ]; then
      echo "已生效 ${PPS_MAX_W}W（充电加速已开）"
    else
      echo "已生效 ${PPS_MAX_W}W"
    fi
    exit 0
  else
    rc=$?
    log "APPLY ERR: rc=${rc} pps_max_w=${PPS_MAX_W} boost=${BOOST}"
    echo "加载失败 (rc=${rc})，如正在快充中请先拔掉快充线再试" >&2
    exit "$rc"
  fi
}

cmd_disable() {
  opd_cross_channel_guard || exit 1
  set_cooldown_force 0
  if is_loaded; then
    if rmmod "$MODULE_NAME" 2>&1; then
      clear_ko_meta
      log "DISABLE OK: stock CPA restored"
      echo "已还原原厂协议表与温控"
      exit 0
    else
      echo "卸载失败" >&2
      exit 1
    fi
  else
    echo "当前已为原厂状态"
    exit 0
  fi
}

cmd_set_boost() {
  VAL="$1"
  case "$VAL" in
    0|1) ;;
    *)
      echo "无效开关值：$VAL" >&2
      exit 2
      ;;
  esac
  opd_cross_channel_guard || exit 1
  load_cfg
  BOOST="$VAL"
  save_cfg

  if ! is_loaded; then
    log "BOOST=${VAL} saved (module not loaded yet)"
    if [ "$VAL" = "1" ]; then
      echo "已开启充电加速（点击应用后生效）"
    else
      echo "已关闭充电加速"
    fi
    exit 0
  fi

  if [ -w "/sys/module/${MODULE_NAME}/parameters/boost" ]; then
    echo "$VAL" > "/sys/module/${MODULE_NAME}/parameters/boost" 2>/dev/null || true
  fi

  PPS_ING="$(read_node /sys/class/oplus_chg/battery/ppschg_ing)"
  FAST_CHG="$(read_node /sys/class/oplus_chg/battery/fast_charge)"
  if [ "${PPS_ING:-0}" = "0" ] && [ "${FAST_CHG:-0}" = "0" ]; then
    set_cooldown_force 0
    KVER="$(uname -r)"
    KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
    if verify_ko_hash "$KVER" "$KO_FILE" && rmmod "$MODULE_NAME" 2>/dev/null; then
      if insmod "$KO_FILE" dry_run=0 pps_max_w="$PPS_MAX_W" boost="$BOOST" 2>/dev/null; then
        record_ko_meta "$KO_FILE"
        log "BOOST=${VAL} applied cleanly via reload"
        if [ "$VAL" = "1" ]; then
          echo "已开启充电加速（COOL_DOWN=0 + 亮屏不降流）"
        else
          echo "已关闭充电加速（恢复原厂温控与亮屏策略）"
        fi
        exit 0
      fi
    fi
  fi

  set_cooldown_force "$VAL"
  log "BOOST=${VAL} applied live while charging"
  if [ "$VAL" = "1" ]; then
    echo "已开启充电加速（实时生效）"
  else
    echo "已关闭充电加速（实时恢复原厂）"
  fi
}

cmd_dry_run() {
  KVER="$(uname -r)"
  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  if ! verify_ko_hash "$KVER" "$KO_FILE"; then
    echo "当前内核 ($KVER) 无匹配 .ko 或校验失败" >&2
    exit 3
  fi
  if is_loaded; then
    dmesg | grep "${MODULE_NAME}:" | tail -n 16
    exit 0
  fi
  if insmod "$KO_FILE" dry_run=1 2>&1; then
    dmesg | grep "${MODULE_NAME}:" | tail -n 12
    rmmod "$MODULE_NAME" 2>/dev/null || true
    exit 0
  else
    rc=$?
    echo "dry_run 失败 (rc=${rc})" >&2
    exit "$rc"
  fi
}

cmd_set_autoboot() {
  VAL="$1"
  case "$VAL" in
    0|1) ;;
    *)
      echo "无效开关值：$VAL" >&2
      exit 2
      ;;
  esac
  load_cfg
  AUTO_START="$VAL"
  save_cfg
  if [ "$VAL" = "1" ]; then
    rm -f "$TRIPPED_FILE" "$PENDING_FILE" 2>/dev/null || true
    if ksu_module_active; then
      remove_unified_service_hook
      log "AUTOBOOT ON (ksu_linked + 4-layer fuse)"
      echo "已开启开机自启（KSU 模块联动 + 熔断保护）"
    else
      disable_ksu_opd_autostart_only
      if install_unified_service_hook; then
        log "AUTOBOOT ON (standalone service.d + 4-layer fuse)"
        echo "已开启开机自启（独立 Root + 熔断保护）"
      else
        log "AUTOBOOT ON (standalone receiver + 4-layer fuse)"
        echo "已开启开机自启（独立 Root 广播触发 + 熔断保护）"
      fi
    fi
  else
    if ! ksu_module_active; then
      sync_standalone_service_hook
    fi
    rm -f "$PENDING_FILE" "$BOOT_DEFERRED" 2>/dev/null || true
    log "AUTOBOOT OFF"
    echo "已关闭开机自启"
  fi
}
