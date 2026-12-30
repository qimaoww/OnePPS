#!/system/bin/sh
# OnePPS payload: Zero-fork universal OPlus / Android charging telemetry
[ -n "${_ONEPPS_LIB_TELEMETRY_LOADED:-}" ] && return 0
_ONEPPS_LIB_TELEMETRY_LOADED=1

parse_battery_log_fast() {
  _shell_t=""
  _qmax=""
  [ -r "$1" ] && [ -r "$2" ] || return 0
  read_var _bl_h "$1"
  read_var _bl_c "$2"
  [ -n "$_bl_h" ] && [ -n "$_bl_c" ] || return 0
  _hrem="$_bl_h,"
  _crem="$_bl_c,"
  while [ -n "$_hrem" ] && [ -n "$_crem" ]; do
    _hf="${_hrem%%,*}"
    _hrem="${_hrem#*,}"
    _cf="${_crem%%,*}"
    _crem="${_crem#*,}"
    case "$_hf" in
      shell_temp) _shell_t="$_cf" ;;
      batt_qmax)  _qmax="$_cf" ;;
    esac
    [ -n "$_shell_t" ] && [ -n "$_qmax" ] && break
  done
  case "$_shell_t" in ''|*[!0-9-]*) _shell_t="" ;; esac
  case "$_qmax" in ''|*[!0-9]*) _qmax="" ;; esac
}

