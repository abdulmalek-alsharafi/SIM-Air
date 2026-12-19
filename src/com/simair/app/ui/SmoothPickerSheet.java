package com.simair.app.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.simair.app.data.RegionCatalog;
import com.simair.app.i18n.L;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Apple HIG-style elastic country/region and carrier picker sheet:
 * - Android 12+ hardware window blur behind a concentric-corner top sheet;
 * - SF Symbols vector search icon, capsule quick-pick chips, refined check mark;
 * - Soft physical elastic damping on the scrolling list (low-frequency, restrained).
 */
public final class SmoothPickerSheet {

    public interface OnRegionPicked {
        void onPicked(RegionCatalog.RegionItem region);
    }

    public interface OnCarrierPicked {
        void onPicked(RegionCatalog.CarrierItem carrier);
    }

    private static final class PickerRow {
        final boolean isHeader;
        final String headerTitle;
        final String id;
        final String leadingBadge;
        final String title;
        final String subtitle;
        final String trailingCode;
        final Object payload;

        static PickerRow header(String title) {
            return new PickerRow(true, title, "", "", "", "", "", null);
        }

        static PickerRow item(String id, String leadingBadge, String title, String subtitle, String trailingCode, Object payload) {
            return new PickerRow(false, "", id, leadingBadge, title, subtitle, trailingCode, payload);
        }

        private PickerRow(boolean isHeader, String headerTitle, String id, String leadingBadge,
                          String title, String subtitle, String trailingCode, Object payload) {
            this.isHeader = isHeader;
            this.headerTitle = headerTitle;
            this.id = id;
            this.leadingBadge = leadingBadge;
            this.title = title;
            this.subtitle = subtitle;
            this.trailingCode = trailingCode;
            this.payload = payload;
        }
    }

    private SmoothPickerSheet() {}

    /** Localized region display name from the catalog (Arabic or English). */
    private static String localizedRegionName(RegionCatalog.RegionItem r) {
        return r == null ? "" : r.displayName();
    }

    private static boolean regionMatches(RegionCatalog.RegionItem r, String queryLower) {
        return r.matches(queryLower)
                || localizedRegionName(r).toLowerCase(Locale.ROOT).contains(queryLower);
    }

    /** Region row subtitle: default carrier, plus the English name in Arabic mode. */
    private static String regionSubtitle(RegionCatalog.RegionItem r,
                                         RegionCatalog.CarrierItem defC) {
        String carrier = defC != null ? defC.spn + " (" + defC.mccMnc + ")" : "";
        if (L.isArabic()) {
            return carrier.isEmpty() ? r.enName : r.enName + " \u00b7 " + carrier;
        }
        return carrier;
    }

    /** Picker section for a region code, mirroring the catalog grouping. */
    private static String regionGroupKey(String code) {
        if (code == null) return "ASIA";
        switch (code.toUpperCase(Locale.ROOT)) {
            case "GB": case "DE": case "FR": case "NL": case "IT": case "ES":
            case "CH": case "SE": case "PL": case "PT": case "IE": case "RU":
                return "EUROPE";
            case "US": case "CA": case "BR": case "MX": case "AR":
                return "AMERICAS";
            case "AU": case "NZ":
                return "OCEANIA";
            case "AE":
                return "MIDDLE_EAST_ASIA";
            case "TR":
                return "MIDDLE_EAST_EUROPE";
            case "ZA":
                return "AFRICA";
            default:
                return "ASIA";
        }
    }

    private static String regionGroupTitle(String key) {
        switch (key) {
            case "EUROPE": return L.t("Europe", "أوروبا");
            case "AMERICAS": return L.t("Americas", "الأمريكتان");
            case "OCEANIA": return L.t("Oceania", "أوقيانوسيا");
            case "MIDDLE_EAST_ASIA": return L.t("Middle East & Asia", "الشرق الأوسط وآسيا");
            case "MIDDLE_EAST_EUROPE": return L.t("Middle East & Europe", "الشرق الأوسط وأوروبا");
            case "AFRICA": return L.t("Africa", "أفريقيا");
            default: return L.t("Asia", "آسيا");
        }
    }

