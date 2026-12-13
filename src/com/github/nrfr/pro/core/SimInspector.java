package com.github.nrfr.pro.core;

import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import com.github.nrfr.pro.model.SimAuditInfo;
import com.github.nrfr.pro.priv.PrivMode;
import com.github.nrfr.pro.priv.RootShell;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * 全维度 SIM 卡与网络信号实时审计器（自动兼容 Android 8 - 17，支持 Shizuku 与原生 Root 双通道审计）。
 */
public final class SimInspector {

    private static final class PrivExtraAudit {
        String subDisp = "";
        String subCarrier = "";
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

        List<int[]> activePairs = new ArrayList<>();
        List<Integer> subIds = new ArrayList<>();
        for (int slot = 0; slot < maxSlots; slot++) {
            int subId = resolveSubId(slot);
            if (subId > 0) {
                activePairs.add(new int[]{slot, subId});
                subIds.add(subId);
            }
        }
        if (activePairs.isEmpty()) return result;

        // 若当前走原生 Root 通道（或 Shizuku 未就绪但 Root 可用），一次性批量查询所有卡槽，避免多次 fork su
        Map<Integer, PrivExtraAudit> rootBatchExtras = null;
        if (shouldUseRootForInspect(context)) {
            rootBatchExtras = queryExtraViaRootBatch(context, subIds);
        }

        for (int[] pair : activePairs) {
            int slot = pair[0];
            int subId = pair[1];
            PrivExtraAudit preloaded = rootBatchExtras != null ? rootBatchExtras.get(subId) : null;
            SimAuditInfo info = inspectSimInternal(context, slot, subId, preloaded, rootBatchExtras == null);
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
        return inspectSimInternal(context, slotIndex, subId, null, true);
    }

    /** 仅读取标准 TelephonyManager 字段（不触发 su/Shizuku IPC），供高频轮询使用 */
    public static SimAuditInfo inspectSimBasic(Context context, int slotIndex, int subId) {
        return inspectSimInternal(context, slotIndex, subId, new PrivExtraAudit(), false);
    }

    private static SimAuditInfo inspectSimInternal(
            Context context,
            int slotIndex,
            int subId,
            PrivExtraAudit preloadedExtra,
            boolean allowLivePrivQuery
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

        PrivExtraAudit extra = preloadedExtra;
        if (extra == null && allowLivePrivQuery) {
            if (shouldUseRootForInspect(context)) {
                List<Integer> single = new ArrayList<>(1);
                single.add(subId);
                Map<Integer, PrivExtraAudit> map = queryExtraViaRootBatch(context, single);
                if (map != null) extra = map.get(subId);
            }
            if (extra == null && isShizukuUsable()) {
                extra = queryExtraViaShizuku(context, subId);
            }
        }
        if (extra == null) {
            extra = new PrivExtraAudit();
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
        // AUTO：Shizuku 可用时优先用 Shizuku（免 fork 更省开销），否则回退已授权的 Root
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
        if (subInfo != null) {
            if (subInfo.getDisplayName() != null) ex.subDisp = subInfo.getDisplayName().toString();
            if (subInfo.getCarrierName() != null) ex.subCarrier = subInfo.getCarrierName().toString();
        }
        PersistableBundle cfg = queryCarrierConfigViaShizuku(context, subId);
        if (cfg != null) {
            ex.overrideIso = nonNull(cfg.getString("sim_country_iso_override_string"));
            if (cfg.getBoolean("carrier_name_override_bool", false)) {
                ex.overrideCarrier = nonNull(cfg.getString("carrier_name_string"));
            }
            ex.overridePlmn = cfg.getBoolean("carrier_name_plmn_override_bool", false);
            ex.overrideForceHome = cfg.getBoolean("force_home_network_bool", false);
            String[] pnn = cfg.getStringArray("pnn_override_string_array");
            String[] opl = cfg.getStringArray("opl_override_opl_string_array");
            ex.hasOplPnn = (pnn != null && pnn.length > 0) && (opl != null && opl.length > 0);
        }
        return ex;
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
        String appPkg = context != null ? context.getPackageName() : "com.github.nrfr.pro";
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
