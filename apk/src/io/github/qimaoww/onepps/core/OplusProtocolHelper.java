package io.github.qimaoww.onepps.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;

import java.util.Locale;
import java.util.Map;

/**
 * Unified OPlus / ColorOS charging telemetry & protocol resolver.
 *
 * Mirrors LuckyTool's ColorOS protocol recognition:
 * - Listens to OPlus ADDITIONAL_BATTERY_CHANGED (chargertechnology / chargewattage /
 *   pps_chg_mode / cpa_charge_wattage) alongside Android ACTION_BATTERY_CHANGED.
 * - Combines kernel sysfs nodes (usb/fast_chg_type 1..6, battery/ppschg_ing 1..4,
 *   voocchg_ing, wireless/online, usb_type) with Android 14+ & legacy mappings:
 *     usb_fast_chg_type: 1=VOOC, 2=SUPERVOOC, 3=PD, 4=QC, 5=PPS, 6=UFCS
 *     pps_chg_mode / ppschg_ing: 1=Private PPS, 2=Public PPS, 3=Public UFCS, 4=Private UFCS
 * - Single source of truth shared by MainActivity, ChargeMonitorService, and ChargeHistoryActivity.
 */
public final class OplusProtocolHelper {
    public static final String ACTION_ADDITIONAL_BATTERY_CHANGED =
            "android.intent.action.ADDITIONAL_BATTERY_CHANGED";

    private static final long BROADCAST_FRESH_MS = 120_000L;

    private static volatile int cachedTech = -1;
    private static volatile int cachedChargeWattage = 0;
    private static volatile int cachedPpsMode = 0;
    private static volatile int cachedCpaWattage = 0;
    private static volatile long cachedAtMs = 0L;

    public static final class Telemetry {
        public final boolean charging;
        public final boolean statusCharging;
        public final boolean statusFull;
        public final boolean statusNotCharging;
        public final boolean statusDischarging;
        public final boolean usbOnline;
        public final boolean usbOffline;
        public final boolean wireless;
        public final boolean pluggedOnline;

        public final double usbV;
        public final double usbA;
        public final double usbVSample;
        public final double usbPSample;

        public final double battV;
        public final double c1;
        public final double c2;
        public final boolean hasDualCell;
        public final double displayBattV;
        public final double cellVSample;

        public final double battMa;
        public final double signedCurrentA;
        public final double powerW;
        public final double tempC;
        public final int soc;

        public final String stateWord;
        public final String protocolLabel;
        public final String shortProtocolLabel;
        public final int negotiatedWattage;
        public final String activeProfileTag;

        Telemetry(boolean charging, boolean statusCharging, boolean statusFull,
                  boolean statusNotCharging, boolean statusDischarging,
                  boolean usbOnline, boolean usbOffline, boolean wireless, boolean pluggedOnline,
                  double usbV, double usbA, double usbVSample, double usbPSample,
                  double battV, double c1, double c2, boolean hasDualCell,
                  double displayBattV, double cellVSample,
                  double battMa, double signedCurrentA, double powerW, double tempC, int soc,
                  String stateWord, String protocolLabel, String shortProtocolLabel,
                  int negotiatedWattage, String activeProfileTag) {
            this.charging = charging;
            this.statusCharging = statusCharging;
            this.statusFull = statusFull;
            this.statusNotCharging = statusNotCharging;
            this.statusDischarging = statusDischarging;
            this.usbOnline = usbOnline;
            this.usbOffline = usbOffline;
            this.wireless = wireless;
            this.pluggedOnline = pluggedOnline;
            this.usbV = usbV;
            this.usbA = usbA;
            this.usbVSample = usbVSample;
            this.usbPSample = usbPSample;
            this.battV = battV;
            this.c1 = c1;
            this.c2 = c2;
            this.hasDualCell = hasDualCell;
            this.displayBattV = displayBattV;
            this.cellVSample = cellVSample;
            this.battMa = battMa;
            this.signedCurrentA = signedCurrentA;
            this.powerW = powerW;
            this.tempC = tempC;
            this.soc = soc;
            this.stateWord = stateWord;
            this.protocolLabel = protocolLabel;
            this.shortProtocolLabel = shortProtocolLabel;
            this.negotiatedWattage = negotiatedWattage;
            this.activeProfileTag = activeProfileTag;
        }
    }