    public static void showRegionPicker(
            Context context,
            String selectedCode,
            final OnRegionPicked listener
    ) {
        final List<RegionCatalog.RegionItem> allRegions = RegionCatalog.getAllRegions();
        final List<RegionCatalog.RegionItem> popular = RegionCatalog.getPopularRegions();

        RowBuilder builder = new RowBuilder() {
            @Override
            public List<PickerRow> build(String query) {
                String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
                List<PickerRow> rows = new ArrayList<>();
                if (q.isEmpty()) {
                    rows.add(PickerRow.header(L.t("Popular", "الأكثر استخدامًا")));
                    for (RegionCatalog.RegionItem r : allRegions) {
                        if (r.popular) {
                            RegionCatalog.CarrierItem defC = RegionCatalog.getDefaultCarrierForRegion(r.code);
                            rows.add(PickerRow.item(r.code, r.flag, localizedRegionName(r),
                                    regionSubtitle(r, defC), r.code, r));
                        }
                    }
                    String[] groups = {"ASIA", "EUROPE", "AMERICAS", "OCEANIA",
                            "MIDDLE_EAST_ASIA", "MIDDLE_EAST_EUROPE", "AFRICA"};
                    for (String g : groups) {
                        List<RegionCatalog.RegionItem> bucket = new ArrayList<>();
                        for (RegionCatalog.RegionItem r : allRegions) {
                            if (!r.popular && g.equals(regionGroupKey(r.code))) bucket.add(r);
                        }
                        if (!bucket.isEmpty()) {
                            rows.add(PickerRow.header(regionGroupTitle(g)));
                            for (RegionCatalog.RegionItem r : bucket) {
                                RegionCatalog.CarrierItem defC = RegionCatalog.getDefaultCarrierForRegion(r.code);
                                rows.add(PickerRow.item(r.code, r.flag, localizedRegionName(r),
                                        regionSubtitle(r, defC), r.code, r));
                            }
                        }
                    }
                } else {
                    for (RegionCatalog.RegionItem r : allRegions) {
                        if (regionMatches(r, q)) {
                            RegionCatalog.CarrierItem defC = RegionCatalog.getDefaultCarrierForRegion(r.code);
                            rows.add(PickerRow.item(r.code, r.flag, localizedRegionName(r),
                                    regionSubtitle(r, defC), r.code, r));
                        }
                    }
                }
                return rows;
            }
        };

        showInternal(
                context,
                L.t("Countries & Regions", "الدول والمناطق"),
                L.t("Search by name or ISO code (e.g. JP / Japan)",
                        "ابحث بالاسم أو رمز ISO (مثل JP / اليابان)"),
                selectedCode == null ? "" : selectedCode.toUpperCase(Locale.ROOT),
                popular,
                builder,
                new OnRowPicked() {
                    @Override
                    public void onPicked(Object payload) {
                        if (payload instanceof RegionCatalog.RegionItem && listener != null) {
                            listener.onPicked((RegionCatalog.RegionItem) payload);
                        }
                    }
                }
        );
    }

