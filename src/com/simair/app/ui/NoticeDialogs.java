package com.simair.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.simair.app.core.AppMeta;
import com.simair.app.i18n.L;

/**
 * Apple HIG style contextual notice dialogs:
 * 1) network display name could not be changed (fixes + impact);
 * 2) China Broadnet 5G-to-4G downgrade warning for deep override;
 * 3) Shevery repository guide when no Shizuku permission is detected.
 */
public final class NoticeDialogs {

    private NoticeDialogs() {}

    /**
     * Shown when the network display name (getNetworkOperatorName) did not
     * change after applying masking.
     */
    public static void showNetworkNameUnchangedDialog(
            final Context context,
            String currentNetName,
            String targetCarrier,
            boolean deepModeEnabled,
            String brandOverrideErr,
            final Runnable onEnableDeepAndRetry
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = createScrim(context, pal);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = createCard(context, pal);

        // Top icon and title
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = AppleIcons.squircleBadge(context, pal.warn, AppleIcons.Kind.WARN_TRIANGLE, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        bLp.setMarginEnd(UiKit.dp(context, 12));
        header.addView(badge, bLp);

        LinearLayout hTexts = new LinearLayout(context);
        hTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText(L.t("Network display name unchanged", "لم يتغيّر اسم عرض الشبكة"));
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        hTexts.addView(titleTv);

        String curShow = (currentNetName == null || currentNetName.trim().isEmpty())
                ? L.t("original carrier", "المشغّل الأصلي") : currentNetName.trim();
        String tgtShow = (targetCarrier == null || targetCarrier.trim().isEmpty())
                ? L.t("target carrier", "المشغّل المستهدف") : targetCarrier.trim();
        TextView subTv = new TextView(context);
        subTv.setText(L.f("Still showing \u201c%1$s\u201d \u00b7 target \u201c%2$s\u201d",
                "ما زال يعرض «%1$s» \u00b7 الهدف «%2$s»", curShow, tgtShow));
        subTv.setTextSize(12f);
        subTv.setTextColor(pal.warn);
        subTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(context, 2.5f);
        hTexts.addView(subTv, sLp);

        header.addView(hTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        // Reason summary
        TextView reasonTv = new TextView(context);
        String reason = L.t("Some custom systems (HyperOS / ColorOS / OriginOS / HarmonyOS, etc.) or modem drivers display the PLMN/NITZ name broadcast by the physical cell tower directly, bypassing CarrierConfig or rejecting the brand-layer override.",
                "بعض الأنظمة المعدّلة (HyperOS / ColorOS / OriginOS / HarmonyOS وغيرها) أو برامج المودم تعرض اسم PLMN/NITZ الذي يبثّه برج الخلية الفعلي مباشرة، متجاوزة CarrierConfig أو رافضة تجاوز طبقة العلامة.");
        if (brandOverrideErr != null && !brandOverrideErr.trim().isEmpty()) {
            reason += L.f("\nSystem feedback: %1$s", "\nردّ النظام: %1$s", brandOverrideErr.trim());
        }
        reasonTv.setText(reason);
        reasonTv.setTextSize(12.2f);
        reasonTv.setLineSpacing(UiKit.dp(context, 2.5f), 1f);
        reasonTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = UiKit.dp(context, 12);
        card.addView(reasonTv, rLp);

        // Scrollable middle area (fixes + impact)
        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        // Section 1: fixes
        LinearLayout fixBox = createSectionBox(context, pal, pal.surfaceAlt, 0);
        fixBox.addView(makeBlockHeader(context, pal, L.t("How to fix it", "الحل"), pal.accentText, pal.accentSoft,
                L.t("Try in order", "جرّب بالترتيب")));
        addNumberedPoint(context, pal, fixBox, "1",
                L.t("Toggle airplane mode for 3\u20135 seconds", "فعّل وضع الطيران ثم أوقفه بعد 3\u20135 ثوانٍ"),
                L.t("Forces the modem and the system carrier-display parser to reload; on some models the name syncs to the target as soon as signal returns.",
                        "يجبر المودم ومحلّل عرض المشغّل في النظام على إعادة التحميل؛ وفي بعض الطرازات يتزامن الاسم مع الهدف فور عودة الإشارة."),
                pal.accentText, pal.accentSoft);
        addNumberedPoint(context, pal, fixBox, "2",
                L.t("Enable Deep Stealth Mode and re-apply", "فعّل «وضع الإخفاء العميق» وأعد التطبيق"),
                L.t("Also overrides the SIM-level MCC/MNC and CarrierId; some systems only allow the display-name override when the underlying codes match.",
                        "يتجاوز أيضاً MCC/MNC وCarrierId على مستوى الشريحة؛ وبعض الأنظمة لا تسمح بتجاوز اسم العرض إلا عند تطابق الرموز الأساسية."),
                pal.accentText, pal.accentSoft);
        addNumberedPoint(context, pal, fixBox, "3",
                L.t("Use Airplane mode + Wi-Fi to clear it fully", "استخدم «وضع الطيران + Wi-Fi» للمسح الكامل"),
                L.t("Disconnects the physical cell-tower broadcast, instantly clearing the network display name and tower country code for maximum stealth.",
                        "يفصل بث برج الخلية الفعلي، فيُمسح اسم عرض الشبكة ورمز دولة البرج فوراً لأقصى قدر من الإخفاء."),
                pal.accentText, pal.accentSoft);
        addNumberedPoint(context, pal, fixBox, "4",
                L.t("On rooted devices, switch to Native Root mode", "في الأجهزة ذات Root، بدّل إلى «وضع Root الأصلي»"),
                L.t("A direct UID 0 connection has higher Telephony interface privileges than Shizuku; on some models the brand layer can be written successfully under Root.",
                        "الاتصال المباشر بصفة UID 0 يتمتع بصلاحيات واجهة Telephony أعلى من Shizuku؛ وفي بعض الطرازات يمكن كتابة طبقة العلامة بنجاح مع Root."),
                pal.accentText, pal.accentSoft);
        content.addView(fixBox);

        // Section 2: impact
        LinearLayout impactBox = createSectionBox(context, pal,
                UiKit.withAlpha(pal.ok, pal.dark ? 0x1A : 0x10),
                UiKit.withAlpha(pal.ok, pal.dark ? 0x45 : 0x2A));
        LinearLayout.LayoutParams impLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        impLp.topMargin = UiKit.dp(context, 10);
        impactBox.addView(makeBlockHeader(context, pal, L.t("Does it matter?", "هل لذلك تأثير؟"), pal.ok, pal.okSoft,
                L.t("Core features unaffected", "المزايا الأساسية لا تتأثر")));

        addBulletPoint(context, pal, impactBox, pal.ok,
                L.t("No real impact on the vast majority of apps (95%+)", "لا تأثير حقيقي على الغالبية العظمى من التطبيقات (95%+)"),
                L.t("Apps such as TikTok, ChatGPT, Gemini, Claude and the Play Store mainly read the SIM country code, MCC/MNC, SIM carrier name and Carrier ID to judge region. As long as those core items are green on the radar card, everything works normally.",
                        "تطبيقات مثل TikTok وChatGPT وGemini وClaude ومتجر Play تقرأ أساساً رمز دولة الشريحة وMCC/MNC واسم مشغّل الشريحة وCarrier ID لتحديد المنطقة. وما دامت هذه العناصر الأساسية خضراء في بطاقة الرادار، فكل شيء يعمل طبيعياً."));
        addBulletPoint(context, pal, impactBox, pal.warn,
                L.t("Only these minor cases", "فقط هذه الحالات البسيطة"),
                L.t("The status bar / lock screen may still show the original carrier name; for the very few strict risk-control apps that also check the network display name (getNetworkOperatorName), use Airplane mode + Wi-Fi to avoid it completely.",
                        "قد يظل شريط الحالة / شاشة القفل يعرض اسم المشغّل الأصلي؛ وللعدد القليل جداً من تطبيقات التحكم الصارم بالمخاطر التي تتحقق أيضاً من اسم عرض الشبكة (getNetworkOperatorName)، استخدم وضع الطيران + Wi-Fi لتجنّب ذلك تماماً."));
        content.addView(impactBox, impLp);

        sv.addView(content);
        final int maxScrollH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.46f);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.topMargin = UiKit.dp(context, 12);
        svLp.bottomMargin = UiKit.dp(context, 14);
        card.addView(sv, svLp);
        clampScrollHeight(sv, maxScrollH);

        // Bottom button row
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        if (!deepModeEnabled && onEnableDeepAndRetry != null) {
            TextView retryBtn = makeActionButton(context, pal, L.t("Enable deep & retry", "تفعيل العميق وإعادة المحاولة"), pal.accentText,
                    UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0));
            retryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    safeDismiss(dialog);
                    onEnableDeepAndRetry.run();
                }
            });
            LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rtLp.setMarginEnd(UiKit.dp(context, 10));
            btnRow.addView(retryBtn, rtLp);
        }

        TextView okBtn = makeActionButton(context, pal, L.t("Got it", "فهمت"), 0xFFFFFFFF,
                UiKit.primaryGradientPill(context, pal));
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
            }
        });
        btnRow.addView(okBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(btnRow);

        presentCenteredDialog(context, dialog, root, scrim, card, 386);
    }

    /**
     * Warning shown to China Broadnet users when Deep Stealth Mode would
     * downgrade 5G to 4G.
     */
    public static void showBroadnet5gWarningDialog(
            final Context context,
            boolean fromApply,
            final Runnable onUseCompatMode,
            final Runnable onConfirmDeep
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = createScrim(context, pal);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = createCard(context, pal);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = AppleIcons.squircleBadge(context, pal.warn, AppleIcons.Kind.SIGNAL, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        bLp.setMarginEnd(UiKit.dp(context, 12));
        header.addView(badge, bLp);

        LinearLayout hTexts = new LinearLayout(context);
        hTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText(L.t("Broadnet deep-override warning", "تنبيه التجاوز العميق لشريحة Broadnet"));
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        hTexts.addView(titleTv);

        TextView pill = new TextView(context);
        pill.setText(L.t("China Broadnet (46015) \u00b7 5G will drop to 4G",
                "China Broadnet (46015) \u00b7 سينخفض 5G إلى 4G"));
        pill.setTextSize(11.5f);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        pill.setTextColor(pal.warn);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = UiKit.dp(context, 2.5f);
        hTexts.addView(pill, pLp);

        header.addView(hTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        // Core warning box
        LinearLayout warnBox = createSectionBox(context, pal,
                UiKit.withAlpha(pal.warn, pal.dark ? 0x22 : 0x14),
                UiKit.withAlpha(pal.warn, pal.dark ? 0x55 : 0x36));
        LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wbLp.topMargin = UiKit.dp(context, 14);

        TextView warnText = new TextView(context);
        warnText.setText(L.t("A China Broadnet SIM was detected. After Deep Stealth Mode overrides the underlying MCC/MNC and CarrierId, China Broadnet 5G will be downgraded to 4G.",
                "تم اكتشاف شريحة China Broadnet. بعد أن يتجاوز وضع الإخفاء العميق MCC/MNC وCarrierId الأساسيين، سينخفض 5G لدى China Broadnet إلى 4G."));
        warnText.setTextSize(13.2f);
        warnText.setLineSpacing(UiKit.dp(context, 3), 1f);
        warnText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        warnText.setTextColor(pal.textPrimary);
        warnBox.addView(warnText);
        card.addView(warnBox, wbLp);

        // Details and recovery options
        LinearLayout detailBox = createSectionBox(context, pal, pal.surfaceAlt, 0);
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbLp.topMargin = UiKit.dp(context, 10);
        dbLp.bottomMargin = UiKit.dp(context, 16);

        addBulletPoint(context, pal, detailBox, pal.ok,
                L.t("Calls and 4G data stay normal", "المكالمات وبيانات 4G تبقى طبيعية"),
                L.t("Only 5G drops to 4G; everyday voice calls, SMS and 4G mobile data are unaffected.",
                        "ينخفض 5G فقط إلى 4G؛ والمكالمات الصوتية اليومية والرسائل وبيانات 4G لا تتأثر."));
        addBulletPoint(context, pal, detailBox, pal.accentText,
                L.t("Keeping or restoring Broadnet 5G", "الحفاظ على 5G لدى Broadnet أو استعادته"),
                L.t("To keep Broadnet 5G, use Compatibility Mode instead (deep override off, original MCC/MNC kept); after using deep mode, tap Restore at the bottom to get 5G back.",
                        "للحفاظ على 5G لدى Broadnet، استخدم «وضع التوافق» بدلاً من ذلك (إيقاف التجاوز العميق والإبقاء على MCC/MNC الأصليين)؛ وبعد استخدام الوضع العميق، اضغط «الاستعادة» في الأسفل لاسترجاع 5G."));
        card.addView(detailBox, dbLp);

        // Bottom dual buttons
        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView compatBtn = makeActionButton(context, pal,
                fromApply ? L.t("Use Compatibility Mode", "استخدام وضع التوافق")
                        : L.t("Stay in Compatibility Mode", "البقاء في وضع التوافق"),
                pal.accentText,
                UiKit.rippleRoundRect(context, pal.accentSoft, pal.ripple, 16, 0, 0));
        final boolean[] decided = {false};
        compatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                decided[0] = true;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onUseCompatMode != null) onUseCompatMode.run();
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.setMarginEnd(UiKit.dp(context, 10));
        btnRow.addView(compatBtn, cLp);

        TextView deepBtn = makeActionButton(context, pal,
                fromApply ? L.t("Continue deep override", "متابعة التجاوز العميق")
                        : L.t("Enable anyway", "التفعيل على أي حال"),
                0xFFFFFFFF,
                UiKit.rippleRoundRect(context, pal.warn, 0x33FFFFFF, 16, 0, 0));
        deepBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                decided[0] = true;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onConfirmDeep != null) onConfirmDeep.run();
            }
        });
        btnRow.addView(deepBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(btnRow);

        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                if (!decided[0] && onUseCompatMode != null) {
                    onUseCompatMode.run();
                }
            }
        });

        presentCenteredDialog(context, dialog, root, scrim, card, 380);
    }

    /**
     * Guide to the Shevery repository when no Shizuku permission is detected.
     */
    public static void showShizukuMissingDialog(
            final Context context,
            boolean hasRootEnv,
            final Runnable onOpenShevery,
            final Runnable onCopyShevery,
            final Runnable onSwitchRoot
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(context);
        final View scrim = createScrim(context, pal);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout card = createCard(context, pal);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = AppleIcons.squircleBadge(context, 0xFF5856D6, AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 38, 11);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38));
        bLp.setMarginEnd(UiKit.dp(context, 12));
        header.addView(badge, bLp);

        LinearLayout hTexts = new LinearLayout(context);
        hTexts.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(context);
        titleTv.setText(L.t("No Shizuku permission detected", "لم يتم اكتشاف إذن Shizuku"));
        titleTv.setTextSize(18.5f);
        titleTv.setTypeface(UiKit.boldTypeface(700));
        titleTv.setTextColor(pal.textPrimary);
        hTexts.addView(titleTv);

        TextView subTv = new TextView(context);
        subTv.setText(L.t("Use Shevery (an enhanced Shizuku alternative) to run without Root",
                "استخدم Shevery (بديل Shizuku المحسّن) للتشغيل بلا Root"));
        subTv.setTextSize(12f);
        subTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(context, 2);
        hTexts.addView(subTv, sLp);

        header.addView(hTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        LinearLayout repoBox = createSectionBox(context, pal, pal.surfaceAlt, 0);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = UiKit.dp(context, 14);
        rbLp.bottomMargin = UiKit.dp(context, 14);

        TextView repoTitle = new TextView(context);
        repoTitle.setText(L.t("Shevery open-source repository (GitHub)", "مستودع Shevery مفتوح المصدر (GitHub)"));
        repoTitle.setTextSize(13f);
        repoTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        repoTitle.setTextColor(pal.textPrimary);
        repoBox.addView(repoTitle);

        TextView repoUrl = new TextView(context);
        repoUrl.setText(AppMeta.SHEVERY_REPO_URL);
        repoUrl.setTextSize(12.2f);
        repoUrl.setTypeface(Typeface.MONOSPACE);
        repoUrl.setTextColor(pal.accentText);
        repoUrl.setTextIsSelectable(true);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = UiKit.dp(context, 4);
        repoBox.addView(repoUrl, uLp);

        TextView repoDesc = new TextView(context);
        repoDesc.setText(L.t("Shevery is fully compatible with the Shizuku protocol and deeply adapted to Android 16/17 wireless debugging. Install and start it, grant SIM Air permission, and you can modify the SIM without a trace.",
                "يتوافق Shevery تماماً مع بروتوكول Shizuku ومتكيّف بعمق مع التصحيح اللاسلكي في Android 16/17. ثبّته وشغّله وامنح SIM Air الإذن لتعديل الشريحة دون أثر."));
        repoDesc.setTextSize(12f);
        repoDesc.setLineSpacing(UiKit.dp(context, 2.5f), 1f);
        repoDesc.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = UiKit.dp(context, 6);
        repoBox.addView(repoDesc, dLp);
        card.addView(repoBox, rbLp);

        // Primary button: open the Shevery repository
        TextView openBtn = makeActionButton(context, pal, L.t("Open the Shevery GitHub repository", "فتح مستودع Shevery على GitHub"), 0xFFFFFFFF,
                UiKit.primaryGradientPill(context, pal));
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onOpenShevery != null) onOpenShevery.run();
            }
        });
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        oLp.bottomMargin = UiKit.dp(context, 9);
        card.addView(openBtn, oLp);

        // Secondary row: copy link + (switch to Root / close)
        LinearLayout subRow = new LinearLayout(context);
        subRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView copyBtn = makeActionButton(context, pal, L.t("Copy repository link", "نسخ رابط المستودع"), pal.textPrimary,
                UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, 0, 0));
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                safeDismiss(dialog);
                if (onCopyShevery != null) onCopyShevery.run();
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cpLp.setMarginEnd(UiKit.dp(context, 8));
        subRow.addView(copyBtn, cpLp);

        if (hasRootEnv && onSwitchRoot != null) {
            TextView rootBtn = makeActionButton(context, pal, L.t("Use native Root instead", "استخدام Root الأصلي بدلاً من ذلك"), pal.ok,
                    UiKit.rippleRoundRect(context, pal.okSoft, pal.ripple, 14, 0, 0));
            rootBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    safeDismiss(dialog);
                    onSwitchRoot.run();
                }
            });
            subRow.addView(rootBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            TextView closeBtn = makeActionButton(context, pal, L.t("Later", "لاحقاً"), pal.textSecondary,
                    UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 14, 0, 0));
            closeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) { safeDismiss(dialog); }
            });
            subRow.addView(closeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(subRow);

        presentCenteredDialog(context, dialog, root, scrim, card, 380);
    }

    // =========================================================================
    //  Internal Apple-style component helpers
    // =========================================================================

    private static View createScrim(Context ctx, UiKit.Palette pal) {
        View scrim = new View(ctx);
        scrim.setBackgroundColor(pal.dark ? 0xA6000000 : 0x5E000000);
        scrim.setAlpha(0f);
        return scrim;
    }

    private static LinearLayout createCard(Context ctx, UiKit.Palette pal) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRect(ctx, pal.surface, 26,
                pal.dark ? 0x26FFFFFF : 0x10000000, 0.7f));
        card.setPadding(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), UiKit.dp(ctx, 18));
        UiKit.applySoftElevation(card, ctx, pal, 24f);
        return card;
    }

    private static LinearLayout createSectionBox(Context ctx, UiKit.Palette pal, int bgColor, int strokeColor) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
        box.setBackground(UiKit.roundRect(ctx, bgColor, 16, strokeColor, strokeColor != 0 ? 0.75f : 0f));
        return box;
    }

    private static LinearLayout makeBlockHeader(
            Context ctx, UiKit.Palette pal, String title, int accentColor, int pillBg, String tag
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(ctx, 8);
        row.setLayoutParams(lp);

        TextView tTv = new TextView(ctx);
        tTv.setText(title);
        tTv.setTextSize(14f);
        tTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tTv.setTextColor(pal.textPrimary);
        row.addView(tTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (tag != null && !tag.isEmpty()) {
            TextView pill = new TextView(ctx);
            pill.setText(tag);
            pill.setTextSize(10.5f);
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pill.setTextColor(accentColor);
            pill.setPadding(UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f), UiKit.dp(ctx, 8), UiKit.dp(ctx, 2.5f));
            pill.setBackground(UiKit.roundRect(ctx, pillBg, 999, 0, 0));
            row.addView(pill);
        }
        return row;
    }

    private static void addNumberedPoint(
            Context ctx, UiKit.Palette pal, LinearLayout parent,
            String num, String head, String desc, int numColor, int numBg
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 1) {
            rLp.topMargin = UiKit.dp(ctx, 8);
        }

        TextView nTv = new TextView(ctx);
        nTv.setText(num);
        nTv.setTextSize(10.5f);
        nTv.setGravity(Gravity.CENTER);
        nTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nTv.setTextColor(numColor);
        nTv.setBackground(UiKit.roundRect(ctx, numBg, 999, 0, 0));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 19), UiKit.dp(ctx, 19));
        nLp.setMarginEnd(UiKit.dp(ctx, 9));
        nLp.topMargin = UiKit.dp(ctx, 1);
        row.addView(nTv, nLp);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView hTv = new TextView(ctx);
        hTv.setText(head);
        hTv.setTextSize(13f);
        hTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hTv.setTextColor(pal.textPrimary);
        texts.addView(hTv);

        TextView dTv = new TextView(ctx);
        dTv.setText(desc);
        dTv.setTextSize(12f);
        dTv.setLineSpacing(UiKit.dp(ctx, 2.2f), 1f);
        dTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = UiKit.dp(ctx, 2);
        texts.addView(dTv, dLp);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, rLp);
    }

    private static void addBulletPoint(
            Context ctx, UiKit.Palette pal, LinearLayout parent,
            int dotColor, String head, String desc
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 0) {
            rLp.topMargin = UiKit.dp(ctx, 7);
        }

        View dot = new View(ctx);
        dot.setBackground(UiKit.circle(dotColor));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(UiKit.dp(ctx, 6.5f), UiKit.dp(ctx, 6.5f));
        dLp.setMarginEnd(UiKit.dp(ctx, 9));
        dLp.topMargin = UiKit.dp(ctx, 6);
        row.addView(dot, dLp);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView hTv = new TextView(ctx);
        hTv.setText(head);
        hTv.setTextSize(13f);
        hTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hTv.setTextColor(pal.textPrimary);
        texts.addView(hTv);

        TextView dTv = new TextView(ctx);
        dTv.setText(desc);
        dTv.setTextSize(12f);
        dTv.setLineSpacing(UiKit.dp(ctx, 2.2f), 1f);
        dTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = UiKit.dp(ctx, 2);
        texts.addView(dTv, tLp);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, rLp);
    }

    private static TextView makeActionButton(
            Context ctx, UiKit.Palette pal, String label, int textColor, android.graphics.drawable.Drawable bg
    ) {
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextSize(14f);
        btn.setSingleLine(true);
        btn.setGravity(Gravity.CENTER);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setTextColor(textColor);
        btn.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 11.5f), UiKit.dp(ctx, 12), UiKit.dp(ctx, 11.5f));
        btn.setBackground(bg);
        UiKit.attachPressBounce(btn, 0.96f);
        return btn;
    }

    private static void clampScrollHeight(final ScrollView sv, final int maxHeightPx) {
        sv.post(new Runnable() {
            @Override
            public void run() {
                if (sv.getHeight() > maxHeightPx) {
                    ViewGroup.LayoutParams lp = sv.getLayoutParams();
                    lp.height = maxHeightPx;
                    sv.setLayoutParams(lp);
                }
            }
        });
    }

    private static void presentCenteredDialog(
            Context ctx, final Dialog dialog, FrameLayout root, View scrim, LinearLayout card, int maxWidthDp
    ) {
        L.applyDirection(root);
        int maxW = Math.min(UiKit.dp(ctx, maxWidthDp),
                ctx.getResources().getDisplayMetrics().widthPixels - UiKit.dp(ctx, 32));
        root.addView(card, new FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { safeDismiss(dialog); }
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            UiKit.applyWindowBlurIfSupported(w, ctx, 22);
        }
        dialog.show();

        scrim.animate().alpha(1f).setDuration(190).start();
        card.setScaleX(0.91f);
        card.setScaleY(0.91f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
                .setInterpolator(new PathInterpolator(0.22f, 1.07f, 0.36f, 1f)).start();
    }

    private static void safeDismiss(Dialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {}
    }
}