    private OplusProtocolHelper() {}

    public static void updateFromAdditionalIntent(Intent intent) {
        if (intent == null) return;
        int tech = intent.getIntExtra("chargertechnology", -1);
        int watt = intent.getIntExtra("chargewattage", 0);
        int pps = intent.getIntExtra("pps_chg_mode", 0);
        int cpaW = intent.getIntExtra("cpa_charge_wattage", 0);
        if (tech >= 0 || watt > 0 || pps > 0 || cpaW > 0) {
            cachedTech = tech;
            cachedChargeWattage = Math.max(0, watt);
            cachedPpsMode = Math.max(0, pps);
            cachedCpaWattage = Math.max(0, cpaW);
            cachedAtMs = System.currentTimeMillis();
        }
    }

    public static final class BroadcastSnapshot {
        public final int androidStatus;
        public final int androidPlugged;
        public final int androidLevel;
        public final int androidScale;
        public final int androidVoltageMv;
        public final int androidTempX10;
        public final int androidHealth;
        public final boolean androidPresent;
        public final String androidTech;
        public final int oplusTech;
        public final int oplusChargeWattage;
        public final int oplusPpsMode;
        public final int oplusCpaWattage;
        public final long oplusAgeMs;

        BroadcastSnapshot(int androidStatus, int androidPlugged, int androidLevel, int androidScale,
                          int androidVoltageMv, int androidTempX10, int androidHealth, boolean androidPresent,
                          String androidTech, int oplusTech, int oplusChargeWattage,
                          int oplusPpsMode, int oplusCpaWattage, long oplusAgeMs) {
            this.androidStatus = androidStatus;
            this.androidPlugged = androidPlugged;
            this.androidLevel = androidLevel;
            this.androidScale = androidScale;
            this.androidVoltageMv = androidVoltageMv;
            this.androidTempX10 = androidTempX10;
            this.androidHealth = androidHealth;
            this.androidPresent = androidPresent;
            this.androidTech = androidTech == null ? "" : androidTech;
            this.oplusTech = oplusTech;
            this.oplusChargeWattage = oplusChargeWattage;
            this.oplusPpsMode = oplusPpsMode;
            this.oplusCpaWattage = oplusCpaWattage;
            this.oplusAgeMs = oplusAgeMs;
        }

        public String toDiagText() {
            StringBuilder sb = new StringBuilder();
            sb.append("android.status=").append(androidStatus).append('\n');
            sb.append("android.plugged=").append(androidPlugged).append('\n');
            sb.append("android.level=").append(androidLevel).append('/').append(androidScale).append('\n');
            sb.append("android.voltage_mv=").append(androidVoltageMv).append('\n');
            sb.append("android.temp_x10=").append(androidTempX10).append('\n');
            sb.append("android.health=").append(androidHealth).append('\n');
            sb.append("android.present=").append(androidPresent ? "1" : "0").append('\n');
            sb.append("android.technology=").append(androidTech).append('\n');
            sb.append("oplus.chargertechnology=").append(oplusTech).append('\n');
            sb.append("oplus.chargewattage=").append(oplusChargeWattage).append('\n');
            sb.append("oplus.pps_chg_mode=").append(oplusPpsMode).append('\n');
            sb.append("oplus.cpa_charge_wattage=").append(oplusCpaWattage).append('\n');
            sb.append("oplus.cached_age_ms=").append(oplusAgeMs).append('\n');
            return sb.toString();
        }
    }

