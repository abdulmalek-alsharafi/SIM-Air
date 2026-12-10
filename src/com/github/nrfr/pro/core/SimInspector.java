package com.github.nrfr.pro.core;

import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import com.github.nrfr.pro.model.SimAuditInfo;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * 全维度 SIM 卡与网络信号实时审计器（自动兼容 Android 8 - 17）。
 */
public final class SimInspector {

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

        for (int slot = 0; slot < maxSlots; slot++) {
            int subId = resolveSubId(slot);
            if (subId > 0) {
                SimAuditInfo info = inspectSim(context, slot, subId);
                if (info != null) {
                    result.add(info);
                }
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

        // 通过 Shizuku 读取 SubscriptionInfo（免 READ_PHONE_STATE 也能拿全）
        String subDisp = "";
        String subCarrier = "";
        SubscriptionInfo subInfo = querySubscriptionInfoViaShizuku(context, subId);
        if (subInfo != null) {
            if (subInfo.getDisplayName() != null) subDisp = subInfo.getDisplayName().toString();
            if (subInfo.getCarrierName() != null) subCarrier = subInfo.getCarrierName().toString();
        }

        // 读取 CarrierConfig 覆盖项
        String overrideIso = "";
        String overrideCarrier = "";
        boolean overridePlmn = false;
        boolean overrideForceHome = false;
        boolean hasOplPnn = false;
        PersistableBundle cfg = queryCarrierConfigViaShizuku(context, subId);
        if (cfg != null) {
            overrideIso = nonNull(cfg.getString("sim_country_iso_override_string"));
            if (cfg.getBoolean("carrier_name_override_bool", false)) {
                overrideCarrier = nonNull(cfg.getString("carrier_name_string"));
            }
            overridePlmn = cfg.getBoolean("carrier_name_plmn_override_bool", false);
            overrideForceHome = cfg.getBoolean("force_home_network_bool", false);
            String[] pnn = cfg.getStringArray("pnn_override_string_array");
            String[] opl = cfg.getStringArray("opl_override_opl_string_array");
            hasOplPnn = (pnn != null && pnn.length > 0) && (opl != null && opl.length > 0);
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
                subDisp,
                subCarrier,
                overrideIso,
                overrideCarrier,
                overridePlmn,
                overrideForceHome,
                hasOplPnn
        );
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

    private static PersistableBundle queryCarrierConfigViaShizuku(Context context, int subId) {
        if (!isShizukuUsable()) return null;
        try {
            IBinder raw = getCarrierConfigBinder();
            if (raw == null) return null;
            IBinder wrapped = new ShizukuBinderWrapper(raw);
            Class<?> stub = Class.forName("com.android.internal.telephony.ICarrierConfigLoader$Stub");
            Object loader = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
            if (loader == null) return null;
            try {
                Method m = loader.getClass().getMethod("getConfigForSubId", int.class, String.class);
                return (PersistableBundle) m.invoke(loader, subId, context.getPackageName());
            } catch (NoSuchMethodException e) {
                Method m = loader.getClass().getMethod("getConfigForSubId", int.class);
                return (PersistableBundle) m.invoke(loader, subId);
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static SubscriptionInfo querySubscriptionInfoViaShizuku(Context context, int subId) {
        if (!isShizukuUsable()) return null;
        try {
            IBinder raw = getSystemServiceBinder("isub");
            if (raw == null) return null;
            IBinder wrapped = new ShizukuBinderWrapper(raw);
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Object isub = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
            if (isub == null) return null;
            String pkg = "com.android.shell";
            try {
                Method m = isub.getClass().getMethod("getActiveSubscriptionInfo", int.class, String.class, String.class);
                return (SubscriptionInfo) m.invoke(isub, subId, pkg, null);
            } catch (NoSuchMethodException ignored) {}
            try {
                Method m = isub.getClass().getMethod("getActiveSubscriptionInfo", int.class, String.class);
                return (SubscriptionInfo) m.invoke(isub, subId, pkg);
            } catch (NoSuchMethodException ignored) {}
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