    public static void showCarrierPicker(
            Context context,
            final String preferredRegionCode,
            String selectedCarrierSpn,
            final OnCarrierPicked listener
    ) {
        final List<RegionCatalog.CarrierItem> allCarriers = RegionCatalog.getAllCarriers();
        final String prefRegion = preferredRegionCode == null ? "" : preferredRegionCode.trim().toUpperCase(Locale.ROOT);

        RowBuilder builder = new RowBuilder() {
            @Override
            public List<PickerRow> build(String query) {
                String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
                List<PickerRow> rows = new ArrayList<>();
                if (q.isEmpty()) {
                    if (!prefRegion.isEmpty()) {
                        List<RegionCatalog.CarrierItem> match = RegionCatalog.getCarriersForRegion(prefRegion);
                        if (!match.isEmpty()) {
                            RegionCatalog.RegionItem ri = RegionCatalog.findRegion(prefRegion);
                            String hdr = ri != null
                                    ? L.f("Recommended carriers for %1$s %2$s",
                                            "المشغّلون الموصى بهم في %1$s %2$s",
                                            ri.flag, localizedRegionName(ri))
                                    : L.f("Recommended carriers for %1$s",
                                            "المشغّلون الموصى بهم في %1$s", prefRegion);
                            rows.add(PickerRow.header(hdr));
                            for (RegionCatalog.CarrierItem c : match) {
                                rows.add(PickerRow.item(c.spn + "|" + c.mccMnc,
                                        RegionCatalog.flagForCode(c.regionCode),
                                        c.label,
                                        "SPN " + c.spn + " · MCC/MNC " + c.mccMnc,
                                        c.mccMnc, c));
                            }
                        }
                    }
                    rows.add(PickerRow.header(L.t("Carriers in all regions", "المشغّلون في جميع المناطق")));
                    for (RegionCatalog.CarrierItem c : allCarriers) {
                        if (!prefRegion.isEmpty() && prefRegion.equals(c.regionCode)) continue;
                        RegionCatalog.RegionItem ri = RegionCatalog.findRegion(c.regionCode);
                        String rName = ri != null ? localizedRegionName(ri) : c.regionCode;
                        rows.add(PickerRow.item(c.spn + "|" + c.mccMnc,
                                RegionCatalog.flagForCode(c.regionCode),
                                c.label,
                                rName + " (" + c.regionCode + ") · " + c.spn,
                                c.mccMnc, c));
                    }
                } else {
                    for (RegionCatalog.CarrierItem c : allCarriers) {
                        RegionCatalog.RegionItem ri = RegionCatalog.findRegion(c.regionCode);
                        boolean regionMatch = ri != null && regionMatches(ri, q);
                        if (c.matches(q) || regionMatch) {
                            String rName = ri != null ? localizedRegionName(ri) : c.regionCode;
                            rows.add(PickerRow.item(c.spn + "|" + c.mccMnc,
                                    RegionCatalog.flagForCode(c.regionCode),
                                    c.label,
                                    rName + " (" + c.regionCode + ") · " + c.spn,
                                    c.mccMnc, c));
                        }
                    }
                }
                return rows;
            }
        };

        showInternal(
                context,
                L.t("Choose Carrier", "اختر المشغّل"),
                L.t("Search carrier, region or MCC/MNC (e.g. docomo / 44010)",
                        "ابحث عن المشغّل أو المنطقة أو MCC/MNC (مثل docomo / 44010)"),
                selectedCarrierSpn == null ? "" : selectedCarrierSpn,
                null,
                builder,
                new OnRowPicked() {
                    @Override
                    public void onPicked(Object payload) {
                        if (payload instanceof RegionCatalog.CarrierItem && listener != null) {
                            listener.onPicked((RegionCatalog.CarrierItem) payload);
                        }
                    }
                }
        );
    }

    private interface RowBuilder {
        List<PickerRow> build(String query);
    }

    private interface OnRowPicked {
        void onPicked(Object payload);
    }

    private static void showInternal(
            final Context context,
            String titleText,
            String searchHint,
            final String selectedKey,
            List<RegionCatalog.RegionItem> quickPopularChips,
            final RowBuilder rowBuilder,
            final OnRowPicked onRowPicked
    ) {
        final UiKit.Palette pal = UiKit.palette(context);
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final FrameLayout root = new FrameLayout(context);
        L.applyDirection(root);
        final View scrim = new View(context);
        scrim.setBackgroundColor(pal.dark ? 0x99000000 : 0x56000000);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        final int sheetHeight = (int) (screenH * 0.82f);

        final LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(UiKit.topRoundRect(context, pal.sheetBg, pal.sheetRadiusDp));
        UiKit.applySoftElevation(sheet, context, pal, 20f);
        root.addView(sheet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, sheetHeight, Gravity.BOTTOM));

