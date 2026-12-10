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
 * on any Android device without external runtime dependencies.
 */
public class NativeAppActivity extends Activity {

    private String appName = "TK App";
    private String packageId = "com.tkofficial.app";
    private String versionName = "1.0.0";
    private String accentHex = "#4169FF";
    private boolean darkTheme = true;
    private int interactionCount = 0;

    private TextView statusBanner;
    private LinearLayout mainUiContainer;
    private LinearLayout inspectorContainer;
    private boolean showingInspector = false;
    private final List<EditText> inputFields = new ArrayList<>();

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

        // Top App Bar (inset-aware so it never clips under status bar / notch)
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
        modeToggleBtn.setText("Source");
        modeToggleBtn.setAllCaps(false);
        modeToggleBtn.setTextColor(Color.WHITE);
        modeToggleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        modeToggleBtn.setTypeface(Typeface.DEFAULT_BOLD);
        modeToggleBtn.setBackground(makeRoundedBg(accentColor, borderColor, dp(12)));
        modeToggleBtn.setPadding(p12, dp(6), p12, dp(6));
        modeToggleBtn.setMinHeight(dp(40));
        modeToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showingInspector = !showingInspector;
                mainUiContainer.setVisibility(showingInspector ? View.GONE : View.VISIBLE);
                inspectorContainer.setVisibility(showingInspector ? View.VISIBLE : View.GONE);
                modeToggleBtn.setText(showingInspector ? "App UI" : "Source");
            }
        });
        topBar.addView(modeToggleBtn);
        root.addView(topBar);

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

        // Main Rendered UI Container
        mainUiContainer = new LinearLayout(this);
        mainUiContainer.setOrientation(LinearLayout.VERTICAL);
        renderNodes(config.optJSONArray("nodes"), surfaceColor, insetColor, borderColor, textColor, mutedColor, accentColor, cyanColor);
        contentHost.addView(mainUiContainer);

        // Code / Symbol Inspector Container
        inspectorContainer = new LinearLayout(this);
        inspectorContainer.setOrientation(LinearLayout.VERTICAL);
        inspectorContainer.setVisibility(View.GONE);
        renderInspector(config, surfaceColor, borderColor, textColor, mutedColor, cyanColor);
        contentHost.addView(inspectorContainer);

        scroll.addView(contentHost);
        root.addView(scroll);

        // Handle status bar, display cutout, and navigation bar insets safely on API 24-36+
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

    private void renderNodes(
        JSONArray nodes,
        int surfaceColor,
        int insetColor,
        int borderColor,
        int textColor,
        int mutedColor,
        int accentColor,
        int cyanColor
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
            mainUiContainer.addView(card);
            return;
        }

        LinearLayout currentCard = createCard(surfaceColor, borderColor);
        boolean cardHasBodyContent = false;
        String pendingSectionTitle = null;

        for (int i = 0; i < nodes.length(); i++) {
            JSONObject node = nodes.optJSONObject(i);
            if (node == null) continue;
            String kind = node.optString("kind", "text").toLowerCase(Locale.US);
            String label = node.optString("text", "").trim();
            String secondary = node.optString("detail", "").trim();

            if ("section".equals(kind)) {
                if (cardHasBodyContent) {
                    mainUiContainer.addView(currentCard);
                    currentCard = createCard(surfaceColor, borderColor);
                    cardHasBodyContent = false;
                }
                pendingSectionTitle = label.isEmpty() ? null : label;
                continue;
            }

            if (pendingSectionTitle != null) {
                TextView secTitle = new TextView(this);
                secTitle.setText(pendingSectionTitle);
                secTitle.setTextColor(cyanColor);
                secTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                secTitle.setTypeface(Typeface.DEFAULT_BOLD);
                secTitle.setPadding(0, 0, 0, dp(6));
                currentCard.addView(secTitle);
                pendingSectionTitle = null;
            }

            if ("heading".equals(kind)) {
                TextView tv = new TextView(this);
                tv.setText(label.isEmpty() ? appName : label);
                tv.setTextColor(textColor);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setPadding(0, dp(4), 0, dp(6));
                currentCard.addView(tv);
                cardHasBodyContent = true;
            } else if ("text".equals(kind)) {
                if (!label.isEmpty()) {
                    TextView tv = new TextView(this);
                    tv.setText(label);
                    tv.setTextColor(textColor);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    tv.setPadding(0, dp(3), 0, dp(6));
                    currentCard.addView(tv);
                    cardHasBodyContent = true;
                }
            } else if ("input".equals(kind)) {
                EditText et = new EditText(this);
                et.setHint(label.isEmpty() ? "Enter text..." : label);
                et.setHintTextColor(mutedColor);
                et.setTextColor(textColor);
                et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                et.setInputType(InputType.TYPE_CLASS_TEXT);
                et.setPadding(dp(14), dp(12), dp(14), dp(12));
                et.setBackground(makeRoundedBg(insetColor, borderColor, dp(12)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.topMargin = dp(4);
                lp.bottomMargin = dp(8);
                currentCard.addView(et, lp);
                inputFields.add(et);
                cardHasBodyContent = true;
            } else if ("switch".equals(kind)) {
                Switch sw = new Switch(this);
                sw.setText(label.isEmpty() ? "Toggle Option" : label);
                sw.setTextColor(textColor);
                sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                sw.setPadding(dp(4), dp(8), dp(4), dp(8));
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        handleAction((label.isEmpty() ? "Switch" : label) + ": " + (isChecked ? "ON" : "OFF"));
                    }
                });
                currentCard.addView(sw);
                cardHasBodyContent = true;
            } else if ("button".equals(kind)) {
                final String btnLabel = label.isEmpty() ? "Action" : label;
                final String toastMsg = secondary.isEmpty() ? (btnLabel + " executed") : secondary;
                Button btn = createStyledButton(btnLabel, accentColor);
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String extra = "";
                        for (EditText et : inputFields) {
                            String txt = et.getText().toString().trim();
                            if (!txt.isEmpty()) {
                                extra = " • Input: " + txt;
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
                currentCard.addView(btn, lp);
                cardHasBodyContent = true;
            }
        }

        if (cardHasBodyContent) {
            mainUiContainer.addView(currentCard);
        }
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
