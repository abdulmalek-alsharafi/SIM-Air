package com.simair.app.core;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import com.simair.app.priv.PrivMode;
import com.simair.app.priv.RootShell;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * Full-dimension live auditor of SIM and network signals (Android 8-17,
 * via both the Shizuku and native Root channels).
 */
public final class SimInspector {

    private static final class PrivExtraAudit {
        String subDisp = "";
        String subCarrier = "";
        String subCountryIso = "";
        String subMccMnc = "";
        String overrideIso = "";
        String overrideCarrier = "";
        boolean overridePlmn = false;
        boolean overrideForceHome = false;
        boolean hasOplPnn = false;
    }

    private SimInspector() {}

    public static List<SimAuditInfo> scanAllSims(Context context) {
        List<SimAuditInfo> result = new ArrayList<>();
        if (context == null) return result;
        int maxSlots = 2;
        try {
            TelephonyManager tm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null && Build.VERSION.SDK_INT >= 30) {
                int count = tm.getActiveModemCount();
                if (count >= 1 && count <= 4) {
                    maxSlots = count;
                }
            }
        } catch (Throwable ignored) {}

        Map<Integer, Integer> slotToSub = new LinkedHashMap<>();
        List<SubscriptionInfo> activeSubList = queryActiveSubscriptionList(context);
        if (activeSubList != null) {
            for (SubscriptionInfo si : activeSubList) {
                if (si == null) continue;
                int sIdx = si.getSimSlotIndex();
                int sId = si.getSubscriptionId();
                if (sIdx >= 0 && sId > 0) {
                    slotToSub.put(sIdx, sId);
                }
            }
        }
        for (int slot = 0; slot < maxSlots; slot++) {
            if (!slotToSub.containsKey(slot)) {
                int subId = resolveSubId(slot);
                if (subId > 0) {
                    slotToSub.put(slot, subId);
                }
            }
        }