    public static BroadcastSnapshot readBroadcastSnapshot(Context ctx) {
        int status = -1, plugged = -1, level = -1, scale = 100, volt = -1, temp = -1, health = -1;
        boolean present = false;
        String tech = "";
        if (ctx != null) {
            try {
                Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bat != null) {
                    status = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    plugged = bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
                    level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    volt = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
                    temp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                    health = bat.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
                    present = bat.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false);
                    String t = bat.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
                    if (t != null) tech = t;
                }
            } catch (Exception ignored) {}
            pollStickyAdditionalIfNeeded(ctx);
        }
        long ageMs = cachedAtMs > 0L ? Math.max(0L, System.currentTimeMillis() - cachedAtMs) : -1L;
        return new BroadcastSnapshot(status, plugged, level, scale, volt, temp, health, present, tech,
                cachedTech, cachedChargeWattage, cachedPpsMode, cachedCpaWattage, ageMs);
    }

    public static void clearCachedBroadcast() {
        cachedTech = -1;
        cachedChargeWattage = 0;
        cachedPpsMode = 0;
        cachedCpaWattage = 0;
        cachedAtMs = 0L;
    }

    public static BroadcastReceiver registerAdditionalReceiver(Context ctx, Runnable onChanged) {
        if (ctx == null) return null;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && ACTION_ADDITIONAL_BATTERY_CHANGED.equals(intent.getAction())) {
                    updateFromAdditionalIntent(intent);
                    if (onChanged != null) onChanged.run();
                }
            }
        };
        try {
            IntentFilter filter = new IntentFilter(ACTION_ADDITIONAL_BATTERY_CHANGED);
            Intent sticky;
            if (Build.VERSION.SDK_INT >= 33) {
                sticky = ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                sticky = ctx.registerReceiver(receiver, filter);
            }
            if (sticky != null) {
                updateFromAdditionalIntent(sticky);
            }
            return receiver;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void unregisterReceiverQuietly(Context ctx, BroadcastReceiver receiver) {
        if (ctx == null || receiver == null) return;
        try {
            ctx.unregisterReceiver(receiver);
        } catch (Exception ignored) {}
    }

    private static void pollStickyAdditionalIfNeeded(Context ctx) {
        if (ctx == null) return;
        long now = System.currentTimeMillis();
        if (cachedAtMs > 0L && (now - cachedAtMs) < 5000L) return;
        try {
            Intent sticky = ctx.registerReceiver(null, new IntentFilter(ACTION_ADDITIONAL_BATTERY_CHANGED));
            if (sticky != null) {
                updateFromAdditionalIntent(sticky);
            }
        } catch (Exception ignored) {}
    }

    public static Telemetry parse(Context ctx, Map<String, String> d) {
        boolean capDualCell = "1".equals(d.get("cap_dual_cell"));

        // Read Android sticky ACTION_BATTERY_CHANGED as authoritative fallback
        int androidStatus = -1;
        int androidPlugged = -1;
        if (ctx != null) {
            try {
                Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bat != null) {
                    androidStatus = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    androidPlugged = bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
                }
            } catch (Exception ignored) {}
        }

        String chgStatus = d.get("chg_status");
        if (chgStatus == null || chgStatus.trim().isEmpty()) {
            if (androidStatus == BatteryManager.BATTERY_STATUS_CHARGING) chgStatus = "Charging";
            else if (androidStatus == BatteryManager.BATTERY_STATUS_DISCHARGING) chgStatus = "Discharging";
            else if (androidStatus == BatteryManager.BATTERY_STATUS_NOT_CHARGING) chgStatus = "Not charging";
            else if (androidStatus == BatteryManager.BATTERY_STATUS_FULL) chgStatus = "Full";
        }

        String usbOnRaw = d.get("usb_online");
        boolean usbOnline = "1".equals(usbOnRaw);
        boolean usbOffline = "0".equals(usbOnRaw);
        boolean wireless = "1".equals(d.get("wireless_online"))
                || androidPlugged == BatteryManager.BATTERY_PLUGGED_WIRELESS;

        if (!usbOnline && !usbOffline && androidPlugged >= 0) {
            if (androidPlugged == BatteryManager.BATTERY_PLUGGED_AC
                    || androidPlugged == BatteryManager.BATTERY_PLUGGED_USB
                    || androidPlugged == BatteryManager.BATTERY_PLUGGED_DOCK) {
                usbOnline = true;
            } else if (androidPlugged == 0) {
                usbOffline = true;
            }
        }
        boolean pluggedOnline = usbOnline || wireless || (androidPlugged > 0);
        boolean definitelyUnplugged = usbOffline && !wireless && (androidPlugged <= 0);

        double rUsbV = definitelyUnplugged ? Double.NaN : parseDoubleOrNaN(d.get("usb_v"));
        double rUsbI = definitelyUnplugged ? Double.NaN : parseDoubleOrNaN(d.get("usb_i"));
        double usbV = !Double.isNaN(rUsbV) ? (rUsbV > 100000 ? rUsbV / 1e6 : rUsbV / 1e3) : Double.NaN;
        double usbA = !Double.isNaN(rUsbI) ? (Math.abs(rUsbI) > 20000 ? Math.abs(rUsbI) / 1e6 : Math.abs(rUsbI) / 1e3) : Double.NaN;

        double rBattV = parseDoubleOrNaN(d.get("batt_v"));
        double battV = !Double.isNaN(rBattV) ? (rBattV > 20000 ? rBattV / 1e6 : rBattV / 1e3) : Double.NaN;
        double c1 = parseCellVolt(d.get("cell1_v"));
        double c2 = parseCellVolt(d.get("cell2_v"));
        boolean hasDualCell = capDualCell && !Double.isNaN(c1) && !Double.isNaN(c2);
        double displayBattV = hasDualCell ? (c1 + c2) : battV;

        double rBattI = parseDoubleOrNaN(d.get("batt_i"));
        String battIUnit = d.get("batt_i_unit");
        double battMa;
        if (Double.isNaN(rBattI)) {
            battMa = Double.NaN;
        } else if ("mA".equalsIgnoreCase(battIUnit)) {
            battMa = rBattI;
        } else if ("uA".equalsIgnoreCase(battIUnit)) {
            battMa = rBattI / 1000.0;
        } else {
            battMa = Math.abs(rBattI) > 50000 ? rBattI / 1000.0 : rBattI;
        }

        boolean statusCharging = "Charging".equalsIgnoreCase(chgStatus);
        boolean statusFull = "Full".equalsIgnoreCase(chgStatus);
        boolean statusNotCharging = "Not charging".equalsIgnoreCase(chgStatus);
        boolean statusDischarging = "Discharging".equalsIgnoreCase(chgStatus) || statusNotCharging;

        boolean charging;
        if (statusCharging) {
            charging = true;
        } else if (statusDischarging || statusFull || definitelyUnplugged) {
            charging = false;
        } else {
            charging = pluggedOnline || (!Double.isNaN(battMa) && battMa < -50) || (!Double.isNaN(usbV) && usbV > 4.0);
        }

        double pW = Double.NaN;
        if (!Double.isNaN(displayBattV) && !Double.isNaN(battMa)) {
            pW = displayBattV * Math.abs(battMa) / 1000.0;
        } else if (!Double.isNaN(usbV) && !Double.isNaN(usbA) && usbA > 0.05) {
            pW = Math.abs(usbV * usbA);
        }

        double signedCurrentA = Double.NaN;
        if (!Double.isNaN(battMa)) {
            boolean isIn = statusCharging ? true : (statusDischarging ? false : (charging || battMa < 0));
            signedCurrentA = (isIn ? 1.0 : -1.0) * (Math.abs(battMa) / 1000.0);
        }

        double t10 = parseDoubleOrNaN(d.get("temp_x10"));
        double tempC = !Double.isNaN(t10) ? t10 / 10.0 : Double.NaN;
        int soc = parseIntOr(d.get("soc"), -1);

        double usbVSample = (!Double.isNaN(usbV) && usbV > 3.5) ? usbV : Double.NaN;
        double usbPSample = (!Double.isNaN(usbVSample) && !Double.isNaN(usbA) && usbA > 0.01)
                ? (usbVSample * usbA) : Double.NaN;
        double cellVSample = (!Double.isNaN(c1) && !Double.isNaN(c2))
                ? ((c1 + c2) * 0.5)
                : ((!Double.isNaN(displayBattV) && capDualCell && displayBattV > 5.5) ? (displayBattV * 0.5) : displayBattV);

        int tech = -1;
        int broadcastPps = 0;
        int negotiatedW = 0;
        if (!charging && !pluggedOnline) {
            clearCachedBroadcast();
        } else {
            pollStickyAdditionalIfNeeded(ctx);
            long now = System.currentTimeMillis();
            if (cachedAtMs > 0L && (now - cachedAtMs) <= BROADCAST_FRESH_MS) {
                tech = cachedTech;
                broadcastPps = cachedPpsMode;
                negotiatedW = cachedChargeWattage > 0 ? cachedChargeWattage
                        : (cachedCpaWattage > 0 ? cachedCpaWattage : 0);
            }
        }
        if (negotiatedW <= 0) {
            int ppsPwr = parseIntOr(d.get("ppschg_power"), 0);
            if (ppsPwr > 0 && ppsPwr <= 300) negotiatedW = ppsPwr;
        }

        int sysfsPps = parseIntOr(d.get("ppschg_ing"), -1);
        int ppsMode = (sysfsPps >= 0) ? sysfsPps : broadcastPps;
        int usbFastChgType = parseIntOr(d.get("usb_fast_chg_type"), -1);
        if (usbFastChgType < 0) {
            // /sys/class/oplus_chg/battery/fast_charge is boolean (0/1), never treat 0/1 as enum 0/VOOC
            int fc = parseIntOr(d.get("fast_charge"), -1);
            if (fc >= 2) usbFastChgType = fc;
        }
        int voocActive = parseIntOr(d.get("vooc_active"), 0);
        String rawUsbProto = d.get("usb_proto");

        String protocolLabel = resolveProtocol(
                Build.VERSION.SDK_INT, charging, pluggedOnline, wireless,
                tech, usbFastChgType, ppsMode, voocActive, rawUsbProto);
        String shortProtocolLabel = shortenProtocol(protocolLabel);
        String stateWord = statusFull ? "已充满"
                : (charging ? "充电中" : (statusNotCharging && pluggedOnline ? "暂停充电" : "放电中"));

        boolean loaded = "1".equals(d.get("loaded"));
        int activeW = parseIntOr(d.get("active_w"), 0);
        int activeBoost = parseIntOr(d.get("active_boost"), 0);
        String activeProfileTag = (loaded && activeW > 0)
                ? (activeW + "W" + (activeBoost == 2 ? " 极速" : (activeBoost == 1 ? " 均衡" : "")))
                : "";

        return new Telemetry(
                charging, statusCharging, statusFull, statusNotCharging, statusDischarging,
                usbOnline, usbOffline, wireless, pluggedOnline,
                usbV, usbA, usbVSample, usbPSample,
                battV, c1, c2, hasDualCell, displayBattV, cellVSample,
                battMa, signedCurrentA, pW, tempC, soc,
                stateWord, protocolLabel, shortProtocolLabel, negotiatedW, activeProfileTag);
    }

    /**
     * Pure deterministic protocol resolver combining authoritative OPlus kernel sysfs
     * nodes with LuckyTool's ColorOS ADDITIONAL_BATTERY_CHANGED fallback.
     *
     * Priority:
     * 1. Real-time kernel sysfs (ppschg_ing 1..4, usb/fast_chg_type 1..6, voocchg_ing).
     *    When usb/fast_chg_type is readable and explicitly 0 (no fast charge active),
     *    a stale/shared chargertechnology=3 broadcast must NEVER mislabel PPS/PD/5V
     *    fallback charging as SUPERVOOC.
     * 2. Wireless supply / generic USB power_supply usb_type.
     * 3. LuckyTool ColorOS 14+ & legacy ADDITIONAL_BATTERY_CHANGED fallback (when
     *    OPlus kernel sysfs fast_chg_type is unavailable).
     *
     * @param sdkInt          Android API level (>=34 uses ColorOS 14+ technology table)
     * @param charging        true when actively charging
     * @param pluggedOnline   true when USB/AC/wireless supply is connected
     * @param wireless        true when wireless supply is active
     * @param tech            ADDITIONAL_BATTERY_CHANGED "chargertechnology" (-1 if unavailable)
     * @param usbFastChgType  /sys/class/oplus_chg/usb/fast_chg_type (-1=unavailable, 0=none,
     *                        1=VOOC, 2=SVOOC, 3=PD, 4=QC, 5=PPS, 6=UFCS)
     * @param ppsMode         ppschg_ing / pps_chg_mode (1=Private PPS, 2=Public PPS, 3=Public UFCS, 4=Private UFCS)
     * @param voocActive      /sys/class/oplus_chg/battery/voocchg_ing (1 when VOOC/SVOOC active)
     * @param rawUsbProto     /sys/class/power_supply/usb/usb_type active bracket or real_type/type
     */
    public static String resolveProtocol(
            int sdkInt, boolean charging, boolean pluggedOnline, boolean wireless,
            int tech, int usbFastChgType, int ppsMode, int voocActive, String rawUsbProto) {
        if (!charging && !pluggedOnline) {
            return "未连接";
        }

        // 1. Authoritative real-time OPlus kernel sysfs (ppschg_ing & usb/fast_chg_type)
        String ppsOrUfcs = mapPpsOrUfcsStrict(ppsMode);
        if (ppsOrUfcs != null) {
            return ppsOrUfcs;
        }

        switch (usbFastChgType) {
            case 5: return mapPpsModeOrDefault(ppsMode, "PPS");
            case 6: return mapUfcsModeOrDefault(ppsMode, "UFCS");
            case 2: return wireless ? "AirVOOC" : "SUPERVOOC";
            case 1: return wireless ? "AirVOOC" : "VOOC";
            case 3: return "PD";
            case 4: return "QC";
            default: break;
        }

        if (voocActive == 1) {
            if (wireless) return "AirVOOC";
            return (sdkInt >= 34 && tech == 3) ? "SUPERVOOC" : "VOOC";
        }
        if (wireless) {
            if (sdkInt >= 34 && (tech == 2 || tech == 3)) return "AirVOOC";
            return "无线充电";
        }

        // 2. Generic USB power_supply usb_type (authoritative for PD_PPS / PD / QC / UFCS / VOOC)
        String usbProtoMapped = mapRawUsbProto(rawUsbProto);
        boolean sysfsExplicitNone = (usbFastChgType == 0);
        if (usbProtoMapped != null) {
            boolean isGenericSlow = "DCP".equals(usbProtoMapped)
                    || "CDP".equals(usbProtoMapped)
                    || "USB".equals(usbProtoMapped);
            if (!isGenericSlow || sysfsExplicitNone) {
                return usbProtoMapped;
            }
        }

        // 3. LuckyTool ColorOS broadcast fallback ONLY when OPlus sysfs fast_chg_type is unavailable
        if (!sysfsExplicitNone) {
            if (sdkInt >= 34 && tech > 0) {
                if (tech == 1) {
                    if (usbFastChgType == 3) return "PD";
                    if (usbFastChgType == 4) return "QC";
                } else if (tech == 2) {
                    return "VOOC";
                } else if (tech == 3) {
                    return "SUPERVOOC";
                }
            } else if (sdkInt < 34 && tech >= 0) {
                switch (tech) {
                    case 1:  return "VOOC";
                    case 2:  return "SUPERVOOC";
                    case 20: return "SUPERVOOC 2.0";
                    case 25: return "VOOC Beta Pro";
                    case 30: return "SUPERVOOC";
                    case 3:  return "PD";
                    case 4:  return "QC";
                    case 5:  return mapPpsModeOrDefault(ppsMode, "PPS");
                    case 6:  return mapUfcsModeOrDefault(ppsMode, "UFCS");
                    default: break;
                }
            }
        }

        if (usbProtoMapped != null) {
            return usbProtoMapped;
        }

        return charging ? "普通充电" : "已连接";
    }

    private static String mapRawUsbProto(String rawUsbProto) {
        if (rawUsbProto == null) return null;
        String trimmed = rawUsbProto.trim();
        if (trimmed.isEmpty() || "Unknown".equalsIgnoreCase(trimmed)) return null;
        String u = trimmed.toUpperCase(Locale.US);
        if ("PD_PPS".equals(u) || "PPS".equals(u)) return "PPS";
        if ("UFCS".equals(u)) return "UFCS";
        if (u.contains("SUPERVOOC") || "SVOOC".equals(u)) return "SUPERVOOC";
        if ("VOOC".equals(u)) return "VOOC";
        if ("PD".equals(u) || "PD_DRP".equals(u) || "USB_PD".equals(u)) return "PD";
        if (u.startsWith("QC") || u.startsWith("HVDCP")) return "QC";
        if ("DCP".equals(u)) return "DCP";
        if ("CDP".equals(u)) return "CDP";
        if ("SDP".equals(u)) return "USB";
        return trimmed;
    }

    private static String mapPpsModeOrDefault(int ppsMode, String def) {
        if (ppsMode == 1) return "Private PPS";
        if (ppsMode == 2) return "Public PPS";
        return def;
    }

    private static String mapUfcsModeOrDefault(int ppsMode, String def) {
        if (ppsMode == 3) return "Public UFCS";
        if (ppsMode == 4) return "Private UFCS";
        return def;
    }

    private static String mapPpsOrUfcsStrict(int ppsMode) {
        if (ppsMode == 1) return "Private PPS";
        if (ppsMode == 2) return "Public PPS";
        if (ppsMode == 3) return "Public UFCS";
        if (ppsMode == 4) return "Private UFCS";
        return null;
    }

    public static String shortenProtocol(String proto) {
        if (proto == null || proto.isEmpty() || "未连接".equals(proto) || "已连接".equals(proto)) return "";
        if ("PPS 快充".equals(proto)) return "PPS";
        if ("PD 快充".equals(proto)) return "PD";
        if ("UFCS 快充".equals(proto)) return "UFCS";
        if ("QC 快充".equals(proto)) return "QC";
        if ("DCP 充电".equals(proto)) return "DCP";
        if ("USB 充电".equals(proto)) return "USB";
        if ("无线充电".equals(proto)) return "无线";
        if ("普通充电".equals(proto) || "标准充电".equals(proto)) return "普通";
        return proto;
    }

    private static double parseDoubleOrNaN(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        try { return Double.parseDouble(s.trim()); }
        catch (NumberFormatException e) { return Double.NaN; }
    }

    private static int parseIntOr(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }

    private static double parseCellVolt(String raw) {
        double v = parseDoubleOrNaN(raw);
        if (Double.isNaN(v)) return Double.NaN;
        double volts = v >= 1e6 ? v / 1e6 : (v >= 1000 ? v / 1e3 : v);
        return (volts >= 2.0 && volts <= 5.0) ? volts : Double.NaN;
    }
}
