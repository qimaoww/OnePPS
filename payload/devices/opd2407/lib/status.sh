#!/system/bin/sh
# OnePPS OPD2407: Zero-fork status reporting hot path
[ -n "${_ONEPPS_OPD_STATUS_LOADED:-}" ] && return 0
_ONEPPS_OPD_STATUS_LOADED=1

cmd_status() {
  load_cfg

  MODEL=""; DEVICE=""; BUILD_VER=""; KVER=""
  if [ -r "$OPD_STATIC_CACHE" ] && [ ! -L "$OPD_STATIC_CACHE" ]; then
    _sc_v=""
    while IFS='=' read -r _sk _sv; do
      _sv="${_sv%"$CR"}"
      case "$_sk" in
        C_VER)   _sc_v="$_sv" ;;
        C_MODEL) MODEL="$_sv" ;;
        C_DEV)   DEVICE="$_sv" ;;
        C_BUILD) BUILD_VER="$_sv" ;;
        C_KVER)  KVER="$_sv" ;;
      esac
    done < "$OPD_STATIC_CACHE"
    [ "$_sc_v" = "2" ] || { MODEL=""; DEVICE=""; BUILD_VER=""; KVER=""; }
  fi
  [ -n "$KVER" ] || KVER="$(uname -r 2>/dev/null)"
  [ -n "$MODEL" ] || MODEL="$(getprop ro.product.model 2>/dev/null)"
  [ -n "$DEVICE" ] || DEVICE="$(getprop ro.product.device 2>/dev/null)"
  [ -n "$BUILD_VER" ] || BUILD_VER="$(getprop ro.build.display.id 2>/dev/null)"

  KO_FILE="$MODDIR/ko/${KVER}/${MODULE_NAME}.ko"
  KO_OK=0
  _disk_sha=""
  read_var _apk_stamp "$SHARED_ONEPPS_DIR/.apk_ver"
  _ko_key="1|${KVER}|${_apk_stamp}|${MODDIR}"
  _ko_hit=0
  if [ -r "$OPD_KO_CACHE" ] && [ ! -L "$OPD_KO_CACHE" ]; then
    _kc_key=""; _kc_ok=""; _kc_sha=""
    while IFS='=' read -r _kk _kv; do
      _kv="${_kv%"$CR"}"
      case "$_kk" in
        KEY) _kc_key="$_kv" ;;
        OK)  _kc_ok="$_kv" ;;
        SHA) _kc_sha="$_kv" ;;
      esac
    done < "$OPD_KO_CACHE"
    if [ "$_kc_key" = "$_ko_key" ] && [ "$_kc_ok" = "1" ] && [ -f "$KO_FILE" ]; then
      KO_OK=1
      _disk_sha="$_kc_sha"
      _ko_hit=1
    fi
  fi
  if [ "$_ko_hit" != "1" ]; then
    if verify_ko_hash "$KVER" "$KO_FILE"; then
      KO_OK=1
      if [ -f "$KO_FILE" ] && command -v sha256sum >/dev/null 2>&1; then
        _disk_sha="$(sha256sum "$KO_FILE" 2>/dev/null | awk '{print tolower($1)}')"
      fi
      _ktmp="${OPD_KO_CACHE}.tmp.$$"
      if (umask 022; printf 'KEY=%s\nOK=1\nSHA=%s\n' "$_ko_key" "$_disk_sha" > "$_ktmp" 2>/dev/null); then
        mv -f "$_ktmp" "$OPD_KO_CACHE" 2>/dev/null || rm -f "$_ktmp" 2>/dev/null || true
      fi
    fi
  fi

  LOADED=0
  ACTIVE_W=""
  BOOST_PARAM=0
  BOOST_ACTIVE=0
  LED_FILTER_OK=0
  if is_loaded; then
    LOADED=1
    read_var ACTIVE_W "/sys/module/${MODULE_NAME}/parameters/pps_max_w"
    read_var BOOST_PARAM "/sys/module/${MODULE_NAME}/parameters/boost"
    read_var BOOST_ACTIVE "/sys/module/${MODULE_NAME}/parameters/boost_active"
    read_var LED_FILTER_OK "/sys/module/${MODULE_NAME}/parameters/led_filter_ok"
  fi

  FUSE_TRIPPED=0
  FUSE_REASON=""
  if [ -f "$TRIPPED_FILE" ]; then
    FUSE_TRIPPED=1
    read_var FUSE_REASON "$TRIPPED_FILE"
  fi

  RUN_MODE="apk_standalone"
  MOD_ACTIVE=0
  MOD_VERSION=""
  if ksu_module_active; then
    RUN_MODE="ksu_linked"
    MOD_ACTIVE=1
    if [ -r "$KSU_MOD_DIR/module.prop" ]; then
      while IFS='=' read -r _mk _mv; do
        if [ "$_mk" = "version" ]; then
          MOD_VERSION="${_mv%"$CR"}"
          break
        fi
      done < "$KSU_MOD_DIR/module.prop"
    fi
  fi

  COOLDOWN_VAL=""
  COOLDOWN_VOTER=""
  if [ -r /proc/oplus-votable/COOL_DOWN/status ]; then
    while IFS= read -r _cd_ln; do
      _cd_ln="${_cd_ln%"$CR"}"
      case "$_cd_ln" in
        *effective=*)
          _tmp_v="${_cd_ln#*effective=}"
          COOLDOWN_VOTER="${_tmp_v%% *}"
          case "$_cd_ln" in
            *v=*)
              _tmp_n="${_cd_ln##*v=}"
              COOLDOWN_VAL="${_tmp_n%% *}"
              ;;
          esac
          break
          ;;
      esac
    done < /proc/oplus-votable/COOL_DOWN/status
  fi

  read_var SOC /sys/class/power_supply/battery/capacity
  read_var CHG_STATUS /sys/class/power_supply/battery/status
  read_var TEMP_X10 /sys/class/power_supply/battery/temp
  read_var BATT_V /sys/class/power_supply/battery/voltage_now
  read_var BATT_I /sys/class/power_supply/battery/current_now
  BATT_I_UNIT="uA"
  if [ -d /sys/class/oplus_chg/battery ]; then
    BATT_I_UNIT="mA"
  else
    read_var _bm /sys/class/power_supply/battery/model_name
    [ "$_bm" = "oplus battery" ] && BATT_I_UNIT="mA"
  fi
  read_var USB_ON /sys/class/power_supply/usb/online
  read_var AC_ON /sys/class/power_supply/ac/online
  if [ "$USB_ON" = "1" ] || [ "$AC_ON" = "1" ]; then
    USB_ON=1
  elif [ "$USB_ON" = "0" ] || [ "$AC_ON" = "0" ]; then
    USB_ON=0
  fi
  read_var WLS_ON /sys/class/power_supply/wireless/online
  if [ "$USB_ON" = "0" ]; then
    USB_V=""
    USB_I=""
  else
    read_var USB_V /sys/class/power_supply/usb/voltage_now
    read_var USB_I /sys/class/power_supply/usb/current_now
  fi
  read_var USB_TYPE_RAW /sys/class/power_supply/usb/usb_type
  extract_bracket_var USB_PROTO "$USB_TYPE_RAW"
  [ -z "$USB_PROTO" ] && read_var USB_PROTO /sys/class/power_supply/usb/real_type
  [ -z "$USB_PROTO" ] && read_var USB_PROTO /sys/class/power_supply/usb/type
  read_var PPS_ING /sys/class/oplus_chg/battery/ppschg_ing
  read_var PPS_PWR /sys/class/oplus_chg/battery/ppschg_power
  read_var VOOC_ING /sys/class/oplus_chg/battery/voocchg_ing
  read_var USB_FAST_CHG /sys/class/oplus_chg/usb/fast_chg_type
  FAST_CHG="$USB_FAST_CHG"
  [ -z "$FAST_CHG" ] && read_var FAST_CHG /sys/class/oplus_chg/battery/fast_charge
  read_var SOH /sys/class/oplus_chg/battery/battery_soh

  KO_LOADED_SRC="none"
  KO_LOADED_REV="0"
  KO_IS_LATEST="1"
  KO_CHANNEL_MATCH="1"
  KO_NEED_REBOOT="0"
  KO_REBOOT_REASON=""
  if [ "$LOADED" = "1" ]; then
    KO_LOADED_SRC="legacy"
    _meta_sha=""
    if [ -r "$KO_META_FILE" ] && [ ! -L "$KO_META_FILE" ]; then
      while IFS='=' read -r _mk _mv; do
        _mv="${_mv%"$CR"}"
        case "$_mk" in
          source) case "$_mv" in ksu|apk) KO_LOADED_SRC="$_mv" ;; esac ;;
          ko_sha) _meta_sha="$_mv" ;;
        esac
      done < "$KO_META_FILE"
    fi
    if [ "$KO_LOADED_SRC" = "legacy" ]; then
      KO_IS_LATEST="0"
      KO_LOADED_REV="0"
      KO_CHANNEL_MATCH="0"
      KO_REBOOT_REASON="内存中驱动来源未知或较旧，点击「应用设置」即可热重载为最新驱动"
    else
      KO_LOADED_REV="1"
      if [ -n "$_disk_sha" ] && [ -n "$_meta_sha" ] && [ "$_disk_sha" != "$_meta_sha" ]; then
        KO_IS_LATEST="0"
        KO_LOADED_REV="0"
        KO_REBOOT_REASON="内存中驱动与当前最新文件不一致，点击「应用设置」即可热重载更新"
      fi
      _want_src="apk"
      [ "$RUN_MODE" = "ksu_linked" ] && _want_src="ksu"
      if [ "$KO_LOADED_SRC" != "$_want_src" ]; then
        KO_CHANNEL_MATCH="0"
        if [ -z "$KO_REBOOT_REASON" ]; then
          if [ "$_want_src" = "apk" ]; then
            KO_REBOOT_REASON="当前为独立 Root，但内存仍运行 KSU 模块驱动，点击「应用设置」即可热切换"
          else
            KO_REBOOT_REASON="当前为 KSU 联动，但内存仍运行 APK 内置驱动，点击「应用设置」即可热切换"
          fi
        fi
      fi
    fi
  fi

  BOOT_DEF="0"
  BOOT_DEF_REASON=""
  if [ "$LOADED" = "0" ] && [ "$FUSE_TRIPPED" = "0" ] && [ "$AUTO_START" = "1" ] && [ -f "$BOOT_DEFERRED" ]; then
    BOOT_DEF="1"
    BOOT_DEF_REASON="开机时正在快充，拔线后自动启用 ${PPS_MAX_W}W"
  fi

  _bg_allow=""
  _bg_xml="/data/user_de/0/com.oplus.battery/shared_prefs/power_settings_is_changed.xml"
  if [ -r "$_bg_xml" ]; then
    _bg_allow="0"
    while IFS= read -r _xln; do
      case "$_xln" in
        *'name="io.github.qimaoww.oneppsbackground" value="true"'*)
          _bg_allow="1"
          break
          ;;
      esac
    done < "$_bg_xml"
  fi

  OPD_ST_LOADED="$LOADED"
  OPD_ST_BOOST_PARAM="${BOOST_PARAM:-0}"
  OPD_ST_BOOST_ACTIVE="${BOOST_ACTIVE:-0}"
  OPD_ST_BOOST="$BOOST"
  OPD_ST_KVER="$KVER"

  printf 'model=%s\ndevice=%s\nbuild=%s\nkver=%s\nrun_mode=%s\nmod_active=%s\nmod_version=%s\ncooldown_voter=%s\ncooldown_val=%s\nko_supported=%s\nloaded=%s\nactive_w=%s\nconfig_w=%s\nauto_start=%s\nboost=%s\nboost_param=%s\nboost_active=%s\nled_filter_ok=%s\nfuse_tripped=%s\nfuse_reason=%s\nsoc=%s\nchg_status=%s\ntemp_x10=%s\nbatt_v=%s\nbatt_i=%s\nbatt_i_unit=%s\nusb_online=%s\nwireless_online=%s\nusb_v=%s\nusb_i=%s\nusb_proto=%s\nppschg_ing=%s\nppschg_power=%s\nvooc_active=%s\nusb_fast_chg_type=%s\nfast_charge=%s\nko_loaded_source=%s\nko_loaded_rev=%s\nko_expected_rev=1\nko_is_latest=%s\nko_channel_match=%s\nko_need_reboot=%s\nko_hot_reloadable=1\nko_reboot_reason=%s\nboot_deferred=%s\nboot_deferred_reason=%s\nsoh=%s\n' \
    "$MODEL" "$DEVICE" "$BUILD_VER" "$KVER" "$RUN_MODE" "$MOD_ACTIVE" "$MOD_VERSION" \
    "$COOLDOWN_VOTER" "$COOLDOWN_VAL" "$KO_OK" "$LOADED" "$ACTIVE_W" "$PPS_MAX_W" \
    "$AUTO_START" "$BOOST" "${BOOST_PARAM:-0}" "${BOOST_ACTIVE:-0}" "${LED_FILTER_OK:-0}" \
    "$FUSE_TRIPPED" "$FUSE_REASON" "$SOC" "$CHG_STATUS" "$TEMP_X10" "$BATT_V" "$BATT_I" \
    "$BATT_I_UNIT" "${USB_ON:-0}" "${WLS_ON:-0}" "$USB_V" "$USB_I" "$USB_PROTO" \
    "$PPS_ING" "$PPS_PWR" "$VOOC_ING" "$USB_FAST_CHG" "$FAST_CHG" \
    "$KO_LOADED_SRC" "$KO_LOADED_REV" "$KO_IS_LATEST" "$KO_CHANNEL_MATCH" "$KO_NEED_REBOOT" \
    "$KO_REBOOT_REASON" "$BOOT_DEF" "$BOOT_DEF_REASON" "$SOH"
  [ -n "$_bg_allow" ] && printf 'coloros_bg_allow=%s\n' "$_bg_allow"
}