        List<int[]> activePairs = new ArrayList<>();
        List<Integer> subIds = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : slotToSub.entrySet()) {
            activePairs.add(new int[]{e.getKey(), e.getValue()});
            subIds.add(e.getValue());
        }
        if (activePairs.isEmpty()) return result;

        // On the native Root channel (or Shizuku not ready but Root available), query all
        // slots in one batch instead of forking su repeatedly
        Map<Integer, PrivExtraAudit> rootBatchExtras = null;
        boolean triedRootBatch = false;
        if (shouldUseRootForInspect(context)) {
            triedRootBatch = true;
            rootBatchExtras = queryExtraViaRootBatch(context, subIds);
        }

        for (int[] pair : activePairs) {
            int slot = pair[0];
            int subId = pair[1];
            PrivExtraAudit preloaded = rootBatchExtras != null ? rootBatchExtras.get(subId) : null;
            SimAuditInfo info = inspectSimInternal(context, slot, subId, preloaded, rootBatchExtras == null, !triedRootBatch);
            if (info != null) {
                result.add(info);
            }
        }
        return result;
    }

    public static int resolveSubId(int slotIndex) {
        try {
            Method m = SubscriptionManager.class.getMethod("getSubId", int.class);
            int[] ids = (int[]) m.invoke(null, slotIndex);
            if (ids != null && ids.length > 0 && ids[0] > 0) {
                return ids[0];
            }
        } catch (Throwable ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                int id = SubscriptionManager.getSubscriptionId(slotIndex);
                if (id > 0) return id;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    public static SimAuditInfo inspectSim(Context context, int slotIndex, int subId) {
        return inspectSimInternal(context, slotIndex, subId, null, true, true);
    }

    /** Standard TelephonyManager fields only (no su/Shizuku IPC); for frequent polling. */
    public static SimAuditInfo inspectSimBasic(Context context, int slotIndex, int subId) {
        return inspectSimInternal(context, slotIndex, subId, new PrivExtraAudit(), false, false);
    }

    private static SimAuditInfo inspectSimInternal(
            Context context,
            int slotIndex,
            int subId,
            PrivExtraAudit preloadedExtra,
            boolean allowLivePrivQuery,
            boolean allowLiveRootQuery
    ) {
        TelephonyManager baseTm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
        TelephonyManager subTm = null;
        if (baseTm != null) {
            try {
                subTm = baseTm.createForSubscriptionId(subId);
            } catch (Throwable t) {
                subTm = baseTm;
            }
        }

        String simIso = "";
        String simOp = "";
        String simOpName = "";
        int carrierId = -1;
        String carrierIdName = "";
        String netIso = "";
        String netOp = "";
        String netOpName = "";
        boolean roaming = false;

        if (subTm != null) {
            try { simIso = nonNull(subTm.getSimCountryIso()); } catch (Throwable ignored) {}
            try { simOp = nonNull(subTm.getSimOperator()); } catch (Throwable ignored) {}
            try { simOpName = nonNull(subTm.getSimOperatorName()); } catch (Throwable ignored) {}
            try { netIso = nonNull(subTm.getNetworkCountryIso()); } catch (Throwable ignored) {}
            try { netOp = nonNull(subTm.getNetworkOperator()); } catch (Throwable ignored) {}
            try { netOpName = nonNull(subTm.getNetworkOperatorName()); } catch (Throwable ignored) {}
            try { roaming = subTm.isNetworkRoaming(); } catch (Throwable ignored) {}
            if (Build.VERSION.SDK_INT >= 28) {
                try { carrierId = subTm.getSimCarrierId(); } catch (Throwable ignored) {}
                try {
                    CharSequence cn = subTm.getSimCarrierIdName();
                    carrierIdName = cn != null ? cn.toString() : "";
                } catch (Throwable ignored) {}
            }
        }

        // When HyperOS 3 / MIUI privacy protection blocks TelephonyManager, fall back to SystemProperties
        int phoneId = resolvePhoneId(subId, slotIndex);
        if (simIso.isEmpty()) simIso = readTelephonyProp(phoneId, slotIndex, "gsm.sim.operator.iso-country");
        if (simOp.isEmpty()) simOp = readTelephonyProp(phoneId, slotIndex, "gsm.sim.operator.numeric");
        if (simOpName.isEmpty()) simOpName = readTelephonyProp(phoneId, slotIndex, "gsm.sim.operator.alpha");
        if (netIso.isEmpty()) netIso = readTelephonyProp(phoneId, slotIndex, "gsm.operator.iso-country");
        if (netOp.isEmpty()) netOp = readTelephonyProp(phoneId, slotIndex, "gsm.operator.numeric");
        if (netOpName.isEmpty()) netOpName = readTelephonyProp(phoneId, slotIndex, "gsm.operator.alpha");

        PrivExtraAudit extra = preloadedExtra;
        if (extra == null && allowLivePrivQuery) {
            if (hasDelegatedPhonePerm(context)) {
                extra = queryExtraDelegated(context, subId);
            }
            if (extra == null && allowLiveRootQuery && shouldUseRootForInspect(context)) {
                List<Integer> single = new ArrayList<>(1);
                single.add(subId);
                Map<Integer, PrivExtraAudit> map = queryExtraViaRootBatch(context, single);
                if (map != null) extra = map.get(subId);
            }
            if ((extra == null || (extra.subDisp.isEmpty() && extra.overrideIso.isEmpty())) && isShizukuUsable()) {
                PrivExtraAudit shExtra = queryExtraViaShizuku(context, subId);
                if (extra == null) {
                    extra = shExtra;
                } else if (shExtra != null) {
                    if (extra.subDisp.isEmpty()) extra.subDisp = shExtra.subDisp;
                    if (extra.subCarrier.isEmpty()) extra.subCarrier = shExtra.subCarrier;
                    if (extra.subCountryIso.isEmpty()) extra.subCountryIso = shExtra.subCountryIso;
                    if (extra.subMccMnc.isEmpty()) extra.subMccMnc = shExtra.subMccMnc;
                    if (extra.overrideIso.isEmpty()) extra.overrideIso = shExtra.overrideIso;
                    if (extra.overrideCarrier.isEmpty()) extra.overrideCarrier = shExtra.overrideCarrier;
                    if (!extra.overridePlmn) extra.overridePlmn = shExtra.overridePlmn;
                    if (!extra.overrideForceHome) extra.overrideForceHome = shExtra.overrideForceHome;
                    if (!extra.hasOplPnn) extra.hasOplPnn = shExtra.hasOplPnn;
                }
            }
        }
        if (extra == null) {
            extra = new PrivExtraAudit();
        }
        if (simIso.isEmpty() && !extra.subCountryIso.isEmpty()) {
            simIso = extra.subCountryIso;
        }
        if (simOp.isEmpty() && !extra.subMccMnc.isEmpty()) {
            simOp = extra.subMccMnc;
        }

        return new SimAuditInfo(
                slotIndex,
                subId,
                simIso,
                simOp,
                simOpName,
                carrierId,
                carrierIdName,
                netIso,
                netOp,
                netOpName,
                roaming,
                extra.subDisp,
                extra.subCarrier,
                extra.overrideIso,
                extra.overrideCarrier,
                extra.overridePlmn,
                extra.overrideForceHome,
                extra.hasOplPnn
        );
    }

    private static boolean shouldUseRootForInspect(Context context) {
        if (context == null) return false;
        PrivMode mode = OriginBackupStore.getPrivMode(context);
        if (mode == PrivMode.ROOT) {
            return RootShell.isRootUsableQuietly(context);
        }
        if (mode == PrivMode.SHIZUKU) {
            return false;
        }
        // AUTO: prefer Shizuku when usable (no fork, cheaper), else fall back to granted Root
        if (isShizukuUsable()) return false;
        return RootShell.isRootUsableQuietly(context);
    }

    private static Map<Integer, PrivExtraAudit> queryExtraViaRootBatch(Context context, List<Integer> subIds) {
        if (subIds == null || subIds.isEmpty()) return null;
        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "inspect");
            JSONArray arr = new JSONArray();
            for (Integer id : subIds) {
                if (id != null && id > 0) arr.put(id.intValue());
            }
            req.put("subIds", arr);

            JSONObject resp = RootShell.callRootMain(context, req, 7_000L);
            if (resp == null || !resp.optBoolean("ok", false)) return null;
            JSONObject items = resp.optJSONObject("items");
            if (items == null) return null;

            Map<Integer, PrivExtraAudit> out = new HashMap<>();
            for (Integer id : subIds) {
                if (id == null || id <= 0) continue;
                JSONObject it = items.optJSONObject(String.valueOf(id));
                if (it == null) continue;
                PrivExtraAudit ex = new PrivExtraAudit();
                ex.subDisp = nonNull(it.optString("subDisplayName", ""));
                ex.subCarrier = nonNull(it.optString("subCarrierName", ""));
                ex.subCountryIso = nonNull(it.optString("subCountryIso", ""));
                ex.subMccMnc = nonNull(it.optString("subMccMnc", ""));
                ex.overrideIso = nonNull(it.optString("overrideIso", ""));
                ex.overrideCarrier = nonNull(it.optString("overrideCarrier", ""));
                ex.overridePlmn = it.optBoolean("overridePlmn", false);
                ex.overrideForceHome = it.optBoolean("overrideForceHome", false);
                ex.hasOplPnn = it.optBoolean("hasOplPnn", false);
                out.put(id, ex);
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static PrivExtraAudit queryExtraViaShizuku(Context context, int subId) {
        PrivExtraAudit ex = new PrivExtraAudit();
        SubscriptionInfo subInfo = querySubscriptionInfoViaShizuku(context, subId);
        fillSubInfoExtra(ex, subInfo);
        PersistableBundle cfg = queryCarrierConfigViaShizuku(context, subId);
        fillCarrierConfigExtra(ex, cfg);
        return ex;
    }

    private static PrivExtraAudit queryExtraDelegated(Context context, int subId) {
        PrivExtraAudit ex = new PrivExtraAudit();
        SubscriptionInfo subInfo = querySubscriptionInfoDelegated(context, subId);
        fillSubInfoExtra(ex, subInfo);
        PersistableBundle cfg = queryCarrierConfigDelegated(context, subId);
        fillCarrierConfigExtra(ex, cfg);
        return ex;
    }

    private static void fillSubInfoExtra(PrivExtraAudit ex, SubscriptionInfo subInfo) {
        if (subInfo == null) return;
        if (subInfo.getDisplayName() != null) ex.subDisp = subInfo.getDisplayName().toString();
        if (subInfo.getCarrierName() != null) ex.subCarrier = subInfo.getCarrierName().toString();
        if (subInfo.getCountryIso() != null) ex.subCountryIso = subInfo.getCountryIso().trim().toLowerCase(Locale.ROOT);
        ex.subMccMnc = SimOriginResolver.extractMccMncFromSubInfo(subInfo);
    }

    private static void fillCarrierConfigExtra(PrivExtraAudit ex, PersistableBundle cfg) {
        if (cfg == null) return;
        ex.overrideIso = nonNull(cfg.getString("sim_country_iso_override_string"));
        if (cfg.getBoolean("carrier_name_override_bool", false)) {
            ex.overrideCarrier = nonNull(cfg.getString("carrier_name_string"));
        }
        ex.overridePlmn = cfg.getBoolean("carrier_name_plmn_override_bool", false);
        ex.overrideForceHome = cfg.getBoolean("force_home_network_bool", false);
        String[] pnn = cfg.getStringArray("pnn_override_string_array");
        ex.hasOplPnn = (pnn != null && pnn.length > 0);
    }

    public static boolean hasDelegatedPhonePerm(Context context) {
        if (context == null) return false;
        try {
            return context.checkSelfPermission("android.permission.MODIFY_PHONE_STATE") == PackageManager.PERMISSION_GRANTED
                    || context.checkSelfPermission("android.permission.READ_PRIVILEGED_PHONE_STATE") == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int resolvePhoneId(int subId, int fallbackSlotIndex) {
        try {
            Method m = SubscriptionManager.class.getMethod("getPhoneId", int.class);
            Object r = m.invoke(null, subId);
            if (r instanceof Integer && ((Integer) r) >= 0) {
                return (Integer) r;
            }
        } catch (Throwable ignored) {}
        return Math.max(0, fallbackSlotIndex);
    }

    public static String readTelephonyProp(int phoneId, int fallbackSlotIndex, String propName) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            String raw = (String) get.invoke(null, propName, "");
            if (raw == null || raw.isEmpty()) return "";
            String[] parts = raw.split(",", -1);
            if (phoneId >= 0 && phoneId < parts.length && !parts[phoneId].trim().isEmpty()) {
                return parts[phoneId].trim();
            }
            if (fallbackSlotIndex >= 0 && fallbackSlotIndex < parts.length && !parts[fallbackSlotIndex].trim().isEmpty()) {
                return parts[fallbackSlotIndex].trim();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public static String getSimStateLabel(Context context, int slotIndex) {
        try {
            TelephonyManager tm = context != null
                    ? (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE) : null;
            if (tm != null && Build.VERSION.SDK_INT >= 26) {
                int st = tm.getSimState(slotIndex);
                if (st == TelephonyManager.SIM_STATE_READY) return "READY";
                if (st == TelephonyManager.SIM_STATE_ABSENT) return "ABSENT";
                if (st == TelephonyManager.SIM_STATE_NOT_READY) return "NOT_READY";
                if (st == TelephonyManager.SIM_STATE_PIN_REQUIRED) return "PIN_REQUIRED";
                if (st == TelephonyManager.SIM_STATE_PUK_REQUIRED) return "PUK_REQUIRED";
                if (st == TelephonyManager.SIM_STATE_CARD_IO_ERROR) return "IO_ERROR";
                if (st == TelephonyManager.SIM_STATE_CARD_RESTRICTED) return "RESTRICTED";
                if (st == TelephonyManager.SIM_STATE_UNKNOWN) return "UNKNOWN";
                return "STATE_" + st;
            }
        } catch (Throwable ignored) {}
        String prop = readTelephonyProp(slotIndex, slotIndex, "gsm.sim.state");
        return prop.isEmpty() ? "UNKNOWN" : prop;
    }

    /**
     * Localized display label for a SIM state code from getSimStateLabel().
     * The code itself stays a stable English identifier (callers compare it);
     * only this display form is localized.
     */
    public static String getSimStateDisplayLabel(Context context, int slotIndex) {
        String code = getSimStateLabel(context, slotIndex);
        if ("READY".equals(code) || "LOADED".equals(code)) return L.t("Ready", "جاهزة");
        if ("ABSENT".equals(code)) return L.t("No SIM", "لا توجد شريحة");
        if ("NOT_READY".equals(code)) return L.t("Not ready", "غير جاهزة");
        if ("PIN_REQUIRED".equals(code)) return L.t("PIN required", "يلزم إدخال PIN");
        if ("PUK_REQUIRED".equals(code)) return L.t("PUK required", "يلزم إدخال PUK");
        if ("IO_ERROR".equals(code)) return L.t("Card I/O error", "خطأ في قراءة الشريحة");
        if ("RESTRICTED".equals(code)) return L.t("Restricted", "مقيّدة");
        if ("UNKNOWN".equals(code)) return L.t("Unknown", "غير معروفة");
        return code;
    }

    public static boolean isSimReadyForApply(Context context, SimAuditInfo sim) {
        if (sim == null || sim.subId <= 0) return false;
        if (!sim.simOperator.isEmpty() || !sim.simCountryIso.isEmpty()) return true;
        String st = getSimStateLabel(context, sim.slotIndex);
        return "READY".equalsIgnoreCase(st) || "LOADED".equalsIgnoreCase(st);
    }

    public static PersistableBundle queryCarrierConfigDelegated(Context context, int subId) {
        if (context == null) return null;
        try {
            CarrierConfigManager ccm = (CarrierConfigManager) context.getSystemService(Context.CARRIER_CONFIG_SERVICE);
            if (ccm != null) {
                PersistableBundle b = ccm.getConfigForSubId(subId);
                if (b != null && !b.isEmpty()) return b;
            }
        } catch (Throwable ignored) {}
        try {
            IBinder raw = getCarrierConfigBinder();
            if (raw != null) {
                Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
                Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
                if (loader != null) {
                    // Delegated mode: pass only our real package name; never forge android /
                    // com.android.shell / null, which trips security-audit failures
                    String pkg = context.getPackageName();
                    try {
                        Method m = loader.getClass().getMethod("getConfigForSubIdWithFeature", int.class, String.class, String.class);
                        Object r = m.invoke(loader, subId, pkg, null);
                        if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) return (PersistableBundle) r;
                    } catch (Throwable ignored) {}
                    try {
                        Method m = loader.getClass().getMethod("getConfigForSubId", int.class, String.class);
                        Object r = m.invoke(loader, subId, pkg);
                        if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) return (PersistableBundle) r;
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static SubscriptionInfo querySubscriptionInfoDelegated(Context context, int subId) {
        if (context == null) return null;
        try {
            SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (sm != null) {
                SubscriptionInfo si = sm.getActiveSubscriptionInfo(subId);
                if (si != null) return si;
            }
        } catch (Throwable ignored) {}
        try {
            IBinder raw = getSystemServiceBinder("isub");
            if (raw != null) {
                Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
                Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, raw);
                if (isub != null) {
                    String pkg = context.getPackageName();
                    try {
                        Method m = isub.getClass().getMethod("getActiveSubscriptionInfo", int.class, String.class, String.class);
                        Object r = m.invoke(isub, subId, pkg, null);
                        if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                    } catch (Throwable ignored) {}
                    try {
                        Method m = isub.getClass().getMethod("getActiveSubscriptionInfo", int.class, String.class);
                        Object r = m.invoke(isub, subId, pkg);
                        if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<SubscriptionInfo> queryActiveSubscriptionList(Context context) {
        if (context == null) return null;
        if (hasDelegatedPhonePerm(context)) {
            try {
                SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                if (sm != null) {
                    List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
                    if (list != null && !list.isEmpty()) return list;
                }
            } catch (Throwable ignored) {}
        }
        if (isShizukuUsable()) {
            try {
                IBinder raw = getSystemServiceBinder("isub");
                if (raw != null) {
                    IBinder wrapped = new ShizukuBinderWrapper(raw);
                    Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
                    Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
                    if (isub != null) {
                        String[] pkgs = getShizukuCallingPackages(context);
                        for (String pkg : pkgs) {
                            try {
                                Method m = isub.getClass().getMethod("getActiveSubscriptionInfoList", String.class, String.class, boolean.class);
                                Object r = m.invoke(isub, pkg, null, true);
                                if (r instanceof List && !((List<?>) r).isEmpty()) return (List<SubscriptionInfo>) r;
                            } catch (Throwable ignored) {}
                            try {
                                Method m = isub.getClass().getMethod("getActiveSubscriptionInfoList", String.class, String.class);
                                Object r = m.invoke(isub, pkg, null);
                                if (r instanceof List && !((List<?>) r).isEmpty()) return (List<SubscriptionInfo>) r;
                            } catch (Throwable ignored) {}
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static IBinder getSystemServiceBinder(String name) {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method getService = sm.getMethod("getService", String.class);
            return (IBinder) getService.invoke(null, name);
        } catch (Throwable t) {
            return null;
        }
    }

    public static IBinder getCarrierConfigBinder() {
        try {
            Class<?> tfi = Class.forName("android.telephony.TelephonyFrameworkInitializer");
            Object tsm = tfi.getMethod("getTelephonyServiceManager").invoke(null);
            if (tsm != null) {
                Object reg = tsm.getClass().getMethod("getCarrierConfigServiceRegisterer").invoke(tsm);
                if (reg != null) {
                    IBinder b = (IBinder) reg.getClass().getMethod("get").invoke(reg);
                    if (b != null) return b;
                }
            }
        } catch (Throwable ignored) {}
        return getSystemServiceBinder("carrier_config");
    }

    public static String[] getShizukuCallingPackages(Context context) {
        int uid = 2000;
        try {
            uid = Shizuku.getUid();
        } catch (Throwable ignored) {}
        String appPkg = context != null ? context.getPackageName() : "com.simair.app";
        if (uid == 0) {
            return new String[]{"root", "android", "com.android.shell", appPkg, null};
        }
        return new String[]{"com.android.shell", appPkg, null};
    }

    private static PersistableBundle queryCarrierConfigViaShizuku(Context context, int subId) {
        if (!isShizukuUsable()) return null;
        try {
            IBinder raw = getCarrierConfigBinder();
            if (raw == null) return null;
            IBinder wrapped = new ShizukuBinderWrapper(raw);
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
            if (loader == null) return null;

            String[] pkgs = getShizukuCallingPackages(context);
            for (String pkg : pkgs) {
                try {
                    Method m = loader.getClass().getMethod(
                            "getConfigForSubIdWithFeature", int.class, String.class, String.class);
                    Object r = m.invoke(loader, subId, pkg, null);
                    if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) {
                        return (PersistableBundle) r;
                    }
                } catch (Throwable ignored) {}
                try {
                    Method m = loader.getClass().getMethod("getConfigForSubId", int.class, String.class);
                    Object r = m.invoke(loader, subId, pkg);
                    if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) {
                        return (PersistableBundle) r;
                    }
                } catch (Throwable ignored) {}
            }
            try {
                Method m = loader.getClass().getMethod("getConfigForSubId", int.class);
                Object r = m.invoke(loader, subId);
                if (r instanceof PersistableBundle && !((PersistableBundle) r).isEmpty()) {
                    return (PersistableBundle) r;
                }
            } catch (Throwable ignored) {}
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static SubscriptionInfo querySubscriptionInfoViaShizuku(Context context, int subId) {
        if (!isShizukuUsable()) return null;
        try {
            IBinder raw = getSystemServiceBinder("isub");
            if (raw == null) return null;
            IBinder wrapped = new ShizukuBinderWrapper(raw);
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
            if (isub == null) return null;
            String[] pkgs = getShizukuCallingPackages(context);
            for (String pkg : pkgs) {
                try {
                    Method m = isub.getClass().getMethod(
                            "getActiveSubscriptionInfo", int.class, String.class, String.class);
                    Object r = m.invoke(isub, subId, pkg, null);
                    if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                } catch (Throwable ignored) {}
                try {
                    Method m = isub.getClass().getMethod(
                            "getActiveSubscriptionInfo", int.class, String.class);
                    Object r = m.invoke(isub, subId, pkg);
                    if (r instanceof SubscriptionInfo) return (SubscriptionInfo) r;
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean isShizukuUsable() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }
}
