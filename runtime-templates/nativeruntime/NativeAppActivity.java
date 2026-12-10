package com.tkofficial.nativeruntime;

import android.app.ActionBar;
import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure Android-SDK Native UI Runtime compiled into assets/nativeruntime/classes.dex.
 * Renders compiled Kotlin/Compose/Java/XML UI nodes from assets/tk_native_ui.json
 * with interactive multi-screen tab switching and zero unintended screen zoom.
 */
public class NativeAppActivity extends Activity {

    private String appName = "TK App";
    private String packageId = "com.tkofficial.app";
    private String versionName = "1.0.0";
    private String accentHex = "#4169FF";
    private boolean darkTheme = true;
    private int interactionCount = 0;

    private TextView statusBanner;
    private LinearLayout screenTabStrip;
    private HorizontalScrollView screenTabScroll;
    private FrameLayout screenHost;
    private LinearLayout inspectorContainer;
    private boolean showingInspector = false;

    private final List<EditText> allInputFields = new ArrayList<>();
    private final List<LinearLayout> screenContainers = new ArrayList<>();
    private final List<Button> tabButtons = new ArrayList<>();
    private int activeScreenIdx = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        ActionBar ab = getActionBar();
        if (ab != null) {
            ab.hide();
        }

        JSONObject config = loadConfigJson();
        appName = config.optString("appName", appName);
        packageId = config.optString("packageId", packageId);
        versionName = config.optString("versionName", versionName);
        accentHex = config.optString("accentColor", accentHex);
        darkTheme = config.optBoolean("darkTheme", true);
        String orientation = config.optString("orientation", "unspecified").toLowerCase(Locale.US);

        if ("portrait".equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if ("landscape".equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }

        final int bgColor = darkTheme ? Color.parseColor("#0B101D") : Color.parseColor("#EEF2FA");
        final int surfaceColor = darkTheme ? Color.parseColor("#141D2F") : Color.parseColor("#FFFFFF");
        final int insetColor = darkTheme ? Color.parseColor("#0E1524") : Color.parseColor("#E6ECF7");
        final int borderColor = darkTheme ? Color.parseColor("#2A3958") : Color.parseColor("#CFD9EC");
        final int textColor = darkTheme ? Color.parseColor("#F4F7FF") : Color.parseColor("#101828");
        final int mutedColor = darkTheme ? Color.parseColor("#9BA8C7") : Color.parseColor("#475467");
        final int accentColor = parseSafeColor(accentHex, Color.parseColor("#4169FF"));
        final int cyanColor = Color.parseColor("#31D7F5");

        configureSystemBars(surfaceColor, bgColor, !darkTheme);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bgColor);
        root.setFitsSystemWindows(false);
        root.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Top App Bar
        final LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(surfaceColor);
        final int p16 = dp(16);
        final int p12 = dp(12);
        topBar.setPadding(p16, p12, p16, p12);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(this);
        titleView.setText(appName);
        titleView.setTextColor(textColor);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(titleView);

        TextView subTitleView = new TextView(this);
        subTitleView.setText(packageId + " • v" + versionName);
        subTitleView.setTextColor(cyanColor);
        subTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        titleCol.addView(subTitleView);
        topBar.addView(titleCol);

