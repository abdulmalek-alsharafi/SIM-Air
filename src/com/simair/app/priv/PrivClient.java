package com.simair.app.priv;

import android.app.IInstrumentationWatcher;
import android.app.IUiAutomationConnection;
import android.app.UiAutomationConnection;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import com.simair.app.core.AutoRestoreManager;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.core.SimInspector;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import com.simair.app.model.StealthResult;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * Dual-engine, zero-crash privilege client:
 * 1) Shizuku channel: ActivityManager.INSTR_FLAG_NO_RESTART (0x8) runs the
 *    instrumentation inside the host process with no restart;
 * 2) Native Root channel: su + a separate UID 0 app_process talking directly
 *    to the system Telephony / CarrierConfig services, fully independent of
 *    Shizuku, also with no restart and no crash.
 */
public final class PrivClient {
    public static final String INSTRUMENTATION = "com.simair.app.priv.PrivInstrumentation";
    // ActivityManager.INSTR_FLAG_NO_RESTART = 1 << 3 = 8
    private static final int INSTR_FLAG_NO_RESTART = 8;
    private static final Object INSTR_LOCK = new Object();

    public enum ActiveChannel {
        NONE,
        ROOT,
        SHIZUKU
    }

    public static final class ChannelStatus {
        public final PrivMode selectedMode;
        public final ActiveChannel activeChannel;
        public final boolean shizukuBinderReady;
        public final boolean shizukuGranted;
        public final boolean suBinaryPresent;
        public final boolean rootGranted;
        public final String rootLabel;

        public ChannelStatus(
                PrivMode selectedMode,
                ActiveChannel activeChannel,
                boolean shizukuBinderReady,
                boolean shizukuGranted,
                boolean suBinaryPresent,
                boolean rootGranted,
                String rootLabel
        ) {
            this.selectedMode = selectedMode == null ? PrivMode.AUTO : selectedMode;
            this.activeChannel = activeChannel == null ? ActiveChannel.NONE : activeChannel;
            this.shizukuBinderReady = shizukuBinderReady;
            this.shizukuGranted = shizukuGranted;
            this.suBinaryPresent = suBinaryPresent;
            this.rootGranted = rootGranted;
            this.rootLabel = rootLabel == null ? "" : rootLabel;
        }

        public boolean isReady() {
            return activeChannel != ActiveChannel.NONE;
        }

        public boolean isRootActive() {
            return activeChannel == ActiveChannel.ROOT;
        }

        public boolean isShizukuActive() {
            return activeChannel == ActiveChannel.SHIZUKU;
        }

        public String activeShortLabel() {
            if (activeChannel == ActiveChannel.ROOT) return L.t("Native Root", "Root الأصلي");
            if (activeChannel == ActiveChannel.SHIZUKU) return "Shizuku";
            return L.t("Not ready", "غير جاهز");
        }
    }

    private PrivClient() {}

