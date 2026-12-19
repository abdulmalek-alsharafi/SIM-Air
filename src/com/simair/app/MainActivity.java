package com.simair.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import com.simair.app.core.AppMeta;
import com.simair.app.core.AutoRestoreManager;
import com.simair.app.core.DeviceEnvDetector;
import com.simair.app.core.LogStore;
import com.simair.app.core.OriginBackupStore;
import com.simair.app.core.SimInspector;
import com.simair.app.core.UpdateChecker;
import com.simair.app.data.RegionCatalog;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import com.simair.app.model.StealthResult;
import com.simair.app.priv.PrivClient;
import com.simair.app.priv.PrivMode;
import com.simair.app.priv.RootShell;
import com.simair.app.ui.AppleIcons;
import com.simair.app.ui.DeviceAdaptSheet;
import com.simair.app.ui.LogSheet;
import com.simair.app.ui.NoticeDialogs;
import com.simair.app.ui.PrivModeSheet;
import com.simair.app.ui.SmoothPickerSheet;
import com.simair.app.ui.UiKit;
import com.simair.app.ui.UpdateSheet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService updateExecutor = Executors.newSingleThreadExecutor();

    private UpdateChecker.CheckResult latestUpdateResult = null;
    private UpdateChecker.CheckResult pendingNewVersionDialogResult = null;
    private boolean autoUpdateCheckedThisSession = false;
    private boolean checkingUpdateNow = false;
    private boolean whatsNewShowing = false;

    private UiKit.Palette pal;
    private boolean busy = false;
    private PrivClient.ChannelStatus channelStatus = new PrivClient.ChannelStatus(
            PrivMode.AUTO, PrivClient.ActiveChannel.NONE, false, false, false, false, "");

    private int lastInsetTop = 0;
    private int lastInsetBottom = 0;

    private List<SimAuditInfo> sims = new ArrayList<>();
    private int selectedSlotIndex = -1;

    // Masking target currently being edited
    private String draftIso = "JP";
    private String draftCarrier = "NTT docomo";
    private String draftShortName = "docomo";
    private String draftMccMnc = "44010";
    private boolean deepStealthMode = true;
    private boolean autoRestoreEnabled = true;
    private boolean autoRestoreAttempted = false;
    private boolean advancedExpanded = false;
    private boolean syncingInputs = false;
    private final Set<Integer> broadnetDeepConfirmedSubs = new HashSet<>();

    // Key UI references
    private FrameLayout rootLayout;
    private LinearLayout topNavWrap;
    private Drawable navBgDrawable;
    private LinearLayout topNavBar;
    private TextView navInlineTitleTv;
    private LinearLayout largeTitleRow;

    private ScrollView mainScrollView;
    private LinearLayout scrollContent;

    private FrameLayout bannerWrap;
    private LinearLayout bannerCard;
    private ImageView bannerIconIv;
    private TextView bannerTitleTv;
    private TextView bannerSubTv;
    private TextView bannerDetailBtn;
    private StealthResult lastResult;

    private LinearLayout shizukuCard;
    private View shizukuDot;
    private TextView shizukuTitleTv;
    private TextView shizukuSubTv;
    private TextView shizukuActionBtn;
    private TextView shizukuReadyTag;
    private LinearLayout shizukuSheveryWrap;

    private FrameLayout simTabsContainer;
    private LinearLayout radarCard;
    private UiKit.StealthRingView stealthRingView;
    private TextView radarHeaderFlagTv;
    private TextView radarHeaderTitleTv;
    private TextView radarHeaderMetaTv;
    private TextView radarScoreBadgeTv;
    private LinearLayout radarGridContainer;
    private TextView radarHintTv;

    private TextView regionFlagBadgeTv;
    private TextView regionSubTv;
    private TextView regionTrailingTv;
    private TextView carrierSubTv;
    private TextView carrierTrailingTv;
    private UiKit.AppleSwitchView deepModeSwitch;
    private UiKit.AppleSwitchView autoRestoreSwitch;
    private TextView autoRestoreSubTv;
    private TextView privModeSubTv;
    private TextView privModeTrailingTv;
    private TextView updateRowSubTv;
    private TextView updateRowTrailingTv;
    private TextView deepModeDescTv;
    private ImageView advChevronIv;
    private LinearLayout advPanel;
    private EditText customIsoEt;
    private EditText customCarrierEt;
    private EditText customMccMncEt;

    private FrameLayout bottomDockWrap;
    private LinearLayout resetBtn;
    private LinearLayout applyBtn;
    private ImageView applyCheckIv;
    private ProgressBar applySpinner;
    private TextView applyBtnTv;

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = new Shizuku.OnBinderReceivedListener() {
        @Override
        public void onBinderReceived() {
            LogStore.info("Shizuku binder connected");
            autoRestoreAttempted = false;
            refreshAllState();
        }
    };

    private final Shizuku.OnBinderDeadListener binderDeadListener = new Shizuku.OnBinderDeadListener() {
        @Override
        public void onBinderDead() {
            LogStore.warn("Shizuku binder disconnected");
            refreshAllState();
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permissionResultListener = new Shizuku.OnRequestPermissionResultListener() {
        @Override
        public void onRequestPermissionResult(int requestCode, int grantResult) {
            boolean ok = grantResult == 0;
            LogStore.info("Shizuku permission result: " + (ok ? "granted" : "denied"));
            if (!ok) {
                showBanner(false, false, L.t("Shizuku permission required", "يلزم إذن Shizuku"), L.f("Allow %1$s to use Shizuku to override the SIM configuration", "اسمح لـ %1$s باستخدام Shizuku لتجاوز إعدادات الشريحة", AppMeta.APP_NAME), null);
            } else {
                autoRestoreAttempted = false;
            }
            refreshAllState();
        }
    };

    private final AutoRestoreManager.AutoRestoreListener autoRestoreListener = new AutoRestoreManager.AutoRestoreListener() {
        @Override
        public void onAutoRestoreCompleted(final StealthResult result, final String trigger) {
            if (isFinishing() || isDestroyed() || worker.isShutdown()) return;
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    final List<SimAuditInfo> refreshed = SimInspector.scanAllSims(MainActivity.this);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            sims = refreshed;
                            setBusy(false, L.t("Apply masking now", "تطبيق الإخفاء الآن"));
                            renderSimTabs();
                            renderRadarCard();
                            updateAutoRestoreSub();
                            if (result != null) {
                                lastResult = result;
                                showBanner(result.ok, result.partial, result.title,
                                        result.summary + " (" + result.elapsedMs + "ms)", result);
                            }
                        }
                    });
                }
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        L.init(this);
        LogStore.init(this);
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable t) {
            LogStore.warn("HiddenApiBypass init failed: " + t.getMessage());
        }

        DeviceEnvDetector.DeviceProfile dev = DeviceEnvDetector.refresh(this);
        pal = UiKit.palette(this);
        deepStealthMode = OriginBackupStore.isDeepStealthEnabled(this);
        autoRestoreEnabled = OriginBackupStore.isAutoRestoreEnabled(this);

        LogStore.info("Device detected: " + dev.marketModel + " | " + dev.osDisplayName
                + " | " + dev.getAndroidLabel() + " | visual style: " + pal.activeStyleName());

        buildUi();
        UiKit.setupAdaptiveEdgeToEdge(getWindow(), pal);

        AutoRestoreManager.addListener(autoRestoreListener);
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        Shizuku.addBinderDeadListener(binderDeadListener);
        Shizuku.addRequestPermissionResultListener(permissionResultListener);

        refreshAllState();
        maybeShowWhatsNewOnFirstLaunch();
        maybeRunAutoUpdateCheck();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1002) {
            boolean granted = grantResults != null && grantResults.length > 0 && grantResults[0] == 0;
            showBanner(granted, false,
                    granted ? L.t("Restart-restore reminder notifications on", "تم تفعيل إشعارات تذكير الاستعادة بعد إعادة التشغيل") : L.t("Notification permission not granted", "لم يُمنح إذن الإشعارات"),
                    granted ? L.t("After a restart you will be prompted to restore and told the auto-restore result", "بعد إعادة التشغيل سيتم تنبيهك للاستعادة وإبلاغك بنتيجة الاستعادة التلقائية") : L.t("Background auto-restore is unaffected; only status-bar reminders are off", "الاستعادة التلقائية في الخلفية لا تتأثر؛ يتم إيقاف تنبيهات شريط الحالة فقط"),
                    null);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildForThemeChange();
    }

    private void rebuildForThemeChange() {
        DeviceEnvDetector.refresh(this);
        pal = UiKit.palette(this);
        buildUi();
        UiKit.setupAdaptiveEdgeToEdge(getWindow(), pal);
        renderShizukuCard();
        updatePrivModeRow();
        updateUpdateRow();
        renderSimTabs();
        renderRadarCard();
        updateAutoRestoreSub();
        syncDraftViews();
        updateActionButtonsState();
        if (rootLayout != null) {
            rootLayout.setAlpha(0.86f);
            rootLayout.animate().alpha(1f).setDuration(220).start();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAllState();
        maybeShowWhatsNewOnFirstLaunch();
        maybeRunAutoUpdateCheck();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        AutoRestoreManager.removeListener(autoRestoreListener);
        Shizuku.removeBinderReceivedListener(binderReceivedListener);
        Shizuku.removeBinderDeadListener(binderDeadListener);
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        worker.shutdownNow();
        updateExecutor.shutdownNow();
    }

    private void buildUi() {
        rootLayout = new FrameLayout(this);
        L.applyDirection(rootLayout);
        rootLayout.setBackground(UiKit.ambientCanvasBackground(pal));

        // ---------------------------------------------------------------------
        // Layer 1: main scrolling content (Apple HIG: content scrolls cleanly under translucent bars)
        // ---------------------------------------------------------------------
        mainScrollView = new ScrollView(this);
        mainScrollView.setVerticalScrollBarEnabled(false);
        mainScrollView.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        mainScrollView.setClipToPadding(false);

        FrameLayout centerWrap = new FrameLayout(this);
        scrollContent = new LinearLayout(this);
        scrollContent.setOrientation(LinearLayout.VERTICAL);

        int maxW = pal.maxContentWidthDp > 0 ? dp(pal.maxContentWidthDp) : ViewGroup.LayoutParams.MATCH_PARENT;
        FrameLayout.LayoutParams scLp = new FrameLayout.LayoutParams(
                maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL);
        centerWrap.addView(scrollContent, scLp);
        mainScrollView.addView(centerWrap, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1.1 Apple large-title header + auto-detected system adaptation pill
        buildLargeTitleHeader(scrollContent);

        // 1.2 Shizuku status pill card
        buildShizukuCard(scrollContent);

        // 1.3 SIM segmented-control container (hidden for one SIM; iOS slider for dual SIM)
        simTabsContainer = new FrameLayout(this);
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabsLp.topMargin = dp(14);
        scrollContent.addView(simTabsContainer, tabsLp);

        // 1.4 Hero SIM stealth dashboard card
        buildRadarCard(scrollContent);

        // 1.5 Apple inset-grouped masking-target configuration
        buildConfigSection(scrollContent);

        // 1.6 Apple inset-grouped device detection and system adaptation
        buildDeviceSection(scrollContent);

        rootLayout.addView(mainScrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------------------------------------------------------------------
        // Layer 2: floating frosted-glass top nav (inline title fades in on scroll + 0.5dp hairline)
        // ---------------------------------------------------------------------
        buildFloatingTopNav();

        // ---------------------------------------------------------------------
        // Layer 3: Apple floating notification pill (success / warning / failure spring in)
        // ---------------------------------------------------------------------
        buildFloatingBanner();

        // ---------------------------------------------------------------------
        // Layer 4: floating liquid-glass bottom action dock
        // ---------------------------------------------------------------------
        buildFloatingBottomDock();

        // Scroll linkage: iOS 26 eight-step cosine top fade (no hard cut line); large and inline titles cross-fade without overlap
        mainScrollView.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                float barP = Math.max(0f, Math.min(1f, (scrollY - dp(6)) / (float) dp(32)));
                if (navBgDrawable != null) {
                    navBgDrawable.setAlpha(Math.round(barP * 255f));
                }

                // Large title fades out first, inline title fades in after: the two SIM Air titles never overlap
                float largeFade = 1f - Math.max(0f, Math.min(1f, (scrollY - dp(24)) / (float) dp(42)));
                if (largeTitleRow != null) {
                    largeTitleRow.setAlpha(largeFade);
                }
                float inlineP = Math.max(0f, Math.min(1f, (scrollY - dp(58)) / (float) dp(28)));
                if (navInlineTitleTv != null) {
                    navInlineTitleTv.setAlpha(inlineP);
                    navInlineTitleTv.setTranslationY((1f - inlineP) * dp(6));
                }
            }
        });

        // Safe-area insets for all versions (Android 8 to 17, punch-hole displays, gesture bar)
        applyInsetsPadding();
        rootLayout.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    lastInsetTop = bars.top;
                    lastInsetBottom = bars.bottom;
                } else {
                    lastInsetTop = insets.getSystemWindowInsetTop();
                    lastInsetBottom = insets.getSystemWindowInsetBottom();
                }
                applyInsetsPadding();
                return insets;
            }
        });

        setContentView(rootLayout);
        rootLayout.requestApplyInsets();
    }

    private void applyInsetsPadding() {
        int padH = dp(pal.pagePaddingDp);
        if (topNavBar != null) {
            topNavBar.setPadding(padH, lastInsetTop + dp(8), padH, dp(6));
        }
        if (scrollContent != null) {
            int topClear = lastInsetTop + dp(56 + pal.headerExtraTopDp);
            int botClear = lastInsetBottom + dp(112);
            scrollContent.setPadding(padH, topClear, padH, botClear);
        }
        if (bannerWrap != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bannerWrap.getLayoutParams();
            if (lp != null) {
                lp.topMargin = lastInsetTop + dp(56);
                bannerWrap.setLayoutParams(lp);
            }
        }
        if (bottomDockWrap != null) {
            bottomDockWrap.setPadding(padH, dp(18), padH, lastInsetBottom + dp(14));
        }
    }

    private void buildFloatingTopNav() {
        topNavWrap = new LinearLayout(this);
        topNavWrap.setOrientation(LinearLayout.VERTICAL);

        // Eight-step cosine fade top-bar background (no hard edge; status bar stays fully clean)
        navBgDrawable = UiKit.topProgressiveScrim(pal);
        navBgDrawable.setAlpha(0);
        topNavWrap.setBackground(navBgDrawable);

        topNavBar = new LinearLayout(this);
        topNavBar.setOrientation(LinearLayout.HORIZONTAL);
        topNavBar.setGravity(Gravity.CENTER_VERTICAL);

        navInlineTitleTv = new TextView(this);
        navInlineTitleTv.setText(AppMeta.APP_NAME);
        navInlineTitleTv.setTextSize(18f);
        navInlineTitleTv.setTypeface(UiKit.boldTypeface(700));
        navInlineTitleTv.setTextColor(pal.textPrimary);
        navInlineTitleTv.setAlpha(0f);
        topNavBar.addView(navInlineTitleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Three minimal liquid-glass circular icon buttons at the top (appearance & adaptation / logs / refresh)
        topNavBar.addView(makeGlassIconBtn(AppleIcons.Kind.SPARKLE_THEME, pal.accentText, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openDeviceAdaptSheet();
            }
        }));
        topNavBar.addView(makeGlassIconBtn(AppleIcons.Kind.DOC_LOG, pal.textPrimary, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                LogSheet.showLogs(MainActivity.this);
            }
        }));
        topNavBar.addView(makeGlassIconBtn(AppleIcons.Kind.REFRESH, pal.textPrimary, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                v.animate().rotationBy(360f).setDuration(420)
                        .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                RootShell.invalidateCache();
                refreshAllState(false, false);
                showBanner(true, false, L.t("Channels and SIM rescanned", "تمت إعادة فحص القنوات والشريحة"), L.t("Privilege status and latest Telephony identity values are in sync", "تمت مزامنة حالة الصلاحيات وأحدث قيم هوية Telephony"), null);
            }
        }));

        topNavWrap.addView(topNavBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 38dp feathered fade tail (purely visual; does not intercept touches)
        View featherTail = new View(this);
        topNavWrap.addView(featherTail, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        rootLayout.addView(topNavWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
    }

    private FrameLayout makeGlassIconBtn(AppleIcons.Kind kind, int iconColor, View.OnClickListener l) {
        int sz = dp(36);
        FrameLayout btn = new FrameLayout(this);
        btn.setBackground(UiKit.rippleRoundRect(
                this,
                pal.surfaceGlass,
                pal.ripple,
                18,
                pal.dark ? 0x26FFFFFF : 0x12000000,
                0.65f));
        UiKit.applySoftElevation(btn, this, pal, pal.dark ? 1f : 2.5f);

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(AppleIcons.make(this, kind, iconColor, 17.5f, 1.85f));
        btn.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.setMarginStart(dp(8));
        btn.setLayoutParams(lp);
        UiKit.attachPressBounce(btn, 0.90f);
        btn.setOnClickListener(l);
        return btn;
    }

    private void buildLargeTitleHeader(LinearLayout parent) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(2), dp(4), dp(2), dp(14));

        // Auto-detected system status mini-pill (tap goes to device & interface adaptation)
        LinearLayout osPill = new LinearLayout(this);
        osPill.setOrientation(LinearLayout.HORIZONTAL);
        osPill.setGravity(Gravity.CENTER_VERTICAL);
        osPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        osPill.setBackground(UiKit.rippleRoundRect(
                this, pal.accentSoft, pal.ripple, 999,
                UiKit.withAlpha(pal.accent, pal.dark ? 0x45 : 0x28), 0.6f));

        View dot = new View(this);
        dot.setBackground(UiKit.circle(pal.accent));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(6.5f), dp(6.5f));
        dLp.setMarginEnd(dp(6.5f));
        osPill.addView(dot, dLp);

        TextView osTv = new TextView(this);
        osTv.setText(pal.device.getShortBadgeText() + " · " + pal.activeStyleName());
        osTv.setTextSize(11.5f);
        osTv.setSingleLine(true);
        osTv.setMaxWidth(dp(230));
        osTv.setEllipsize(TextUtils.TruncateAt.END);
        osTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        osTv.setTextColor(pal.accentText);
        osPill.addView(osTv);

        ImageView arrowIv = new ImageView(this);
        arrowIv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.CHEVRON_DOWN, pal.accentText, 12.5f, 2.0f));
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(13), dp(13));
        aLp.setMarginStart(dp(4));
        osPill.addView(arrowIv, aLp);

        UiKit.attachPressBounce(osPill, 0.95f);
        osPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openDeviceAdaptSheet();
            }
        });
        box.addView(osPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Apple 34sp Large Title
        largeTitleRow = new LinearLayout(this);
        largeTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        largeTitleRow.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlLp.topMargin = dp(8);

        TextView largeTitle = new TextView(this);
        largeTitle.setText(AppMeta.APP_NAME);
        largeTitle.setTextSize(32f);
        largeTitle.setLetterSpacing(-0.028f);
        largeTitle.setTypeface(UiKit.boldTypeface(750));
        largeTitle.setTextColor(pal.textPrimary);
        largeTitleRow.addView(largeTitle);

        TextView verTag = new TextView(this);
        verTag.setText("v" + AppMeta.VERSION_NAME);
        verTag.setTextSize(11.5f);
        verTag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        verTag.setTextColor(pal.accentText);
        verTag.setPadding(dp(7), dp(2), dp(7), dp(2));
        verTag.setBackground(UiKit.rippleRoundRect(this, pal.accentSoft, pal.ripple, 999, 0, 0));
        verTag.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openUpdateCenterSheet();
            }
        });
        LinearLayout.LayoutParams vtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vtLp.setMarginStart(dp(8));
        vtLp.bottomMargin = dp(5);
        largeTitleRow.addView(verTag, vtLp);
        box.addView(largeTitleRow, tlLp);

        TextView subTitle = new TextView(this);
        subTitle.setText(L.t("Traceless SIM carrier and region identity management", "إدارة هوية مشغّل الشريحة والمنطقة دون ترك أثر"));
        subTitle.setTextSize(14f);
        subTitle.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(2);
        box.addView(subTitle, stLp);

        parent.addView(box);
    }

    private void buildFloatingBanner() {
        bannerWrap = new FrameLayout(this);
        bannerWrap.setVisibility(View.GONE);
        int padH = dp(pal.pagePaddingDp);
        bannerWrap.setPadding(padH, 0, padH, 0);

        bannerCard = new LinearLayout(this);
        bannerCard.setOrientation(LinearLayout.HORIZONTAL);
        bannerCard.setGravity(Gravity.CENTER_VERTICAL);
        bannerCard.setPaddingRelative(dp(14), dp(12), dp(12), dp(12));
        UiKit.applySoftElevation(bannerCard, this, pal, 14f);

        bannerIconIv = new ImageView(this);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        icLp.setMarginEnd(dp(11));
        bannerCard.addView(bannerIconIv, icLp);

        LinearLayout bnTexts = new LinearLayout(this);
        bnTexts.setOrientation(LinearLayout.VERTICAL);
        bannerTitleTv = new TextView(this);
        bannerTitleTv.setTextSize(14f);
        bannerTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        bnTexts.addView(bannerTitleTv);

        bannerSubTv = new TextView(this);
        bannerSubTv.setTextSize(12f);
        bannerSubTv.setMaxLines(2);
        bannerSubTv.setEllipsize(TextUtils.TruncateAt.END);
        bnTexts.addView(bannerSubTv);
        bannerCard.addView(bnTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bannerDetailBtn = new TextView(this);
        bannerDetailBtn.setText(L.t("Details", "التفاصيل"));
        bannerDetailBtn.setTextSize(12f);
        bannerDetailBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        bannerDetailBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        bannerDetailBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (lastResult != null && !lastResult.detailReport.isEmpty()) {
                    LogSheet.showDetailDialog(MainActivity.this, lastResult.title, lastResult.detailReport, lastResult.ok, lastResult.partial);
                } else {
                    LogSheet.showLogs(MainActivity.this);
                }
            }
        });
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbLp.setMarginStart(dp(6));
        bannerCard.addView(bannerDetailBtn, dbLp);

        FrameLayout bnClose = new FrameLayout(this);
        int clSz = dp(28);
        ImageView closeIv = new ImageView(this);
        closeIv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.CLOSE, pal.textHint, 13.5f, 2.0f));
        bnClose.addView(closeIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        bnClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { hideBanner(); }
        });
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(clSz, clSz);
        clLp.setMarginStart(dp(4));
        bannerCard.addView(bnClose, clLp);

        int maxW = pal.maxContentWidthDp > 0 ? dp(pal.maxContentWidthDp) : ViewGroup.LayoutParams.MATCH_PARENT;
        bannerWrap.addView(bannerCard, new FrameLayout.LayoutParams(
                maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        rootLayout.addView(bannerWrap, wrapLp);
    }

    private void buildShizukuCard(LinearLayout parent) {
        shizukuCard = new LinearLayout(this);
        shizukuCard.setOrientation(LinearLayout.VERTICAL);
        shizukuCard.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(shizukuCard, this, pal, pal.dark ? 0f : 1.8f);

        LinearLayout mainRow = new LinearLayout(this);
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        mainRow.setGravity(Gravity.CENTER_VERTICAL);
        mainRow.setPaddingRelative(dp(16), dp(13), dp(14), dp(13));
        mainRow.setBackground(UiKit.rippleInsetRow(this, pal, pal.cardRadiusDp, 0f));

        shizukuDot = new View(this);
        shizukuDot.setBackground(UiKit.circle(pal.warn));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(9.5f), dp(9.5f));
        dLp.setMarginEnd(dp(12));
        mainRow.addView(shizukuDot, dLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        shizukuTitleTv = new TextView(this);
        shizukuTitleTv.setText(L.t("Checking privilege channel…", "جارٍ فحص قناة الصلاحيات…"));
        shizukuTitleTv.setTextSize(14.5f);
        shizukuTitleTv.setSingleLine(true);
        shizukuTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        shizukuTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shizukuTitleTv.setTextColor(pal.textPrimary);
        texts.addView(shizukuTitleTv);

        shizukuSubTv = new TextView(this);
        shizukuSubTv.setText(L.t("Supports both Shizuku and native Root engines · Tap to switch", "يدعم محركي Shizuku وRoot الأصلي · اضغط للتبديل"));
        shizukuSubTv.setTextSize(12f);
        shizukuSubTv.setMaxLines(2);
        shizukuSubTv.setEllipsize(TextUtils.TruncateAt.END);
        shizukuSubTv.setLineSpacing(dp(1.5f), 1f);
        shizukuSubTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        texts.addView(shizukuSubTv, sLp);
        mainRow.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        shizukuReadyTag = new TextView(this);
        shizukuReadyTag.setText(L.t("Ready", "جاهز"));
        shizukuReadyTag.setTextSize(11.5f);
        shizukuReadyTag.setSingleLine(true);
        shizukuReadyTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shizukuReadyTag.setTextColor(pal.ok);
        shizukuReadyTag.setPadding(dp(10), dp(4.5f), dp(10), dp(4.5f));
        shizukuReadyTag.setBackground(UiKit.roundRect(this, pal.okSoft, 999, 0, 0));
        shizukuReadyTag.setVisibility(View.GONE);
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.setMarginStart(dp(10));
        mainRow.addView(shizukuReadyTag, rtLp);

        shizukuActionBtn = new TextView(this);
        shizukuActionBtn.setText(L.t("Authorize", "تفويض"));
        shizukuActionBtn.setTextSize(12.5f);
        shizukuActionBtn.setSingleLine(true);
        shizukuActionBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shizukuActionBtn.setTextColor(0xFFFFFFFF);
        shizukuActionBtn.setPadding(dp(13), dp(6.5f), dp(13), dp(6.5f));
        shizukuActionBtn.setBackground(UiKit.rippleRoundRect(this, pal.accent, 0x33FFFFFF, 999, 0, 0));
        shizukuActionBtn.setVisibility(View.GONE);
        UiKit.attachPressBounce(shizukuActionBtn, 0.94f);
        shizukuActionBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                handleChannelPrimaryAction();
            }
        });
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.setMarginStart(dp(10));
        mainRow.addView(shizukuActionBtn, abLp);

        mainRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openPrivModeSheet();
            }
        });
        shizukuCard.addView(mainRow);

        // Shevery repository shortcut bar, auto-expanded when no Shizuku permission is detected
        shizukuSheveryWrap = new LinearLayout(this);
        shizukuSheveryWrap.setOrientation(LinearLayout.VERTICAL);
        shizukuSheveryWrap.setVisibility(View.GONE);
        shizukuSheveryWrap.addView(UiKit.makeHairline(this, pal, 16));

        LinearLayout sheveryBar = new LinearLayout(this);
        sheveryBar.setOrientation(LinearLayout.HORIZONTAL);
        sheveryBar.setGravity(Gravity.CENTER_VERTICAL);
        sheveryBar.setPaddingRelative(dp(16), dp(10), dp(14), dp(11));
        sheveryBar.setBackground(UiKit.rippleInsetRow(this, pal, 0f, pal.cardRadiusDp));

        FrameLayout shIcon = AppleIcons.squircleBadge(this, 0xFF5856D6, AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 24, 7);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        siLp.setMarginEnd(dp(10));
        sheveryBar.addView(shIcon, siLp);

        LinearLayout shTexts = new LinearLayout(this);
        shTexts.setOrientation(LinearLayout.VERTICAL);

        TextView shTitle = new TextView(this);
        shTitle.setText(L.t("No Shizuku detected? Get the Shevery repository", "لم يتم اكتشاف Shizuku؟ احصل على مستودع Shevery"));
        shTitle.setTextSize(12.8f);
        shTitle.setSingleLine(true);
        shTitle.setEllipsize(TextUtils.TruncateAt.END);
        shTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shTitle.setTextColor(pal.textPrimary);
        shTexts.addView(shTitle);

        TextView shSub = new TextView(this);
        shSub.setText(L.f("%1$s \u00b7 Tap to download", "%1$s \u00b7 اضغط للتنزيل", AppMeta.SHEVERY_REPO_SHORT));
        shSub.setTextSize(11.2f);
        shSub.setSingleLine(true);
        shSub.setEllipsize(TextUtils.TruncateAt.END);
        shSub.setTextColor(pal.textSecondary);
        shTexts.addView(shSub);
        sheveryBar.addView(shTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView shTag = new TextView(this);
        shTag.setText("GitHub");
        shTag.setTextSize(11.5f);
        shTag.setSingleLine(true);
        shTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shTag.setTextColor(pal.dark ? 0xFF8B89FF : 0xFF5856D6);
        shTag.setPadding(dp(9), dp(3.5f), dp(9), dp(3.5f));
        shTag.setBackground(UiKit.roundRect(this, UiKit.withAlpha(0xFF5856D6, pal.dark ? 0x33 : 0x18), 999, 0, 0));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.setMarginStart(dp(8));
        sheveryBar.addView(shTag, stLp);
        sheveryBar.addView(makeChevronRight());

        sheveryBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openExternalUrl(AppMeta.SHEVERY_REPO_URL);
            }
        });
        sheveryBar.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                copyTextWithBanner(L.t("Shevery repository link copied", "تم نسخ رابط مستودع Shevery"), AppMeta.SHEVERY_REPO_URL, "Shevery GitHub");
                return true;
            }
        });
        shizukuSheveryWrap.addView(sheveryBar);
        shizukuCard.addView(shizukuSheveryWrap);

        parent.addView(shizukuCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildRadarCard(LinearLayout parent) {
        radarCard = new LinearLayout(this);
        radarCard.setOrientation(LinearLayout.VERTICAL);
        radarCard.setPadding(dp(18), dp(18), dp(18), dp(16));
        radarCard.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(radarCard, this, pal, pal.dark ? 0f : 2.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);

        // Hero top: Apple-style stealth ring gauge at the start, core SIM identity beside it
        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);

        stealthRingView = new UiKit.StealthRingView(this, pal);
        LinearLayout.LayoutParams ringLp = new LinearLayout.LayoutParams(dp(68), dp(68));
        ringLp.setMarginEnd(dp(16));
        heroRow.addView(stealthRingView, ringLp);

        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameLine = new LinearLayout(this);
        nameLine.setOrientation(LinearLayout.HORIZONTAL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);

        radarHeaderFlagTv = new TextView(this);
        radarHeaderFlagTv.setText("\uD83C\uDF10");
        radarHeaderFlagTv.setTextSize(21f);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.setMarginEnd(dp(7));
        nameLine.addView(radarHeaderFlagTv, fLp);

        radarHeaderTitleTv = new TextView(this);
        radarHeaderTitleTv.setText(L.t("Scanning SIM…", "جارٍ فحص الشريحة…"));
        radarHeaderTitleTv.setTextSize(18.5f);
        radarHeaderTitleTv.setSingleLine(true);
        radarHeaderTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        radarHeaderTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        radarHeaderTitleTv.setTextColor(pal.textPrimary);
        nameLine.addView(radarHeaderTitleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heroInfo.addView(nameLine);

        radarHeaderMetaTv = new TextView(this);
        radarHeaderMetaTv.setText(L.t("Reading system Telephony values in real time", "قراءة قيم Telephony في النظام لحظيًا"));
        radarHeaderMetaTv.setTextSize(12.5f);
        radarHeaderMetaTv.setSingleLine(true);
        radarHeaderMetaTv.setEllipsize(TextUtils.TruncateAt.END);
        radarHeaderMetaTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(3);
        heroInfo.addView(radarHeaderMetaTv, mLp);

        radarScoreBadgeTv = new TextView(this);
        radarScoreBadgeTv.setText(L.t("Checking", "جارٍ الفحص"));
        radarScoreBadgeTv.setTextSize(11.5f);
        radarScoreBadgeTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        radarScoreBadgeTv.setPadding(dp(10), dp(3.5f), dp(10), dp(3.5f));
        radarScoreBadgeTv.setBackground(UiKit.roundRect(this, pal.surfaceAlt, 999, 0, 0));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(7);
        heroInfo.addView(radarScoreBadgeTv, bLp);

        heroRow.addView(heroInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        radarCard.addView(heroRow);

        // Hairline divider
        View div = UiKit.makeHairline(this, pal, 0);
        LinearLayout.LayoutParams dvLp = (LinearLayout.LayoutParams) div.getLayoutParams();
        dvLp.topMargin = dp(15);
        dvLp.bottomMargin = dp(13);
        radarCard.addView(div);

        // Eight live-signal Apple inset soft tiles in a grid
        radarGridContainer = new LinearLayout(this);
        radarGridContainer.setOrientation(LinearLayout.VERTICAL);
        radarCard.addView(radarGridContainer);

        parent.addView(radarCard, lp);

        // iOS section-footer style: the tower-boundary note sits below the card for a cleaner UI
        radarHintTv = new TextView(this);
        radarHintTv.setTextSize(12f);
        radarHintTv.setTextColor(pal.textHint);
        radarHintTv.setLineSpacing(dp(2.5f), 1f);
        radarHintTv.setPadding(dp(12), dp(8), dp(12), dp(2));
        radarHintTv.setVisibility(View.GONE);
        parent.addView(radarHintTv);
    }

    private void buildConfigSection(LinearLayout parent) {
        // =====================================================================
        //  Group 1: masking target (country / carrier / custom values, focused 3-row card)
        // =====================================================================
        parent.addView(makeSectionHeader(L.t("Masking target", "هدف الإخفاء"), 20));

        LinearLayout targetCard = new LinearLayout(this);
        targetCard.setOrientation(LinearLayout.VERTICAL);
        targetCard.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(targetCard, this, pal, pal.dark ? 0f : 2.0f);

        // Row 1: country / region
        LinearLayout row1 = makeGroupedRow(pal.cardRadiusDp, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                SmoothPickerSheet.showRegionPicker(MainActivity.this, draftIso, new SmoothPickerSheet.OnRegionPicked() {
                    @Override
                    public void onPicked(RegionCatalog.RegionItem region) {
                        draftIso = region.code;
                        RegionCatalog.CarrierItem defC = RegionCatalog.getDefaultCarrierForRegion(region.code);
                        if (defC != null) {
                            draftCarrier = defC.spn;
                            draftShortName = defC.shortName;
                            draftMccMnc = defC.mccMnc;
                        }
                        syncDraftViews();
                    }
                });
            }
        });

        regionFlagBadgeTv = new TextView(this);
        regionFlagBadgeTv.setTextSize(18f);
        regionFlagBadgeTv.setGravity(Gravity.CENTER);
        regionFlagBadgeTv.setBackground(UiKit.roundRect(this, pal.surfaceAlt, 8.5f, 0, 0));
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        rfLp.setMarginEnd(dp(12));
        row1.addView(regionFlagBadgeTv, rfLp);

        LinearLayout r1Texts = makeRowTextPair(L.t("Country / region", "الدولة / المنطقة"), "");
        regionSubTv = (TextView) r1Texts.findViewWithTag("sub");
        row1.addView(r1Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        regionTrailingTv = makeTrailingValue();
        row1.addView(regionTrailingTv);
        row1.addView(makeChevronRight());
        targetCard.addView(row1);

        targetCard.addView(UiKit.makeHairline(this, pal, 59));

        // Row 2: target carrier
        LinearLayout row2 = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                SmoothPickerSheet.showCarrierPicker(MainActivity.this, draftIso, draftCarrier, new SmoothPickerSheet.OnCarrierPicked() {
                    @Override
                    public void onPicked(RegionCatalog.CarrierItem carrier) {
                        draftCarrier = carrier.spn;
                        draftShortName = carrier.shortName;
                        draftMccMnc = carrier.mccMnc;
                        if (draftIso.isEmpty()) {
                            draftIso = carrier.regionCode;
                        }
                        syncDraftViews();
                    }
                });
            }
        });
        FrameLayout sigBadge = AppleIcons.squircleBadge(this, pal.accent, AppleIcons.Kind.SIGNAL, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        sbLp.setMarginEnd(dp(12));
        row2.addView(sigBadge, sbLp);

        LinearLayout r2Texts = makeRowTextPair(L.t("Target carrier", "المشغّل المستهدف"), "");
        carrierSubTv = (TextView) r2Texts.findViewWithTag("sub");
        row2.addView(r2Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        carrierTrailingTv = makeTrailingValue();
        row2.addView(carrierTrailingTv);
        row2.addView(makeChevronRight());
        targetCard.addView(row2);

        targetCard.addView(UiKit.makeHairline(this, pal, 59));

        // Row 3: advanced custom values (smoothly collapsible)
        LinearLayout row4 = makeGroupedRow(0f, pal.cardRadiusDp, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                advancedExpanded = !advancedExpanded;
                advChevronIv.animate().rotation(advancedExpanded ? (L.isRtl() ? -90f : 90f) : 0f).setDuration(220)
                        .setInterpolator(new DecelerateInterpolator()).start();
                if (advancedExpanded) {
                    advPanel.setVisibility(View.VISIBLE);
                    advPanel.setAlpha(0f);
                    advPanel.setTranslationY(-dp(6));
                    advPanel.animate().alpha(1f).translationY(0f).setDuration(240)
                            .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
                } else {
                    advPanel.setVisibility(View.GONE);
                }
            }
        });
        FrameLayout sliderBadge = AppleIcons.squircleBadge(this, 0xFF5856D6, AppleIcons.Kind.SLIDERS, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        slLp.setMarginEnd(dp(12));
        row4.addView(sliderBadge, slLp);

        LinearLayout r4Texts = makeRowTextPair(L.t("Custom values", "قيم مخصصة"), L.t("Fine-tune ISO / carrier name / MCC+MNC manually", "ضبط ISO / اسم المشغّل / MCC+MNC يدويًا"));
        row4.addView(r4Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        advChevronIv = makeChevronRight();
        advChevronIv.setRotation(advancedExpanded ? (L.isRtl() ? -90f : 90f) : 0f);
        row4.addView(advChevronIv);
        targetCard.addView(row4);

        // Inline custom-values collapsible area
        advPanel = new LinearLayout(this);
        advPanel.setOrientation(LinearLayout.VERTICAL);
        advPanel.setPadding(dp(15), dp(2), dp(15), dp(14));
        advPanel.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);

        advPanel.addView(UiKit.makeHairline(this, pal, 0));

        customIsoEt = makeAppleInputRow(advPanel, L.t("Country code (ISO)", "رمز الدولة ISO"), L.t("e.g. JP / US / GB", "مثال: JP / US / GB"), 2);
        customCarrierEt = makeAppleInputRow(advPanel, L.t("Carrier SPN", "SPN المشغّل"), L.t("e.g. NTT docomo", "مثال: NTT docomo"), 32);
        customMccMncEt = makeAppleInputRow(advPanel, "MCC + MNC", L.t("5–6 digits, e.g. 44010", "5–6 أرقام، مثال: 44010"), 6);

        customIsoEt.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void onChanged(String text) {
                if (syncingInputs) return;
                draftIso = text.trim().toUpperCase(Locale.ROOT);
                updateSelectorLabelsOnly();
            }
        });
        customCarrierEt.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void onChanged(String text) {
                if (syncingInputs) return;
                draftCarrier = text.trim();
                draftShortName = draftCarrier;
                updateSelectorLabelsOnly();
            }
        });
        customMccMncEt.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void onChanged(String text) {
                if (syncingInputs) return;
                draftMccMnc = text.trim();
                updateSelectorLabelsOnly();
            }
        });

        targetCard.addView(advPanel);
        parent.addView(targetCard);

        // =====================================================================
        //  Group 2: engine & protection (deep override / auto-restore on boot / privilege engine)
        // =====================================================================
        parent.addView(makeSectionHeader(L.t("Engine & protection", "المحرك والحماية"), 20));

        LinearLayout engineCard = new LinearLayout(this);
        engineCard.setOrientation(LinearLayout.VERTICAL);
        engineCard.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(engineCard, this, pal, pal.dark ? 0f : 2.0f);

        // Row 1: deep stealth mode (warns Broadnet users that 5G drops to 4G when enabled)
        LinearLayout row3 = makeGroupedRow(pal.cardRadiusDp, 0f, null);
        FrameLayout shieldBadge = AppleIcons.squircleBadge(this, pal.ok, AppleIcons.Kind.SHIELD, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        shLp.setMarginEnd(dp(12));
        row3.addView(shieldBadge, shLp);

        LinearLayout r3Texts = makeRowTextPair(L.t("Deep stealth mode", "وضع التخفّي العميق"), L.t("Also overrides MCC/MNC and CarrierId", "يتجاوز أيضًا MCC/MNC وCarrierId"));
        row3.addView(r3Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        deepModeSwitch = new UiKit.AppleSwitchView(this, pal);
        deepModeSwitch.setChecked(deepStealthMode, false);
        deepModeSwitch.setOnCheckedChangeListener(new UiKit.AppleSwitchView.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(UiKit.AppleSwitchView view, boolean isChecked) {
                if (isChecked && isSelectedOrAnyBroadnetSim()) {
                    final SimAuditInfo curSim = getSelectedSim();
                    NoticeDialogs.showBroadnet5gWarningDialog(
                            MainActivity.this,
                            false,
                            new Runnable() {
                                @Override
                                public void run() {
                                    deepStealthMode = false;
                                    deepModeSwitch.setChecked(false, true);
                                    OriginBackupStore.setDeepStealthEnabled(MainActivity.this, false);
                                    updateDeepModeDesc();
                                }
                            },
                            new Runnable() {
                                @Override
                                public void run() {
                                    deepStealthMode = true;
                                    if (curSim != null && curSim.subId > 0) {
                                        broadnetDeepConfirmedSubs.add(curSim.subId);
                                    }
                                    OriginBackupStore.setDeepStealthEnabled(MainActivity.this, true);
                                    updateDeepModeDesc();
                                }
                            }
                    );
                    return;
                }
                deepStealthMode = isChecked;
                OriginBackupStore.setDeepStealthEnabled(MainActivity.this, isChecked);
                updateDeepModeDesc();
            }
        });
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.setMarginStart(dp(8));
        row3.addView(deepModeSwitch, swLp);
        engineCard.addView(row3);

        engineCard.addView(UiKit.makeHairline(this, pal, 59));

        // Row 2: auto-restore-on-boot engine
        LinearLayout rowAuto = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openAutoRestoreGuide();
            }
        });
        FrameLayout boltBadge = AppleIcons.squircleBadge(this, 0xFFFF9500, AppleIcons.Kind.BOLT, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        btLp.setMarginEnd(dp(12));
        rowAuto.addView(boltBadge, btLp);

        LinearLayout autoTexts = makeRowTextPair(L.t("Auto-restore on boot", "الاستعادة التلقائية بعد إعادة التشغيل"), L.t("Restores automatically once Shizuku / Root is ready · Tap to set up autostart", "تتم الاستعادة تلقائيًا بمجرد جاهزية Shizuku / Root · اضغط لإعداد التشغيل التلقائي"));
        autoRestoreSubTv = (TextView) autoTexts.findViewWithTag("sub");
        rowAuto.addView(autoTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        autoRestoreSwitch = new UiKit.AppleSwitchView(this, pal);
        autoRestoreSwitch.setChecked(autoRestoreEnabled, false);
        autoRestoreSwitch.setOnCheckedChangeListener(new UiKit.AppleSwitchView.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(UiKit.AppleSwitchView view, boolean isChecked) {
                autoRestoreEnabled = isChecked;
                OriginBackupStore.setAutoRestoreEnabled(MainActivity.this, isChecked);
                if (!isChecked) {
                    AutoRestoreManager.cancelScheduledJobs(MainActivity.this);
                    AutoRestoreManager.dismissNotification(MainActivity.this);
                } else {
                    autoRestoreAttempted = false;
                }
                updateAutoRestoreSub();
                showBanner(true, false,
                        isChecked ? L.t("Auto-restore on boot turned on", "تم تفعيل الاستعادة التلقائية بعد إعادة التشغيل") : L.t("Auto-restore on boot turned off", "تم إيقاف الاستعادة التلقائية بعد إعادة التشغيل"),
                        isChecked ? L.t("After a restart, guarded slots are restored in the background as soon as the privilege channel is ready", "بعد إعادة التشغيل، تتم استعادة الفتحات المحمية في الخلفية بمجرد جاهزية قناة الصلاحيات") : L.t("Masking will not be reapplied automatically after a restart; tap Apply manually", "لن يُعاد تطبيق الإخفاء تلقائيًا بعد إعادة التشغيل؛ اضغط «تطبيق» يدويًا"),
                        null);
            }
        });
        LinearLayout.LayoutParams aswLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aswLp.setMarginStart(dp(8));
        rowAuto.addView(autoRestoreSwitch, aswLp);
        engineCard.addView(rowAuto);

        engineCard.addView(UiKit.makeHairline(this, pal, 59));

        // Row 3: privilege engine switch (smart auto / native Root / root-free Shizuku)
        LinearLayout rowPriv = makeGroupedRow(0f, pal.cardRadiusDp, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openPrivModeSheet();
            }
        });
        FrameLayout rootBadge = AppleIcons.squircleBadge(this, pal.dark ? 0xFF2C2C32 : 0xFF1C1C1E,
                AppleIcons.Kind.TERMINAL_ROOT, 0xFF30D158, 32, 8.5f);
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        rtLp.setMarginEnd(dp(12));
        rowPriv.addView(rootBadge, rtLp);

        LinearLayout privTexts = makeRowTextPair(L.t("Privilege engine", "محرك الصلاحيات"), L.t("Switch between native Root mode and root-free Shizuku", "التبديل بين وضع Root الأصلي وShizuku دون Root"));
        privModeSubTv = (TextView) privTexts.findViewWithTag("sub");
        rowPriv.addView(privTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        privModeTrailingTv = makeTrailingValue();
        rowPriv.addView(privModeTrailingTv);
        rowPriv.addView(makeChevronRight());
        engineCard.addView(rowPriv);

        parent.addView(engineCard);

        // iOS section footer (text updates with the switch and Broadnet detection)
        deepModeDescTv = new TextView(this);
        deepModeDescTv.setTextSize(12f);
        deepModeDescTv.setTextColor(pal.textHint);
        deepModeDescTv.setLineSpacing(dp(2.5f), 1f);
        deepModeDescTv.setPadding(dp(12), dp(8), dp(12), dp(2));
        parent.addView(deepModeDescTv);

        updateDeepModeDesc();
        updateAutoRestoreSub();
        updatePrivModeRow();
        syncDraftViews();
    }

    private void buildDeviceSection(LinearLayout parent) {
        parent.addView(makeSectionHeader(L.t("System & about", "النظام وحول التطبيق"), 20));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(card, this, pal, pal.dark ? 0f : 2.0f);

        // Row 1: device auto-detection and system UI adaptation
        LinearLayout devRow = makeGroupedRow(pal.cardRadiusDp, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openDeviceAdaptSheet();
            }
        });
        FrameLayout phoneBadge = AppleIcons.squircleBadge(this, pal.accent, AppleIcons.Kind.PHONE, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        pbLp.setMarginEnd(dp(12));
        devRow.addView(phoneBadge, pbLp);

        String devTitle = pal.device.osDisplayName + " · Android " + pal.device.androidRelease;
        String devSub = pal.device.marketModel + " · " + pal.activeStyleName() + " · API " + pal.device.sdkInt;
        LinearLayout devTexts = makeRowTextPair(devTitle, devSub);
        devRow.addView(devTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView switchTag = new TextView(this);
        switchTag.setText(L.t("Adapt", "تكييف"));
        switchTag.setTextSize(13f);
        switchTag.setTextColor(pal.accentText);
        switchTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.setMarginStart(dp(8));
        devRow.addView(switchTag, tagLp);
        devRow.addView(makeChevronRight());
        card.addView(devRow);


        card.addView(UiKit.makeHairline(this, pal, 59));

        // Row 2: Language (tap cycles System -> Arabic -> English -> System)
        LinearLayout langRow = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                String cur = L.getLanguagePref(MainActivity.this);
                String next = L.LANG_SYSTEM.equals(cur) ? L.LANG_ARABIC
                        : (L.LANG_ARABIC.equals(cur) ? L.LANG_ENGLISH : L.LANG_SYSTEM);
                L.setLanguage(MainActivity.this, next);
                recreate();
            }
        });
        FrameLayout langBadge = AppleIcons.squircleBadge(this, 0xFF0A84FF,
                AppleIcons.Kind.SPARKLE_THEME, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams lgLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        lgLp.setMarginEnd(dp(12));
        langRow.addView(langBadge, lgLp);

        LinearLayout langTexts = makeRowTextPair(
                L.t("Language", "اللغة"),
                L.t("Tap to change \u00b7 follows device language by default",
                        "اضغط للتغيير \u00b7 يتبع لغة الجهاز افتراضيًا"));
        langRow.addView(langTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView langVal = makeTrailingValue();
        String langPref = L.getLanguagePref(this);
        langVal.setText(L.LANG_ARABIC.equals(langPref) ? "\u0627\u0644\u0639\u0631\u0628\u064a\u0629"
                : (L.LANG_ENGLISH.equals(langPref) ? "English"
                : L.t("System default", "حسب لغة الجهاز")));
        langRow.addView(langVal);
        langRow.addView(makeChevronRight());
        card.addView(langRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // Row 3: Changelog and GitHub update check
        LinearLayout updateRow = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openUpdateCenterSheet();
            }
        });
        FrameLayout updBadge = AppleIcons.squircleBadge(this, 0xFF32ADE6,
                AppleIcons.Kind.UPDATE_ARROW, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        upLp.setMarginEnd(dp(12));
        updateRow.addView(updBadge, upLp);

        LinearLayout updTexts = makeRowTextPair(L.t("Changelog & check for updates", "سجل التغييرات والتحقق من التحديثات"), L.t("Automatically checks GitHub for new versions · View release notes", "يتحقق تلقائيًا من GitHub بحثًا عن إصدارات جديدة · عرض ملاحظات الإصدار"));
        updateRowSubTv = (TextView) updTexts.findViewWithTag("sub");
        updateRow.addView(updTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        updateRowTrailingTv = makeTrailingValue();
        updateRow.addView(updateRowTrailingTv);
        updateRow.addView(makeChevronRight());
        card.addView(updateRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // Row 4: open-source repository (this fork)
        LinearLayout repoRow = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openExternalUrl(AppMeta.GITHUB_REPO_URL);
            }
        });
        repoRow.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                copyTextWithBanner(L.t("Repository link copied", "تم نسخ رابط المستودع"), AppMeta.GITHUB_REPO_URL, "SIM Air GitHub");
                return true;
            }
        });
        FrameLayout repoBadge = AppleIcons.squircleBadge(this, pal.dark ? 0xFF2D2F38 : 0xFF1D1D1F,
                AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        rpLp.setMarginEnd(dp(12));
        repoRow.addView(repoBadge, rpLp);

        LinearLayout repoTexts = makeRowTextPair(L.f("Open-source repository \u00b7 %1$s", "المستودع مفتوح المصدر \u00b7 %1$s", AppMeta.GITHUB_REPO_NAME), AppMeta.GITHUB_REPO_SHORT);
        repoRow.addView(repoTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView openTag = new TextView(this);
        openTag.setText("GitHub");
        openTag.setTextSize(13f);
        openTag.setTextColor(pal.accentText);
        openTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams opTagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opTagLp.setMarginStart(dp(8));
        repoRow.addView(openTag, opTagLp);
        repoRow.addView(makeChevronRight());
        card.addView(repoRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // Row 5: Original upstream project (attribution)
        LinearLayout upstreamRow = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openExternalUrl(AppMeta.UPSTREAM_REPO_URL);
            }
        });
        upstreamRow.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                copyTextWithBanner(L.t("Original project link copied", "تم نسخ رابط المشروع الأصلي"),
                        AppMeta.UPSTREAM_REPO_URL, "SIM Air upstream");
                return true;
            }
        });
        FrameLayout upBadge = AppleIcons.squircleBadge(this, 0xFF161823,
                AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams upsLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        upsLp.setMarginEnd(dp(12));
        upstreamRow.addView(upBadge, upsLp);

        LinearLayout upstreamTexts = makeRowTextPair(
                L.t("Original project", "المشروع الأصلي"), AppMeta.UPSTREAM_REPO_SHORT);
        upstreamRow.addView(upstreamTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView upstreamVal = new TextView(this);
        upstreamVal.setText(AppMeta.UPSTREAM_AUTHOR);
        upstreamVal.setTextSize(13f);
        upstreamVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        upstreamVal.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams upTagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        upTagLp.setMarginStart(dp(8));
        upstreamRow.addView(upstreamVal, upTagLp);
        upstreamRow.addView(makeChevronRight());
        card.addView(upstreamRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // Row 6 (bottom): About SIM Air and open-source license
        LinearLayout aboutRow = makeGroupedRow(0f, pal.cardRadiusDp, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                LogSheet.showAboutDialog(MainActivity.this);
            }
        });
        FrameLayout infoBadge = AppleIcons.squircleBadge(this, pal.dark ? 0xFF48484D : 0xFF8E8E93,
                AppleIcons.Kind.INFO, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        ibLp.setMarginEnd(dp(12));
        aboutRow.addView(infoBadge, ibLp);

        LinearLayout aboutTexts = makeRowTextPair(
                L.f("About %1$s and open-source license", "حول %1$s والترخيص مفتوح المصدر", AppMeta.APP_NAME),
                "v" + AppMeta.VERSION_NAME + " \u00b7 " + AppMeta.LICENSE_NAME + " \u00b7 " + AppMeta.PACKAGE_NAME);
        aboutRow.addView(aboutTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aboutRow.addView(makeChevronRight());
        card.addView(aboutRow);

        parent.addView(card);

        // Attribution footer (iOS section footer): this fork + original author
        TextView attributionFooter = new TextView(this);
        attributionFooter.setText(L.f(
                "%1$s Arabic/English fork by abdulmalek-alsharafi \u00b7 Original project by %2$s \u00b7 Licensed under %3$s",
                "%1$s نسخة عربية/إنجليزية من abdulmalek-alsharafi \u00b7 المشروع الأصلي من %2$s \u00b7 مرخّص بموجب %3$s",
                AppMeta.APP_NAME, AppMeta.UPSTREAM_AUTHOR, AppMeta.LICENSE_NAME));
        attributionFooter.setTextSize(11.5f);
        attributionFooter.setTextColor(pal.textHint);
        attributionFooter.setLineSpacing(dp(2.5f), 1f);
        attributionFooter.setPadding(dp(12), dp(8), dp(12), dp(2));
        parent.addView(attributionFooter);

        updateUpdateRow();
    }

    private void openExternalUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            copyTextWithBanner(L.t("Repository link copied", "تم نسخ رابط المستودع"), url, "SIM Air GitHub");
        }
    }

    private void copyTextWithBanner(String bannerTitle, String content, String label) {
        copyTextWithBanner(bannerTitle, content, label, content);
    }

    private void copyTextWithBanner(String bannerTitle, String bannerSub, String label, String clipboardValue) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, clipboardValue));
            }
        } catch (Throwable ignored) {}
        showBanner(true, false, bannerTitle, bannerSub, null);
    }

    private void buildFloatingBottomDock() {
        bottomDockWrap = new FrameLayout(this);
        bottomDockWrap.setBackground(UiKit.bottomFadeScrim(pal));

        // Liquid-glass pill action dock
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(dp(7), dp(7), dp(7), dp(7));
        dock.setBackground(UiKit.glassSurface(this, pal, 30));
        UiKit.applySoftElevation(dock, this, pal, pal.dark ? 10f : 14f);

        // Start: secondary Restore pill
        resetBtn = new LinearLayout(this);
        resetBtn.setOrientation(LinearLayout.HORIZONTAL);
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setMinimumHeight(dp(48));
        resetBtn.setPadding(dp(14), dp(11), dp(14), dp(11));
        resetBtn.setBackground(UiKit.rippleRoundRect(this, pal.surfaceAlt, pal.ripple, 24, 0, 0));

        ImageView undoIv = new ImageView(this);
        undoIv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.UNDO, pal.textPrimary, 16, 1.9f));
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        uLp.setMarginEnd(dp(6));
        resetBtn.addView(undoIv, uLp);

        TextView resetTv = new TextView(this);
        resetTv.setText(L.t("Restore", "الاستعادة"));
        resetTv.setTextSize(14.5f);
        resetTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        resetTv.setTextColor(pal.textPrimary);
        resetBtn.addView(resetTv);

        UiKit.attachPressBounce(resetBtn, 0.95f);
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                confirmAndReset();
            }
        });
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.34f);
        rbLp.setMarginEnd(dp(8));
        dock.addView(resetBtn, rbLp);

        // End: primary gradient Apply masking now pill
        applyBtn = new LinearLayout(this);
        applyBtn.setOrientation(LinearLayout.HORIZONTAL);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setMinimumHeight(dp(48));
        applyBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
        applyBtn.setBackground(UiKit.primaryGradientPill(this, pal));

        applyCheckIv = new ImageView(this);
        applyCheckIv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.CHECK, 0xFFFFFFFF, 16.5f, 2.2f));
        LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        ckLp.setMarginEnd(dp(7));
        applyBtn.addView(applyCheckIv, ckLp);

        applySpinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        applySpinner.setIndeterminate(true);
        applySpinner.setIndeterminateTintList(ColorStateList.valueOf(0xFFFFFFFF));
        applySpinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        spLp.setMarginEnd(dp(7));
        applyBtn.addView(applySpinner, spLp);

        applyBtnTv = new TextView(this);
        applyBtnTv.setText(L.t("Apply masking now", "تطبيق الإخفاء الآن"));
        applyBtnTv.setTextSize(15f);
        applyBtnTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        applyBtnTv.setTextColor(0xFFFFFFFF);
        applyBtn.addView(applyBtnTv);

        UiKit.attachPressBounce(applyBtn, 0.96f);
        applyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                executeApply();
            }
        });
        dock.addView(applyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.66f));

        int maxW = pal.maxContentWidthDp > 0 ? dp(pal.maxContentWidthDp) : ViewGroup.LayoutParams.MATCH_PARENT;
        bottomDockWrap.addView(dock, new FrameLayout.LayoutParams(
                maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

        rootLayout.addView(bottomDockWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    private void openDeviceAdaptSheet() {
        DeviceAdaptSheet.show(MainActivity.this, new Runnable() {
            @Override
            public void run() {
                rebuildForThemeChange();
                showBanner(true, false, L.f("Interface switched to %1$s", "تم تبديل الواجهة إلى %1$s", pal.activeStyleName()),
                        L.t("The matching system corner geometry and color language were applied live", "تم تطبيق هندسة الزوايا ولغة الألوان الخاصة بالنظام المطابق مباشرة"), null);
            }
        });
    }

    /**
     * On first entry after an app update, show this version's changelog dialog (once per versionCode only).
     */
    private void maybeShowWhatsNewOnFirstLaunch() {
        int seenCode = OriginBackupStore.getLastSeenChangelogVersionCode(this);
        if (seenCode >= AppMeta.VERSION_CODE) {
            return;
        }
        OriginBackupStore.setLastSeenChangelogVersionCode(this, AppMeta.VERSION_CODE);
        whatsNewShowing = true;
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    whatsNewShowing = false;
                    return;
                }
                UpdateSheet.showWhatsNewDialog(
                        MainActivity.this,
                        new Runnable() {
                            @Override
                            public void run() {
                                whatsNewShowing = false;
                                openUpdateCenterSheet();
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                whatsNewShowing = false;
                                maybePresentPendingUpdateDialog();
                            }
                        }
                );
            }
        }, 420L);
    }

    /**
     * At app start, check GitHub for a new release (silent in background; never blocks UI or privilege actions).
     */
    private void maybeRunAutoUpdateCheck() {
        if (autoUpdateCheckedThisSession) return;
        if (!OriginBackupStore.isAutoCheckUpdateEnabled(this)) return;
        autoUpdateCheckedThisSession = true;
        runGitHubUpdateCheck(false);
    }

    private void runGitHubUpdateCheck(final boolean manual) {
        if (checkingUpdateNow) {
            if (manual) {
                showBanner(true, true, L.t("Checking for GitHub updates", "جارٍ التحقق من تحديثات GitHub"), L.t("Please wait a moment…", "يرجى الانتظار لحظة…"), null);
            }
            return;
        }
        checkingUpdateNow = true;
        if (manual) {
            showBanner(true, true, L.t("Checking GitHub for a new version", "جارٍ التحقق من GitHub بحثًا عن إصدار جديد"), L.f("Connecting to %1$s\u2026", "جارٍ الاتصال بـ %1$s\u2026", AppMeta.GITHUB_REPO_SHORT), null);
        }
        if (isFinishing() || isDestroyed() || updateExecutor.isShutdown()) {
            checkingUpdateNow = false;
            return;
        }
        updateExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final UpdateChecker.CheckResult res = UpdateChecker.checkLatest(MainActivity.this, manual);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        checkingUpdateNow = false;
                        if (isFinishing() || isDestroyed()) return;
                        latestUpdateResult = res;
                        updateUpdateRow();

                        if (res.ok && res.hasUpdate) {
                            String ignoredVer = OriginBackupStore.getIgnoredUpdateVersion(MainActivity.this);
                            boolean shouldPrompt = manual || !res.latestVersion.equalsIgnoreCase(ignoredVer);
                            if (shouldPrompt) {
                                if (whatsNewShowing) {
                                    pendingNewVersionDialogResult = res;
                                } else {
                                    showNewVersionPrompt(res);
                                }
                            }
                        } else if (manual) {
                            if (res.ok) {
                                showBanner(true, false, L.t("You are on the latest GitHub version", "أنت تستخدم أحدث إصدار على GitHub"),
                                        L.f("SIM Air v%1$s (verified via %2$s)", "SIM Air الإصدار %1$s (تم التحقق عبر %2$s)", res.currentVersion, res.sourceChannel), null);
                            } else {
                                showBanner(false, false, L.t("Update check failed", "فشل التحقق من التحديثات"), res.errorMsg, null);
                            }
                        }
                    }
                });
            }
        });
    }

    private void maybePresentPendingUpdateDialog() {
        final UpdateChecker.CheckResult pending = pendingNewVersionDialogResult;
        if (pending == null || !pending.hasUpdate) return;
        pendingNewVersionDialogResult = null;
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing() && !isDestroyed()) {
                    showNewVersionPrompt(pending);
                }
            }
        }, 260L);
    }

    private void showNewVersionPrompt(UpdateChecker.CheckResult res) {
        UpdateSheet.showNewVersionDialog(MainActivity.this, res, createUpdateActionCallback());
    }

    private void openUpdateCenterSheet() {
        UpdateChecker.CheckResult cached = latestUpdateResult != null ? latestUpdateResult : UpdateChecker.getLastResult();
        UpdateSheet.showUpdateCenterSheet(MainActivity.this, cached, createUpdateActionCallback());
    }

    private UpdateSheet.UpdateActionCallback createUpdateActionCallback() {
        return new UpdateSheet.UpdateActionCallback() {
            @Override
            public void onCheckNowClicked() {
                runGitHubUpdateCheck(true);
            }

            @Override
            public void onOpenDownloadUrl(String url) {
                openExternalUrl(url);
            }

            @Override
            public void onOpenReleasesPage(String url) {
                openExternalUrl(url);
            }

            @Override
            public void onAutoCheckToggled(boolean enabled) {
                updateUpdateRow();
                showBanner(true, false,
                        enabled ? L.t("Automatic update checks turned on", "تم تفعيل التحقق التلقائي من التحديثات") : L.t("Automatic update checks turned off", "تم إيقاف التحقق التلقائي من التحديثات"),
                        enabled ? L.t("GitHub will be checked for new versions every time the app opens", "سيتم التحقق من GitHub بحثًا عن إصدارات جديدة عند كل فتح للتطبيق") : L.t("You can check GitHub for updates manually on this page at any time", "يمكنك التحقق يدويًا من تحديثات GitHub في هذه الصفحة في أي وقت"),
                        null);
            }

            @Override
            public void onIgnoreVersion(String version) {
                OriginBackupStore.setIgnoredUpdateVersion(MainActivity.this, version);
                showBanner(true, false, L.f("Update reminder for v%1$s ignored", "تم تجاهل تذكير التحديث للإصدار %1$s", version),
                        L.t("You will be reminded again when a newer version appears, and you can download manually in the update center at any time", "سيتم تذكيرك مجددًا عند ظهور إصدار أحدث، ويمكنك التنزيل يدويًا من مركز التحديثات في أي وقت"), null);
            }
        };
    }

    private void updateUpdateRow() {
        if (updateRowSubTv == null || updateRowTrailingTv == null) return;
        UpdateChecker.CheckResult res = latestUpdateResult != null ? latestUpdateResult : UpdateChecker.getLastResult();
        boolean autoOn = OriginBackupStore.isAutoCheckUpdateEnabled(this);
        if (res != null && res.ok && res.hasUpdate) {
            updateRowTrailingTv.setText(L.f("v%1$s available", "يتوفر الإصدار %1$s", res.latestVersion));
            updateRowTrailingTv.setTextColor(pal.ok);
            updateRowTrailingTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            updateRowSubTv.setText(L.f("GitHub has released v%1$s \u00b7 Tap to view release notes and download", "نشر GitHub الإصدار %1$s \u00b7 اضغط لعرض ملاحظات الإصدار والتنزيل", res.latestVersion));
        } else {
            updateRowTrailingTv.setText("v" + AppMeta.VERSION_NAME);
            updateRowTrailingTv.setTextColor(pal.textSecondary);
            updateRowTrailingTv.setTypeface(Typeface.DEFAULT);
            if (res != null && res.ok) {
                updateRowSubTv.setText(L.t("Latest GitHub version installed · Tap to view the changelog history", "أحدث إصدار من GitHub مثبّت · اضغط لعرض سجل التغييرات"));
            } else {
                updateRowSubTv.setText(autoOn
                        ? L.t("Checks GitHub for new versions at startup · View changelog", "يتحقق من GitHub بحثًا عن إصدارات جديدة عند البدء · عرض سجل التغييرات")
                        : L.t("Automatic checks off · Tap to check manually or view the changelog", "التحقق التلقائي متوقف · اضغط للتحقق يدويًا أو عرض سجل التغييرات"));
            }
        }
    }

    private void openAutoRestoreGuide() {
        LogSheet.showAutoRestoreGuideDialog(
                MainActivity.this,
                new Runnable() {
                    @Override
                    public void run() {
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1002);
                        }
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        triggerManualAutoRestoreCheck();
                    }
                }
        );
    }

    private void openPrivModeSheet() {
        PrivModeSheet.show(MainActivity.this, channelStatus, new PrivModeSheet.Callback() {
            @Override
            public void onModeSelected(PrivMode mode) {
                autoRestoreAttempted = false;
                if (mode == PrivMode.ROOT) {
                    requestAndTestRoot(false);
                } else {
                    refreshAllState(mode == PrivMode.AUTO, false);
                    showBanner(true, false, L.f("Privilege mode switched to %1$s", "تم تبديل وضع الصلاحيات إلى %1$s", mode.localizedTitle()), mode.localizedDesc(), null);
                }
            }

            @Override
            public void onTestRootClicked() {
                requestAndTestRoot(false);
            }

            @Override
            public void onActionShizukuClicked() {
                triggerShizukuAction();
            }
        });
    }

    private void handleChannelPrimaryAction() {
        PrivMode mode = channelStatus.selectedMode;
        if (mode == PrivMode.ROOT) {
            requestAndTestRoot(false);
            return;
        }
        if (mode == PrivMode.AUTO && !channelStatus.shizukuBinderReady && channelStatus.suBinaryPresent && !channelStatus.rootGranted) {
            requestAndTestRoot(true);
            return;
        }
        if (!channelStatus.shizukuBinderReady && AutoRestoreManager.buildShizukuLaunchIntent(this) == null) {
            openPrivModeSheet();
            return;
        }
        triggerShizukuAction();
    }

    private void triggerShizukuAction() {
        try {
            if (Shizuku.pingBinder()) {
                Shizuku.requestPermission(1001);
            } else {
                Intent shizukuIntent = AutoRestoreManager.buildShizukuLaunchIntent(MainActivity.this);
                if (shizukuIntent != null) {
                    startActivity(shizukuIntent);
                } else {
                    showShizukuMissingSheveryPrompt();
                }
            }
        } catch (Throwable t) {
            LogStore.err("Failed to request Shizuku permission", t);
            showShizukuMissingSheveryPrompt();
        }
    }

    private void showShizukuMissingSheveryPrompt() {
        NoticeDialogs.showShizukuMissingDialog(
                MainActivity.this,
                channelStatus.suBinaryPresent,
                new Runnable() {
                    @Override
                    public void run() {
                        openExternalUrl(AppMeta.SHEVERY_REPO_URL);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        copyTextWithBanner(L.t("Shevery repository link copied", "تم نسخ رابط مستودع Shevery"), AppMeta.SHEVERY_REPO_URL, "Shevery GitHub");
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        OriginBackupStore.setPrivMode(MainActivity.this, PrivMode.ROOT);
                        requestAndTestRoot(true);
                    }
                }
        );
    }

    private void requestAndTestRoot(final boolean keepAutoOrSwitchRoot) {
        if (busy) return;
        setBusy(true, L.t("Checking Root channel…", "جارٍ فحص قناة Root…"));
        showBanner(true, true, L.t("Requesting and checking Root access", "جارٍ طلب صلاحيات Root والتحقق منها"), L.t("If a Magisk prompt appears, tap Allow; for KernelSU / APatch, enable this app in their manager first", "إذا ظهرت مطالبة Magisk فاضغط «سماح»؛ وفي KernelSU / APatch فعّل هذا التطبيق من مديرهما أولًا"), null);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final StealthResult testRes = PrivClient.testRootChannel(MainActivity.this);
                if (testRes.ok && keepAutoOrSwitchRoot) {
                    OriginBackupStore.setPrivMode(MainActivity.this, PrivMode.ROOT);
                }
                final PrivClient.ChannelStatus st = PrivClient.inspectChannelStatus(MainActivity.this, false, false);
                final List<SimAuditInfo> refreshed = SimInspector.scanAllSims(MainActivity.this);
                for (SimAuditInfo info : refreshed) {
                    OriginBackupStore.backupIfAbsent(MainActivity.this, info);
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        channelStatus = st;
                        sims = refreshed;
                        setBusy(false, L.t("Apply masking now", "تطبيق الإخفاء الآن"));
                        renderShizukuCard();
                        updatePrivModeRow();
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        updateActionButtonsState();
                        lastResult = testRes;
                        showBanner(testRes.ok, testRes.partial, testRes.title,
                                testRes.summary + " (" + testRes.elapsedMs + "ms)", testRes);
                        rootLayout.performHapticFeedback(testRes.ok
                                ? HapticFeedbackConstants.CONFIRM
                                : HapticFeedbackConstants.REJECT);
                    }
                });
            }
        });
    }

    private void updatePrivModeRow() {
        if (privModeTrailingTv == null || privModeSubTv == null) return;
        PrivMode mode = channelStatus.selectedMode;
        if (mode == PrivMode.ROOT) {
            privModeTrailingTv.setText(L.t("Native Root", "Root الأصلي"));
            privModeSubTv.setText(channelStatus.rootGranted
                    ? (channelStatus.rootLabel.isEmpty()
                            ? L.t("UID 0 direct connection ready", "الاتصال المباشر UID 0 جاهز")
                            : L.f("UID 0 direct connection ready \u00b7 %1$s", "الاتصال المباشر UID 0 جاهز \u00b7 %1$s", channelStatus.rootLabel))
                    : L.t("Tap to request superuser access or switch back to Shizuku", "اضغط لطلب صلاحيات المستخدم الفائق أو العودة إلى Shizuku"));
        } else if (mode == PrivMode.SHIZUKU) {
            privModeTrailingTv.setText("Shizuku");
            privModeSubTv.setText(channelStatus.isShizukuActive()
                    ? L.t("Root-free Shizuku channel is running", "قناة Shizuku دون Root تعمل")
                    : L.t("Uses only the root-free Shizuku channel", "يستخدم قناة Shizuku دون Root فقط"));
        } else {
            String active = channelStatus.isRootActive() ? L.t("Auto · Root", "تلقائي · Root")
                    : (channelStatus.isShizukuActive() ? L.t("Auto · Shizuku", "تلقائي · Shizuku") : L.t("Smart auto", "تلقائي ذكي"));
            privModeTrailingTv.setText(active);
            privModeSubTv.setText(channelStatus.isReady()
                    ? L.f("Automatically routed to the %1$s channel", "تم التوجيه تلقائيًا إلى قناة %1$s", channelStatus.activeShortLabel())
                    : L.t("Detects Shizuku and native Root automatically; tap to switch manually", "يكتشف Shizuku وRoot الأصلي تلقائيًا؛ اضغط للتبديل يدويًا"));
        }
    }

    private void triggerManualAutoRestoreCheck() {
        if (busy) return;
        if (!channelStatus.isReady()) {
            showBanner(false, false, L.t("Privilege channel not ready yet", "قناة الصلاحيات غير جاهزة بعد"),
                    channelStatus.selectedMode == PrivMode.ROOT
                            ? L.t("Grant Root superuser access first, then check restore again", "امنح صلاحيات المستخدم الفائق Root أولًا، ثم تحقق من الاستعادة مجددًا")
                            : L.t("Start Shizuku or authorize native Root first, then check restore again", "شغّل Shizuku أو فوّض Root الأصلي أولًا، ثم تحقق من الاستعادة مجددًا"), null);
            return;
        }
        setBusy(true, L.t("Checking and restoring…", "جارٍ الفحص والاستعادة…"));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final AutoRestoreManager.RunOutcome out = AutoRestoreManager.runSync(
                        MainActivity.this, "ui_manual_check", false, true, false);
                final List<SimAuditInfo> refreshed = SimInspector.scanAllSims(MainActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        sims = refreshed;
                        setBusy(false, L.t("Apply masking now", "تطبيق الإخفاء الآن"));
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        if (out.status == AutoRestoreManager.RunOutcome.STATUS_ALREADY_CLEAN) {
                            showBanner(true, false, L.t("All guarded slots are active and healthy", "جميع الفتحات المحمية مفعّلة وسليمة"), L.t("No rewrite needed; the current masking configuration is complete", "لا حاجة لإعادة الكتابة؛ إعدادات الإخفاء الحالية مكتملة"), null);
                        } else if (out.status == AutoRestoreManager.RunOutcome.STATUS_SKIPPED_NO_PROFILES) {
                            showBanner(true, true, L.t("No guarded slots yet", "لا توجد فتحات محمية بعد"), L.t("Tap “Apply masking now” at the bottom first to add this slot to restart protection automatically", "اضغط أولًا «تطبيق الإخفاء الآن» في الأسفل لإضافة هذه الفتحة إلى حماية إعادة التشغيل تلقائيًا"), null);
                        } else if (out.result != null) {
                            lastResult = out.result;
                            showBanner(out.result.ok, out.result.partial, out.result.title,
                                    out.result.summary + " (" + out.result.elapsedMs + "ms)", out.result);
                        }
                    }
                });
            }
        });
    }

    private void updateAutoRestoreSub() {
        if (autoRestoreSubTv == null) return;
        if (!autoRestoreEnabled) {
            autoRestoreSubTv.setText(L.t("Off · Tap to see how restart restore works", "متوقف · اضغط لمعرفة كيفية عمل الاستعادة بعد إعادة التشغيل"));
            return;
        }
        List<OriginBackupStore.ActiveProfile> profiles = OriginBackupStore.getAllActiveProfiles(this);
        if (profiles.isEmpty()) {
            autoRestoreSubTv.setText(L.t("Added to protection automatically after applying · Tap to view autostart settings", "تُضاف إلى الحماية تلقائيًا بعد التطبيق · اضغط لعرض إعدادات التشغيل التلقائي"));
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < profiles.size(); i++) {
            if (i > 0) sb.append(" \u00b7 ");
            sb.append(profiles.get(i).shortLabel());
        }
        autoRestoreSubTv.setText(L.f("Guarding %1$s \u00b7 Tap to set up autostart",
                "الحماية مفعّلة لـ %1$s \u00b7 اضغط لإعداد التشغيل التلقائي", sb.toString()));
    }

    private TextView makeSectionHeader(String text, int topMarginDp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(pal.textHint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topMarginDp);
        lp.bottomMargin = dp(7);
        lp.setMarginStart(dp(12));
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout makeGroupedRow(float topRadDp, float botRadDp, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPaddingRelative(dp(15), dp(10.5f), dp(14), dp(10.5f));
        if (onClick != null) {
            row.setBackground(UiKit.rippleInsetRow(this, pal, topRadDp, botRadDp));
            row.setOnClickListener(onClick);
        }
        return row;
    }

    private LinearLayout makeRowTextPair(String title, String sub) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15f);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextColor(pal.textPrimary);
        col.addView(t);

        TextView s = new TextView(this);
        s.setTag("sub");
        s.setText(sub);
        s.setTextSize(11.8f);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2f);
        col.addView(s, sLp);
        return col;
    }

    private TextView makeTrailingValue() {
        TextView tv = new TextView(this);
        tv.setTextSize(13.5f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setMaxWidth(dp(122));
        tv.setGravity(Gravity.END);
        tv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(8));
        tv.setLayoutParams(lp);
        return tv;
    }

    private ImageView makeChevronRight() {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.CHEVRON_RIGHT, pal.textHint, 15, 1.95f));
        if (L.isRtl()) iv.setScaleX(-1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(16), dp(16));
        lp.setMarginStart(dp(5));
        iv.setLayoutParams(lp);
        return iv;
    }

    private EditText makeAppleInputRow(LinearLayout parent, String label, String hint, int maxLen) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(UiKit.roundRect(this, pal.surfaceAlt, 12, 0, 0));
        row.setPadding(dp(13), dp(3), dp(13), dp(3));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        rLp.topMargin = dp(9);

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextSize(13f);
        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        lbl.setTextColor(pal.textSecondary);
        row.addView(lbl, new LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(pal.textHint);
        et.setTextColor(pal.textPrimary);
        et.setTextSize(14f);
        et.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        et.setSingleLine(true);
        et.setBackground(null);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        row.addView(et, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        parent.addView(row, rLp);
        return et;
    }

    private boolean isBroadnetSim(SimAuditInfo sim) {
        if (sim == null) return false;
        if (sim.isChinaBroadnet()) return true;
        if (sim.subId > 0) {
            return OriginBackupStore.getBackup(this, sim.subId).isChinaBroadnet();
        }
        return false;
    }

    private boolean isSelectedOrAnyBroadnetSim() {
        SimAuditInfo sel = getSelectedSim();
        if (sel != null) {
            return isBroadnetSim(sel);
        }
        for (SimAuditInfo s : sims) {
            if (isBroadnetSim(s)) return true;
        }
        return false;
    }

    private void updateDeepModeDesc() {
        if (deepModeDescTv == null) return;
        boolean broadnet = isSelectedOrAnyBroadnetSim();
        if (deepStealthMode) {
            if (broadnet) {
                deepModeDescTv.setText(L.t("4-layer full masking is on (MCC/MNC and CarrierId are rewritten too). Note: a China Broadnet SIM was detected, so 5G will drop to 4G while the deep override is active; turning deep mode off or restoring brings 5G back.", "الإخفاء الكامل بأربع طبقات مفعّل (تُعاد كتابة MCC/MNC وCarrierId أيضًا). ملاحظة: تم اكتشاف شريحة China Broadnet، لذا ستنخفض 5G إلى 4G أثناء التجاوز العميق؛ وإيقاف الوضع العميق أو الاستعادة يعيد 5G."));
                deepModeDescTv.setTextColor(pal.warn);
            } else {
                deepModeDescTv.setText(L.t("4-layer full masking is on: SIM MCC/MNC, CarrierId, country code, carrier name and anti-roaming state are changed together (recommended).", "الإخفاء الكامل بأربع طبقات مفعّل: يتم تغيير MCC/MNC للشريحة وCarrierId ورمز الدولة واسم المشغّل وحالة منع التجوال معًا (موصى به)."));
                deepModeDescTv.setTextColor(pal.textHint);
            }
        } else {
            if (broadnet) {
                deepModeDescTv.setText(L.t("Compatibility mode: keeps China Broadnet's original MCC/MNC (5G is not downgraded) and only changes the country code, carrier name and anti-roaming state.", "وضع التوافق: يحتفظ بـ MCC/MNC الأصلي لـ China Broadnet (لا تنخفض 5G) ويغيّر فقط رمز الدولة واسم المشغّل وحالة منع التجوال."));
            } else {
                deepModeDescTv.setText(L.t("Compatibility mode: only changes the country code, carrier name and anti-roaming state (the original MCC/MNC is kept, so cellular APN and 5G are completely unaffected).", "وضع التوافق: يغيّر فقط رمز الدولة واسم المشغّل وحالة منع التجوال (يبقى MCC/MNC الأصلي، فلا تتأثر APN الخلوية و5G إطلاقًا)."));
            }
            deepModeDescTv.setTextColor(pal.textHint);
        }
    }

    private void syncDraftViews() {
        syncingInputs = true;
        updateSelectorLabelsOnly();
        customIsoEt.setText(draftIso);
        customCarrierEt.setText(draftCarrier);
        customMccMncEt.setText(draftMccMnc);
        syncingInputs = false;
    }

    private void updateSelectorLabelsOnly() {
        RegionCatalog.RegionItem r = RegionCatalog.findRegion(draftIso);
        String flag = RegionCatalog.flagForCode(draftIso);
        regionFlagBadgeTv.setText(flag);
        if (r != null) {
            regionTrailingTv.setText(r.displayName() + " " + r.code);
            regionSubTv.setText("ISO " + r.code.toLowerCase(Locale.ROOT));
        } else if (!draftIso.isEmpty()) {
            regionTrailingTv.setText(draftIso);
            regionSubTv.setText(L.t("Custom 2-letter ISO country code", "رمز دولة ISO مخصص من حرفين"));
        } else {
            regionTrailingTv.setText(L.t("Not selected", "غير محدد"));
            regionSubTv.setText(L.t("Tap to search or quick-pick", "اضغط للبحث أو الاختيار السريع"));
        }

        if (!draftCarrier.isEmpty()) {
            carrierTrailingTv.setText(draftCarrier);
            carrierSubTv.setText(draftMccMnc.isEmpty()
                    ? L.t("Overrides the carrier name only", "يتجاوز اسم المشغّل فقط")
                    : ("MCC/MNC " + draftMccMnc + " · " + (draftShortName.isEmpty() ? draftCarrier : draftShortName)));
        } else {
            carrierTrailingTv.setText(L.t("No change", "دون تغيير"));
            carrierSubTv.setText(L.t("Tap to pick a preset carrier or enter one manually", "اضغط لاختيار مشغّل معدّ مسبقًا أو إدخاله يدويًا"));
        }
    }

    private void refreshAllState() {
        refreshAllState(false, false);
    }

    private void refreshAllState(final boolean forceRootProbe, final boolean interactiveRootProbe) {
        if (isFinishing() || isDestroyed() || worker.isShutdown()) return;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final PrivClient.ChannelStatus status = PrivClient.inspectChannelStatus(
                        MainActivity.this, forceRootProbe, interactiveRootProbe);

                final List<SimAuditInfo> scanned = SimInspector.scanAllSims(MainActivity.this);
                OriginBackupStore.migrateLegacyChoicesIfNeeded(MainActivity.this, scanned);
                for (SimAuditInfo info : scanned) {
                    OriginBackupStore.backupIfAbsent(MainActivity.this, info);
                }

                // Detect guarded slots whose configuration was lost on restart (respecting SIM readiness, cooldown window and this-boot circuit breaker)
                boolean hasDrifted = false;
                if (status.isReady() && autoRestoreEnabled && !busy && !autoRestoreAttempted
                        && !AutoRestoreManager.isInCooldown(MainActivity.this)) {
                    for (SimAuditInfo s : scanned) {
                        OriginBackupStore.ActiveProfile p = OriginBackupStore.getActiveProfile(MainActivity.this, s.subId);
                        if (p != null
                                && SimInspector.isSimReadyForApply(MainActivity.this, s)
                                && !AutoRestoreManager.isCircuitTripped(MainActivity.this, s.subId)
                                && AutoRestoreManager.needsRestore(s, p)) {
                            hasDrifted = true;
                            break;
                        }
                    }
                }
                final boolean shouldAutoRestore = hasDrifted;

                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        channelStatus = status;
                        sims = scanned;
                        if (selectedSlotIndex < 0 && !sims.isEmpty()) {
                            selectedSlotIndex = sims.get(0).slotIndex;
                            for (SimAuditInfo s : sims) {
                                if (SimAuditInfo.isCnMccMnc(s.simOperator) || SimAuditInfo.isCnIso(s.simCountryIso)) {
                                    selectedSlotIndex = s.slotIndex;
                                    break;
                                }
                            }
                            loadDraftForSelectedSim();
                        }
                        renderShizukuCard();
                        updatePrivModeRow();
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        updateActionButtonsState();
                        if (shouldAutoRestore && !busy) {
                            autoRestoreAttempted = true;
                            executeForegroundAutoRestore();
                        }
                    }
                });
            }
        });
    }

    private void executeForegroundAutoRestore() {
        if (isFinishing() || isDestroyed() || worker.isShutdown()) return;
        setBusy(true, L.t("Restart reset detected, auto-restoring…", "تم اكتشاف إعادة تعيين بعد إعادة التشغيل، جارٍ الاستعادة التلقائية…"));
        showBanner(true, true, L.t("SIM configuration was cleared by a restart", "تم مسح إعدادات الشريحة بسبب إعادة التشغيل"), L.t("Automatically restoring the last guarded masking configuration…", "جارٍ استعادة إعدادات الإخفاء المحمية الأخيرة تلقائيًا…"), null);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final AutoRestoreManager.RunOutcome out = AutoRestoreManager.runSync(
                        MainActivity.this, "ui_foreground", false, false, false);
                final List<SimAuditInfo> refreshed = SimInspector.scanAllSims(MainActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        sims = refreshed;
                        setBusy(false, L.t("Apply masking now", "تطبيق الإخفاء الآن"));
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        if (out.result != null) {
                            lastResult = out.result;
                            showBanner(out.result.ok, out.result.partial, out.result.title,
                                    out.result.summary + " (" + out.result.elapsedMs + "ms)", out.result);
                            rootLayout.performHapticFeedback(out.result.ok
                                    ? HapticFeedbackConstants.CONFIRM
                                    : HapticFeedbackConstants.REJECT);
                        }
                    }
                });
            }
        });
    }

    private SimAuditInfo getSelectedSim() {
        for (SimAuditInfo s : sims) {
            if (s.slotIndex == selectedSlotIndex) return s;
        }
        return sims.isEmpty() ? null : sims.get(0);
    }

    private void loadDraftForSelectedSim() {
        SimAuditInfo sim = getSelectedSim();
        if (sim == null) return;
        String lastIso = OriginBackupStore.getLastIso(this, sim.subId);
        String lastCar = OriginBackupStore.getLastCarrier(this, sim.subId);
        String lastShort = OriginBackupStore.getLastShort(this, sim.subId);
        String lastMcc = OriginBackupStore.getLastMccMnc(this, sim.subId);

        if (!lastIso.isEmpty()) {
            draftIso = lastIso;
            draftCarrier = lastCar;
            draftShortName = lastShort;
            draftMccMnc = lastMcc;
        } else if (!sim.overrideIso.isEmpty()) {
            draftIso = sim.overrideIso.toUpperCase(Locale.ROOT);
            draftCarrier = sim.overrideCarrier;
            draftShortName = sim.overrideCarrier;
            RegionCatalog.CarrierItem defC = RegionCatalog.getDefaultCarrierForRegion(draftIso);
            draftMccMnc = defC != null ? defC.mccMnc : "";
        } else {
            draftIso = "JP";
            draftCarrier = "NTT docomo";
            draftShortName = "docomo";
            draftMccMnc = "44010";
        }
        syncDraftViews();
    }

    private void renderShizukuCard() {
        PrivClient.ChannelStatus st = channelStatus;
        boolean showSheveryBar = !st.shizukuGranted && !st.isRootActive();
        if (st.isRootActive()) {
            shizukuDot.setBackground(UiKit.circle(pal.ok));
            shizukuTitleTv.setText(L.t("Native Root privilege channel is healthy", "قناة صلاحيات Root الأصلية سليمة"));
            String mgr = st.rootLabel.isEmpty() ? L.t("UID 0 direct", "اتصال مباشر UID 0") : st.rootLabel;
            shizukuSubTv.setText(L.f("%1$s \u00b7 No Shizuku, no reboot \u00b7 Tap to switch mode",
                    "%1$s \u00b7 دون Shizuku ودون إعادة تشغيل \u00b7 اضغط لتبديل الوضع", mgr));
            shizukuReadyTag.setText(L.t("Root ready", "Root جاهز"));
            shizukuReadyTag.setVisibility(View.VISIBLE);
            shizukuActionBtn.setVisibility(View.GONE);
            shizukuCard.setBackground(UiKit.appleCard(this, pal));
        } else if (st.isShizukuActive()) {
            shizukuDot.setBackground(UiKit.circle(pal.ok));
            shizukuTitleTv.setText(L.t("Shizuku privilege channel is healthy", "قناة صلاحيات Shizuku سليمة"));
            shizukuSubTv.setText(L.t("Reboot-free 4-layer override · Live read-back · Tap to switch to Root", "تجاوز بأربع طبقات دون إعادة تشغيل · قراءة لحظية · اضغط للتبديل إلى Root"));
            shizukuReadyTag.setText("Shizuku");
            shizukuReadyTag.setVisibility(View.VISIBLE);
            shizukuActionBtn.setVisibility(View.GONE);
            shizukuCard.setBackground(UiKit.appleCard(this, pal));
        } else if (st.selectedMode == PrivMode.ROOT) {
            shizukuDot.setBackground(UiKit.circle(st.suBinaryPresent ? pal.warn : pal.err));
            shizukuTitleTv.setText(st.suBinaryPresent ? L.t("Root waiting for authorization", "Root بانتظار التفويض") : L.t("No Root access detected", "لم يتم اكتشاف صلاحيات Root"));
            shizukuSubTv.setText(st.suBinaryPresent
                    ? (st.rootLabel.isEmpty()
                            ? L.t("Root environment detected \u00b7 Tap Authorize on the side; KernelSU/APatch must be enabled in their manager",
                                    "تم اكتشاف بيئة Root \u00b7 اضغط \u00abتفويض\u00bb في الجانب؛ ويجب تفعيل KernelSU/APatch من مديرهما")
                            : L.f("Root environment detected (%1$s) \u00b7 Tap Authorize on the side; KernelSU/APatch must be enabled in their manager",
                                    "تم اكتشاف بيئة Root (%1$s) \u00b7 اضغط \u00abتفويض\u00bb في الجانب؛ ويجب تفعيل KernelSU/APatch من مديرهما", st.rootLabel))
                    : L.t("No su access on this device \u00b7 Tap to switch back to Shizuku or use Shevery",
                            "لا توجد صلاحيات su على هذا الجهاز \u00b7 اضغط للعودة إلى Shizuku أو استخدام Shevery"));
            shizukuReadyTag.setVisibility(View.GONE);
            shizukuActionBtn.setText(st.suBinaryPresent ? L.t("Authorize Root", "تفويض Root") : L.t("Retry Root", "إعادة محاولة Root"));
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp,
                    st.suBinaryPresent ? pal.warn : pal.err, 1.0f));
        } else if (st.shizukuBinderReady) {
            shizukuDot.setBackground(UiKit.circle(pal.warn));
            shizukuTitleTv.setText(L.t("Shizuku waiting for authorization", "Shizuku بانتظار التفويض"));
            shizukuSubTv.setText(L.t("Grant permission to modify the SIM tracelessly · Tap to switch to Root", "امنح الإذن لتعديل الشريحة دون أثر · اضغط للتبديل إلى Root"));
            shizukuReadyTag.setVisibility(View.GONE);
            shizukuActionBtn.setText(L.t("Authorize now", "التفويض الآن"));
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp, pal.warn, 1.0f));
        } else if (st.selectedMode == PrivMode.AUTO && st.suBinaryPresent) {
            shizukuDot.setBackground(UiKit.circle(pal.warn));
            shizukuTitleTv.setText(st.rootLabel.isEmpty()
                    ? L.t("Root environment detected", "تم اكتشاف بيئة Root")
                    : L.f("Root environment detected \u00b7 %1$s", "تم اكتشاف بيئة Root \u00b7 %1$s", st.rootLabel));
            shizukuSubTv.setText(L.t("Authorize native Root in one tap without Shizuku, or use Shevery below", "فوّض Root الأصلي بضغطة واحدة دون Shizuku، أو استخدم Shevery في الأسفل"));
            shizukuReadyTag.setVisibility(View.GONE);
            shizukuActionBtn.setText(L.t("Enable Root", "تفعيل Root"));
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp, pal.warn, 1.0f));
        } else {
            shizukuDot.setBackground(UiKit.circle(pal.err));
            shizukuTitleTv.setText(L.t("No Shizuku / Root access detected", "لم يتم اكتشاف صلاحيات Shizuku / Root"));
            shizukuSubTv.setText(autoRestoreEnabled && OriginBackupStore.hasAnyActiveProfile(this)
                    ? L.t("Start Shizuku / Shevery or authorize Root and the configuration will be restored automatically", "شغّل Shizuku / Shevery أو فوّض Root وستتم استعادة الإعدادات تلقائيًا")
                    : L.t("Install and start Shizuku / Shevery, or tap here to switch to native Root", "ثبّت وشغّل Shizuku / Shevery، أو اضغط هنا للتبديل إلى Root الأصلي"));
            shizukuReadyTag.setVisibility(View.GONE);
            boolean hasShizuku = AutoRestoreManager.buildShizukuLaunchIntent(this) != null;
            shizukuActionBtn.setText(hasShizuku ? L.t("Start service", "بدء الخدمة") : L.t("Switch mode", "تبديل الوضع"));
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp, pal.err, 1.0f));
        }
        if (shizukuSheveryWrap != null) {
            shizukuSheveryWrap.setVisibility(showSheveryBar ? View.VISIBLE : View.GONE);
        }
    }

    private void renderSimTabs() {
        simTabsContainer.removeAllViews();
        if (sims.isEmpty()) {
            simTabsContainer.setVisibility(View.VISIBLE);
            TextView empty = new TextView(this);
            empty.setText(L.t("No active SIM slot detected. Make sure a SIM is inserted and the privilege channel is ready", "لم يتم اكتشاف فتحة شريحة نشطة. تأكد من إدخال شريحة وجاهزية قناة الصلاحيات"));
            empty.setTextSize(13f);
            empty.setTextColor(pal.textHint);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(14), dp(16), dp(14));
            empty.setBackground(UiKit.appleCard(this, pal));
            simTabsContainer.addView(empty, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        // With a single SIM, hide the switcher bar so the hero card stays focused
        if (sims.size() == 1) {
            simTabsContainer.setVisibility(View.GONE);
            return;
        }

        simTabsContainer.setVisibility(View.VISIBLE);
        int activeIdx = 0;
        String[] titles = new String[sims.size()];
        String[] subs = new String[sims.size()];
        int[] dots = new int[sims.size()];
        for (int i = 0; i < sims.size(); i++) {
            SimAuditInfo s = sims.get(i);
            if (s.slotIndex == selectedSlotIndex) activeIdx = i;
            String flag = RegionCatalog.flagForCode(s.simCountryIso);
            titles[i] = flag + " SIM " + s.getSlotNumber();
            String isoShow = s.simCountryIso.isEmpty() ? "--" : s.simCountryIso.toUpperCase(Locale.ROOT);
            subs[i] = isoShow + " · " + s.getTitleOperator();
            int score = s.getSimStealthScore();
            dots[i] = score >= 6 ? pal.ok : (score >= 4 ? pal.warn : pal.err);
        }

        UiKit.SegmentedControlView seg = new UiKit.SegmentedControlView(this, pal);
        seg.setSegments(titles, subs, dots, activeIdx, new UiKit.SegmentedControlView.OnSegmentSelected() {
            @Override
            public void onSelected(int index) {
                if (index >= 0 && index < sims.size()) {
                    selectedSlotIndex = sims.get(index).slotIndex;
                    loadDraftForSelectedSim();
                    renderRadarCard();
                }
            }
        });
        simTabsContainer.addView(seg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void renderRadarCard() {
        SimAuditInfo sim = getSelectedSim();
        radarGridContainer.removeAllViews();
        if (sim == null) {
            stealthRingView.setScore(0, 6);
            radarHeaderFlagTv.setText("\uD83D\uDCF5");
            radarHeaderTitleTv.setText(L.t("No SIM available to inspect", "لا توجد شريحة متاحة للفحص"));
            radarHeaderMetaTv.setText(L.t("Insert a SIM and get Root / Shizuku ready; scanning then runs automatically", "أدخل شريحة وجهّز Root / Shizuku؛ وسيعمل الفحص تلقائيًا"));
            radarScoreBadgeTv.setText(L.t("Not ready", "غير جاهز"));
            radarScoreBadgeTv.setTextColor(pal.textHint);
            radarScoreBadgeTv.setBackground(UiKit.roundRect(this, pal.surfaceAlt, 999, 0, 0));
            radarHintTv.setVisibility(View.GONE);
            return;
        }

        int score = sim.getSimStealthScore();
        stealthRingView.setScore(score, 6);
        radarHeaderFlagTv.setText(RegionCatalog.flagForCode(sim.simCountryIso));
        radarHeaderTitleTv.setText(sim.getTitleOperator());

        String isoShow = sim.simCountryIso.isEmpty() ? "—" : sim.simCountryIso.toUpperCase(Locale.ROOT);
        radarHeaderMetaTv.setText("SIM " + sim.getSlotNumber() + " · ISO " + isoShow + " · " + fmt(sim.simOperator));

        int badgeColor;
        int badgeBg;
        String badgeText;
        if (score >= 6) {
            badgeColor = pal.ok;
            badgeBg = pal.okSoft;
            badgeText = L.f("\u25cf Fully masked %1$d/6", "\u25cf مخفي تمامًا %1$d/6", score);
        } else if (score >= 4) {
            badgeColor = pal.warn;
            badgeBg = pal.warnSoft;
            badgeText = L.f("\u25cf Partially masked %1$d/6", "\u25cf إخفاء جزئي %1$d/6", score);
        } else {
            badgeColor = pal.err;
            badgeBg = pal.errSoft;
            badgeText = L.f("\u25cf Traits exposed %1$d/6", "\u25cf السمات مكشوفة %1$d/6", score);
        }
        radarScoreBadgeTv.setText(badgeText);
        radarScoreBadgeTv.setTextColor(badgeColor);
        radarScoreBadgeTv.setBackground(UiKit.roundRect(this, badgeBg, 999, 0, 0));

        boolean isoClean = !sim.simCountryIso.isEmpty() && !SimAuditInfo.isCnIso(sim.simCountryIso);
        boolean opClean = !sim.simOperator.isEmpty() && !SimAuditInfo.isCnMccMnc(sim.simOperator);
        boolean simNameClean = !sim.simOperatorName.isEmpty() && !SimAuditInfo.isCnName(sim.simOperatorName);
        boolean cidClean = !SimAuditInfo.isCnName(sim.simCarrierIdName);
        boolean netNameClean = !SimAuditInfo.isCnName(sim.networkOperatorName);
        boolean dispClean = !SimAuditInfo.isCnName(sim.subDisplayName);
        boolean roamClean = !sim.isNetworkRoaming;
        boolean towerClean = sim.isNetworkClean();

        String cidDisplay;
        if (sim.simCarrierId > 0) {
            cidDisplay = sim.simCarrierIdName.isEmpty()
                    ? ("#" + sim.simCarrierId)
                    : (sim.simCarrierIdName + " #" + sim.simCarrierId);
        } else {
            cidDisplay = fmt(sim.simCarrierIdName);
        }

        addRadarPair(
                L.t("SIM country code", "رمز دولة الشريحة"), fmt(sim.simCountryIso.toUpperCase(Locale.ROOT)), isoClean ? pal.ok : pal.err, null,
                "MCC / MNC", fmt(sim.simOperator), opClean ? pal.ok : pal.err, null,
                true
        );
        addRadarPair(
                L.t("SIM carrier name", "اسم مشغّل الشريحة"), fmt(sim.simOperatorName), simNameClean ? pal.ok : pal.err, null,
                "Carrier ID", cidDisplay, cidClean ? pal.ok : pal.err, null,
                true
        );

        final boolean netClickable = !netNameClean && sim.hasOverride() && !sim.networkOperatorName.isEmpty();
        final SimAuditInfo clickedSim = sim;
        View.OnClickListener netClick = netClickable ? new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                String targetName = !clickedSim.overrideCarrier.isEmpty() ? clickedSim.overrideCarrier : draftCarrier;
                showNetworkNameUnchangedPrompt(clickedSim.networkOperatorName, targetName, "");
            }
        } : null;

        addRadarPair(
                netClickable ? L.t("Network display name · Troubleshoot ›", "اسم عرض الشبكة · استكشاف الأخطاء ›") : L.t("Network display name", "اسم عرض الشبكة"), fmt(sim.networkOperatorName), netNameClean ? pal.ok : pal.warn, netClick,
                L.t("Slot display name", "اسم عرض الفتحة"), fmt(sim.subDisplayName), dispClean ? pal.ok : pal.warn, null,
                true
        );
        addRadarPair(
                L.t("Roaming state", "حالة التجوال"), sim.isNetworkRoaming ? L.t("Roaming (exposed)", "تجوال (مكشوف)") : L.t("Home network", "الشبكة المحلية"), roamClean ? pal.ok : pal.warn, null,
                L.t("Cellular tower", "برج الاتصال الخلوي"), fmt(sim.networkCountryIso.toUpperCase(Locale.ROOT)) + " / " + fmt(sim.networkOperator),
                towerClean ? pal.ok : pal.textHint, null,
                false
        );

        if (!towerClean) {
            radarHintTv.setVisibility(View.VISIBLE);
            radarHintTv.setText(L.t("All 6 core SIM identity fields can be masked tracelessly; the “cellular tower” field is broadcast by the physical tower you are connected to — to clear even that, turn on Airplane mode + Wi-Fi.", "يمكن إخفاء حقول هوية الشريحة الستة الأساسية دون أثر؛ أما حقل «برج الاتصال الخلوي» فيبثه البرج الفعلي المتصل به — ولمسحه أيضًا فعّل وضع الطيران + Wi-Fi."));
        } else {
            radarHintTv.setVisibility(View.VISIBLE);
            radarHintTv.setText(L.t("The current cellular tower shows no unusual region traits; all SIM and network fields are in a clean state.", "لا يُظهر برج الاتصال الخلوي الحالي أي سمات منطقة غير معتادة؛ وجميع حقول الشريحة والشبكة في حالة نظيفة."));
        }
        updateDeepModeDesc();
    }

    private void addRadarPair(
            String k1, String v1, int c1, View.OnClickListener click1,
            String k2, String v2, int c2, View.OnClickListener click2,
            boolean bottomGap
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (bottomGap) rLp.bottomMargin = dp(9);

        LinearLayout cell1 = makeRadarCell(k1, v1, c1, click1);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp1.setMarginEnd(dp(9));
        row.addView(cell1, lp1);

        LinearLayout cell2 = makeRadarCell(k2, v2, c2, click2);
        row.addView(cell2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        radarGridContainer.addView(row, rLp);
    }

    private LinearLayout makeRadarCell(String label, String val, int dotColor, View.OnClickListener onClick) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(10.5f), dp(12), dp(10.5f));
        if (onClick != null) {
            box.setBackground(UiKit.rippleRoundRect(this, pal.surfaceAlt, pal.ripple, pal.innerRadiusDp,
                    UiKit.withAlpha(pal.warn, pal.dark ? 0x55 : 0x3A), 0.7f));
            box.setOnClickListener(onClick);
        } else {
            box.setBackground(UiKit.roundRect(this, pal.surfaceAlt, pal.innerRadiusDp, 0, 0));
        }

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(UiKit.circle(dotColor));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dLp.setMarginEnd(dp(6));
        top.addView(dot, dLp);

        TextView kTv = new TextView(this);
        kTv.setText(label);
        kTv.setTextSize(11f);
        kTv.setSingleLine(true);
        kTv.setEllipsize(TextUtils.TruncateAt.END);
        kTv.setTextColor(onClick != null ? pal.warn : pal.textHint);
        top.addView(kTv);
        box.addView(top);

        TextView vTv = new TextView(this);
        vTv.setText(val);
        vTv.setTextSize(13.5f);
        vTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        vTv.setSingleLine(true);
        vTv.setEllipsize(TextUtils.TruncateAt.END);
        vTv.setTextColor(pal.textPrimary);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(4.5f);
        box.addView(vTv, vLp);
        return box;
    }

    private void showNetworkNameUnchangedPrompt(String currentNetName, String targetCarrier, String brandErr) {
        NoticeDialogs.showNetworkNameUnchangedDialog(
                MainActivity.this,
                currentNetName,
                targetCarrier,
                deepStealthMode,
                brandErr,
                deepStealthMode ? null : new Runnable() {
                    @Override
                    public void run() {
                        deepStealthMode = true;
                        if (deepModeSwitch != null) {
                            deepModeSwitch.setChecked(true, true);
                        }
                        OriginBackupStore.setDeepStealthEnabled(MainActivity.this, true);
                        updateDeepModeDesc();
                        executeApply();
                    }
                }
        );
    }

    private void executeApply() {
        if (busy) return;
        if (!channelStatus.isReady()) {
            if (channelStatus.selectedMode != PrivMode.ROOT && !channelStatus.shizukuGranted) {
                if (channelStatus.shizukuBinderReady) {
                    triggerShizukuAction();
                } else {
                    showShizukuMissingSheveryPrompt();
                }
            } else {
                showBanner(false, false, L.t("Privilege channel not ready yet", "قناة الصلاحيات غير جاهزة بعد"),
                        channelStatus.selectedMode == PrivMode.ROOT
                                ? L.t("Grant Root superuser access first, then try again", "امنح صلاحيات المستخدم الفائق Root أولًا، ثم حاول مجددًا")
                                : L.t("Start and authorize Shizuku first, or tap the card at the top to enable native Root mode", "شغّل Shizuku وفوّضه أولًا، أو اضغط البطاقة في الأعلى لتفعيل وضع Root الأصلي"), null);
            }
            return;
        }
        final SimAuditInfo targetSim = getSelectedSim();
        if (targetSim == null) {
            showBanner(false, false, L.t("No valid SIM selected", "لم يتم تحديد شريحة صالحة"), L.t("Make sure the device has recognized a SIM first", "تأكد أولًا من أن الجهاز تعرّف على شريحة"), null);
            return;
        }

        // Before a China Broadnet user first applies with deep stealth mode, warn that 5G drops to 4G
        if (deepStealthMode && isBroadnetSim(targetSim) && !broadnetDeepConfirmedSubs.contains(targetSim.subId)) {
            NoticeDialogs.showBroadnet5gWarningDialog(
                    MainActivity.this,
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            deepStealthMode = false;
                            if (deepModeSwitch != null) {
                                deepModeSwitch.setChecked(false, true);
                            }
                            OriginBackupStore.setDeepStealthEnabled(MainActivity.this, false);
                            updateDeepModeDesc();
                            performApplyNow(targetSim, false);
                        }
                    },
                    new Runnable() {
                        @Override
                        public void run() {
                            broadnetDeepConfirmedSubs.add(targetSim.subId);
                            performApplyNow(targetSim, true);
                        }
                    }
            );
            return;
        }

        performApplyNow(targetSim, deepStealthMode);
    }

    private void performApplyNow(final SimAuditInfo targetSim, final boolean deep) {
        final String iso = draftIso;
        final String carrier = draftCarrier;
        final String shortName = draftShortName;
        final String mccMnc = draftMccMnc;

        setBusy(true, L.t("Applying masking…", "جارٍ تطبيق الإخفاء…"));
        showBanner(true, true, L.t("Writing masking configuration", "جارٍ كتابة إعدادات الإخفاء"),
                L.f("Target %1$s \u00b7 %2$s%3$s", "الهدف %1$s \u00b7 %2$s%3$s", iso, carrier,
                        deep && !mccMnc.isEmpty() ? (" (" + mccMnc + ")") : ""), null);

        worker.execute(new Runnable() {
            @Override
            public void run() {
                final StealthResult res = PrivClient.applyStealth(
                        MainActivity.this, targetSim, iso, carrier, shortName, mccMnc, deep);
                final List<SimAuditInfo> refreshed = SimInspector.scanAllSims(MainActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        sims = refreshed;
                        setBusy(false, L.t("Apply masking now", "تطبيق الإخفاء الآن"));
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        lastResult = res;
                        showBanner(res.ok, res.partial, res.title,
                                res.summary + " (" + res.elapsedMs + "ms)", res);
                        rootLayout.performHapticFeedback(res.ok
                                ? HapticFeedbackConstants.CONFIRM
                                : HapticFeedbackConstants.REJECT);

                        // After applying, check whether the network display name failed to change; if so, show the fix/impact dialog
                        if (res.ok && !carrier.isEmpty() && !isFinishing() && !isDestroyed()) {
                            SimAuditInfo afterSim = null;
                            for (SimAuditInfo s : refreshed) {
                                if (s != null && s.subId == targetSim.subId) {
                                    afterSim = s;
                                    break;
                                }
                            }
                            String afterNet = afterSim != null ? afterSim.networkOperatorName : res.afterNetworkName;
                            boolean unchanged = res.networkNameUnchanged
                                    || StealthResult.isNetworkNameUnchanged(carrier, shortName, targetSim.networkOperatorName, afterNet);
                            if (unchanged) {
                                showNetworkNameUnchangedPrompt(afterNet, carrier, res.brandOverrideErr);
                            }
                        }
                    }
                });
            }
        });
    }

    private void confirmAndReset() {
        if (busy) return;
        if (!channelStatus.isReady()) {
            if (channelStatus.selectedMode != PrivMode.ROOT && !channelStatus.shizukuGranted) {
                if (channelStatus.shizukuBinderReady) {
                    triggerShizukuAction();
                } else {
                    showShizukuMissingSheveryPrompt();
                }
            } else {
                showBanner(false, false, L.t("Privilege channel not ready yet", "قناة الصلاحيات غير جاهزة بعد"),
                        channelStatus.selectedMode == PrivMode.ROOT
                                ? L.t("Grant Root superuser access first", "امنح صلاحيات المستخدم الفائق Root أولًا")
                                : L.t("Start and authorize Shizuku first, or enable native Root mode", "شغّل Shizuku وفوّضه أولًا، أو فعّل وضع Root الأصلي"), null);
            }
            return;
        }
        final SimAuditInfo targetSim = getSelectedSim();
        if (targetSim == null) return;

        OriginBackupStore.OriginSnapshot snap = OriginBackupStore.getBackup(this, targetSim.subId);
        String origName = snap.getBestOriginalName();
        String msg = origName.isEmpty()
                ? L.t("This clears all CarrierConfig and branding overrides for this slot and losslessly restores the original MCC/MNC and slot name.",
                        "سيؤدي هذا إلى مسح جميع تجاوزات CarrierConfig والعلامة لهذه الفتحة واستعادة MCC/MNC الأصلي واسم الفتحة دون فقدان.")
                : L.f("This clears all CarrierConfig and branding overrides for this slot and restores the original name \u201c%1$s\u201d recorded when the app was first opened, along with the original MCC/MNC.",
                        "سيؤدي هذا إلى مسح جميع تجاوزات CarrierConfig والعلامة لهذه الفتحة واستعادة الاسم الأصلي \u00ab%1$s\u00bb المسجّل عند فتح التطبيق لأول مرة، مع MCC/MNC الأصلي.",
                        origName);

        LogSheet.showConfirmDialog(
                this,
                L.f("Restore SIM %1$d to its original configuration?", "استعادة إعدادات الشريحة %1$d الأصلية؟", targetSim.getSlotNumber()),
                msg,
                L.t("Confirm restore", "تأكيد الاستعادة"),
                true,
                new Runnable() {
                    @Override
                    public void run() {
                        executeReset(targetSim);
                    }
                }
        );
    }

    private void executeReset(final SimAuditInfo targetSim) {
        setBusy(true, L.t("Restoring original configuration…", "جارٍ استعادة الإعدادات الأصلية…"));
        showBanner(true, true, L.f("Restoring SIM %1$d", "جارٍ استعادة الشريحة %1$d", targetSim.getSlotNumber()), L.t("Clearing all masking overrides…", "جارٍ مسح جميع تجاوزات الإخفاء…"), null);

        worker.execute(new Runnable() {
            @Override
            public void run() {
                final StealthResult res = PrivClient.resetStealth(MainActivity.this, targetSim);
                if (res.ok) {
                    OriginBackupStore.clearLastChoice(MainActivity.this, targetSim.subId);
                }
                final List<SimAuditInfo> refreshed = SimInspector.scanAllSims(MainActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        sims = refreshed;
                        setBusy(false, L.t("Apply masking now", "تطبيق الإخفاء الآن"));
                        if (res.ok) {
                            syncDraftToRestoredSim(targetSim.subId, refreshed);
                        }
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        lastResult = res;
                        showBanner(res.ok, res.partial, res.title,
                                res.summary + " (" + res.elapsedMs + "ms)", res);
                    }
                });
            }
        });
    }

    /**
     * After a successful restore, reset the masking-target and custom-value inputs to the slot's real restored originals,
     * so the UI does not keep showing the pre-restore custom ISO / carrier SPN / MCC+MNC.
     */
    private void syncDraftToRestoredSim(int subId, List<SimAuditInfo> refreshed) {
        SimAuditInfo restored = null;
        if (refreshed != null) {
            for (SimAuditInfo s : refreshed) {
                if (s != null && s.subId == subId) {
                    restored = s;
                    break;
                }
            }
        }
        if (restored == null) {
            restored = getSelectedSim();
        }

        OriginBackupStore.OriginSnapshot snap = OriginBackupStore.getBackup(this, subId);
        String rIso = (restored != null && !restored.simCountryIso.isEmpty())
                ? restored.simCountryIso.toUpperCase(Locale.ROOT)
                : snap.origSimIso.toUpperCase(Locale.ROOT);
        String rMcc = (restored != null && !restored.simOperator.isEmpty())
                ? restored.simOperator
                : snap.origSimOp;
        String rCar = snap.getBestOriginalName();
        if (rCar.isEmpty() && restored != null) {
            if (!restored.simOperatorName.isEmpty()) {
                rCar = restored.simOperatorName;
            } else if (!restored.subDisplayName.isEmpty()) {
                rCar = restored.subDisplayName;
            } else if (!restored.networkOperatorName.isEmpty()) {
                rCar = restored.networkOperatorName;
            }
        }

        if (!rIso.isEmpty() || !rCar.isEmpty() || !rMcc.isEmpty()) {
            draftIso = rIso;
            draftCarrier = rCar;
            draftShortName = rCar;
            draftMccMnc = rMcc;
        } else {
            draftIso = "JP";
            draftCarrier = "NTT docomo";
            draftShortName = "docomo";
            draftMccMnc = "44010";
        }
        if (customIsoEt != null) customIsoEt.clearFocus();
        if (customCarrierEt != null) customCarrierEt.clearFocus();
        if (customMccMncEt != null) customMccMncEt.clearFocus();
        syncDraftViews();
    }

    private void setBusy(boolean isBusy, String applyLabel) {
        busy = isBusy;
        applySpinner.setVisibility(isBusy ? View.VISIBLE : View.GONE);
        applyCheckIv.setVisibility(isBusy ? View.GONE : View.VISIBLE);
        applyBtnTv.setText(applyLabel);
        updateActionButtonsState();
    }

    private void updateActionButtonsState() {
        boolean ready = !busy && channelStatus.isReady() && !sims.isEmpty();
        boolean clickable = !busy;
        applyBtn.setEnabled(clickable);
        applyBtn.setAlpha(ready ? 1f : 0.52f);
        resetBtn.setEnabled(clickable);
        resetBtn.setAlpha(ready ? 1f : 0.52f);
    }

    private void showBanner(boolean ok, boolean partial, String title, String sub, StealthResult result) {
        int color = ok ? (partial ? pal.warn : pal.ok) : pal.err;
        AppleIcons.Kind iconKind = ok
                ? (partial ? AppleIcons.Kind.WARN_TRIANGLE : AppleIcons.Kind.CHECK_CIRCLE)
                : AppleIcons.Kind.ERR_CIRCLE;

        bannerIconIv.setImageDrawable(AppleIcons.make(this, iconKind, color, 21, 2.0f));
        bannerCard.setBackground(UiKit.roundRect(
                this,
                pal.surfaceGlass,
                20,
                UiKit.withAlpha(color, pal.dark ? 0x66 : 0x44),
                0.85f));

        bannerTitleTv.setText(title);
        bannerTitleTv.setTextColor(pal.textPrimary);
        bannerSubTv.setText(sub);
        bannerSubTv.setTextColor(pal.textSecondary);

        if (result != null && !result.detailReport.isEmpty()) {
            bannerDetailBtn.setVisibility(View.VISIBLE);
            bannerDetailBtn.setTextColor(color);
            bannerDetailBtn.setBackground(UiKit.roundRect(this, UiKit.withAlpha(color, 0x20), 999, 0, 0));
        } else {
            bannerDetailBtn.setVisibility(View.GONE);
        }

        bannerWrap.setVisibility(View.VISIBLE);
        bannerCard.animate().cancel();
        bannerCard.setAlpha(0f);
        bannerCard.setTranslationY(-dp(20));
        bannerCard.setScaleX(0.96f);
        bannerCard.setScaleY(0.96f);
        bannerCard.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(300)
                .setInterpolator(new PathInterpolator(0.22f, 1.08f, 0.36f, 1f))
                .start();
    }

    private void hideBanner() {
        bannerCard.animate()
                .alpha(0f)
                .translationY(-dp(16))
                .setDuration(190)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        bannerWrap.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    private int dp(float v) {
        return UiKit.dp(this, v);
    }

    private static String fmt(String s) {
        return (s == null || s.trim().isEmpty()) ? "—" : s.trim();
    }

    private abstract static class SimpleWatcher implements TextWatcher {
        public abstract void onChanged(String text);
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            onChanged(s == null ? "" : s.toString());
        }
        @Override public void afterTextChanged(Editable s) {}
    }
}