        final boolean[] dismissing = {false};
        final Runnable dismissWithAnim = new Runnable() {
            @Override
            public void run() {
                if (dismissing[0]) return;
                dismissing[0] = true;
                scrim.animate().alpha(0f).setDuration(190).start();
                sheet.animate()
                        .translationY(sheetHeight + UiKit.dp(context, 40))
                        .setDuration(240)
                        .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                        .setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                try { dialog.dismiss(); } catch (Throwable ignored) {}
                            }
                        })
                        .start();
            }
        };

        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dismissWithAnim.run(); }
        });

        // Top grab handle and Apple title area
        LinearLayout handleArea = new LinearLayout(context);
        handleArea.setOrientation(LinearLayout.VERTICAL);
        handleArea.setGravity(Gravity.CENTER_HORIZONTAL);
        handleArea.setPadding(UiKit.dp(context, 20), UiKit.dp(context, 10), UiKit.dp(context, 20), UiKit.dp(context, 8));

        View handleBar = new View(context);
        handleBar.setBackground(UiKit.roundRect(context, pal.hairline, 3, 0, 0));
        handleArea.addView(handleBar, new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 4.5f)));

        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = UiKit.dp(context, 14);
        titleRow.setLayoutParams(trLp);

        TextView titleTv = new TextView(context);
        titleTv.setText(titleText);
        titleTv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        titleTv.setTextSize(20f);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setTextColor(pal.textPrimary);
        titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout closeBtn = new FrameLayout(context);
        int cSz = UiKit.dp(context, 32);
        closeBtn.setBackground(UiKit.rippleRoundRect(context, pal.surfaceAlt, pal.ripple, 16, 0, 0));
        ImageView closeIv = new ImageView(context);
        closeIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.CLOSE, pal.textSecondary, 15, 2.0f));
        closeBtn.addView(closeIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        closeBtn.setContentDescription(L.t("Close", "إغلاق"));
        UiKit.attachPressBounce(closeBtn, 0.92f);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dismissWithAnim.run(); }
        });
        titleRow.addView(closeBtn, new LinearLayout.LayoutParams(cSz, cSz));
        handleArea.addView(titleRow);
        sheet.addView(handleArea);

        // Drag down to dismiss
        handleArea.setOnTouchListener(new View.OnTouchListener() {
            float downRawY;
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    downRawY = ev.getRawY();
                    return true;
                } else if (act == MotionEvent.ACTION_MOVE) {
                    float dy = ev.getRawY() - downRawY;
                    if (dy > 0) {
                        sheet.setTranslationY(dy);
                        scrim.setAlpha(Math.max(0f, 1f - dy / (sheetHeight * 0.9f)));
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    float dy = ev.getRawY() - downRawY;
                    if (dy > UiKit.dp(context, 110)) {
                        dismissWithAnim.run();
                    } else {
                        sheet.animate().translationY(0f).setDuration(260)
                                .setInterpolator(new OvershootInterpolator(0.9f)).start();
                        scrim.animate().alpha(1f).setDuration(200).start();
                    }
                    return true;
                }
                return false;
            }
        });

        // iOS capsule search bar (borderless soft fill + vector magnifier)
        LinearLayout searchWrap = new LinearLayout(context);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(UiKit.roundRect(context, pal.dark ? 0xFF262629 : 0xFFEBEBF0, 14, 0, 0));
        searchWrap.setPaddingRelative(UiKit.dp(context, 13), 0, UiKit.dp(context, 10), 0);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(context, 42));
        swLp.setMarginStart(UiKit.dp(context, 18));
        swLp.setMarginEnd(UiKit.dp(context, 18));
        swLp.topMargin = UiKit.dp(context, 4);
        swLp.bottomMargin = UiKit.dp(context, 10);
        sheet.addView(searchWrap, swLp);

        ImageView searchIv = new ImageView(context);
        searchIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.SEARCH, pal.textHint, 16.5f, 1.9f));
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18));
        siLp.setMarginEnd(UiKit.dp(context, 9));
        searchWrap.addView(searchIv, siLp);

        final EditText searchInput = new EditText(context);
        searchInput.setHint(searchHint);
        searchInput.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        searchInput.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        searchInput.setHintTextColor(pal.textHint);
        searchInput.setTextColor(pal.textPrimary);
        searchInput.setTextSize(14.5f);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchWrap.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        final FrameLayout clearSearchBtn = new FrameLayout(context);
        int clrSz = UiKit.dp(context, 22);
        clearSearchBtn.setBackground(UiKit.circle(pal.dark ? 0xFF48484C : 0xFFC7C7CC));
        ImageView clrIv = new ImageView(context);
        clrIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.CLOSE, 0xFFFFFFFF, 10.5f, 2.2f));
        clearSearchBtn.addView(clrIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        clearSearchBtn.setContentDescription(L.t("Clear search", "مسح البحث"));
        clearSearchBtn.setVisibility(View.GONE);
        clearSearchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { searchInput.setText(""); }
        });
        searchWrap.addView(clearSearchBtn, new LinearLayout.LayoutParams(clrSz, clrSz));

        // Quick popular-region capsule chips
        if (quickPopularChips != null && !quickPopularChips.isEmpty()) {
            HorizontalScrollView hsv = new HorizontalScrollView(context);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
            LinearLayout chipRow = new LinearLayout(context);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            chipRow.setPadding(UiKit.dp(context, 18), UiKit.dp(context, 2), UiKit.dp(context, 18), UiKit.dp(context, 10));

            for (final RegionCatalog.RegionItem pop : quickPopularChips) {
                boolean active = pop.code.equalsIgnoreCase(selectedKey);
                TextView chip = new TextView(context);
                chip.setText(pop.flag + " " + localizedRegionName(pop));
                chip.setTextSize(13f);
                chip.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
                chip.setTextColor(active ? 0xFFFFFFFF : pal.textPrimary);
                chip.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 7.5f), UiKit.dp(context, 14), UiKit.dp(context, 7.5f));
                chip.setBackground(UiKit.rippleRoundRect(
                        context,
                        active ? pal.accent : pal.surface,
                        pal.ripple,
                        999,
                        active ? 0 : (pal.dark ? 0x1EFFFFFF : 0x0D000000),
                        active ? 0f : 0.6f));
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cLp.setMarginEnd(UiKit.dp(context, 8));
                UiKit.attachPressBounce(chip, 0.94f);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        onRowPicked.onPicked(pop);
                        dismissWithAnim.run();
                    }
                });
                chipRow.addView(chip, cLp);
            }
            hsv.addView(chipRow);
            sheet.addView(hsv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // Core elastic scrolling list (restrained Apple-style depth + rubber bounce)
        final List<PickerRow> rows = new ArrayList<>(rowBuilder.build(""));
        final ElasticListView listView = new ElasticListView(context);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setClipToPadding(false);
        listView.setVerticalScrollBarEnabled(false);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setPadding(UiKit.dp(context, 16), UiKit.dp(context, 2), UiKit.dp(context, 16), UiKit.dp(context, 30));
        listView.setFriction(0.0082f);

        final TextView emptyTv = new TextView(context);
        emptyTv.setText(L.t("No results found", "لا توجد نتائج"));
        emptyTv.setTextSize(14.5f);
        emptyTv.setTextColor(pal.textSecondary);
        emptyTv.setGravity(Gravity.CENTER);
        emptyTv.setPadding(UiKit.dp(context, 24), UiKit.dp(context, 28),
                UiKit.dp(context, 24), UiKit.dp(context, 28));
        emptyTv.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        sheet.addView(emptyTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final long openTimeMs = System.currentTimeMillis();
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int position) { return rows.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int position) { return rows.get(position).isHeader ? 0 : 1; }
            @Override public boolean isEnabled(int position) { return !rows.get(position).isHeader; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                final PickerRow row = rows.get(position);
                if (row.isHeader) {
                    TextView hdr;
                    if (convertView instanceof TextView) {
                        hdr = (TextView) convertView;
                    } else {
                        hdr = new TextView(context);
                        hdr.setTextSize(12.5f);
                        hdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                        hdr.setTextColor(pal.textHint);
                        hdr.setPadding(UiKit.dp(context, 10), UiKit.dp(context, 14), UiKit.dp(context, 10), UiKit.dp(context, 6));
                    }
                    hdr.setText(row.headerTitle);
                    hdr.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                    hdr.setScaleX(1f);
                    hdr.setScaleY(1f);
                    hdr.setAlpha(1f);
                    return hdr;
                }

                ItemHolder h;
                if (convertView == null || !(convertView.getTag() instanceof ItemHolder)) {
                    LinearLayout card = new LinearLayout(context);
                    card.setOrientation(LinearLayout.HORIZONTAL);
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setMinimumHeight(UiKit.dp(context, 58));
                    card.setPadding(UiKit.dp(context, 14), UiKit.dp(context, 11), UiKit.dp(context, 14), UiKit.dp(context, 11));

                    FrameLayout wrapper = new FrameLayout(context);
                    wrapper.setPadding(0, UiKit.dp(context, 3.5f), 0, UiKit.dp(context, 3.5f));
                    wrapper.addView(card, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                    TextView flagTv = new TextView(context);
                    flagTv.setTextSize(21f);
                    flagTv.setGravity(Gravity.CENTER);
                    flagTv.setBackground(UiKit.roundRect(context, pal.surfaceAlt, 10, 0, 0));
                    card.addView(flagTv, new LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38)));

                    LinearLayout texts = new LinearLayout(context);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    tLp.setMarginStart(UiKit.dp(context, 13));
                    tLp.setMarginEnd(UiKit.dp(context, 8));
                    card.addView(texts, tLp);

                    TextView mainTv = new TextView(context);
                    mainTv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                    mainTv.setTextSize(15.5f);
                    mainTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                    texts.addView(mainTv);

                    TextView subTv = new TextView(context);
                    subTv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                    subTv.setTextSize(12f);
                    subTv.setTextColor(pal.textSecondary);
                    subTv.setSingleLine(true);
                    LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    sLp.topMargin = UiKit.dp(context, 2);
                    texts.addView(subTv, sLp);

                    TextView badgeTv = new TextView(context);
                    badgeTv.setTextSize(11.5f);
                    badgeTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                    badgeTv.setPadding(UiKit.dp(context, 8), UiKit.dp(context, 3.5f), UiKit.dp(context, 8), UiKit.dp(context, 3.5f));
                    card.addView(badgeTv);

                    ImageView checkIv = new ImageView(context);
                    checkIv.setImageDrawable(AppleIcons.make(context, AppleIcons.Kind.CHECK, pal.accent, 17, 2.3f));
                    LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(UiKit.dp(context, 19), UiKit.dp(context, 19));
                    ckLp.setMarginStart(UiKit.dp(context, 8));
                    card.addView(checkIv, ckLp);

                    h = new ItemHolder(wrapper, card, flagTv, mainTv, subTv, badgeTv, checkIv);
                    wrapper.setTag(h);
                    convertView = wrapper;
                } else {
                    h = (ItemHolder) convertView.getTag();
                }

                boolean isSelected = !selectedKey.isEmpty()
                        && (selectedKey.equalsIgnoreCase(row.id)
                        || row.id.startsWith(selectedKey + "|")
                        || selectedKey.equalsIgnoreCase(row.title));

                h.flagTv.setText(row.leadingBadge);
                h.mainTv.setText(row.title);
                h.mainTv.setTextColor(isSelected ? pal.accentText : pal.textPrimary);
                h.subTv.setText(row.subtitle);
                h.badgeTv.setText(row.trailingCode);
                h.badgeTv.setTextColor(isSelected ? pal.accentText : pal.textSecondary);
                h.badgeTv.setBackground(UiKit.roundRect(
                        context,
                        isSelected ? pal.accentSoft : pal.surfaceAlt,
                        8, 0, 0));
                h.checkIv.setVisibility(isSelected ? View.VISIBLE : View.GONE);

                h.card.setBackground(UiKit.rippleRoundRect(
                        context,
                        isSelected ? pal.accentSoft : pal.surface,
                        pal.ripple,
                        pal.innerRadiusDp + 3f,
                        isSelected ? UiKit.withAlpha(pal.accent, 0x55) : (pal.dark ? 0x1AFFFFFF : 0x08000000),
                        isSelected ? 1.0f : 0.5f));

                UiKit.attachPressBounce(h.card, 0.975f);
                h.card.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        onRowPicked.onPicked(row.payload);
                        dismissWithAnim.run();
                    }
                });

                if (System.currentTimeMillis() - openTimeMs < 360 && position < 10) {
                    h.wrapper.setTranslationY(UiKit.dp(context, 14));
                    h.wrapper.setAlpha(0f);
                    h.wrapper.animate()
                            .translationY(0f)
                            .alpha(1f)
                            .setStartDelay(position * 16L)
                            .setDuration(230)
                            .setInterpolator(new DecelerateInterpolator(1.8f))
                            .start();
                } else {
                    h.wrapper.setTranslationY(0f);
                }

                return convertView;
            }
        };

        listView.setAdapter(adapter);
        sheet.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s == null ? "" : s.toString();
                clearSearchBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                rows.clear();
                rows.addAll(rowBuilder.build(q));
                emptyTv.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
                adapter.notifyDataSetChanged();
                listView.post(new Runnable() {
                    @Override
                    public void run() { listView.applyScrollDepthEffect(); }
                });
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            UiKit.applyWindowBlurIfSupported(w, context, 24);
        }
        dialog.show();

        sheet.setTranslationY(sheetHeight);
        scrim.animate().alpha(1f).setDuration(240).start();
        sheet.animate()
                .translationY(0f)
                .setDuration(340)
                .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .withEndAction(new Runnable() {
                    @Override
                    public void run() { listView.applyScrollDepthEffect(); }
                })
                .start();
    }

    private static final class ItemHolder {
        final FrameLayout wrapper;
        final LinearLayout card;
        final TextView flagTv;
        final TextView mainTv;
        final TextView subTv;
        final TextView badgeTv;
        final ImageView checkIv;

        ItemHolder(FrameLayout wrapper, LinearLayout card, TextView flagTv,
                   TextView mainTv, TextView subTv, TextView badgeTv, ImageView checkIv) {
            this.wrapper = wrapper;
            this.card = card;
            this.flagTv = flagTv;
            this.mainTv = mainTv;
            this.subTv = subTv;
            this.badgeTv = badgeTv;
            this.checkIv = checkIv;
        }
    }

    /** Restrained Apple-style elastic list (gentle depth scaling + rubber overshoot). */
    private static final class ElasticListView extends ListView {
        private float lastY = 0f;
        private float overDragY = 0f;
        private ValueAnimator springBackAnim;
        private final int maxOverDragPx;

        ElasticListView(Context context) {
            super(context);
            this.maxOverDragPx = UiKit.dp(context, 68);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setOnScrollListener(new OnScrollListener() {
                @Override
                public void onScrollStateChanged(AbsListView view, int scrollState) {
                    applyScrollDepthEffect();
                }
                @Override
                public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                    applyScrollDepthEffect();
                }
            });
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            applyScrollDepthEffect();
        }

        void applyScrollDepthEffect() {
            int h = getHeight();
            if (h <= 0) return;
            float centerY = h * 0.48f;
            float maxDist = h * 0.58f;
            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                if (child == null) continue;
                if (!(child.getTag() instanceof ItemHolder)) {
                    child.setScaleX(1f);
                    child.setScaleY(1f);
                    child.setAlpha(0.95f);
                    continue;
                }
                float childCenter = (child.getTop() + child.getBottom()) * 0.5f;
                float dist = Math.min(1f, Math.abs((childCenter - centerY) / maxDist));
                float curve = dist * dist;
                float scale = 1.0f - 0.036f * curve;
                float alpha = 1.0f - 0.28f * curve;

                child.setPivotX(child.getWidth() * 0.5f);
                child.setPivotY(child.getHeight() * 0.5f);
                child.setScaleX(scale);
                child.setScaleY(scale);
                child.setAlpha(Math.max(0.65f, Math.min(1f, alpha)));
            }
        }

        private boolean isAtTop() {
            if (getChildCount() == 0) return true;
            return getFirstVisiblePosition() == 0 && getChildAt(0).getTop() >= getPaddingTop();
        }

        private boolean isAtBottom() {
            if (getChildCount() == 0) return true;
            int lastPos = getLastVisiblePosition();
            if (lastPos < getCount() - 1) return false;
            View lastChild = getChildAt(getChildCount() - 1);
            return lastChild.getBottom() <= getHeight() - getPaddingBottom() + 2;
        }

        private boolean tracking;

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (springBackAnim != null && springBackAnim.isRunning()) {
                    springBackAnim.cancel();
                }
                lastY = ev.getRawY();
                tracking = true;
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (springBackAnim != null && springBackAnim.isRunning()) {
                    springBackAnim.cancel();
                }
                lastY = ev.getRawY();
                tracking = true;
            } else if (act == MotionEvent.ACTION_MOVE) {
                float curY = ev.getRawY();
                if (!tracking) {
                    lastY = curY;
                    tracking = true;
                }
                float dy = curY - lastY;
                lastY = curY;

                if ((dy > 0 && isAtTop()) || (dy < 0 && isAtBottom()) || Math.abs(overDragY) > 0.5f) {
                    float resistance = 1f - Math.min(0.85f, Math.abs(overDragY) / (maxOverDragPx * 1.35f));
                    overDragY += dy * 0.40f * resistance;
                    if (isAtTop() && overDragY < 0 && !isAtBottom()) overDragY = 0;
                    if (isAtBottom() && overDragY > 0 && !isAtTop()) overDragY = 0;
                    overDragY = Math.max(-maxOverDragPx, Math.min(maxOverDragPx, overDragY));
                    setTranslationY(overDragY);
                    if (Math.abs(overDragY) > 1f) {
                        return true;
                    }
                }
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                tracking = false;
                if (Math.abs(overDragY) > 0.5f) {
                    springBack();
                }
            }
            boolean handled = super.onTouchEvent(ev);
            applyScrollDepthEffect();
            return handled;
        }

        private void springBack() {
            final float start = overDragY;
            overDragY = 0f;
            springBackAnim = ValueAnimator.ofFloat(start, 0f);
            springBackAnim.setDuration(320);
            springBackAnim.setInterpolator(new OvershootInterpolator(0.95f));
            springBackAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    setTranslationY((Float) animation.getAnimatedValue());
                    applyScrollDepthEffect();
                }
            });
            springBackAnim.start();
        }
    }
}