    public static void ensureHiddenApiBypass() {
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable ignored) {}
    }

    /**
     * Probes Shizuku and native Root state together and decides the active
     * channel from the mode the user selected.
     */
    public static ChannelStatus inspectChannelStatus(
            Context context,
            boolean forceRootProbe,
            boolean interactiveRootProbe
    ) {
        L.init(context);
        PrivMode mode = context != null ? OriginBackupStore.getPrivMode(context) : PrivMode.AUTO;

        boolean shizukuBinder = false;
        boolean shizukuGranted = false;
        try {
            shizukuBinder = Shizuku.pingBinder();
            if (shizukuBinder) {
                shizukuGranted = Shizuku.checkSelfPermission() == 0;
            }
        } catch (Throwable ignored) {}

        boolean suPresent = RootShell.hasRootEnvironment(context);
        boolean rootGranted = false;
        if (interactiveRootProbe) {
            rootGranted = RootShell.checkRootAccess(context, true, true);
        } else if (mode == PrivMode.ROOT) {
            rootGranted = RootShell.checkRootAccess(context, forceRootProbe, false);
        } else if (mode == PrivMode.AUTO) {
            if (forceRootProbe || (context != null && OriginBackupStore.wasRootEverGranted(context))) {
                rootGranted = RootShell.checkRootAccess(context, forceRootProbe, false);
            } else {
                rootGranted = RootShell.isCachedGranted();
            }
        } else {
            rootGranted = RootShell.isCachedGranted();
        }

        String rootLabel = RootShell.getCachedSuLabel();
        if (rootLabel.isEmpty()) {
            rootLabel = RootShell.detectInstalledRootManager(context);
        }

        ActiveChannel active = ActiveChannel.NONE;
        if (mode == PrivMode.ROOT) {
            if (rootGranted) active = ActiveChannel.ROOT;
        } else if (mode == PrivMode.SHIZUKU) {
            if (shizukuBinder && shizukuGranted) active = ActiveChannel.SHIZUKU;
        } else {
            // AUTO: prefer whichever channel is ready now (if both are ready and Root was
            // explicitly enabled before, prefer Root; otherwise Shizuku)
            if (rootGranted && (!shizukuBinder || !shizukuGranted)) {
                active = ActiveChannel.ROOT;
            } else if (shizukuBinder && shizukuGranted) {
                active = ActiveChannel.SHIZUKU;
            } else if (rootGranted) {
                active = ActiveChannel.ROOT;
            }
        }

        return new ChannelStatus(
                mode,
                active,
                shizukuBinder,
                shizukuGranted,
                suPresent,
                rootGranted,
                rootLabel
        );
    }

    public static boolean isAnyChannelUsable(Context context) {
        return inspectChannelStatus(context, false, false).isReady();
    }

    /**
     * Full native Root channel test (su grant + app_process UID 0 + system
     * Telephony binder).
     */
    public static StealthResult testRootChannel(Context context) {
        long t0 = System.currentTimeMillis();
        L.init(context);
        LogStore.init(context);
        boolean granted = RootShell.checkRootAccess(context, true, true);
        if (!granted) {
            long elapsed = System.currentTimeMillis() - t0;
            boolean hasRootEnv = RootShell.hasRootEnvironment(context);
            String mgr = RootShell.detectInstalledRootManager(context);
            boolean ksuOrAp = RootShell.isKernelSuOrApatch(context);
            String lastErr = RootShell.getLastErrorDetail();
            String summary;
            String detail;
            String mgrName = mgr.isEmpty() ? "KernelSU / APatch" : mgr;
            String diagErr = lastErr.isEmpty()
                    ? L.t("no uid=0 response received", "لم يتم تلقّي استجابة uid=0")
                    : lastErr;
            if (ksuOrAp) {
                summary = L.f("%1$s detected. Please enable SIM Air manually under Superuser in the manager",
                        "تم اكتشاف %1$s. يرجى تفعيل SIM Air يدوياً من قسم «المستخدم الفائق» في المدير", mgrName);
                detail = L.f("Diagnosis: %1$s\n\n"
                                + "KernelSU / SukiSU / APatch do not show a prompt like Magisk. Enable it as follows:\n"
                                + "1. Open the %2$s manager and go to the Superuser list;\n"
                                + "2. Find SIM Air and turn on its superuser switch (make sure Unmount modules / Hide Root is not checked);\n"
                                + "3. Return to SIM Air and tap Check Root channel again to connect directly.",
                        "سبب التشخيص: %1$s\n\n"
                                + "لا يعرض KernelSU / SukiSU / APatch نافذة طلب مثل Magisk. فعّل الصلاحية كما يلي:\n"
                                + "1. افتح مدير %2$s وانتقل إلى قائمة «المستخدم الفائق»؛\n"
                                + "2. ابحث عن SIM Air وفعّل مفتاح المستخدم الفائق الخاص به (وتأكد من عدم تحديد «إلغاء تحميل الوحدات / إخفاء Root»)؛\n"
                                + "3. عد إلى SIM Air واضغط «فحص قناة Root» مجدداً للاتصال مباشرة.",
                        diagErr, mgrName);
            } else if (hasRootEnv) {
                String anyMgr = mgr.isEmpty() ? "Magisk / KernelSU / APatch" : mgr;
                summary = L.f("Please allow SIM Air superuser permission in %1$s",
                        "يرجى السماح بصلاحية المستخدم الفائق لتطبيق SIM Air في %1$s", anyMgr);
                detail = L.f("Diagnosis: %1$s\n\n"
                                + "Troubleshooting:\n"
                                + "1. Make sure SIM Air has been granted superuser permission in the Root manager;\n"
                                + "2. With Magisk / Kitsune / Zygisk, make sure SIM Air is not on the DenyList / Hide Root list;\n"
                                + "3. With KernelSU / APatch, enable it manually on the Superuser page.",
                        "سبب التشخيص: %1$s\n\n"
                                + "اقتراحات لاستكشاف المشكلة:\n"
                                + "1. تأكد من منح SIM Air صلاحية المستخدم الفائق في مدير Root؛\n"
                                + "2. مع Magisk / Kitsune / Zygisk، تأكد من عدم وجود SIM Air في قائمة الاستبعاد (DenyList) / إخفاء Root؛\n"
                                + "3. مع KernelSU / APatch، فعّله يدوياً من صفحة «المستخدم الفائق».",
                        diagErr);
            } else {
                summary = L.t("No Root grant detected (with KernelSU / APatch, grant it manually in the manager first)",
                        "لم يتم اكتشاف منح Root (مع KernelSU / APatch امنحه يدوياً في المدير أولاً)");
                String noSuErr = lastErr.isEmpty()
                        ? L.t("no su binary detected and no known Root manager found",
                                "لم يتم اكتشاف ملف su ولا أي مدير Root معروف")
                        : lastErr;
                detail = L.f("Diagnosis: %1$s\n\n"
                                + "Notes:\n"
                                + "· KernelSU / APatch hide su from ungranted apps by default; enable SIM Air manually in the manager first;\n"
                                + "· If the device is not rooted, use the Shizuku / Shevery no-Root channel instead.",
                        "سبب التشخيص: %1$s\n\n"
                                + "ملاحظات:\n"
                                + "· يخفي KernelSU / APatch ملف su عن التطبيقات غير الممنوحة افتراضياً؛ فعّل SIM Air يدوياً في المدير أولاً؛\n"
                                + "· إذا لم يكن الجهاز مروّتاً، استخدم قناة Shizuku / Shevery دون Root بدلاً من ذلك.",
                        noSuErr);
            }
            return new StealthResult(
                    false,
                    false,
                    false,
                    -1,
                    L.t("Root grant not approved", "لم تتم الموافقة على منح Root"),
                    summary,
                    detail,
                    elapsed
            );
        }

        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "ping");
            JSONObject resp = RootShell.callRootMain(context, req, 10_000L);
            long elapsed = System.currentTimeMillis() - t0;
            if (resp == null) {
                String err = RootShell.getLastErrorDetail();
                return new StealthResult(
                        false, false, false, -1,
                        L.t("Root privileged process not responding", "عملية Root ذات الصلاحيات لا تستجيب"),
                        L.t("su permission was granted, but app_process failed to run",
                                "تم منح صلاحية su، لكن فشل تشغيل app_process"),
                        L.f("Failure details: %1$s\n\n"
                                        + "Common causes:\n"
                                        + "1. The Magisk DenyList / KernelSU Unmount modules setting restricts APK access;\n"
                                        + "2. SELinux policy blocks app_process from starting;\n"
                                        + "Open Run log & audit to see the full log.",
                                "تفاصيل الفشل: %1$s\n\n"
                                        + "الأسباب الشائعة:\n"
                                        + "1. قائمة استبعاد Magisk / إعداد «إلغاء تحميل الوحدات» في KernelSU يقيّد الوصول إلى APK؛\n"
                                        + "2. سياسة SELinux تمنع بدء app_process؛\n"
                                        + "افتح «سجل التشغيل والتدقيق» لعرض السجل الكامل.",
                                err.isEmpty() ? L.t("no stderr output", "لا يوجد إخراج stderr") : err),
                        elapsed
                );
            }
            boolean ok = resp.optBoolean("ok", false);
            int uid = resp.optInt("uid", -1);
            boolean hasCarrier = resp.optBoolean("hasCarrierConfig", false);
            boolean hasPhone = resp.optBoolean("hasPhone", false);
            boolean hasIsub = resp.optBoolean("hasIsub", false);
            String mgr = RootShell.getCachedSuLabel();
            String summary = (mgr.isEmpty() ? "UID " + uid : mgr) + " · carrier=" + hasCarrier + " phone=" + hasPhone + " isub=" + hasIsub;
            String direct = L.t("connected directly", "متصلة مباشرة");
            String unavailable = L.t("unavailable", "غير متاحة");
            String detail = L.f("Root channel end-to-end self-check results:\n"
                            + "· Identity: UID %1$d%2$s\n"
                            + "· CarrierConfig service: %3$s\n"
                            + "· Telephony (phone) service: %4$s\n"
                            + "· Subscription (isub) service: %5$s\n"
                            + "· Time taken: %6$d ms",
                    "نتائج الفحص الذاتي الشامل لقناة Root:\n"
                            + "· الهوية: UID %1$d%2$s\n"
                            + "· خدمة CarrierConfig: %3$s\n"
                            + "· خدمة Telephony (phone): %4$s\n"
                            + "· خدمة Subscription (isub): %5$s\n"
                            + "· الوقت المستغرق: %6$d مللي ثانية",
                    uid, mgr.isEmpty() ? "" : (" (" + mgr + ")"),
                    hasCarrier ? direct : unavailable,
                    hasPhone ? direct : unavailable,
                    hasIsub ? direct : unavailable,
                    elapsed);
            return new StealthResult(
                    ok,
                    false,
                    false,
                    -1,
                    ok ? L.t("Native Root channel self-check passed", "نجح الفحص الذاتي لقناة Root الأصلية")
                            : L.t("Root channel services limited", "خدمات قناة Root محدودة"),
                    summary,
                    detail,
                    elapsed
            );
        } catch (Throwable t) {
            return new StealthResult(
                    false, false, false, -1,
                    L.t("Root channel test error", "حدث خطأ في اختبار قناة Root"),
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t),
                    System.currentTimeMillis() - t0
            );
        }
    }

    static Object activityManager() throws Exception {
        ensureHiddenApiBypass();
        IBinder raw = SimInspector.getSystemServiceBinder("activity");
        if (raw == null) {
            throw new IllegalStateException(L.t("System activity service unavailable",
                    "خدمة activity في النظام غير متاحة"));
        }
        IBinder wrapped = new ShizukuBinderWrapper(raw);
        Class<?> stub = Class.forName("android.app.IActivityManager$Stub");
        Object am = stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
        if (am == null) {
            throw new IllegalStateException(L.t("Could not obtain IActivityManager",
                    "تعذّر الحصول على IActivityManager"));
        }
        return am;
    }

    public static StealthResult applyStealth(
            Context context,
            SimAuditInfo sim,
            String countryCode,
            String carrierName,
            String shortName,
            String mccMnc,
            boolean deepMode
    ) {
        long t0 = System.currentTimeMillis();
        L.init(context);
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (sim == null || sim.subId <= 0) {
            return new StealthResult(false, false, false, -1,
                    L.t("No valid SIM selected", "لم يتم اختيار شريحة صالحة"),
                    L.t("Please select the SIM slot to apply to first",
                            "يرجى اختيار فتحة الشريحة المراد التطبيق عليها أولاً"),
                    "", 0);
        }
        String iso = countryCode == null ? "" : countryCode.trim().toLowerCase(Locale.ROOT);
        if (iso.length() != 2 || !Character.isLetter(iso.charAt(0)) || !Character.isLetter(iso.charAt(1))) {
            return new StealthResult(false, false, false, sim.subId,
                    L.t("Invalid country code format", "صيغة رمز الدولة غير صحيحة"),
                    L.t("Enter a valid 2-letter ISO country code (e.g. JP, US, GB)",
                            "أدخل رمز دولة ISO صالحاً من حرفين (مثل JP وUS وGB)"),
                    "", 0);
        }
        String cleanMccMnc = mccMnc == null ? "" : mccMnc.trim();
        if (deepMode && !cleanMccMnc.isEmpty() && (!cleanMccMnc.matches("\\d{5,6}"))) {
            return new StealthResult(false, false, false, sim.subId,
                    L.t("Invalid MCC/MNC format", "صيغة MCC/MNC غير صحيحة"),
                    L.t("In deep mode, MCC+MNC must be 5-6 digits (e.g. 44010, 310260)",
                            "في الوضع العميق، يجب أن يكون MCC+MNC من 5 إلى 6 أرقام (مثل 44010 و310260)"),
                    "", 0);
        }

        // Back up the original SIM info before the first write and refresh the manual-write
        // cooldown window (also clearing any old circuit-breaker for this slot), so the
        // SIM_STATE_CHANGED broadcast after writing cannot trigger an auto-restore loop
        OriginBackupStore.backupIfAbsent(context, sim);
        AutoRestoreManager.notifyManualApply(context, sim.subId);

        ChannelStatus ch = inspectChannelStatus(context, false, false);
        if (ch.isRootActive()) {
            try {
                return applyStealthViaRoot(context, sim, iso, carrierName, shortName, cleanMccMnc, deepMode, t0);
            } finally {
                AutoRestoreManager.notifyManualApply(context, sim.subId);
            }
        }
        if (!ch.isShizukuActive()) {
            return new StealthResult(false, false, false, sim.subId,
                    L.t("Privilege channel not ready", "قناة الصلاحيات غير جاهزة"),
                    ch.selectedMode == PrivMode.ROOT
                            ? L.t("Please grant Root superuser permission first",
                                    "يرجى منح صلاحية المستخدم الفائق Root أولاً")
                            : L.t("Please start and authorize Shizuku first, or switch to native Root mode",
                                    "يرجى بدء Shizuku ومنحه الإذن أولاً، أو التبديل إلى وضع Root الأصلي"),
                    "",
                    System.currentTimeMillis() - t0);
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_SET);
        args.putInt("subId", sim.subId);
        args.putInt("slotIndex", sim.slotIndex);
        args.putString("iso", iso);
        args.putString("carrier", carrierName == null ? "" : carrierName.trim());
        args.putString("shortName", shortName == null ? "" : shortName.trim());
        args.putString("mccMnc", cleanMccMnc);
        args.putBoolean("deepMode", deepMode);

        Bundle res;
        try {
            res = runInstrumentation(context, args);
        } finally {
            AutoRestoreManager.notifyManualApply(context, sim.subId);
        }
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err(L.f("Instrumentation returned no result (sub=%1$d)",
                    "لم تُرجع Instrumentation أي نتيجة (sub=%1$d)", sim.subId), null);
            return new StealthResult(false, false, false, sim.subId,
                    L.t("Apply failed", "فشل التطبيق"),
                    L.t("The privileged run returned no result. Please check the Shizuku status",
                            "لم تُرجع العملية ذات الصلاحيات أي نتيجة. يرجى التحقق من حالة Shizuku"),
                    L.t("Open the run log for details", "افتح سجل التشغيل لعرض التفاصيل"), elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        String msg = res.getString("msg", ok ? L.t("Applied", "تم التطبيق")
                : L.t("Unknown error", "خطأ غير معروف"));
        String detail = res.getString("detail", "");
        boolean netUnchanged = res.getBoolean("networkNameUnchanged", false);
        String beforeNetName = res.getString("beforeNetName", "");
        String afterNetName = res.getString("afterNetName", "");
        String brandOverrideErr = res.getString("brandOverrideErr", "");
        String upperIso = iso.toUpperCase(Locale.ROOT);
        String targetLabel = upperIso + (carrierName != null && !carrierName.isEmpty() ? (" · " + carrierName) : "")
                + (deepMode && !cleanMccMnc.isEmpty() ? (" (" + cleanMccMnc + ")") : "");

        if (ok) {
            OriginBackupStore.saveLastChoice(context, sim.subId, upperIso, carrierName, shortName, cleanMccMnc);
            OriginBackupStore.saveActiveProfile(context, sim.subId, sim.slotIndex, upperIso, carrierName, shortName, cleanMccMnc, deepMode);
            String title = partial
                    ? L.f("Some layers applied: %1$s", "طُبّقت بعض الطبقات: %1$s", targetLabel)
                    : L.f("Applied successfully: %1$s", "تم التطبيق بنجاح: %1$s", targetLabel);
            return new StealthResult(true, partial, false, sim.subId, title, msg, detail, elapsed,
                    netUnchanged, beforeNetName, afterNetName, carrierName, brandOverrideErr);
        } else {
            return new StealthResult(false, false, false, sim.subId,
                    L.f("Apply failed: %1$s", "فشل التطبيق: %1$s", targetLabel), msg, detail, elapsed,
                    netUnchanged, beforeNetName, afterNetName, carrierName, brandOverrideErr);
        }
    }

    private static StealthResult applyStealthViaRoot(
            Context context,
            SimAuditInfo sim,
            String iso,
            String carrierName,
            String shortName,
            String cleanMccMnc,
            boolean deepMode,
            long t0
    ) {
        String carrier = carrierName == null ? "" : carrierName.trim();
        String sName = (shortName == null || shortName.trim().isEmpty()) ? carrier : shortName.trim();
        String upperIso = iso.toUpperCase(Locale.ROOT);
        String targetLabel = upperIso + (!carrier.isEmpty() ? (" · " + carrier) : "")
                + (deepMode && !cleanMccMnc.isEmpty() ? (" (" + cleanMccMnc + ")") : "");

        SimAuditInfo before = SimInspector.inspectSim(context, sim.slotIndex, sim.subId);
        LogStore.info(L.f("==== SIM Air [ROOT] apply started action=SET sub=%1$d slot=%2$d iso=%3$s carrier=%4$s mccMnc=%5$s deep=%6$s ====",
                "==== SIM Air [ROOT] بدء التطبيق action=SET sub=%1$d slot=%2$d iso=%3$s carrier=%4$s mccMnc=%5$s deep=%6$s ====",
                sim.subId, sim.slotIndex, iso, carrier, cleanMccMnc, deepMode));
        LogStore.audit("BEFORE " + before.toAuditLine());

        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "set");
            req.put("subId", sim.subId);
            req.put("slotIndex", sim.slotIndex);
            req.put("iso", iso);
            req.put("carrier", carrier);
            req.put("shortName", sName);
            req.put("mccMnc", cleanMccMnc);
            req.put("deepMode", deepMode);
            req.put("currentNetOp", before.networkOperator);

            JSONObject resp = RootShell.callRootMain(context, req, 25_000L);
            if (resp == null) {
                long elapsed = System.currentTimeMillis() - t0;
                return new StealthResult(false, false, false, sim.subId,
                        L.f("Apply failed: %1$s", "فشل التطبيق: %1$s", targetLabel),
                        L.t("The Root privileged process returned no result. Please check the superuser grant status",
                                "لم تُرجع عملية Root ذات الصلاحيات أي نتيجة. يرجى التحقق من حالة منح المستخدم الفائق"),
                        L.t("Open the run log to see the detailed RootShell output",
                                "افتح سجل التشغيل لعرض إخراج RootShell المفصّل"),
                        elapsed);
            }

            boolean coreOk = resp.optBoolean("ok", false);
            boolean partial = resp.optBoolean("partial", false);
            int okLayers = resp.optInt("okLayers", 0);
            int totalLayers = resp.optInt("totalLayers", 0);
            String coreErr = resp.optString("coreErr",
                    resp.optString("msg", L.t("Unknown error", "خطأ غير معروف")));
            String brandOverrideErr = resp.optString("brandOverrideErr", "");
            List<String> notes = jsonArrayToList(resp.optJSONArray("notes"));
            for (String n : notes) {
                LogStore.info("[ROOT] " + n);
            }

            SimAuditInfo after = waitForRefreshFastThenFull(context, sim.slotIndex, sim.subId, PrivRunner.ACTION_SET, iso, cleanMccMnc, deepMode);
            LogStore.audit("AFTER  " + after.toAuditLine());
            long elapsed = System.currentTimeMillis() - t0;

            boolean netUnchanged = StealthResult.isNetworkNameUnchanged(
                    carrier, sName, before.networkOperatorName, after.networkOperatorName);
            String report = PrivRunner.buildSingleReport(sim.subId, notes, before, after, true);
            String msg = coreOk
                    ? L.f("Root completed %1$d/%2$d layers · SIM stealth score %3$d/6",
                            "أكمل Root %1$d/%2$d طبقة · درجة إخفاء الشريحة %3$d/6",
                            okLayers, totalLayers, after.getSimStealthScore())
                    : coreErr;

            if (coreOk) {
                LogStore.ok(L.f("==== SIM Air [ROOT] apply succeeded (%1$d/%2$d layers, %3$dms, score=%4$d/6) ====",
                        "==== SIM Air [ROOT] نجح التطبيق (%1$d/%2$d طبقة، %3$dms، الدرجة=%4$d/6) ====",
                        okLayers, totalLayers, elapsed, after.getSimStealthScore()));
                OriginBackupStore.saveLastChoice(context, sim.subId, upperIso, carrier, sName, cleanMccMnc);
                OriginBackupStore.saveActiveProfile(context, sim.subId, sim.slotIndex, upperIso, carrier, sName, cleanMccMnc, deepMode);
                String title = partial
                        ? L.f("Some layers applied: %1$s", "طُبّقت بعض الطبقات: %1$s", targetLabel)
                        : L.f("Applied successfully: %1$s", "تم التطبيق بنجاح: %1$s", targetLabel);
                return new StealthResult(true, partial, false, sim.subId, title, msg, report, elapsed,
                        netUnchanged, before.networkOperatorName, after.networkOperatorName, carrier, brandOverrideErr);
            } else {
                LogStore.err(L.f("==== SIM Air [ROOT] apply failed (%1$dms): %2$s ====",
                        "==== SIM Air [ROOT] فشل التطبيق (%1$dms): %2$s ====", elapsed, coreErr), null);
                return new StealthResult(false, false, false, sim.subId,
                        L.f("Apply failed: %1$s", "فشل التطبيق: %1$s", targetLabel), msg, report, elapsed,
                        netUnchanged, before.networkOperatorName, after.networkOperatorName, carrier, brandOverrideErr);
            }
        } catch (Throwable t) {
            LogStore.err(L.t("Root apply error", "حدث خطأ في تطبيق Root"), t);
            return new StealthResult(false, false, false, sim.subId,
                    L.f("Apply failed: %1$s", "فشل التطبيق: %1$s", targetLabel),
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t),
                    System.currentTimeMillis() - t0);
        }
    }

    /**
     * Batch-applies multiple SIMs in one run (used by reboot / Shizuku-ready /
     * Root boot auto-restore).
    */
    public static StealthResult applyStealthBatch(
            Context context,
            List<OriginBackupStore.ActiveProfile> targets,
            String trigger
    ) {
        long t0 = System.currentTimeMillis();
        L.init(context);
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (targets == null || targets.isEmpty()) {
            return new StealthResult(true, false, false, -1,
                    L.t("Nothing to restore", "لا شيء يحتاج إلى الاستعادة"),
                    L.t("All guarded slots are already applied", "جميع الفتحات المحمية مطبّقة بالفعل"),
                    "", 0);
        }

        ChannelStatus ch = inspectChannelStatus(context, false, false);
        if (ch.isRootActive()) {
            return applyStealthBatchViaRoot(context, targets, trigger, t0);
        }
        if (!ch.isShizukuActive()) {
            return new StealthResult(false, false, false, -1,
                    L.t("Auto-restore failed", "فشلت الاستعادة التلقائية"),
                    L.t("The privilege channel is not ready yet", "قناة الصلاحيات غير جاهزة بعد"),
                    "", System.currentTimeMillis() - t0);
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_BATCH_SET);
        args.putString("trigger", trigger == null ? "auto" : trigger);
        args.putInt("count", targets.size());
        for (int i = 0; i < targets.size(); i++) {
            OriginBackupStore.ActiveProfile p = targets.get(i);
            args.putInt("subId_" + i, p.subId);
            args.putInt("slotIndex_" + i, p.slotIndex);
            args.putString("iso_" + i, p.iso.toLowerCase(Locale.ROOT));
            args.putString("carrier_" + i, p.carrier);
            args.putString("shortName_" + i, p.shortName);
            args.putString("mccMnc_" + i, p.mccMnc);
            args.putBoolean("deepMode_" + i, p.deepMode);
        }

        Bundle res = runInstrumentation(context, args);
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err(L.f("Batch auto-restore instrumentation returned no result (trigger=%1$s)",
                    "لم تُرجع Instrumentation الاستعادة التلقائية الجماعية أي نتيجة (trigger=%1$s)", trigger), null);
            return new StealthResult(false, false, false, -1,
                    L.t("Auto-restore failed", "فشلت الاستعادة التلقائية"),
                    L.t("The privileged run returned no result. Please check the Shizuku status",
                    "لم تُرجع العملية ذات الصلاحيات أي نتيجة. يرجى التحقق من حالة Shizuku"),
                    "", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        int okCount = res.getInt("okCount", 0);
        int totalCount = res.getInt("totalCount", targets.size());
        String msg = res.getString("msg", ok? L.t("Auto-restored", "تمت الاستعادة التلقائية")
                : L.t("Auto-restore failed", "فشلت الاستعادة التلقائية"));
        String detail = res.getString("detail", "");
        String title = ok
                ? (partial
                ? L.f("Partially auto-restored (%1$d/%2$d SIMs)",
                "تمت الاستعادة التلقائية جزئياً (%1$d/%2$d شريحة)", okCount, totalCount)
                : L.t("Pre-reboot configuration auto-restored",
                "تمت الاستعادة التلقائية لإعدادات ما قبل إعادة التشغيل"))
                : L.t("Auto-restore failed", "فشلت الاستعادة التلقائية");
        return new StealthResult(ok, partial, false, targets.get(0).subId, title, msg, detail, elapsed);
    }

    private static StealthResult applyStealthBatchViaRoot(
            Context context,
            List<OriginBackupStore.ActiveProfile> targets,
            String trigger,
            long t0
    ) {
        LogStore.info(L.f("==== SIM Air [ROOT] auto-restore batch started trigger=%1$s count=%2$d ====",
 "==== SIM Air [ROOT] بدء دفعة الاستعادة التلقائية trigger=%1$s count=%2$d ====",
 trigger, targets.size()));
        try {
            List<SimAuditInfo> befores = new ArrayList<>();
            JSONArray arr = new JSONArray();
            for (OriginBackupStore.ActiveProfile p : targets) {
                SimAuditInfo b = SimInspector.inspectSimBasic(context, p.slotIndex, p.subId);
                befores.add(b);
                JSONObject item = new JSONObject();
                item.put("subId", p.subId);
                item.put("slotIndex", p.slotIndex);
                item.put("iso", p.iso.toLowerCase(Locale.ROOT));
                item.put("carrier", p.carrier);
                item.put("shortName", p.shortName);
                item.put("mccMnc", p.mccMnc);
                item.put("deepMode", p.deepMode);
                item.put("currentNetOp", b.networkOperator);
                arr.put(item);
            }

            JSONObject req = new JSONObject();
            req.put("cmd", "batch_set");
            req.put("trigger", trigger == null ? "auto" : trigger);
            req.put("targets", arr);

            JSONObject resp = RootShell.callRootMain(context, req, 28_000L);
            if (resp == null) {
                long elapsed = System.currentTimeMillis() - t0;
                return new StealthResult(false, false, false, targets.get(0).subId,
                        L.t("Auto-restore failed", "فشلت الاستعادة التلقائية"),
                        L.t("The Root privileged process returned no result",
                        "لم تُرجع عملية Root ذات الصلاحيات أي نتيجة"),
                        "", elapsed);
            }

            boolean ok = resp.optBoolean("ok", false);
            boolean partial = resp.optBoolean("partial", false);
            int okCount = resp.optInt("okCount", 0);
            int totalCount = resp.optInt("totalCount", targets.size());
            String firstErr = resp.optString("firstErr",
 L.t("Auto-restore failed", "فشلت الاستعادة التلقائية"));
            JSONArray resArr = resp.optJSONArray("results");

            // Wait briefly, then refresh all slots together
            try { Thread.sleep(350L); } catch (InterruptedException ignored) {}
            List<SimAuditInfo> afterList = SimInspector.scanAllSims(context);

            StringBuilder summarySb = new StringBuilder();
            StringBuilder detailSb = new StringBuilder();
            for (int i = 0; i < targets.size(); i++) {
                OriginBackupStore.ActiveProfile p = targets.get(i);
                SimAuditInfo after = findBySubId(afterList, p.subId);
                if (after == null) after = SimInspector.inspectSimBasic(context, p.slotIndex, p.subId);
                int score = after.getSimStealthScore();

                String simTag = "SIM" + (p.slotIndex + 1) + " " + p.iso
                        + (p.carrier.isEmpty() ? "" : ("·" + p.carrier)) + "(" + score + "/6)";
                if (summarySb.length() > 0) summarySb.append(" / ");
                summarySb.append(simTag);

                List<String> notes = new ArrayList<>();
                if (resArr != null && i < resArr.length()) {
                    JSONObject rItem = resArr.optJSONObject(i);
                    if (rItem != null) notes = jsonArrayToList(rItem.optJSONArray("notes"));
                }
                if (detailSb.length() > 0) detailSb.append("\n\n");
                detailSb.append(L.f("[SIM %1$d · sub=%2$d]\n", "[الشريحة %1$d · sub=%2$d]\n",
                                p.slotIndex + 1, p.subId))
                        .append(PrivRunner.buildSingleReport(p.subId, notes, befores.get(i), after, true));
            }

            long elapsed = System.currentTimeMillis() - t0;
            String title = ok
                    ? (partial
                    ? L.f("Partially auto-restored (%1$d/%2$d SIMs)", "تمت الاستعادة التلقائية جزئياً (%1$d/%2$d شريحة)", okCount, totalCount)
                    : L.t("Configuration auto-restored via Root", "تمت الاستعادة التلقائية للإعدادات عبر Root"))
                    : L.t("Auto-restore failed", "فشلت الاستعادة التلقائية");
            String msg = ok ? ("Root · " + summarySb) : firstErr;
            if (ok) {
                LogStore.ok(L.f("==== SIM Air [ROOT] auto-restore complete (%1$d/%2$d SIMs, %3$dms): %4$s ====",
                        "==== SIM Air [ROOT] اكتملت الاستعادة التلقائية (%1$d/%2$d شريحة، %3$dms): %4$s ====",
                        okCount, totalCount, elapsed, summarySb.toString()));
            } else {
                LogStore.err(L.f("==== SIM Air [ROOT] auto-restore failed (%1$dms): %2$s ====",
                        "==== SIM Air [ROOT] فشلت الاستعادة التلقائية (%1$dms): %2$s ====", elapsed, firstErr), null);
            }
            return new StealthResult(ok, partial, false, targets.get(0).subId, title, msg, detailSb.toString().trim(), elapsed);
        } catch (Throwable t) {
            LogStore.err(L.t("Root batch auto-restore error", "حدث خطأ في الاستعادة التلقائية الجماعية عبر Root"), t);
            return new StealthResult(false, false, false, targets.get(0).subId,
                    L.t("Auto-restore failed", "فشلت الاستعادة التلقائية"),
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t), System.currentTimeMillis() - t0);
        }
    }

    public static StealthResult resetStealth(Context context, SimAuditInfo sim) {
        long t0 = System.currentTimeMillis();
        L.init(context);
        LogStore.init(context);
        ensureHiddenApiBypass();
        if (sim == null || sim.subId <= 0) {
            return new StealthResult(false, false, true, -1,
                    L.t("No valid SIM selected", "لم يتم اختيار شريحة صالحة"),
                    L.t("Please select the SIM slot to restore first", "يرجى اختيار فتحة الشريحة المراد استعادتها أولاً"),
                    "", 0);
        }
        ChannelStatus ch = inspectChannelStatus(context, false, false);
        if (!ch.isRootActive() && !ch.isShizukuActive()) {
            return new StealthResult(false, false, true, sim.subId,
                    L.t("Restore failed", "فشلت الاستعادة"),
                    ch.selectedMode == PrivMode.ROOT
                    ? L.t("Please grant Root permission first", "يرجى منح إذن Root أولاً")
                    : L.t("Please start and authorize Shizuku first", "يرجى بدء Shizuku ومنحه الإذن أولاً"),
                    "",
                    System.currentTimeMillis() - t0);
        }

        // Only after the privilege channel is confirmed ready, clear the auto-restore
        // guard and mark the manual-restore cooldown, so a failure cannot delete the
        // guarded configuration by mistake
        OriginBackupStore.clearActiveProfile(context, sim.subId);
        AutoRestoreManager.notifyManualReset(context, sim.subId);
        OriginBackupStore.OriginSnapshot backup = OriginBackupStore.getBackup(context, sim.subId);
        String lastIso = OriginBackupStore.getLastIso(context, sim.subId);
        String lastCarrier = OriginBackupStore.getLastCarrier(context, sim.subId);
        String lastMccMnc = OriginBackupStore.getLastMccMnc(context, sim.subId);

        if (ch.isRootActive()) {
            try {
                return resetStealthViaRoot(context, sim, backup, lastIso, lastCarrier, lastMccMnc, t0);
            } finally {
                AutoRestoreManager.notifyManualReset(context, sim.subId);
            }
        }

        Bundle args = new Bundle();
        args.putInt("action", PrivRunner.ACTION_RESET);
        args.putInt("subId", sim.subId);
        args.putInt("slotIndex", sim.slotIndex);
        args.putString("origSimOp", backup.origSimOp);
        args.putString("origSimIso", backup.origSimIso);
        args.putString("origSimName", backup.origSimName);
        args.putString("origDisplayName", backup.origDisplayName);
        args.putString("origSubCarrier", backup.origSubCarrier);
        args.putString("origNetName", backup.origNetName);
        args.putString("origCarrierIdName", backup.origCarrierIdName);
        args.putString("lastIso", lastIso);
        args.putString("lastCarrier", lastCarrier);
        args.putString("lastMccMnc", lastMccMnc);

        Bundle res;
        try {
            res = runInstrumentation(context, args);
        } finally {
            AutoRestoreManager.notifyManualReset(context, sim.subId);
        }
        long elapsed = res != null ? res.getLong("elapsedMs", System.currentTimeMillis() - t0) : (System.currentTimeMillis() - t0);
        if (res == null) {
            LogStore.err(L.f("Restore failed: instrumentation returned no result (sub=%1$d)",
                    "فشلت الاستعادة: لم تُرجع Instrumentation أي نتيجة (sub=%1$d)", sim.subId), null);
            return new StealthResult(false, false, true, sim.subId,
                    L.t("Restore failed", "فشلت الاستعادة"),
                    L.t("The privileged run returned no result. Please check the Shizuku status",
                    "لم تُرجع العملية ذات الصلاحيات أي نتيجة. يرجى التحقق من حالة Shizuku"),
                    "", elapsed);
        }

        boolean ok = res.getBoolean("ok", false);
        boolean partial = res.getBoolean("partial", false);
        String msg = res.getString("msg", ok ? L.t("Restored", "تمت الاستعادة")
                : L.t("Restore failed", "فشلت الاستعادة"));
        String detail = res.getString("detail", "");
        if (ok) {
            String title = partial
                    ? L.f("SIM %1$d restore partially applied", "طُبّقت استعادة الشريحة %1$d جزئياً", sim.getSlotNumber())
                    : L.f("Restored SIM %1$d original configuration", "تمت استعادة الإعدادات الأصلية للشريحة %1$d", sim.getSlotNumber());
            return new StealthResult(true, partial, true, sim.subId, title, msg, detail, elapsed);
        } else {
            return new StealthResult(false, false, true, sim.subId,
                    L.f("Restore failed (SIM %1$d)", "فشلت الاستعادة (الشريحة %1$d)", sim.getSlotNumber()),
                    msg, detail, elapsed);
        }
    }

    private static StealthResult resetStealthViaRoot(
            Context context,
            SimAuditInfo sim,
            OriginBackupStore.OriginSnapshot backup,
            String lastIso,
            String lastCarrier,
            String lastMccMnc,
            long t0
    ) {
        SimAuditInfo before = SimInspector.inspectSim(context, sim.slotIndex, sim.subId);
        LogStore.info(L.f("==== SIM Air [ROOT] restore started action=RESET sub=%1$d slot=%2$d ====",
                "==== SIM Air [ROOT] بدء الاستعادة action=RESET sub=%1$d slot=%2$d ====", sim.subId, sim.slotIndex));
        LogStore.audit("BEFORE " + before.toAuditLine());

        try {
            JSONObject req = new JSONObject();
            req.put("cmd", "reset");
            req.put("subId", sim.subId);
            req.put("slotIndex", sim.slotIndex);
            req.put("origSimOp", backup.origSimOp);
            req.put("origSimIso", backup.origSimIso);
            req.put("origSimName", backup.origSimName);
            req.put("origDisplayName", backup.origDisplayName);
            req.put("origSubCarrier", backup.origSubCarrier);
            req.put("origNetName", backup.origNetName);
            req.put("origCarrierIdName", backup.origCarrierIdName);
            req.put("lastIso", lastIso);
            req.put("lastCarrier", lastCarrier);
            req.put("lastMccMnc", lastMccMnc);
            req.put("beforeSimOp", before.simOperator);
            req.put("beforeSimIso", before.simCountryIso);
            req.put("beforeSimName", before.simOperatorName);
            req.put("beforeNetOp", before.networkOperator);
            req.put("beforeNetIso", before.networkCountryIso);
            req.put("beforeNetName", before.networkOperatorName);
            req.put("beforeOverrideCar", before.overrideCarrier);

            JSONObject resp = RootShell.callRootMain(context, req, 25_000L);
            if (resp == null) {
                long elapsed = System.currentTimeMillis() - t0;
                return new StealthResult(false, false, true, sim.subId,
                        L.f("Restore failed (SIM %1$d)", "فشلت الاستعادة (الشريحة %1$d)", sim.getSlotNumber()),
                        L.t("The Root privileged process returned no result. Please check the superuser grant status",
                        "لم تُرجع عملية Root ذات الصلاحيات أي نتيجة. يرجى التحقق من حالة منح المستخدم الفائق"),
                        "",
                        elapsed);
            }

            boolean coreOk = resp.optBoolean("ok", false);
            boolean partial = resp.optBoolean("partial", false);
            int okLayers = resp.optInt("okLayers", 0);
            int totalLayers = resp.optInt("totalLayers", 0);
            String coreErr = resp.optString("coreErr",
                    resp.optString("msg", L.t("Restore failed", "فشلت الاستعادة")));
            String restoreIso = resp.optString("restoreIso", "").trim();
            String restoreOp = resp.optString("restoreOp", "").trim();
            boolean neutralized = resp.optBoolean("neutralized", false);
            List<String> notes = jsonArrayToList(resp.optJSONArray("notes"));
            for (String n : notes) {
                LogStore.info("[ROOT] " + n);
            }

            SimAuditInfo after = waitForRefreshFastThenFull(
                    context, sim.slotIndex, sim.subId, PrivRunner.ACTION_RESET,
                    restoreIso, restoreOp, !restoreOp.isEmpty());
            LogStore.audit("AFTER  " + after.toAuditLine());
            long elapsed = System.currentTimeMillis() - t0;

            boolean isoVerified = restoreIso.isEmpty() || restoreIso.equalsIgnoreCase(after.simCountryIso);
            boolean opVerified = restoreOp.isEmpty() || restoreOp.equals(after.simOperator);
            boolean ovStillForeign = !after.overrideIso.isEmpty()
                    && !restoreIso.isEmpty()
                    && !after.overrideIso.equalsIgnoreCase(restoreIso);
            if (!isoVerified) {
                notes.add(L.f("! [Country code check] Current country code is still %1$s (expected %2$s). "
                        + "Toggle airplane mode for 3 seconds or restart the phone to force a baseband cache refresh",
                        "! [التحقق من رمز الدولة] رمز الدولة الحالي ما يزال %1$s (المتوقع %2$s). "
                        + "فعّل وضع الطيران 3 ثوانٍ ثم عطّله أو أعد تشغيل الهاتف لفرض تحديث ذاكرة النطاق الأساسي",
                        after.simCountryIso.isEmpty() ? "—" : after.simCountryIso,
                        restoreIso.toUpperCase(Locale.ROOT)));
            } else if (!restoreIso.isEmpty()) {
                notes.add(L.f("✓ [Country code check] SIM country code confirmed restored to %1$s",
                        "✓ [التحقق من رمز الدولة] تم التأكد من استعادة رمز دولة الشريحة إلى %1$s",
                        after.simCountryIso.toUpperCase(Locale.ROOT)));
            }
            if (!opVerified) {
                notes.add(L.f("! [Code check] Current SIM code is still %1$s (expected %2$s)",
                        "! [التحقق من الرمز] رمز الشريحة الحالي ما يزال %1$s (المتوقع %2$s)",
                        after.simOperator.isEmpty() ? "—" : after.simOperator, restoreOp));
            }

            if (coreOk && isoVerified && opVerified && !after.hasOverride()) {
                OriginBackupStore.saveVerifiedOrigin(
                        context, sim.subId,
                        after.simOperator, after.simCountryIso,
                        after.simOperatorName, after.subDisplayName);
            } else if (coreOk && isoVerified && !after.hasOverride()) {
                OriginBackupStore.backupIfAbsent(context, after);
            }

            boolean coreVerified = coreOk && isoVerified && opVerified && !ovStillForeign;
            boolean finalPartial = coreOk && (!isoVerified || !opVerified || ovStillForeign);
            String report = PrivRunner.buildSingleReport(sim.subId, notes, before, after, true);
            String msg;
            if (!coreOk) {
                msg = coreErr;
            } else if (!isoVerified) {
                msg = L.f("Root override cleared, but the country code is still %1$s (toggle airplane mode for 3 seconds)",
                        "أزال Root التجاوز، لكن رمز الدولة ما يزال %1$s (فعّل وضع الطيران 3 ثوانٍ ثم عطّله)",
                        after.simCountryIso.toUpperCase(Locale.ROOT));
            } else {
                msg = L.f("Root country code restored to %1$s · completed %2$d/%3$d layers%4$s",
                        "استعاد Root رمز الدولة إلى %1$s · أكمل %2$d/%3$d طبقة%4$s",
                        after.simCountryIso.toUpperCase(Locale.ROOT), okLayers, totalLayers,
                        neutralized ? L.t(" (system residue neutralized)", " (تم تحييد بقايا النظام)") : "");
            }

            if (coreOk) {
                String title = finalPartial
                        ? L.f("SIM %1$d restore partially applied", "طُبّقت استعادة الشريحة %1$d جزئياً", sim.getSlotNumber())
                        : L.f("Restored SIM %1$d original configuration", "تمت استعادة الإعدادات الأصلية للشريحة %1$d", sim.getSlotNumber());
                if (coreVerified) {
                    LogStore.ok(L.f("==== SIM Air [ROOT] restore complete (%1$d/%2$d layers, iso=%3$s, %4$dms) ====",
                            "==== SIM Air [ROOT] اكتملت الاستعادة (%1$d/%2$d طبقة، iso=%3$s، %4$dms) ====",
                            okLayers, totalLayers, after.simCountryIso, elapsed));
                } else {
                    LogStore.warn(L.f("==== SIM Air [ROOT] restore partially applied (%1$d/%2$d layers, iso=%3$s != %4$s, ovIso=%5$s, %6$dms) ====",
                            "==== SIM Air [ROOT] طُبّقت الاستعادة جزئياً (%1$d/%2$d طبقة، iso=%3$s != %4$s، ovIso=%5$s، %6$dms) ====",
                            okLayers, totalLayers, after.simCountryIso, restoreIso, after.overrideIso, elapsed));
                }
                return new StealthResult(true, finalPartial, true, sim.subId, title, msg, report, elapsed);
            } else {
                LogStore.err(L.f("==== SIM Air [ROOT] restore failed (%1$dms): %2$s ====",
                        "==== SIM Air [ROOT] فشلت الاستعادة (%1$dms): %2$s ====", elapsed, coreErr), null);
                return new StealthResult(false, false, true, sim.subId,
                        L.f("Restore failed (SIM %1$d)", "فشلت الاستعادة (الشريحة %1$d)", sim.getSlotNumber()),
                        msg, report, elapsed);
            }
        } catch (Throwable t) {
            LogStore.err(L.t("Root restore error", "حدث خطأ في استعادة Root"), t);
            return new StealthResult(false, false, true, sim.subId,
                    L.f("Restore failed (SIM %1$d)", "فشلت الاستعادة (الشريحة %1$d)", sim.getSlotNumber()),
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    String.valueOf(t),
                    System.currentTimeMillis() - t0);
        }
    }

    /**
     * In Root mode, first poll quickly with the zero-cost TelephonyManager while
     * waiting for the system to refresh, then do one full Root audit read-back
     * once applied, avoiding repeated su forks inside the polling loop.
     */
    private static SimAuditInfo waitForRefreshFastThenFull(
            Context context,
            int slotIndex,
            int subId,
            int action,
            String targetIso,
            String targetMccMnc,
            boolean deepMode
    ) {
        int maxAttempts = (action == PrivRunner.ACTION_RESET) ? 14 : 10;
        for (int i = 0; i < maxAttempts; i++) {
            try { Thread.sleep(150L); } catch (InterruptedException ignored) {}
            SimAuditInfo quick = SimInspector.inspectSimBasic(context, slotIndex, subId);
            boolean isoMatch = targetIso == null || targetIso.isEmpty()
                    || targetIso.equalsIgnoreCase(quick.simCountryIso);
            boolean opMatch = !deepMode || targetMccMnc == null || targetMccMnc.isEmpty()
                    || targetMccMnc.equals(quick.simOperator);
            if (isoMatch && opMatch) {
                if (action == PrivRunner.ACTION_RESET) {
                    try { Thread.sleep(150L); } catch (InterruptedException ignored) {}
                }
                break;
            }
        }
        return SimInspector.inspectSim(context, slotIndex, subId);
    }

    private static SimAuditInfo findBySubId(List<SimAuditInfo> list, int subId) {
        if (list == null) return null;
        for (SimAuditInfo s : list) {
            if (s != null && s.subId == subId) return s;
        }
        return null;
    }

    private static List<String> jsonArrayToList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static Bundle runInstrumentation(Context context, Bundle args) {
        synchronized (INSTR_LOCK) {
            final CountDownLatch latch = new CountDownLatch(1);
            final Bundle[] holder = new Bundle[1];

            IInstrumentationWatcher watcher = new IInstrumentationWatcher.Stub() {
                @Override
                public void instrumentationStatus(ComponentName name, int resultCode, Bundle results) {}

                @Override
                public void instrumentationFinished(ComponentName name, int resultCode, Bundle results) {
                    holder[0] = results;
                    latch.countDown();
                }
            };

            try {
                Object am = activityManager();
                Method startInstr = am.getClass().getMethod(
                        "startInstrumentation",
                        ComponentName.class,
                        String.class,
                        int.class,
                        Bundle.class,
                        IInstrumentationWatcher.class,
                        IUiAutomationConnection.class,
                        int.class,
                        String.class
                );
                ComponentName cn = new ComponentName(context.getPackageName(), INSTRUMENTATION);
                UiAutomationConnection uac = new UiAutomationConnection();
                int userId = Process.myUid() / 100000;

                // Prefer INSTR_FLAG_NO_RESTART (8): never kills the host process, zero crash/restart
                boolean started = Boolean.TRUE.equals(
                        startInstr.invoke(am, cn, null, INSTR_FLAG_NO_RESTART, args, watcher, uac, userId, null));
                if (!started) {
                    LogStore.warn(L.t("INSTR_FLAG_NO_RESTART rejected by the system; falling back to normal mode (flags=0)",
                            "رفض النظام INSTR_FLAG_NO_RESTART؛ يتم الرجوع إلى الوضع العادي (flags=0)"));
                    started = Boolean.TRUE.equals(
                            startInstr.invoke(am, cn, null, 0, args, watcher, new UiAutomationConnection(), userId, null));
                }
                if (!started) {
                    Bundle err = new Bundle();
                    err.putBoolean("ok", false);
                    err.putString("msg", L.t("startInstrumentation was rejected by the system (make sure Shizuku is running and authorized)",
                            "رفض النظام startInstrumentation (تأكد من تشغيل Shizuku ومنحه الإذن)"));
                    return err;
                }

                if (!latch.await(25L, TimeUnit.SECONDS)) {
                    Bundle err = new Bundle();
                    err.putBoolean("ok", false);
                    err.putString("msg", L.t("Timed out (25s). Please check the Shizuku service status",
                            "انتهت المهلة (25 ثانية). يرجى التحقق من حالة خدمة Shizuku"));
                    return err;
                }
                // Leave 120ms for AMS to finish ActiveInstrumentation cleanup,
                // preventing back-to-back call races
                try { Thread.sleep(120L); } catch (InterruptedException ignored) {}
                return holder[0];
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                LogStore.err(L.t("startInstrumentation call failed", "فشل استدعاء startInstrumentation"), cause);
                Bundle err = new Bundle();
                err.putBoolean("ok", false);
                err.putString("msg", cause.getClass().getSimpleName() + ": " + cause.getMessage());
                err.putString("detail", String.valueOf(cause));
                return err;
            }
        }
    }
}