        final Button modeToggleBtn = new Button(this);
        modeToggleBtn.setText("Info");
        modeToggleBtn.setAllCaps(false);
        modeToggleBtn.setTextColor(Color.WHITE);
        modeToggleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        modeToggleBtn.setTypeface(Typeface.DEFAULT_BOLD);
        modeToggleBtn.setBackground(makeRoundedBg(accentColor, borderColor, dp(12)));
        modeToggleBtn.setPadding(p12, dp(6), p12, dp(6));
        modeToggleBtn.setMinHeight(dp(44));
        modeToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showingInspector = !showingInspector;
                screenHost.setVisibility(showingInspector ? View.GONE : View.VISIBLE);
                if (screenTabScroll != null && screenContainers.size() > 1) {
                    screenTabScroll.setVisibility(showingInspector ? View.GONE : View.VISIBLE);
                }
                inspectorContainer.setVisibility(showingInspector ? View.VISIBLE : View.GONE);
                modeToggleBtn.setText(showingInspector ? "App UI" : "Info");
            }
        });
        topBar.addView(modeToggleBtn);
        root.addView(topBar);

        // Multi-Screen Switcher Bar (hidden automatically for single-screen apps)
        screenTabScroll = new HorizontalScrollView(this);
        screenTabScroll.setHorizontalScrollBarEnabled(false);
        screenTabScroll.setBackgroundColor(surfaceColor);
        screenTabScroll.setVisibility(View.GONE);
        screenTabStrip = new LinearLayout(this);
        screenTabStrip.setOrientation(LinearLayout.HORIZONTAL);
        screenTabStrip.setPadding(p16, dp(4), p16, dp(10));
        screenTabScroll.addView(screenTabStrip);
        root.addView(screenTabScroll);

        View divider = new View(this);
        divider.setBackgroundColor(borderColor);
        root.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        final LinearLayout contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setPadding(p16, p16, p16, dp(24));

        // Reactive Status Banner
        statusBanner = new TextView(this);
        statusBanner.setTextColor(cyanColor);
        statusBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        statusBanner.setPadding(p12, dp(8), p12, dp(8));
        statusBanner.setBackground(makeRoundedBg(surfaceColor, accentColor, dp(12)));
        statusBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bannerLp.bottomMargin = p12;
        contentHost.addView(statusBanner, bannerLp);

        // Screen Host Container
        screenHost = new FrameLayout(this);
        renderScreensAndNodes(config.optJSONArray("nodes"), surfaceColor, insetColor, borderColor, textColor, mutedColor, accentColor, cyanColor);
        contentHost.addView(screenHost);

        // Code / Symbol Inspector Container
        inspectorContainer = new LinearLayout(this);
        inspectorContainer.setOrientation(LinearLayout.VERTICAL);
        inspectorContainer.setVisibility(View.GONE);
        renderInspector(config, surfaceColor, borderColor, textColor, mutedColor, cyanColor);
        contentHost.addView(inspectorContainer);

        scroll.addView(contentHost);
        root.addView(scroll);

        // Inset-safe padding on API 24-36+
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left = 0;
                int top = 0;
                int right = 0;
                int bottom = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    left = sys.left;
                    top = sys.top;
                    right = sys.right;
                    bottom = sys.bottom;
                } else {
                    left = insets.getSystemWindowInsetLeft();
                    top = insets.getSystemWindowInsetTop();
                    right = insets.getSystemWindowInsetRight();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                topBar.setPadding(p16 + left, p12 + top, p16 + right, p12);
                screenTabStrip.setPadding(p16 + left, dp(4), p16 + right, dp(10));
                contentHost.setPadding(p16 + left, p16, p16 + right, dp(24) + bottom);
                return insets;
            }
        });

        setContentView(root);
        root.requestApplyInsets();
    }

    @SuppressWarnings("deprecation")
    private void configureSystemBars(int statusColor, int navColor, boolean lightIcons) {
        Window window = getWindow();
        if (window == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            if (Build.VERSION.SDK_INT < 35) {
                window.setStatusBarColor(statusColor);
                window.setNavigationBarColor(navColor);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController ctrl = window.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(lightIcons ? mask : 0, mask);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && lightIcons) {
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    private static final class ScreenGroup {
        final String title;
        final List<JSONObject> items = new ArrayList<>();
        ScreenGroup(String title) {
            this.title = title;
        }
    }

    private void renderScreensAndNodes(
        JSONArray nodes,
        final int surfaceColor,
        final int insetColor,
        final int borderColor,
        final int textColor,
        final int mutedColor,
        final int accentColor,
        final int cyanColor
    ) {
        if (nodes == null || nodes.length() == 0) {
            LinearLayout card = createCard(surfaceColor, borderColor);
            TextView heading = new TextView(this);
            heading.setText(appName);
            heading.setTextColor(textColor);
            heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(heading);

            TextView body = new TextView(this);
            body.setText("Compiled natively with TK Studio On-Device APK Engine.");
            body.setTextColor(mutedColor);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            body.setPadding(0, dp(6), 0, dp(10));
            card.addView(body);

            Button actionBtn = createStyledButton("Tap to Test Action", accentColor);
            actionBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    handleAction("Action triggered in " + appName);
                }
            });
            card.addView(actionBtn);
            screenHost.addView(card);
            return;
        }

        final List<ScreenGroup> screens = new ArrayList<>();
        ScreenGroup currentGroup = null;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject node = nodes.optJSONObject(i);
            if (node == null) continue;
            String kind = node.optString("kind", "text").toLowerCase(Locale.US);
            String text = node.optString("text", "").trim();
            if ("section".equals(kind)) {
                String title = text.isEmpty() ? appName : text;
                currentGroup = new ScreenGroup(title);
                screens.add(currentGroup);
            } else {
                if (currentGroup == null) {
                    currentGroup = new ScreenGroup(appName);
                    screens.add(currentGroup);
                }
                currentGroup.items.add(node);
            }
        }

        // Drop completely empty screen tabs
        List<ScreenGroup> nonEmptyScreens = new ArrayList<>();
        for (ScreenGroup g : screens) {
            if (!g.items.isEmpty()) nonEmptyScreens.add(g);
        }
        if (nonEmptyScreens.isEmpty()) {
            nonEmptyScreens.add(new ScreenGroup(appName));
        }

        for (int sIdx = 0; sIdx < nonEmptyScreens.size(); sIdx++) {
            final int index = sIdx;
            final ScreenGroup group = nonEmptyScreens.get(sIdx);
            final LinearLayout screenPage = buildScreenPage(
                group, surfaceColor, insetColor, borderColor, textColor, mutedColor, accentColor, cyanColor
            );
            screenPage.setVisibility(sIdx == 0 ? View.VISIBLE : View.GONE);
            screenContainers.add(screenPage);
            screenHost.addView(screenPage);

            if (nonEmptyScreens.size() > 1) {
                final Button tabBtn = new Button(this);
                tabBtn.setText(group.title);
                tabBtn.setAllCaps(false);
                tabBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                tabBtn.setTypeface(Typeface.DEFAULT_BOLD);
                tabBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
                tabBtn.setMinHeight(dp(40));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                tlp.rightMargin = dp(8);
                tabBtn.setLayoutParams(tlp);
                tabBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        selectScreenTab(index, accentColor, insetColor, borderColor, textColor, mutedColor);
                    }
                });
                tabButtons.add(tabBtn);
                screenTabStrip.addView(tabBtn);
            }
        }

        if (nonEmptyScreens.size() > 1) {
            screenTabScroll.setVisibility(View.VISIBLE);
            selectScreenTab(0, accentColor, insetColor, borderColor, textColor, mutedColor);
        }
    }

    private void selectScreenTab(
        int index,
        int accentColor,
        int insetColor,
        int borderColor,
        int textColor,
        int mutedColor
    ) {
        activeScreenIdx = index;
        for (int i = 0; i < screenContainers.size(); i++) {
            screenContainers.get(i).setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < tabButtons.size(); i++) {
            Button btn = tabButtons.get(i);
            boolean active = (i == index);
            btn.setTextColor(active ? Color.WHITE : mutedColor);
            btn.setBackground(makeRoundedBg(active ? accentColor : insetColor, active ? accentColor : borderColor, dp(18)));
        }
    }

    private LinearLayout buildScreenPage(
        ScreenGroup group,
        int surfaceColor,
        int insetColor,
        int borderColor,
        int textColor,
        int mutedColor,
        int accentColor,
        int cyanColor
    ) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout card = createCard(surfaceColor, borderColor);
        TextView secTitle = new TextView(this);
        secTitle.setText(group.title);
        secTitle.setTextColor(cyanColor);
        secTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        secTitle.setTypeface(Typeface.DEFAULT_BOLD);
        secTitle.setPadding(0, 0, 0, dp(8));
        card.addView(secTitle);

        final List<EditText> pageInputs = new ArrayList<>();
        HorizontalScrollView chipRowScroll = null;
        LinearLayout chipRow = null;

        for (int i = 0; i < group.items.size(); i++) {
            JSONObject node = group.items.get(i);
            String kind = node.optString("kind", "text").toLowerCase(Locale.US);
            final String label = node.optString("text", "").trim();
            final String secondary = node.optString("detail", "").trim();

            if (!"chip".equals(kind) && chipRowScroll != null) {
                card.addView(chipRowScroll);
                chipRowScroll = null;
                chipRow = null;
            }

            if ("heading".equals(kind)) {
                TextView tv = new TextView(this);
                tv.setText(label.isEmpty() ? group.title : label);
                tv.setTextColor(textColor);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setPadding(0, dp(2), 0, dp(8));
                card.addView(tv);
            } else if ("chip".equals(kind)) {
                if (chipRowScroll == null) {
                    chipRowScroll = new HorizontalScrollView(this);
                    chipRowScroll.setHorizontalScrollBarEnabled(false);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    );
                    clp.topMargin = dp(4);
                    clp.bottomMargin = dp(8);
                    chipRowScroll.setLayoutParams(clp);
                    chipRow = new LinearLayout(this);
                    chipRow.setOrientation(LinearLayout.HORIZONTAL);
                    chipRowScroll.addView(chipRow);
                }
                final String chipText = label.isEmpty() ? "Tab" : label;
                Button chipBtn = new Button(this);
                chipBtn.setText(chipText);
                chipBtn.setAllCaps(false);
                chipBtn.setTextColor(textColor);
                chipBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                chipBtn.setBackground(makeRoundedBg(insetColor, borderColor, dp(16)));
                chipBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
                chipBtn.setMinHeight(dp(40));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.rightMargin = dp(8);
                chipBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        handleAction(secondary.isEmpty() ? (chipText + " opened") : secondary);
                    }
                });
                chipRow.addView(chipBtn, lp);
            } else if ("text".equals(kind)) {
                if (!label.isEmpty()) {
                    TextView tv = new TextView(this);
                    tv.setText(label);
                    tv.setTextColor(textColor);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    tv.setPadding(0, dp(4), 0, dp(6));
                    card.addView(tv);
                }
            } else if ("listitem".equals(kind)) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(makeRoundedBg(insetColor, borderColor, dp(12)));
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.topMargin = dp(4);
                lp.bottomMargin = dp(6);
                row.setLayoutParams(lp);

                TextView headTv = new TextView(this);
                headTv.setText(label.isEmpty() ? "Item" : label);
                headTv.setTextColor(textColor);
                headTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                headTv.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(headTv);

                if (!secondary.isEmpty()) {
                    TextView subTv = new TextView(this);
                    subTv.setText(secondary);
                    subTv.setTextColor(mutedColor);
                    subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                    subTv.setPadding(0, dp(2), 0, 0);
                    row.addView(subTv);
                }
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        handleAction("Selected: " + (label.isEmpty() ? "Item" : label));
                    }
                });
                card.addView(row);
            } else if ("input".equals(kind)) {
                EditText et = new EditText(this);
                et.setHint(label.isEmpty() ? "Enter text..." : label);
                et.setHintTextColor(mutedColor);
                et.setTextColor(textColor);
                et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                et.setInputType(InputType.TYPE_CLASS_TEXT);
                et.setPadding(dp(14), dp(12), dp(14), dp(12));
                et.setMinHeight(dp(48));
                et.setBackground(makeRoundedBg(insetColor, borderColor, dp(12)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.topMargin = dp(4);
                lp.bottomMargin = dp(8);
                card.addView(et, lp);
                pageInputs.add(et);
                allInputFields.add(et);
            } else if ("switch".equals(kind)) {
                Switch sw = new Switch(this);
                sw.setText(label.isEmpty() ? "Toggle Option" : label);
                sw.setTextColor(textColor);
                sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                sw.setPadding(dp(4), dp(10), dp(4), dp(10));
                sw.setMinHeight(dp(48));
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        handleAction((label.isEmpty() ? "Switch" : label) + ": " + (isChecked ? "ON" : "OFF"));
                    }
                });
                card.addView(sw);
            } else if ("button".equals(kind)) {
                final String btnLabel = label.isEmpty() ? "Action" : label;
                final String toastMsg = secondary.isEmpty() ? (btnLabel + " executed") : secondary;
                Button btn = createStyledButton(btnLabel, accentColor);
                btn.setMinHeight(dp(48));
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String extra = "";
                        for (EditText et : pageInputs) {
                            String txt = et.getText().toString().trim();
                            if (!txt.isEmpty()) {
                                extra = " • " + txt;
                                break;
                            }
                        }
                        handleAction(toastMsg + extra);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.topMargin = dp(6);
                lp.bottomMargin = dp(6);
                card.addView(btn, lp);
            }
        }

        if (chipRowScroll != null) {
            card.addView(chipRowScroll);
        }

        page.addView(card);
        return page;
    }

    private void renderInspector(
        JSONObject config,
        int surfaceColor,
        int borderColor,
        int textColor,
        int mutedColor,
        int cyanColor
    ) {
        LinearLayout metaCard = createCard(surfaceColor, borderColor);
        TextView h = new TextView(this);
        h.setText("Compiled Project Diagnostics");
        h.setTextColor(cyanColor);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        metaCard.addView(h);

        String entryFile = config.optString("entryFile", "MainActivity.kt");
        int sourceCount = config.optInt("sourceFileCount", 0);
        TextView info = new TextView(this);
        info.setText(
            "App: " + appName + "\n" +
            "Package: " + packageId + "\n" +
            "Entry: " + entryFile + "\n" +
            "Source Files: " + sourceCount
        );
        info.setTextColor(textColor);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        info.setTypeface(Typeface.MONOSPACE);
        info.setPadding(0, dp(8), 0, dp(4));
        metaCard.addView(info);
        inspectorContainer.addView(metaCard);

        JSONArray symbols = config.optJSONArray("symbols");
        if (symbols != null && symbols.length() > 0) {
            LinearLayout symCard = createCard(surfaceColor, borderColor);
            TextView sh = new TextView(this);
            sh.setText("Extracted Classes & Functions (" + symbols.length() + ")");
            sh.setTextColor(cyanColor);
            sh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            sh.setTypeface(Typeface.DEFAULT_BOLD);
            symCard.addView(sh);

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < symbols.length(); i++) {
                sb.append("• ").append(symbols.optString(i)).append('\n');
            }
            TextView st = new TextView(this);
            st.setText(sb.toString().trim());
            st.setTextColor(mutedColor);
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            st.setTypeface(Typeface.MONOSPACE);
            st.setPadding(0, dp(6), 0, 0);
            symCard.addView(st);
            inspectorContainer.addView(symCard);
        }

        JSONArray files = config.optJSONArray("files");
        if (files != null && files.length() > 0) {
            LinearLayout filesCard = createCard(surfaceColor, borderColor);
            TextView fh = new TextView(this);
            fh.setText("Packaged Source Files (" + files.length() + ")");
            fh.setTextColor(cyanColor);
            fh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            fh.setTypeface(Typeface.DEFAULT_BOLD);
            filesCard.addView(fh);

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < files.length(); i++) {
                sb.append("• ").append(files.optString(i)).append('\n');
            }
            TextView ft = new TextView(this);
            ft.setText(sb.toString().trim());
            ft.setTextColor(mutedColor);
            ft.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            ft.setTypeface(Typeface.MONOSPACE);
            ft.setPadding(0, dp(6), 0, 0);
            filesCard.addView(ft);
            inspectorContainer.addView(filesCard);
        }
    }

    private void handleAction(String message) {
        interactionCount++;
        statusBanner.setVisibility(View.VISIBLE);
        statusBanner.setText("[#" + interactionCount + "] " + message);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout createCard(int surfaceColor, int borderColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(makeRoundedBg(surfaceColor, borderColor, dp(18)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private Button createStyledButton(String text, int accentColor) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(makeRoundedBg(accentColor, accentColor, dp(12)));
        btn.setPadding(dp(16), dp(12), dp(16), dp(12));
        return btn;
    }

    private GradientDrawable makeRoundedBg(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setStroke(dp(1), strokeColor);
        gd.setCornerRadius(radiusPx);
        return gd;
    }

    private int parseSafeColor(String hex, int fallback) {
        try {
            return Color.parseColor(hex);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        ));
    }

    private JSONObject loadConfigJson() {
        try (InputStream is = getAssets().open("tk_native_ui.json");
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = is.read(buf)) != -1) {
                baos.write(buf, 0, r);
            }
            return new JSONObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | org.json.JSONException ignored) {
            return new JSONObject();
        }
    }
}
