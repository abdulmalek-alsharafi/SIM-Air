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
import com.simair.app.model.SimAuditInfo;
import com.simair.app.model.StealthResult;
import com.simair.app.priv.PrivClient;
import com.simair.app.priv.PrivMode;
import com.simair.app.priv.RootShell;
import com.simair.app.ui.AppleIcons;
import com.simair.app.ui.DeviceAdaptSheet;
import com.simair.app.ui.DonateSheet;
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

    // 当前编辑中的掩埋目标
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

    // 关键 UI 引用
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
            LogStore.info("Shizuku Binder 已连接");
            autoRestoreAttempted = false;
            refreshAllState();
        }
    };

    private final Shizuku.OnBinderDeadListener binderDeadListener = new Shizuku.OnBinderDeadListener() {
        @Override
        public void onBinderDead() {
            LogStore.warn("Shizuku Binder 已断开");
            refreshAllState();
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permissionResultListener = new Shizuku.OnRequestPermissionResultListener() {
        @Override
        public void onRequestPermissionResult(int requestCode, int grantResult) {
            boolean ok = grantResult == 0;
            LogStore.info("Shizuku 授权结果: " + (ok ? "已同意" : "已拒绝"));
            if (!ok) {
                showBanner(false, false, "需要 Shizuku 权限", "请允许 " + AppMeta.APP_NAME + " 使用 Shizuku 以覆写 SIM 配置", null);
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
                            setBusy(false, "立即应用掩埋");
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
        LogStore.init(this);
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
        } catch (Throwable t) {
            LogStore.warn("HiddenApiBypass 初始化异常: " + t.getMessage());
        }

        DeviceEnvDetector.DeviceProfile dev = DeviceEnvDetector.refresh(this);
        pal = UiKit.palette(this);
        deepStealthMode = OriginBackupStore.isDeepStealthEnabled(this);
        autoRestoreEnabled = OriginBackupStore.isAutoRestoreEnabled(this);

        LogStore.info("设备识别: " + dev.marketModel + " | " + dev.osDisplayName
                + " | " + dev.getAndroidLabel() + " | 视觉适配: " + pal.activeStyleName);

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
                    granted ? "已开启重启恢复提醒通知" : "未授予通知权限",
                    granted ? "手机重启后将及时提示恢复并回报自动恢复结果" : "不影响后台自动恢复，仅关闭状态栏提醒",
                    null);
        } else if (requestCode == DonateSheet.REQ_WRITE_STORAGE) {
            boolean granted = grantResults != null && grantResults.length > 0 && grantResults[0] == 0;
            if (granted) {
                DonateSheet.saveDonateQrAsync(getApplicationContext(), new DonateSheet.SaveCallback() {
                    @Override
                    public void onDone(boolean ok) {
                        if (isFinishing() || isDestroyed()) return;
                        showBanner(ok, false,
                                ok ? "已保存收款码到相册" : "保存收款码失败",
                                ok ? "已存至 Pictures/SIM Air，可前往微信或支付宝扫一扫选取" : "请直接截屏后使用微信或支付宝扫一扫",
                                null);
                    }
                });
            } else {
                showBanner(false, false, "未授予存储权限", "可直接截屏后前往微信或支付宝扫一扫", null);
            }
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
        rootLayout.setBackground(UiKit.ambientCanvasBackground(pal));

        // ---------------------------------------------------------------------
        // Layer 1: 主滚动内容层（Apple HIG: Content scrolls cleanly under translucent bars）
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

        // 1.1 Apple Large Title 头部区 + 自动识别系统适配胶囊
        buildLargeTitleHeader(scrollContent);

        // 1.2 Shizuku 状态胶囊卡
        buildShizukuCard(scrollContent);

        // 1.3 SIM 分段控制器容器（单卡自动精简，双卡呈现 iOS 滑块分段器）
        simTabsContainer = new FrameLayout(this);
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabsLp.topMargin = dp(14);
        scrollContent.addView(simTabsContainer, tabsLp);

        // 1.4 Hero SIM 隐蔽度仪表盘卡片
        buildRadarCard(scrollContent);

        // 1.5 Apple Inset Grouped 掩埋目标配置分组
        buildConfigSection(scrollContent);

        // 1.6 Apple Inset Grouped 设备识别与系统适配分组
        buildDeviceSection(scrollContent);

        rootLayout.addView(mainScrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------------------------------------------------------------------
        // Layer 2: 悬浮毛玻璃顶部导航栏（滚动自动渐显 Inline Title + 0.5dp 发丝线）
        // ---------------------------------------------------------------------
        buildFloatingTopNav();

        // ---------------------------------------------------------------------
        // Layer 3: Apple 悬浮灵动通知胶囊（成功 / 警告 / 失败弹性滑入）
        // ---------------------------------------------------------------------
        buildFloatingBanner();

        // ---------------------------------------------------------------------
        // Layer 4: 悬浮液态玻璃底部操作舱 (Liquid Glass Action Dock)
        // ---------------------------------------------------------------------
        buildFloatingBottomDock();

        // 滚动联动：iOS 26 顶部 8 段余弦渐变雾化（无生硬横切线）+ Large Title 与 Inline Title 无重叠交替
        mainScrollView.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                float barP = Math.max(0f, Math.min(1f, (scrollY - dp(6)) / (float) dp(32)));
                if (navBgDrawable != null) {
                    navBgDrawable.setAlpha(Math.round(barP * 255f));
                }

                // Large Title 先渐隐，Inline Title 后渐显，彻底杜绝两个 SIM Air 重叠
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

        // 全版本安全区 Insets 适配 (Android 8 ~ Android 17 + 挖孔屏 + 手势小白条)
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

        // 8 段余弦渐变雾化顶栏背景（无硬边、无横切线，状态栏 100% 洁净不透底）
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

        // 顶部 3 枚极简液态玻璃圆形矢量图标按钮（外观与适配 / 日志 / 刷新）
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
                showBanner(true, false, "已重新扫描通道与 SIM", "提权状态与最新 Telephony 身份参数已同步", null);
            }
        }));

        topNavWrap.addView(topNavBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 38dp 无感羽化渐变过渡尾区（纯视觉层，不拦截点击触摸事件）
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
        lp.leftMargin = dp(8);
        btn.setLayoutParams(lp);
        UiKit.attachPressBounce(btn, 0.90f);
        btn.setOnClickListener(l);
        return btn;
    }

    private void buildLargeTitleHeader(LinearLayout parent) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(2), dp(4), dp(2), dp(14));

        // 自动识别系统状态微胶囊（点击直达设备与界面适配）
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
        dLp.rightMargin = dp(6.5f);
        osPill.addView(dot, dLp);

        TextView osTv = new TextView(this);
        osTv.setText(pal.device.getShortBadgeText() + " · " + pal.activeStyleName);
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
        aLp.leftMargin = dp(4);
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
        vtLp.leftMargin = dp(8);
        vtLp.bottomMargin = dp(5);
        largeTitleRow.addView(verTag, vtLp);
        box.addView(largeTitleRow, tlLp);

        TextView subTitle = new TextView(this);
        subTitle.setText("无痕 SIM 运营商与区域身份管理");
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
        bannerCard.setPadding(dp(14), dp(12), dp(12), dp(12));
        UiKit.applySoftElevation(bannerCard, this, pal, 14f);

        bannerIconIv = new ImageView(this);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        icLp.rightMargin = dp(11);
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
        bannerDetailBtn.setText("详情");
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
        dbLp.leftMargin = dp(6);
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
        clLp.leftMargin = dp(4);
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
        mainRow.setPadding(dp(16), dp(13), dp(14), dp(13));
        mainRow.setBackground(UiKit.rippleInsetRow(this, pal, pal.cardRadiusDp, 0f));

        shizukuDot = new View(this);
        shizukuDot.setBackground(UiKit.circle(pal.warn));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(9.5f), dp(9.5f));
        dLp.rightMargin = dp(12);
        mainRow.addView(shizukuDot, dLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        shizukuTitleTv = new TextView(this);
        shizukuTitleTv.setText("正在检测提权通道…");
        shizukuTitleTv.setTextSize(14.5f);
        shizukuTitleTv.setSingleLine(true);
        shizukuTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        shizukuTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shizukuTitleTv.setTextColor(pal.textPrimary);
        texts.addView(shizukuTitleTv);

        shizukuSubTv = new TextView(this);
        shizukuSubTv.setText("支持 Shizuku 与原生 Root 双引擎 · 点击切换");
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
        shizukuReadyTag.setText("已就绪");
        shizukuReadyTag.setTextSize(11.5f);
        shizukuReadyTag.setSingleLine(true);
        shizukuReadyTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shizukuReadyTag.setTextColor(pal.ok);
        shizukuReadyTag.setPadding(dp(10), dp(4.5f), dp(10), dp(4.5f));
        shizukuReadyTag.setBackground(UiKit.roundRect(this, pal.okSoft, 999, 0, 0));
        shizukuReadyTag.setVisibility(View.GONE);
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.leftMargin = dp(10);
        mainRow.addView(shizukuReadyTag, rtLp);

        shizukuActionBtn = new TextView(this);
        shizukuActionBtn.setText("授权");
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
        abLp.leftMargin = dp(10);
        mainRow.addView(shizukuActionBtn, abLp);

        mainRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openPrivModeSheet();
            }
        });
        shizukuCard.addView(mainRow);

        // 未检测到 Shizuku 权限时自动展开 Shevery 开源仓库快捷入口条
        shizukuSheveryWrap = new LinearLayout(this);
        shizukuSheveryWrap.setOrientation(LinearLayout.VERTICAL);
        shizukuSheveryWrap.setVisibility(View.GONE);
        shizukuSheveryWrap.addView(UiKit.makeHairline(this, pal, 16));

        LinearLayout sheveryBar = new LinearLayout(this);
        sheveryBar.setOrientation(LinearLayout.HORIZONTAL);
        sheveryBar.setGravity(Gravity.CENTER_VERTICAL);
        sheveryBar.setPadding(dp(16), dp(10), dp(14), dp(11));
        sheveryBar.setBackground(UiKit.rippleInsetRow(this, pal, 0f, pal.cardRadiusDp));

        FrameLayout shIcon = AppleIcons.squircleBadge(this, 0xFF5856D6, AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 24, 7);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        siLp.rightMargin = dp(10);
        sheveryBar.addView(shIcon, siLp);

        LinearLayout shTexts = new LinearLayout(this);
        shTexts.setOrientation(LinearLayout.VERTICAL);

        TextView shTitle = new TextView(this);
        shTitle.setText("未检测到 Shizuku？获取 Shevery 仓库");
        shTitle.setTextSize(12.8f);
        shTitle.setSingleLine(true);
        shTitle.setEllipsize(TextUtils.TruncateAt.END);
        shTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        shTitle.setTextColor(pal.textPrimary);
        shTexts.addView(shTitle);

        TextView shSub = new TextView(this);
        shSub.setText(AppMeta.SHEVERY_REPO_SHORT + " · 点击前往下载");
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
        stLp.leftMargin = dp(8);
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
                copyTextWithBanner("已复制 Shevery 仓库链接", AppMeta.SHEVERY_REPO_URL, "Shevery GitHub");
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

        // Hero 顶部：左侧苹果环形隐蔽仪表盘 + 右侧 SIM 核心身份
        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);

        stealthRingView = new UiKit.StealthRingView(this, pal);
        LinearLayout.LayoutParams ringLp = new LinearLayout.LayoutParams(dp(68), dp(68));
        ringLp.rightMargin = dp(16);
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
        fLp.rightMargin = dp(7);
        nameLine.addView(radarHeaderFlagTv, fLp);

        radarHeaderTitleTv = new TextView(this);
        radarHeaderTitleTv.setText("正在扫描 SIM…");
        radarHeaderTitleTv.setTextSize(18.5f);
        radarHeaderTitleTv.setSingleLine(true);
        radarHeaderTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        radarHeaderTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        radarHeaderTitleTv.setTextColor(pal.textPrimary);
        nameLine.addView(radarHeaderTitleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heroInfo.addView(nameLine);

        radarHeaderMetaTv = new TextView(this);
        radarHeaderMetaTv.setText("实时读取系统 Telephony 参数");
        radarHeaderMetaTv.setTextSize(12.5f);
        radarHeaderMetaTv.setSingleLine(true);
        radarHeaderMetaTv.setEllipsize(TextUtils.TruncateAt.END);
        radarHeaderMetaTv.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(3);
        heroInfo.addView(radarHeaderMetaTv, mLp);

        radarScoreBadgeTv = new TextView(this);
        radarScoreBadgeTv.setText("检测中");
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

        // 极细发丝分隔
        View div = UiKit.makeHairline(this, pal, 0);
        LinearLayout.LayoutParams dvLp = (LinearLayout.LayoutParams) div.getLayoutParams();
        dvLp.topMargin = dp(15);
        dvLp.bottomMargin = dp(13);
        radarCard.addView(div);

        // 8 项实时信号 Apple 内嵌柔和瓷砖网格
        radarGridContainer = new LinearLayout(this);
        radarGridContainer.setOrientation(LinearLayout.VERTICAL);
        radarCard.addView(radarGridContainer);

        parent.addView(radarCard, lp);

        // iOS Section Footer 风格：基站边界温和注释放在卡片外侧下方，界面更清爽！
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
        //  分组 1：掩埋目标（国家 / 运营商 / 自定义参数，3 行聚焦卡片）
        // =====================================================================
        parent.addView(makeSectionHeader("掩埋目标", 20));

        LinearLayout targetCard = new LinearLayout(this);
        targetCard.setOrientation(LinearLayout.VERTICAL);
        targetCard.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(targetCard, this, pal, pal.dark ? 0f : 2.0f);

        // 行 1：国家 / 地区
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
        rfLp.rightMargin = dp(12);
        row1.addView(regionFlagBadgeTv, rfLp);

        LinearLayout r1Texts = makeRowTextPair("国家 / 地区", "");
        regionSubTv = (TextView) r1Texts.findViewWithTag("sub");
        row1.addView(r1Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        regionTrailingTv = makeTrailingValue();
        row1.addView(regionTrailingTv);
        row1.addView(makeChevronRight());
        targetCard.addView(row1);

        targetCard.addView(UiKit.makeHairline(this, pal, 59));

        // 行 2：目标运营商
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
        sbLp.rightMargin = dp(12);
        row2.addView(sigBadge, sbLp);

        LinearLayout r2Texts = makeRowTextPair("目标运营商", "");
        carrierSubTv = (TextView) r2Texts.findViewWithTag("sub");
        row2.addView(r2Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        carrierTrailingTv = makeTrailingValue();
        row2.addView(carrierTrailingTv);
        row2.addView(makeChevronRight());
        targetCard.addView(row2);

        targetCard.addView(UiKit.makeHairline(this, pal, 59));

        // 行 3：高级自定义参数（可平滑折叠展开）
        LinearLayout row4 = makeGroupedRow(0f, pal.cardRadiusDp, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                advancedExpanded = !advancedExpanded;
                advChevronIv.animate().rotation(advancedExpanded ? 90f : 0f).setDuration(220)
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
        slLp.rightMargin = dp(12);
        row4.addView(sliderBadge, slLp);

        LinearLayout r4Texts = makeRowTextPair("自定义参数", "手动微调 ISO / 运营商名 / MCC+MNC");
        row4.addView(r4Texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        advChevronIv = makeChevronRight();
        advChevronIv.setRotation(advancedExpanded ? 90f : 0f);
        row4.addView(advChevronIv);
        targetCard.addView(row4);

        // 内联自定义参数折叠区
        advPanel = new LinearLayout(this);
        advPanel.setOrientation(LinearLayout.VERTICAL);
        advPanel.setPadding(dp(15), dp(2), dp(15), dp(14));
        advPanel.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);

        advPanel.addView(UiKit.makeHairline(this, pal, 0));

        customIsoEt = makeAppleInputRow(advPanel, "国家码 ISO", "如 JP / US / GB", 2);
        customCarrierEt = makeAppleInputRow(advPanel, "运营商 SPN", "如 NTT docomo", 32);
        customMccMncEt = makeAppleInputRow(advPanel, "MCC + MNC", "5~6 位数字，如 44010", 6);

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
        //  分组 2：引擎与防护（深度覆写 / 重启自动恢复 / 提权引擎，3 行独立卡片）
        // =====================================================================
        parent.addView(makeSectionHeader("引擎与防护", 20));

        LinearLayout engineCard = new LinearLayout(this);
        engineCard.setOrientation(LinearLayout.VERTICAL);
        engineCard.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(engineCard, this, pal, pal.dark ? 0f : 2.0f);

        // 行 1：深度无痕模式（广电用户启用时主动提醒 5G 降为 4G）
        LinearLayout row3 = makeGroupedRow(pal.cardRadiusDp, 0f, null);
        FrameLayout shieldBadge = AppleIcons.squircleBadge(this, pal.ok, AppleIcons.Kind.SHIELD, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        shLp.rightMargin = dp(12);
        row3.addView(shieldBadge, shLp);

        LinearLayout r3Texts = makeRowTextPair("深度无痕模式", "同步覆写 MCC/MNC 与 CarrierId");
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
        swLp.leftMargin = dp(8);
        row3.addView(deepModeSwitch, swLp);
        engineCard.addView(row3);

        engineCard.addView(UiKit.makeHairline(this, pal, 59));

        // 行 2：重启自动恢复引擎
        LinearLayout rowAuto = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openAutoRestoreGuide();
            }
        });
        FrameLayout boltBadge = AppleIcons.squircleBadge(this, 0xFFFF9500, AppleIcons.Kind.BOLT, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        btLp.rightMargin = dp(12);
        rowAuto.addView(boltBadge, btLp);

        LinearLayout autoTexts = makeRowTextPair("重启自动恢复", "Shizuku / Root 就绪自动补齐 · 点击设置自启");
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
                        isChecked ? "已开启重启自动恢复" : "已关闭重启自动恢复",
                        isChecked ? "手机重启后提权通道就绪即自动后台恢复已守护卡槽" : "重启后将不会自动重应用，需手动点应用",
                        null);
            }
        });
        LinearLayout.LayoutParams aswLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aswLp.leftMargin = dp(8);
        rowAuto.addView(autoRestoreSwitch, aswLp);
        engineCard.addView(rowAuto);

        engineCard.addView(UiKit.makeHairline(this, pal, 59));

        // 行 3：提权引擎切换（智能自动 / 原生 Root / Shizuku 免 Root）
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
        rtLp.rightMargin = dp(12);
        rowPriv.addView(rootBadge, rtLp);

        LinearLayout privTexts = makeRowTextPair("提权引擎", "切换原生 Root 模式或 Shizuku 免 Root");
        privModeSubTv = (TextView) privTexts.findViewWithTag("sub");
        rowPriv.addView(privTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        privModeTrailingTv = makeTrailingValue();
        rowPriv.addView(privModeTrailingTv);
        rowPriv.addView(makeChevronRight());
        engineCard.addView(rowPriv);

        parent.addView(engineCard);

        // iOS Section Footer（动态随开关与广电卡识别状态更新说明）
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
        parent.addView(makeSectionHeader("系统与关于", 20));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.appleCard(this, pal));
        UiKit.applySoftElevation(card, this, pal, pal.dark ? 0f : 2.0f);

        // 行 1：设备自动识别与系统 UI 适配
        LinearLayout devRow = makeGroupedRow(pal.cardRadiusDp, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                openDeviceAdaptSheet();
            }
        });
        FrameLayout phoneBadge = AppleIcons.squircleBadge(this, pal.accent, AppleIcons.Kind.PHONE, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        pbLp.rightMargin = dp(12);
        devRow.addView(phoneBadge, pbLp);

        String devTitle = pal.device.osDisplayName + " · Android " + pal.device.androidRelease;
        String devSub = pal.device.marketModel + " · " + pal.activeStyleName + " · API " + pal.device.sdkInt;
        LinearLayout devTexts = makeRowTextPair(devTitle, devSub);
        devRow.addView(devTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView switchTag = new TextView(this);
        switchTag.setText("适配");
        switchTag.setTextSize(13f);
        switchTag.setTextColor(pal.accentText);
        switchTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.leftMargin = dp(8);
        devRow.addView(switchTag, tagLp);
        devRow.addView(makeChevronRight());
        card.addView(devRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // 行 2：更新日志与自动检查 GitHub 更新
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
        upLp.rightMargin = dp(12);
        updateRow.addView(updBadge, upLp);

        LinearLayout updTexts = makeRowTextPair("更新日志与检查更新", "自动检测 GitHub 新版本 · 查看更新说明");
        updateRowSubTv = (TextView) updTexts.findViewWithTag("sub");
        updateRow.addView(updTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        updateRowTrailingTv = makeTrailingValue();
        updateRow.addView(updateRowTrailingTv);
        updateRow.addView(makeChevronRight());
        card.addView(updateRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // 行 3：开源仓库 (SIM Air)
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
                copyTextWithBanner("已复制仓库链接", AppMeta.GITHUB_REPO_URL, "SIM Air GitHub");
                return true;
            }
        });
        FrameLayout repoBadge = AppleIcons.squircleBadge(this, pal.dark ? 0xFF2D2F38 : 0xFF1D1D1F,
                AppleIcons.Kind.REPO_LINK, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        rpLp.rightMargin = dp(12);
        repoRow.addView(repoBadge, rpLp);

        LinearLayout repoTexts = makeRowTextPair("开源仓库 · " + AppMeta.GITHUB_REPO_NAME, AppMeta.GITHUB_REPO_SHORT);
        repoRow.addView(repoTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView openTag = new TextView(this);
        openTag.setText("GitHub");
        openTag.setTextSize(13f);
        openTag.setTextColor(pal.accentText);
        openTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams opTagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opTagLp.leftMargin = dp(8);
        repoRow.addView(openTag, opTagLp);
        repoRow.addView(makeChevronRight());
        card.addView(repoRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // 行 4：作者抖音号 (KeYanken)
        LinearLayout douyinRow = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                copyTextWithBanner("已复制抖音号 " + AppMeta.DOUYIN_ID,
                        "打开抖音搜索「" + AppMeta.DOUYIN_ID + "」即可找到开发者", "Douyin ID", AppMeta.DOUYIN_ID);
            }
        });
        FrameLayout dyBadge = AppleIcons.squircleBadge(this, 0xFF161823,
                AppleIcons.Kind.DOUYIN_NOTE, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams dyLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        dyLp.rightMargin = dp(12);
        douyinRow.addView(dyBadge, dyLp);

        LinearLayout dyTexts = makeRowTextPair("开发者抖音", "SIM Air 维护者 · 点击一键复制");
        douyinRow.addView(dyTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView dyVal = new TextView(this);
        dyVal.setText(AppMeta.DOUYIN_ID);
        dyVal.setTextSize(13f);
        dyVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        dyVal.setTextColor(pal.textSecondary);
        LinearLayout.LayoutParams dyTagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dyTagLp.leftMargin = dp(8);
        douyinRow.addView(dyVal, dyTagLp);
        douyinRow.addView(makeChevronRight());
        card.addView(douyinRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // 行 5：关于 SIM Air 与开源许可
        LinearLayout aboutRow = makeGroupedRow(0f, 0f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                LogSheet.showAboutDialog(MainActivity.this);
            }
        });
        FrameLayout infoBadge = AppleIcons.squircleBadge(this, pal.dark ? 0xFF48484D : 0xFF8E8E93,
                AppleIcons.Kind.INFO, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        ibLp.rightMargin = dp(12);
        aboutRow.addView(infoBadge, ibLp);

        LinearLayout aboutTexts = makeRowTextPair(
                "关于 " + AppMeta.APP_NAME + " 与开源许可",
                "v" + AppMeta.VERSION_NAME + " · " + AppMeta.LICENSE_NAME + " · " + AppMeta.PACKAGE_NAME);
        aboutRow.addView(aboutTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aboutRow.addView(makeChevronRight());
        card.addView(aboutRow);

        card.addView(UiKit.makeHairline(this, pal, 59));

        // 行 6（最底部）：捐赠支持
        LinearLayout donateRow = makeGroupedRow(0f, pal.cardRadiusDp, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                DonateSheet.show(MainActivity.this);
            }
        });
        FrameLayout donateBadge = AppleIcons.squircleBadge(this, 0xFFFF375F,
                AppleIcons.Kind.HEART, 0xFFFFFFFF, 32, 8.5f);
        LinearLayout.LayoutParams dnLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        dnLp.rightMargin = dp(12);
        donateRow.addView(donateBadge, dnLp);

        LinearLayout donateTexts = makeRowTextPair(
                "捐赠支持",
                "完全免费开源 · 勾选免责声明后可自愿赞赏");
        donateRow.addView(donateTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView donateTag = new TextView(this);
        donateTag.setText("赞赏");
        donateTag.setTextSize(13f);
        donateTag.setTextColor(0xFFFF375F);
        donateTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams dnTagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dnTagLp.leftMargin = dp(8);
        donateRow.addView(donateTag, dnTagLp);
        donateRow.addView(makeChevronRight());
        card.addView(donateRow);

        parent.addView(card);

        // 底部开源协议脚注（iOS Section Footer）
        TextView attributionFooter = new TextView(this);
        attributionFooter.setText(AppMeta.APP_NAME + " 独立开源项目 · 作者 " + AppMeta.DOUYIN_ID
                + " · 遵循 " + AppMeta.LICENSE_NAME + " 开源协议");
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
            copyTextWithBanner("已复制仓库链接", url, "SIM Air GitHub");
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

        // 液态玻璃胶囊操作坞
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(dp(7), dp(7), dp(7), dp(7));
        dock.setBackground(UiKit.glassSurface(this, pal, 30));
        UiKit.applySoftElevation(dock, this, pal, pal.dark ? 10f : 14f);

        // 左：次级胶囊「还原」
        resetBtn = new LinearLayout(this);
        resetBtn.setOrientation(LinearLayout.HORIZONTAL);
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setMinimumHeight(dp(48));
        resetBtn.setPadding(dp(14), dp(11), dp(14), dp(11));
        resetBtn.setBackground(UiKit.rippleRoundRect(this, pal.surfaceAlt, pal.ripple, 24, 0, 0));

        ImageView undoIv = new ImageView(this);
        undoIv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.UNDO, pal.textPrimary, 16, 1.9f));
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        uLp.rightMargin = dp(6);
        resetBtn.addView(undoIv, uLp);

        TextView resetTv = new TextView(this);
        resetTv.setText("还原");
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
        rbLp.rightMargin = dp(8);
        dock.addView(resetBtn, rbLp);

        // 右：主渐变胶囊「立即应用掩埋」
        applyBtn = new LinearLayout(this);
        applyBtn.setOrientation(LinearLayout.HORIZONTAL);
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setMinimumHeight(dp(48));
        applyBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
        applyBtn.setBackground(UiKit.primaryGradientPill(this, pal));

        applyCheckIv = new ImageView(this);
        applyCheckIv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.CHECK, 0xFFFFFFFF, 16.5f, 2.2f));
        LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        ckLp.rightMargin = dp(7);
        applyBtn.addView(applyCheckIv, ckLp);

        applySpinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        applySpinner.setIndeterminate(true);
        applySpinner.setIndeterminateTintList(ColorStateList.valueOf(0xFFFFFFFF));
        applySpinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        spLp.rightMargin = dp(7);
        applyBtn.addView(applySpinner, spLp);

        applyBtnTv = new TextView(this);
        applyBtnTv.setText("立即应用掩埋");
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
                showBanner(true, false, "界面已切换为 " + pal.activeStyleName,
                        "已实时应用对应系统的圆角几何与色彩语言", null);
            }
        });
    }

    /**
     * 更新应用后首次进入自动弹出本版本更新日志弹窗（每 versionCode 仅弹一次，后续进入不再弹出）。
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
     * 应用启动时直接检查 GitHub 是否有新版本发布（后台静默，不阻塞 UI 与提权操作）。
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
                showBanner(true, true, "正在检查 GitHub 更新", "请稍候片刻…", null);
            }
            return;
        }
        checkingUpdateNow = true;
        if (manual) {
            showBanner(true, true, "正在检查 GitHub 新版本", "连接 github.com/ken-0819/SIM-Air…", null);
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
                                showBanner(true, false, "当前已是 GitHub 最新版本",
                                        "SIM Air v" + res.currentVersion + "（已通过 " + res.sourceChannel + " 核验）", null);
                            } else {
                                showBanner(false, false, "检查更新失败", res.errorMsg, null);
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
                        enabled ? "已开启自动检查更新" : "已关闭自动检查更新",
                        enabled ? "每次打开应用将自动检测 GitHub 新版本" : "可随时在此页手动检查 GitHub 更新",
                        null);
            }

            @Override
            public void onIgnoreVersion(String version) {
                OriginBackupStore.setIgnoredUpdateVersion(MainActivity.this, version);
                showBanner(true, false, "已忽略 v" + version + " 更新提醒",
                        "后续有更新版本时将再次提醒，也可随时在更新中心手动下载", null);
            }
        };
    }

    private void updateUpdateRow() {
        if (updateRowSubTv == null || updateRowTrailingTv == null) return;
        UpdateChecker.CheckResult res = latestUpdateResult != null ? latestUpdateResult : UpdateChecker.getLastResult();
        boolean autoOn = OriginBackupStore.isAutoCheckUpdateEnabled(this);
        if (res != null && res.ok && res.hasUpdate) {
            updateRowTrailingTv.setText("新版 v" + res.latestVersion);
            updateRowTrailingTv.setTextColor(pal.ok);
            updateRowTrailingTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            updateRowSubTv.setText("GitHub 已发布 v" + res.latestVersion + " · 点击查看更新说明并下载");
        } else {
            updateRowTrailingTv.setText("v" + AppMeta.VERSION_NAME);
            updateRowTrailingTv.setTextColor(pal.textSecondary);
            updateRowTrailingTv.setTypeface(Typeface.DEFAULT);
            if (res != null && res.ok) {
                updateRowSubTv.setText("当前已是 GitHub 最新版 · 点击查看历史更新日志");
            } else {
                updateRowSubTv.setText(autoOn
                        ? "启动时自动检查 GitHub 新版本 · 查看更新日志"
                        : "已关闭自动检查 · 点击手动检查或查看更新日志");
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
                    showBanner(true, false, "提权模式已切换为 " + mode.title, mode.desc, null);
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
            LogStore.err("申请 Shizuku 权限失败", t);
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
                        copyTextWithBanner("已复制 Shevery 仓库链接", AppMeta.SHEVERY_REPO_URL, "Shevery GitHub");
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
        setBusy(true, "正在检测 Root 通道…");
        showBanner(true, true, "正在申请并检测 Root 权限", "如弹出 Magisk 授权窗请点允许；KernelSU / APatch 需先在管理器内勾选", null);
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
                        setBusy(false, "立即应用掩埋");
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
            privModeTrailingTv.setText("原生 Root");
            privModeSubTv.setText(channelStatus.rootGranted
                    ? ("UID 0 直连已就绪" + (channelStatus.rootLabel.isEmpty() ? "" : (" · " + channelStatus.rootLabel)))
                    : "点击申请超级用户授权或切换回 Shizuku");
        } else if (mode == PrivMode.SHIZUKU) {
            privModeTrailingTv.setText("Shizuku");
            privModeSubTv.setText(channelStatus.isShizukuActive()
                    ? "免 Root Shizuku 通道运行中"
                    : "仅使用 Shizuku 免 Root 通道");
        } else {
            String active = channelStatus.isRootActive() ? "自动 · Root"
                    : (channelStatus.isShizukuActive() ? "自动 · Shizuku" : "智能自动");
            privModeTrailingTv.setText(active);
            privModeSubTv.setText(channelStatus.isReady()
                    ? ("当前已自动路由至 " + channelStatus.activeShortLabel() + " 通道")
                    : "自动识别 Shizuku 与原生 Root，点击手动切换");
        }
    }

    private void triggerManualAutoRestoreCheck() {
        if (busy) return;
        if (!channelStatus.isReady()) {
            showBanner(false, false, "提权通道尚未就绪",
                    channelStatus.selectedMode == PrivMode.ROOT
                            ? "请先授予 Root 超级用户权限后再检测恢复"
                            : "请先启动 Shizuku 或授权原生 Root 后再检测恢复", null);
            return;
        }
        setBusy(true, "正在检测并恢复…");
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
                        setBusy(false, "立即应用掩埋");
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        if (out.status == AutoRestoreManager.RunOutcome.STATUS_ALREADY_CLEAN) {
                            showBanner(true, false, "所有守护卡槽均正常生效", "无需重复写入，当前隐蔽配置完整", null);
                        } else if (out.status == AutoRestoreManager.RunOutcome.STATUS_SKIPPED_NO_PROFILES) {
                            showBanner(true, true, "尚未加入任何守护卡槽", "先点击底部「立即应用掩埋」即可自动加入重启守护", null);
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
            autoRestoreSubTv.setText("已关闭 · 点此查看重启机制说明");
            return;
        }
        List<OriginBackupStore.ActiveProfile> profiles = OriginBackupStore.getAllActiveProfiles(this);
        if (profiles.isEmpty()) {
            autoRestoreSubTv.setText("应用后自动加入守护 · 点此查看自启设置");
            return;
        }
        StringBuilder sb = new StringBuilder("已守护 ");
        for (int i = 0; i < profiles.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(profiles.get(i).shortLabel());
        }
        sb.append(" · 点此设置自启");
        autoRestoreSubTv.setText(sb.toString());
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
        lp.leftMargin = dp(12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout makeGroupedRow(float topRadDp, float botRadDp, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(15), dp(10.5f), dp(14), dp(10.5f));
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
        lp.leftMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private ImageView makeChevronRight() {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(AppleIcons.make(this, AppleIcons.Kind.CHEVRON_RIGHT, pal.textHint, 15, 1.95f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(16), dp(16));
        lp.leftMargin = dp(5);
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
                deepModeDescTv.setText("已启用 4 层全掩埋（同步改写 MCC/MNC 与 CarrierId）。提醒：当前检测到中国广电卡，深度覆写期间 5G 将降级为 4G，关闭深度模式或还原后即可恢复 5G。");
                deepModeDescTv.setTextColor(pal.warn);
            } else {
                deepModeDescTv.setText("已启用 4 层全掩埋：同步修改 SIM MCC/MNC、CarrierId、国家码、运营商名与防漫游状态（推荐）。");
                deepModeDescTv.setTextColor(pal.textHint);
            }
        } else {
            if (broadnet) {
                deepModeDescTv.setText("兼容模式：保留中国广电原始 MCC/MNC（不降级 5G），仅修改国家码、运营商名称与防漫游。");
            } else {
                deepModeDescTv.setText("兼容模式：仅修改国家码、运营商名称与防漫游（保留原始 MCC/MNC，确保蜂窝 APN 与 5G 零影响）。");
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
            regionTrailingTv.setText(r.zhName + " " + r.code);
            regionSubTv.setText(r.enName + " · ISO " + r.code.toLowerCase(Locale.ROOT));
        } else if (!draftIso.isEmpty()) {
            regionTrailingTv.setText(draftIso);
            regionSubTv.setText("自定义 2 位 ISO 国家码");
        } else {
            regionTrailingTv.setText("未选择");
            regionSubTv.setText("点击搜索或快速选择");
        }

        if (!draftCarrier.isEmpty()) {
            carrierTrailingTv.setText(draftCarrier);
            carrierSubTv.setText(draftMccMnc.isEmpty()
                    ? "仅覆写运营商名称"
                    : ("MCC/MNC " + draftMccMnc + " · " + (draftShortName.isEmpty() ? draftCarrier : draftShortName)));
        } else {
            carrierTrailingTv.setText("不修改");
            carrierSubTv.setText("点击选择预设运营商或手动填写");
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

                // 检测是否存在重启后配置失效的守护卡槽（严格遵守 SIM 就绪、冷却窗口与本轮开机熔断保护）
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
        setBusy(true, "检测到重启失效，自动恢复中…");
        showBanner(true, true, "检测到 SIM 配置因重启清空", "正在自动恢复上次守护的掩埋配置…", null);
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
                        setBusy(false, "立即应用掩埋");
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
            shizukuTitleTv.setText("原生 Root 提权通道正常");
            String mgr = st.rootLabel.isEmpty() ? "UID 0 直连" : st.rootLabel;
            shizukuSubTv.setText(mgr + " · 免 Shizuku 免重启 · 点击切换模式");
            shizukuReadyTag.setText("Root 就绪");
            shizukuReadyTag.setVisibility(View.VISIBLE);
            shizukuActionBtn.setVisibility(View.GONE);
            shizukuCard.setBackground(UiKit.appleCard(this, pal));
        } else if (st.isShizukuActive()) {
            shizukuDot.setBackground(UiKit.circle(pal.ok));
            shizukuTitleTv.setText("Shizuku 提权通道正常");
            shizukuSubTv.setText("免重启 4 层覆写 · 实时回读 · 点击切换 Root");
            shizukuReadyTag.setText("Shizuku");
            shizukuReadyTag.setVisibility(View.VISIBLE);
            shizukuActionBtn.setVisibility(View.GONE);
            shizukuCard.setBackground(UiKit.appleCard(this, pal));
        } else if (st.selectedMode == PrivMode.ROOT) {
            shizukuDot.setBackground(UiKit.circle(st.suBinaryPresent ? pal.warn : pal.err));
            shizukuTitleTv.setText(st.suBinaryPresent ? "Root 等待授权" : "未检测到 Root 权限");
            String mgrHint = st.rootLabel.isEmpty() ? "" : ("（" + st.rootLabel + "）");
            shizukuSubTv.setText(st.suBinaryPresent
                    ? ("已识别 Root 环境" + mgrHint + " · 点右侧授权，KSU/APatch 需管理器内勾选")
                    : "设备未获取 su 权限 · 点此可切回 Shizuku 或使用 Shevery");
            shizukuReadyTag.setVisibility(View.GONE);
            shizukuActionBtn.setText(st.suBinaryPresent ? "授权 Root" : "重试 Root");
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp,
                    st.suBinaryPresent ? pal.warn : pal.err, 1.0f));
        } else if (st.shizukuBinderReady) {
            shizukuDot.setBackground(UiKit.circle(pal.warn));
            shizukuTitleTv.setText("Shizuku 等待授权");
            shizukuSubTv.setText("授予权限后即可无痕修改 SIM · 点此可切 Root");
            shizukuReadyTag.setVisibility(View.GONE);
            shizukuActionBtn.setText("立即授权");
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp, pal.warn, 1.0f));
        } else if (st.selectedMode == PrivMode.AUTO && st.suBinaryPresent) {
            shizukuDot.setBackground(UiKit.circle(pal.warn));
            shizukuTitleTv.setText("检测到 Root 环境" + (st.rootLabel.isEmpty() ? "" : (" · " + st.rootLabel)));
            shizukuSubTv.setText("可一键授权原生 Root 免 Shizuku，或使用下方 Shevery");
            shizukuReadyTag.setVisibility(View.GONE);
            shizukuActionBtn.setText("启用 Root");
            shizukuActionBtn.setVisibility(View.VISIBLE);
            shizukuCard.setBackground(UiKit.roundRect(this, pal.surface, pal.cardRadiusDp, pal.warn, 1.0f));
        } else {
            shizukuDot.setBackground(UiKit.circle(pal.err));
            shizukuTitleTv.setText("未检测到 Shizuku / Root 权限");
            shizukuSubTv.setText(autoRestoreEnabled && OriginBackupStore.hasAnyActiveProfile(this)
                    ? "启动 Shizuku / Shevery 或授权 Root 后将自动恢复配置"
                    : "请安装启动 Shizuku / Shevery，或点此切换原生 Root");
            shizukuReadyTag.setVisibility(View.GONE);
            boolean hasShizuku = AutoRestoreManager.buildShizukuLaunchIntent(this) != null;
            shizukuActionBtn.setText(hasShizuku ? "启动服务" : "切换模式");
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
            empty.setText("未检测到活跃 SIM 卡槽，请确认已插卡并就绪提权通道");
            empty.setTextSize(13f);
            empty.setTextColor(pal.textHint);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(14), dp(16), dp(14));
            empty.setBackground(UiKit.appleCard(this, pal));
            simTabsContainer.addView(empty, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        // 单卡时直接隐去多余切换条，让 Hero 卡更纯粹聚焦！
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
            radarHeaderTitleTv.setText("暂无可检测 SIM 卡");
            radarHeaderMetaTv.setText("插入 SIM 卡并就绪 Root / Shizuku 后自动扫描");
            radarScoreBadgeTv.setText("未就绪");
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
            badgeText = "● 无痕隐蔽 " + score + "/6";
        } else if (score >= 4) {
            badgeColor = pal.warn;
            badgeBg = pal.warnSoft;
            badgeText = "● 部分掩埋 " + score + "/6";
        } else {
            badgeColor = pal.err;
            badgeBg = pal.errSoft;
            badgeText = "● 特征暴露 " + score + "/6";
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
                "SIM 国家码", fmt(sim.simCountryIso.toUpperCase(Locale.ROOT)), isoClean ? pal.ok : pal.err, null,
                "MCC / MNC", fmt(sim.simOperator), opClean ? pal.ok : pal.err, null,
                true
        );
        addRadarPair(
                "SIM 运营商名", fmt(sim.simOperatorName), simNameClean ? pal.ok : pal.err, null,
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
                netClickable ? "网络显示名 · 排查 ›" : "网络显示名", fmt(sim.networkOperatorName), netNameClean ? pal.ok : pal.warn, netClick,
                "卡槽显示名", fmt(sim.subDisplayName), dispClean ? pal.ok : pal.warn, null,
                true
        );
        addRadarPair(
                "漫游状态", sim.isNetworkRoaming ? "漫游 (已暴露)" : "本地归属", roamClean ? pal.ok : pal.warn, null,
                "蜂窝基站", fmt(sim.networkCountryIso.toUpperCase(Locale.ROOT)) + " / " + fmt(sim.networkOperator),
                towerClean ? pal.ok : pal.textHint, null,
                false
        );

        if (!towerClean) {
            radarHintTv.setVisibility(View.VISIBLE);
            radarHintTv.setText("SIM 6 项核心身份均可无痕掩埋；「蜂窝基站」由当前物理信号塔广播，若需连基站项清零可开启「飞行模式 + Wi-Fi」。");
        } else {
            radarHintTv.setVisibility(View.VISIBLE);
            radarHintTv.setText("当前蜂窝基站无异常地区特征，所有 SIM 与网络字段均处于纯净状态。");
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
        lp1.rightMargin = dp(9);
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
        dLp.rightMargin = dp(6);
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
                showBanner(false, false, "提权通道尚未就绪",
                        channelStatus.selectedMode == PrivMode.ROOT
                                ? "请先授予 Root 超级用户权限后再试"
                                : "请先启动并授权 Shizuku，或点击顶部卡片启用原生 Root 模式", null);
            }
            return;
        }
        final SimAuditInfo targetSim = getSelectedSim();
        if (targetSim == null) {
            showBanner(false, false, "未选择有效 SIM 卡", "请先确认设备已识别到 SIM 卡", null);
            return;
        }

        // 中国广电用户首次以「深度无痕模式」应用前，弹窗提醒 5G 会降级为 4G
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

        setBusy(true, "正在应用掩埋…");
        showBanner(true, true, "正在写入掩埋配置",
                "目标 " + iso + " · " + carrier + (deep && !mccMnc.isEmpty() ? (" (" + mccMnc + ")") : ""), null);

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
                        setBusy(false, "立即应用掩埋");
                        renderSimTabs();
                        renderRadarCard();
                        updateAutoRestoreSub();
                        lastResult = res;
                        showBanner(res.ok, res.partial, res.title,
                                res.summary + " (" + res.elapsedMs + "ms)", res);
                        rootLayout.performHapticFeedback(res.ok
                                ? HapticFeedbackConstants.CONFIRM
                                : HapticFeedbackConstants.REJECT);

                        // 更改后检测「网络显示名」是否未能更改，如未更改则弹出解决方法与影响说明弹窗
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
                showBanner(false, false, "提权通道尚未就绪",
                        channelStatus.selectedMode == PrivMode.ROOT
                                ? "请先授予 Root 超级用户权限"
                                : "请先启动并授权 Shizuku，或启用原生 Root 模式", null);
            }
            return;
        }
        final SimAuditInfo targetSim = getSelectedSim();
        if (targetSim == null) return;

        OriginBackupStore.OriginSnapshot snap = OriginBackupStore.getBackup(this, targetSim.subId);
        String origName = snap.getBestOriginalName();
        String msg = origName.isEmpty()
                ? "将清空该卡槽的全部 CarrierConfig 与品牌覆写，并无损恢复原始 MCC/MNC 与卡槽名称。"
                : ("将清空该卡槽的全部 CarrierConfig 与品牌覆写，并还原为进入应用时记录的原始名称「" + origName + "」与原始 MCC/MNC。");

        LogSheet.showConfirmDialog(
                this,
                "还原 SIM " + targetSim.getSlotNumber() + " 原始配置？",
                msg,
                "确认还原",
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
        setBusy(true, "正在还原原始配置…");
        showBanner(true, true, "正在还原 SIM " + targetSim.getSlotNumber(), "清空全部伪装覆写中…", null);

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
                        setBusy(false, "立即应用掩埋");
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
     * 还原成功后同步重置「掩埋目标」与「自定义参数」输入框为该卡还原后的真实原始参数，
     * 避免界面仍残留在还原前的自定义 ISO / 运营商 SPN / MCC+MNC。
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