emit_common_telemetry() {
  load_static_cache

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
  if [ -d "$_oplus" ]; then
    _oplus_drv=1
    _bat_i_unit="mA"
  else
    read_var _bm "$_bat/model_name"
    if [ "$_bm" = "oplus battery" ]; then
      _oplus_drv=1
      _bat_i_unit="mA"
    fi
  fi

  _model="$C_MODEL"
  _dev="$C_DEV"
  _build="$C_BUILD"
  _ota="$C_OTA"
  _kver="$C_KVER"

  _cd_val=""
  _cd_voter=""
  if [ -r /proc/oplus-votable/COOL_DOWN/status ]; then
    while IFS= read -r _cd_ln; do
      _cd_ln="${_cd_ln%"$CR"}"
      case "$_cd_ln" in
        *effective=*)
          _tmp_v="${_cd_ln#*effective=}"
          _cd_voter="${_tmp_v%% *}"
          case "$_cd_ln" in
            *v=*)
              _tmp_n="${_cd_ln##*v=}"
              _cd_val="${_tmp_n%% *}"
              ;;
          esac
          break
          ;;
      esac
    done < /proc/oplus-votable/COOL_DOWN/status
  fi

  read_var _soc "$_bat/capacity"
  read_var _chg_st "$_bat/status"
  read_var _temp "$_bat/temp"
  read_var _batt_v "$_bat/voltage_now"
  read_var _batt_i "$_bat/current_now"

  _cell1=""
  _cell2=""
  [ -r "$_bat/voltage_cell1" ] && read_var _cell1 "$_bat/voltage_cell1"
  [ -r "$_bat/voltage_cell2" ] && read_var _cell2 "$_bat/voltage_cell2"
  [ -z "$_cell1" ] && [ -r "$_oplus/voltage_cell1" ] && read_var _cell1 "$_oplus/voltage_cell1"
  [ -z "$_cell2" ] && [ -r "$_oplus/voltage_cell2" ] && read_var _cell2 "$_oplus/voltage_cell2"
  if [ -z "$_cell1" ] && [ "$_oplus_drv" = "1" ] && [ -r "$_bat/voltage_min" ]; then
    _cell1="$_batt_v"
    read_var _cell2 "$_bat/voltage_min"
  fi

  read_var _usb_on "$_usb/online"
  read_var _ac_on "$_ac/online"
  if [ "$_usb_on" = "1" ] || [ "$_ac_on" = "1" ]; then
    _usb_on=1
  elif [ "$_usb_on" = "0" ] || [ "$_ac_on" = "0" ]; then
    _usb_on=0
  fi
  if [ "$_usb_on" = "0" ]; then
    _usb_v=""
    _usb_i=""
  else
    read_var _usb_v "$_usb/voltage_now"
    [ -z "$_usb_v" ] && read_var _usb_v "$_main/voltage_now"
    read_var _usb_i "$_usb/current_now"
    [ -z "$_usb_i" ] && read_var _usb_i "$_main/current_now"
  fi
  read_var _usb_type_raw "$_usb/usb_type"
  extract_bracket_var _usb_proto "$_usb_type_raw"
  [ -z "$_usb_proto" ] && read_var _usb_proto "$_usb/real_type"
  [ -z "$_usb_proto" ] && read_var _usb_proto "$_usb/type"
  read_var _wls_on "$_ps/wireless/online"
  read_var _pps_ing "$_oplus/ppschg_ing"
  read_var _vooc_ing "$_oplus/voocchg_ing"
  read_var _usb_fast_chg /sys/class/oplus_chg/usb/fast_chg_type
  _fast_chg="$_usb_fast_chg"
  [ -z "$_fast_chg" ] && read_var _fast_chg "$_oplus/fast_charge"
  read_var _soh "$_oplus/battery_soh"
  read_var _cycle "$_oplus/battery_cc"
  [ -z "$_cycle" ] && read_var _cycle "$_bat/cycle_count"
  read_var _fcc "$_oplus/battery_fcc"
  if [ -z "$_fcc" ]; then
    read_var _cf "$_bat/charge_full"
    case "$_cf" in ''|*[!0-9]*) ;; *) [ "$_cf" -gt 50000 ] && _fcc="$((_cf / 1000))" || _fcc="$_cf" ;; esac
  fi
  _design="$C_DESIGN"
  read_var _rm "$_oplus/battery_rm"
  if [ -z "$_rm" ]; then
    read_var _ccnt "$_bat/charge_counter"
    case "$_ccnt" in ''|*[!0-9]*) ;; *) [ "$_ccnt" -gt 50000 ] && _rm="$((_ccnt / 1000))" || _rm="$_ccnt" ;; esac
  fi
  _btype="$C_BTYPE"
  read_var _bhealth "$_bat/health"
  parse_battery_log_fast "$_oplus/battery_log_head" "$_oplus/battery_log_content"
  read_var _pps_ht /sys/module/pjx110_pps_runtime/parameters/pps_high_temp_now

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

  printf 'model=%s\ndevice=%s\nbuild=%s\nota_ver=%s\nkver=%s\ncooldown_voter=%s\ncooldown_val=%s\nsoc=%s\nchg_status=%s\ntemp_x10=%s\nshell_temp_x10=%s\nbatt_v=%s\ncell1_v=%s\ncell2_v=%s\nbatt_i=%s\nbatt_i_unit=%s\nusb_online=%s\nwireless_online=%s\nusb_v=%s\nusb_i=%s\nusb_proto=%s\nppschg_ing=%s\nvooc_active=%s\nusb_fast_chg_type=%s\nfast_charge=%s\nsoh=%s\nbatt_cycle=%s\nbatt_fcc_mah=%s\nbatt_design_mah=%s\nbatt_rm_mah=%s\nbatt_qmax_mah=%s\nbatt_type=%s\nbatt_health=%s\npps_high_temp_now=%s\n' \
    "$_model" "$_dev" "$_build" "$_ota" "$_kver" "$_cd_voter" "$_cd_val" \
    "$_soc" "$_chg_st" "$_temp" "$_shell_t" "$_batt_v" "$_cell1" "$_cell2" \
    "$_batt_i" "$_bat_i_unit" "${_usb_on:-0}" "${_wls_on:-0}" "$_usb_v" "$_usb_i" \
    "$_usb_proto" "$_pps_ing" "$_vooc_ing" "$_usb_fast_chg" "$_fast_chg" \
    "$_soh" "$_cycle" "$_fcc" "$_design" "$_rm" "$_qmax" "$_btype" "$_bhealth" "$_pps_ht"
  [ -n "$_bg_allow" ] && kv coloros_bg_allow "$_bg_allow"
}
