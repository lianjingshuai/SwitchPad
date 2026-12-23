package com.switchpad.pro;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements HidController.Listener {

    private static final int REQ_BT_CONNECT = 1001;
    private static final int REQ_ENABLE_BT = 1002;
    private static final int REQ_BT_SCAN = 1003;
    private static final int REQ_NOTIFICATIONS = 1004;

    private static final int COLOR_TEXT = 0xFFF2F4F8;
    private static final int COLOR_MUTED = 0xFF8B95A6;
    private static final int COLOR_PINK = 0xFFFF2D78;
    private static final int COLOR_CYAN = 0xFF5DE1FF;
    private static final int COLOR_WARN = 0xFFFFC857;
    private static final int COLOR_BAD = 0xFFFF5C77;

    private GamepadView pad;
    private HidController hid;
    private SharedPreferences prefs;

    private GestureGuardLayout root;
    private View statusBar;
    private View statusDot;

    private TextView statusText;
    private TextView connectAction;

    private TextView finishChip;
    private TextView editorHint;

    private FrameLayout scaleOverlay;
    private TextView scaleTitle;
    private ScaleSlider scaleSlider;
    private float scaleOriginal = 1f;

    private FrameLayout settingsOverlay;
    private Switch padVisibleSwitch;
    private Switch extrasSwitch;
    private Switch l3r3Switch;
    private Switch snapSwitch;
    private Switch hapticsSwitch;
    private Switch stickClickSwitch;
    private Switch relativeSwitch;
    private Switch motionSwitch;
    private Switch edgeGuardSwitch;
    private Switch faceSwapSwitch;
    private TextView modeValueText;
    private MotionSource motion;
    private volatile boolean motionEnabled = true;
    private TextView gridValueText;
    private TextView deviceNameValue;
    private TextView padNameText;
    private TextView settingsError;

    private boolean editing;
    private int gridPx = 16;
    private boolean gridSnap = true;
    private boolean edgeGuard = true;
    private volatile boolean swapFaceButtons = true;
    private long lastBackAt;
    private static final long BACK_EXIT_MS = 2000;
    // Temporarily disabled until the motion axes are verified.
    private static final boolean MOTION_DISABLED = true;

    private HidController.State lastState = new HidController.State();
    private BroadcastReceiver btStateReceiver;
    private boolean firstRunScheduled;
    private boolean keepAliveStarted;
    private boolean pendingPairScan;
    private Dialog scanDialog;
    private TextView scanStatus;
    private DeviceAdapter scanAdapter;
    private final List<BluetoothDevice> scanDevices = new ArrayList<>();
    private BroadcastReceiver scanReceiver;
    private String pairingAddress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        hideSystemUi();

        prefs = getSharedPreferences("switchpad", MODE_PRIVATE);
        motion = new MotionSource(this);
        updateMotionRotation();
        motionEnabled = !MOTION_DISABLED && prefs.getBoolean("motion", true);
        if (!prefs.getBoolean("extras_default_v3", false)) {
            prefs.edit().putBoolean("show_extras", false)
                    .putBoolean("extras_default_v3", true).apply();
        }
        gridPx = prefs.getInt("grid_px", 16);
        gridSnap = prefs.getBoolean("grid_snap", true);
        edgeGuard = prefs.getBoolean("edge_guard", true);
        swapFaceButtons = prefs.getBoolean("eden_face_swap", true);

        pad = new GamepadView(this);
        pad.setGrid(gridPx, gridSnap);
        pad.setHapticsEnabled(prefs.getBoolean("haptics", true));
        pad.setStickClickEnabled(prefs.getBoolean("stick_click", false));
        pad.setRelativeStickCenter(prefs.getBoolean("stick_relative", true));
        pad.setExtrasVisible(prefs.getBoolean("show_extras", false));
        pad.setL3R3Visible(prefs.getBoolean("show_l3r3", true));
        pad.setVisibility(prefs.getBoolean("show_pad", true) ? View.VISIBLE : View.INVISIBLE);
        String savedLayout = prefs.getString("layout_v4", null);
        if (savedLayout != null) {
            pad.setLayoutFromString(savedLayout);
        }
        pad.setEditorListener(new GamepadView.EditorListener() {
            @Override
            public void onSelectionChanged(String key) {
            }

            @Override
            public void onLayoutEdited() {
            }

            @Override
            public void onScaleRequested(String key) {
                openScaleCard();
            }
        });

        root = new GestureGuardLayout(this);
        root.setEdgeGuardEnabled(edgeGuard);
        root.setBackgroundColor(0xFF05070A);
        root.addView(pad, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        statusBar = buildStatusBar();
        root.addView(statusBar, statusParams());

        finishChip = buildFinishChip();
        root.addView(finishChip, centerParams());
        editorHint = buildEditorHint();
        root.addView(editorHint, editorHintParams());

        scaleOverlay = buildScaleOverlay();
        root.addView(scaleOverlay, matchParams());

        settingsOverlay = buildSettingsOverlay();
        root.addView(settingsOverlay, matchParams());

        setContentView(root);

        prefs.edit().putString("mode", "standard").apply();

        hid = new HidController(this, this, new HidController.PadProvider() {
            @Override
            public PadSnapshot snapshot() {
                PadSnapshot snapshot = pad.snapshot();
                if (swapFaceButtons) snapshot = snapshot.withFaceSwap();
                if (MOTION_DISABLED || !motionEnabled || motion == null) return snapshot;
                return snapshot.withMotion(
                        motion.gyroPitch(), motion.gyroYaw(), motion.gyroRoll(),
                        motion.accelX(), motion.accelY(), motion.accelZ());
            }
        }, HidController.Mode.STANDARD, prefs.getString("last_mac", ""));

        refreshPhoneName();

        ensureNotificationPermission();
        KeepAliveService.start(this);
        keepAliveStarted = true;
    }

    private void updateMotionRotation() {
        if (motion == null) return;
        try {
            motion.setDisplayRotation(getWindowManager().getDefaultDisplay().getRotation());
        } catch (Throwable ignored) {
        }
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
        }
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    private FrameLayout.LayoutParams matchParams() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private FrameLayout.LayoutParams centerParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(190), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        return lp;
    }

    private FrameLayout.LayoutParams editorHintParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(190), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(14);
        return lp;
    }

    private FrameLayout.LayoutParams statusParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(190), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Math.round(getResources().getDisplayMetrics().heightPixels * 0.195f);
        return lp;
    }

    // ------------------------------------------------------------ status bar

    private View buildStatusBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(9), dp(4), dp(7), dp(5));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2131821);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), 0x2EFFFFFF);
        bar.setBackground(bg);
        bar.setElevation(dp(6));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        statusDot = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(COLOR_MUTED);
        statusDot.setBackground(dot);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dotLp.rightMargin = dp(6);
        topRow.addView(statusDot, dotLp);

        statusText = new TextView(this);
        statusText.setText("正在启动 Wi-Fi…");
        statusText.setTextColor(COLOR_TEXT);
        statusText.setTextSize(11.5f);
        statusText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusText.setMaxLines(1);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        topRow.addView(statusText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View divider = new View(this);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(1), dp(14));
        divLp.leftMargin = dp(5);
        divLp.rightMargin = dp(2);
        topRow.addView(divider, divLp);

        connectAction = new TextView(this);
        connectAction.setText("搜索");
        connectAction.setTextColor(COLOR_CYAN);
        connectAction.setTextSize(11f);
        connectAction.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        connectAction.setGravity(Gravity.CENTER);
        connectAction.setPadding(0, 0, 0, 0);
        connectAction.setOnClickListener(v -> {
            if (lastState.connected && hid != null) {
                hid.disconnect();
                Toast.makeText(this, "已断开电脑；再次点“搜索电脑”可重新连接",
                        Toast.LENGTH_SHORT).show();
            } else if (hid != null) {
                hid.reconnect();
                Toast.makeText(this, "正在同一 Wi-Fi 下搜索电脑…", Toast.LENGTH_SHORT).show();
            }
        });
        topRow.addView(connectAction, new LinearLayout.LayoutParams(
                dp(40), dp(26)));

        TextView settings = new TextView(this);
        settings.setText("设置");
        settings.setTextColor(COLOR_CYAN);
        settings.setTextSize(11f);
        settings.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        settings.setGravity(Gravity.CENTER);
        settings.setPadding(0, 0, 0, 0);
        settings.setOnClickListener(v -> showSettings());
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(
                dp(40), dp(26));
        settingsLp.leftMargin = dp(2);
        topRow.addView(settings, settingsLp);
        bar.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View rowLine = new View(this);
        rowLine.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lineLp.topMargin = dp(3);
        lineLp.bottomMargin = dp(3);
        bar.addView(rowLine, lineLp);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView nameLabel = new TextView(this);
        nameLabel.setText("名称");
        nameLabel.setTextColor(COLOR_MUTED);
        nameLabel.setTextSize(10f);
        nameLabel.setPadding(0, 0, dp(5), 0);
        nameRow.addView(nameLabel);

        padNameText = new TextView(this);
        padNameText.setText("—");
        padNameText.setTextColor(0xFFE7EDF5);
        padNameText.setTextSize(12.5f);
        padNameText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        padNameText.setPadding(0, 0, dp(5), 0);
        nameRow.addView(padNameText);

        View nameSpacer = new View(this);
        nameRow.addView(nameSpacer, new LinearLayout.LayoutParams(0, dp(1), 1f));

        TextView rename = new TextView(this);
        rename.setText("修改");
        rename.setTextColor(COLOR_CYAN);
        rename.setTextSize(11f);
        rename.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        rename.setGravity(Gravity.CENTER);
        rename.setPadding(0, 0, 0, 0);
        rename.setOnClickListener(v -> showPhoneNameDialog());
        nameRow.addView(rename, new LinearLayout.LayoutParams(
                dp(40), dp(26)));
        bar.addView(nameRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return bar;
    }

    private TextView buildFinishChip() {
        TextView chip = new TextView(this);
        chip.setText("完成");
        chip.setTextColor(COLOR_PINK);
        chip.setTextSize(16f);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(24), dp(11), dp(24), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6110D14);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(1), 0x33FF2D78);
        chip.setBackground(bg);
        chip.setElevation(dp(8));
        chip.setVisibility(View.GONE);
        chip.setOnClickListener(v -> finishEditMode());
        return chip;
    }

    private TextView buildEditorHint() {
        TextView hint = new TextView(this);
        hint.setText("拖动移动 · 轻点按键缩放");
        hint.setTextColor(0x66FFFFFF);
        hint.setTextSize(12f);
        hint.setVisibility(View.GONE);
        return hint;
    }

    // ------------------------------------------------------------ scale card

    private FrameLayout buildScaleOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x33000000);
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        overlay.setElevation(dp(30));
        overlay.setOnClickListener(v -> cancelScaleCard());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF211131A);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x66FFFFFF);
        card.setBackground(bg);
        card.setElevation(dp(16));
        card.setClickable(true);

        scaleTitle = new TextView(this);
        scaleTitle.setText("1.00倍");
        scaleTitle.setTextColor(COLOR_TEXT);
        scaleTitle.setTextSize(21f);
        scaleTitle.setGravity(Gravity.CENTER);
        scaleTitle.setPadding(0, 0, 0, dp(8));
        card.addView(scaleTitle);

        scaleSlider = new ScaleSlider(this);
        scaleSlider.setListener(scale -> {
            if (pad.getSelectedKey() == null) return;
            pad.setSelectedScale(scale);
            scaleTitle.setText(String.format(Locale.US, "%.2f倍", scale));
        });
        card.addView(scaleSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(10), 0, 0);

        TextView reset = cardAction("重置", COLOR_PINK, v -> {
            scaleSlider.setScale(1f);
            if (pad.getSelectedKey() != null) {
                pad.setSelectedScale(1f);
                scaleTitle.setText("1.00倍");
            }
        });
        TextView cancel = cardAction("取消", COLOR_PINK, v -> cancelScaleCard());
        TextView confirm = cardAction("确认", COLOR_CYAN, v -> hideScaleCard());

        actions.addView(reset, weighted());
        actions.addView(cancel, weighted());
        actions.addView(confirm, weighted());
        card.addView(actions);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                Math.min(dp(440), getResources().getDisplayMetrics().widthPixels - dp(40)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        overlay.addView(card, cardLp);
        return overlay;
    }

    private LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private TextView cardAction(String label, int color, View.OnClickListener click) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(15f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(12), dp(6), dp(12));
        tv.setOnClickListener(click);
        return tv;
    }

    private void openScaleCard() {
        if (pad.getSelectedKey() == null) return;
        scaleOriginal = pad.getLayout().get(pad.getSelectedKey()).scale;
        scaleSlider.setScale(scaleOriginal);
        scaleTitle.setText(String.format(Locale.US, "%.2f倍", scaleOriginal));
        scaleOverlay.setVisibility(View.VISIBLE);
        scaleOverlay.bringToFront();
    }

    private void cancelScaleCard() {
        if (pad.getSelectedKey() != null) {
            pad.setSelectedScale(scaleOriginal);
        }
        hideScaleCard();
    }

    private void hideScaleCard() {
        scaleOverlay.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------ settings

    private FrameLayout buildSettingsOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xFF07080B);
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        overlay.setElevation(dp(40));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(22), dp(14), dp(22), dp(10));

        TextView back = new TextView(this);
        back.setText("←");
        back.setTextColor(COLOR_TEXT);
        back.setTextSize(28f);
        back.setPadding(dp(4), 0, dp(18), 0);
        back.setOnClickListener(v -> hideSettings());
        header.addView(back);

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(23f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        header.addView(title);
        page.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(26), dp(8), dp(58), dp(40));
        scroll.addView(content);

        addSection(content, "手柄模式");
        modeValueText = new TextView(this);
        modeValueText.setTextColor(COLOR_TEXT);
        modeValueText.setTextSize(19f);
        modeValueText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        modeValueText.setPadding(0, dp(4), 0, 0);
        modeValueText.setText(isXboxMode() ? "Xbox 模式" : "Pro 模式");
        LinearLayout modeRow = textRow("手柄模式",
                "Pro：A 右/B 下；Xbox：A 下/B 右；只改屏幕排列，Eden 和 PC 自动适配",
                modeValueText);
        modeRow.setOnClickListener(v -> showModePicker());
        content.addView(modeRow);

        addSection(content, "显示");
        padVisibleSwitch = pinkSwitch(prefs.getBoolean("show_pad", true));
        content.addView(switchRow("显示虚拟按键", "在控制器界面显示屏幕按键", padVisibleSwitch));
        padVisibleSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean("show_pad", checked).apply();
            pad.setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
        });

        extrasSwitch = pinkSwitch(prefs.getBoolean("show_extras", false));
        content.addView(switchRow("显示 Home / 截图 键",
                "默认关闭；开启后多出 Home 和截图两个按键", extrasSwitch));
        extrasSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean("show_extras", checked).apply();
            pad.setExtrasVisible(checked);
        });

        l3r3Switch = pinkSwitch(prefs.getBoolean("show_l3r3", true));
        content.addView(switchRow("显示独立 L3 / R3 键",
                "L3/R3 = 把左/右摇杆按下去；关掉后仍可轻点摇杆中心触发", l3r3Switch));
        l3r3Switch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean("show_l3r3", checked).apply();
            pad.setL3R3Visible(checked);
        });

        addSection(content, "按键布局");
        snapSwitch = pinkSwitch(gridSnap);
        content.addView(switchRow("网格对齐", "编辑时将按键吸附到网格", snapSwitch));
        snapSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            gridSnap = checked;
            prefs.edit().putBoolean("grid_snap", checked).apply();
            pad.setGrid(gridPx, gridSnap);
        });

        gridValueText = new TextView(this);
        gridValueText.setTextColor(COLOR_TEXT);
        gridValueText.setTextSize(19f);
        gridValueText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        gridValueText.setPadding(0, dp(4), 0, 0);
        gridValueText.setText(gridPx + "px");

        LinearLayout gridRow = textRow("网格大小", "点击用滑杆调整（4–200 px）", gridValueText);
        gridRow.setOnClickListener(v -> showGridSizeDialog());
        content.addView(gridRow);

        LinearLayout editRow = arrowRow("编辑按键布局", "调整按键位置和缩放比例");
        editRow.setOnClickListener(v -> {
            hideSettings();
            root.postDelayed(this::enterEditMode, 120);
        });
        content.addView(editRow);

        LinearLayout resetRow = arrowRow("恢复默认布局", "所有按键回到默认位置和大小");
        resetRow.setOnClickListener(v -> confirmResetLayout());
        content.addView(resetRow);

        addSection(content, "行为");

        hapticsSwitch = pinkSwitch(prefs.getBoolean("haptics", true));
        content.addView(switchRow("按键震动", "按下屏幕按键时震动反馈", hapticsSwitch));
        hapticsSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean("haptics", checked).apply();
            pad.setHapticsEnabled(checked);
        });

        edgeGuardSwitch = pinkSwitch(edgeGuard);
        content.addView(switchRow("防误触边缘手势",
                "左右侧滑不返回；返回键连按两次退出；底部上滑由系统控制",
                edgeGuardSwitch));
        edgeGuardSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            edgeGuard = checked;
            prefs.edit().putBoolean("edge_guard", checked).apply();
            root.setEdgeGuardEnabled(checked);
        });

        faceSwapSwitch = pinkSwitch(swapFaceButtons);
        content.addView(switchRow("Eden 按键适配",
                "A/B、X/Y 自动换位，Eden 里按键字母与屏幕一致；PC 游戏可关闭",
                faceSwapSwitch));
        faceSwapSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            swapFaceButtons = checked;
            prefs.edit().putBoolean("eden_face_swap", checked).apply();
        });

        stickClickSwitch = pinkSwitch(prefs.getBoolean("stick_click", false));
        content.addView(switchRow("摇杆中心轻点 = L3 / R3",
                "轻点摇杆中心也可以按下 L3 / R3", stickClickSwitch));
        stickClickSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean("stick_click", checked).apply();
            pad.setStickClickEnabled(checked);
        });

        relativeSwitch = pinkSwitch(prefs.getBoolean("stick_relative", true));
        content.addView(switchRow("摇杆相对中心",
                "按下时以触点为圆心，避免摇杆跳、更好微调", relativeSwitch));
        relativeSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean("stick_relative", checked).apply();
            pad.setRelativeStickCenter(checked);
        });

        addSection(content, "连接");

        deviceNameValue = new TextView(this);
        deviceNameValue.setTextColor(COLOR_TEXT);
        deviceNameValue.setTextSize(19f);
        deviceNameValue.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        deviceNameValue.setPadding(0, dp(4), 0, 0);
        String savedName = prefs.getString("phone_name", "");
        deviceNameValue.setText(savedName == null || savedName.trim().isEmpty()
                ? "默认名称" : savedName);
        LinearLayout nameRow = textRow("手机名称",
                "显示在接收器表格里；默认是三位编号，可改成 001、002 等自己的名字", deviceNameValue);
        nameRow.setOnClickListener(v -> showPhoneNameDialog());
        content.addView(nameRow);

        LinearLayout btRow = arrowRow("Wi-Fi 连接", "手机和电脑需在同一路由器/局域网");
        btRow.setOnClickListener(v -> showDeviceDialog());
        content.addView(btRow);

        addSection(content, "说明");

        TextView guide = new TextView(this);
        guide.setTextSize(13f);
        guide.setTextColor(COLOR_MUTED);
        guide.setLineSpacing(dp(4), 1f);
        guide.setText("1. 手机和电脑连接同一个 Wi-Fi/路由器。2. 电脑打开「手机手柄接收器」，APP 会自动搜索并连接。3. Eden 里输入设备选 Xbox 360 Controller，控制器类型选 Pro Controller。");
        content.addView(guide);

        settingsError = new TextView(this);
        settingsError.setTextColor(COLOR_WARN);
        settingsError.setTextSize(12f);
        settingsError.setPadding(0, dp(14), 0, 0);
        settingsError.setVisibility(View.GONE);
        content.addView(settingsError);

        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        overlay.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return overlay;
    }

    private void addSection(LinearLayout parent, String title) {
        TextView header = new TextView(this);
        header.setText(title);
        header.setTextColor(COLOR_PINK);
        header.setTextSize(14f);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        header.setPadding(0, dp(26), 0, dp(2));
        parent.addView(header);
    }

    private LinearLayout switchRow(String title, String desc, Switch toggle) {
        LinearLayout row = settingsRow();
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        block.addView(settingsTitle(title));
        block.addView(settingsDesc(desc));
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        return row;
    }

    private LinearLayout textRow(String title, String desc, TextView value) {
        LinearLayout row = settingsRow();
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(settingsTitle(title));
        block.addView(settingsDesc(desc));
        block.addView(value);
        row.addView(block);
        return row;
    }

    private LinearLayout arrowRow(String title, String desc) {
        LinearLayout row = settingsRow();
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        block.addView(settingsTitle(title));
        block.addView(settingsDesc(desc));

        TextView arrow = new TextView(this);
        arrow.setText("→");
        arrow.setTextColor(0xFF6D7686);
        arrow.setTextSize(22f);
        arrow.setPadding(dp(10), 0, dp(2), 0);
        row.addView(arrow);
        return row;
    }

    private LinearLayout settingsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(17), 0, dp(17));
        row.setClickable(true);
        return row;
    }

    private TextView settingsTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_TEXT);
        tv.setTextSize(16.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return tv;
    }

    private TextView settingsDesc(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_MUTED);
        tv.setTextSize(12.5f);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(0, dp(3), 0, 0);
        return tv;
    }

    private Switch pinkSwitch(boolean checked) {
        Switch toggle = new Switch(this);
        toggle.setChecked(checked);
        toggle.setShowText(false);
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        toggle.setThumbTintList(new ColorStateList(states,
                new int[]{Color.WHITE, 0xFFB9BDC7}));
        toggle.setTrackTintList(new ColorStateList(states,
                new int[]{COLOR_PINK, 0xFF34343B}));
        toggle.setThumbTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
        toggle.setTrackTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
        return toggle;
    }

    private void refreshPhoneName() {
        if (hid == null) return;
        String name = hid.getDeviceName();
        if (padNameText != null) padNameText.setText(name);
        if (deviceNameValue != null) deviceNameValue.setText(name);
    }

    private void showPhoneNameDialog() {
        if (hid == null) return;
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(hid.getDeviceName());
        input.setSelection(input.getText().length());
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        input.setHint("例如：客厅手机、我的手机");

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("手机名称")
                .setMessage("接收器上会用这个名字区分手机；留空恢复默认名称。")
                .setView(box)
                .setPositiveButton("保存", (dialog, which) -> {
                    hid.setDeviceName(input.getText().toString());
                    refreshPhoneName();
                    Toast.makeText(this, "手机名称已改为：" + hid.getDeviceName(),
                            Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("恢复默认", (dialog, which) -> {
                    hid.setDeviceName("");
                    refreshPhoneName();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showGridSizeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);

        final int[] selected = {gridPx};

        TextView value = new TextView(this);
        value.setText(gridPx + " px");
        value.setTextColor(COLOR_TEXT);
        value.setTextSize(26f);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        value.setGravity(Gravity.CENTER);
        box.addView(value);

        SeekBar seek = new SeekBar(this);
        seek.setMax(196);
        seek.setProgress(Math.max(0, Math.min(196, gridPx - 4)));
        seek.setPadding(dp(4), dp(20), dp(4), dp(4));
        seek.setProgressTintList(ColorStateList.valueOf(COLOR_PINK));
        seek.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        box.addView(seek);

        TextView range = new TextView(this);
        range.setText("4 px  —  200 px");
        range.setTextColor(COLOR_MUTED);
        range.setTextSize(12f);
        range.setGravity(Gravity.CENTER);
        box.addView(range);

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                selected[0] = progress + 4;
                value.setText(selected[0] + " px");
            }

            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        new AlertDialog.Builder(this)
                .setTitle("网格大小")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> applyGridSize(selected[0]))
                .show();
    }

    private void applyGridSize(int value) {
        gridPx = Math.max(4, Math.min(200, value));
        prefs.edit().putInt("grid_px", gridPx).apply();
        gridValueText.setText(gridPx + "px");
        pad.setGrid(gridPx, gridSnap);
    }



    private void showSettings() {
        if (editing) finishEditMode();
        padVisibleSwitch.setChecked(prefs.getBoolean("show_pad", true));
        extrasSwitch.setChecked(prefs.getBoolean("show_extras", false));
        l3r3Switch.setChecked(prefs.getBoolean("show_l3r3", true));
        snapSwitch.setChecked(gridSnap);
        hapticsSwitch.setChecked(prefs.getBoolean("haptics", true));
        stickClickSwitch.setChecked(prefs.getBoolean("stick_click", false));
        relativeSwitch.setChecked(prefs.getBoolean("stick_relative", true));
        gridValueText.setText(gridPx + "px");
        if (lastState.lastError != null && !lastState.lastError.trim().isEmpty()) {
            settingsError.setText("最近一次错误：" + lastState.lastError);
            settingsError.setVisibility(View.VISIBLE);
        } else {
            settingsError.setVisibility(View.GONE);
        }
        settingsOverlay.setVisibility(View.VISIBLE);
        statusBar.setVisibility(View.GONE);
    }

    private void hideSettings() {
        settingsOverlay.setVisibility(View.GONE);
        if (!editing) statusBar.setVisibility(View.VISIBLE);
    }

    private boolean isXboxMode() {
        return "xbox".equals(prefs.getString("face_layout", "switch"));
    }

    private void showModePicker() {
        final String[] items = {
                "Pro 模式（Switch 布局：A 右、B 下）",
                "Xbox 模式（A 下、B 右）"
        };
        int current = isXboxMode() ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("选择手柄模式")
                .setSingleChoiceItems(items, current, (dialog, which) -> {
                    dialog.dismiss();
                    String mode = which == 1 ? "xbox" : "switch";
                    if (mode.equals(prefs.getString("face_layout", "switch"))) {
                        Toast.makeText(this,
                                "当前已经是" + (which == 1 ? " Xbox " : " Pro ") + "模式",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        confirmFaceMode(mode);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmFaceMode(String mode) {
        boolean xbox = "xbox".equals(mode);
        String title = xbox ? "切换为 Xbox 模式？" : "切换为 Pro 模式？";
        String message = xbox
                ? "屏幕上的 ABXY 会变成 Xbox 排列：A 在下、B 在右、X 在左、Y 在上。\n\n"
                + "接收器会自动适配：PC 游戏里 A 就是 A；Eden/Ryujinx 里按 A 也会显示 A。"
                : "屏幕上的 ABXY 会变成 Pro / Switch 排列：A 在右、B 在下、X 在上、Y 在左。\n\n"
                + "接收器会自动适配：PC 游戏里 A 就是 A；Eden/Ryujinx 里按 A 也会显示 A。";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("切换", (dialog, which) -> applyFaceMode(mode))
                .setNegativeButton("取消", null)
                .show();
    }

    private void applyFaceMode(String mode) {
        if (mode.equals(prefs.getString("face_layout", "switch"))) return;
        PadLayout layout = pad.getLayout();
        layout.swapFacePositions();
        prefs.edit()
                .putString("face_layout", mode)
                .putString("layout_v4", layout.serialize())
                .apply();
        pad.setLayout(layout);
        updateModeRow();
        Toast.makeText(this,
                "已切换为" + ("xbox".equals(mode) ? " Xbox " : " Pro ") + "模式，屏幕排列已更新",
                Toast.LENGTH_SHORT).show();
    }

    private void updateModeRow() {
        if (modeValueText != null) {
            modeValueText.setText(isXboxMode() ? "Xbox 模式" : "Pro 模式");
        }
    }

    private void confirmResetLayout() {
        new AlertDialog.Builder(this)
                .setTitle("恢复默认布局？")
                .setMessage("所有按键会回到默认位置和大小。")
                .setPositiveButton("恢复默认", (d, w) -> {
                    pad.resetLayout();
                    prefs.edit()
                            .putString("layout_v4", pad.getLayoutString())
                            .putString("face_layout", "switch")
                            .apply();
                    updateModeRow();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ------------------------------------------------------------ editing

    private void enterEditMode() {
        editing = true;
        settingsOverlay.setVisibility(View.GONE);
        statusBar.setVisibility(View.GONE);
        pad.setVisibility(View.VISIBLE);
        finishChip.setVisibility(View.VISIBLE);
        editorHint.setVisibility(View.GONE);
        scaleOverlay.setVisibility(View.GONE);
        pad.setGrid(gridPx, gridSnap);
        pad.setEditMode(true);
    }

    private void finishEditMode() {
        if (!editing) return;
        editing = false;
        prefs.edit().putString("layout_v4", pad.getLayoutString()).apply();
        pad.setEditMode(false);
        finishChip.setVisibility(View.GONE);
        editorHint.setVisibility(View.GONE);
        scaleOverlay.setVisibility(View.GONE);
        pad.setVisibility(prefs.getBoolean("show_pad", true)
                ? View.VISIBLE : View.INVISIBLE);
        statusBar.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------ lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        if (hid != null) {
            hid.setForeground(true);
            hid.onForegroundResumed();
        }
        if (motion != null) updateMotionRotation();
        if (!MOTION_DISABLED && motionEnabled && motion != null) motion.start();
        if (!firstRunScheduled && !prefs.getBoolean("intro_seen", false)) {
            firstRunScheduled = true;
            new Handler(Looper.getMainLooper()).postDelayed(this::showIntro, 700);
        }
    }

    @Override
    protected void onPause() {
        if (hid != null) hid.setForeground(false);
        if (motion != null) motion.stop();
        super.onPause();
    }

    private void registerBtStateReceiver() {
        if (btStateReceiver != null) return;
        btStateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                    return;
                }
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (hid != null) hid.onBluetoothStateChanged(state);
            }
        };
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(btStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(btStateReceiver, filter);
            }
        } catch (Throwable t) {
            btStateReceiver = null;
        }
    }

    private void unregisterBtStateReceiver() {
        if (btStateReceiver == null) return;
        try {
            unregisterReceiver(btStateReceiver);
        } catch (Throwable ignored) {
        }
        btStateReceiver = null;
    }

    @Override
    public void onBackPressed() {
        if (scaleOverlay.getVisibility() == View.VISIBLE) {
            cancelScaleCard();
        } else if (settingsOverlay.getVisibility() == View.VISIBLE) {
            hideSettings();
        } else if (editing) {
            finishEditMode();
        } else if (edgeGuard) {
            long now = System.currentTimeMillis();
            if (now - lastBackAt > BACK_EXIT_MS) {
                lastBackAt = now;
                Toast.makeText(this, "再按一次返回键退出", Toast.LENGTH_SHORT).show();
            } else {
                super.onBackPressed();
            }
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        unregisterBtStateReceiver();
        stopScan();
        if (isFinishing()) KeepAliveService.stop(this);
        if (editing && pad != null && prefs != null) {
            prefs.edit().putString("layout_v4", pad.getLayoutString()).apply();
        }
        if (hid != null) hid.destroy();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BT_CONNECT) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (hid != null) hid.start();
                if (pendingPairScan) {
                    pendingPairScan = false;
                    startPairScan();
                }
            } else {
                pendingPairScan = false;
                if (hid != null) hid.permissionDenied();
                Toast.makeText(this, "没有蓝牙权限，无法把手柄接到电脑", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_BT_SCAN) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (pendingPairScan) {
                    pendingPairScan = false;
                    startPairScan();
                }
            } else {
                pendingPairScan = false;
                Toast.makeText(this, "没有“附近的设备”权限，无法搜索电脑", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ENABLE_BT) {
            if (hid != null) {
                new Handler(Looper.getMainLooper()).postDelayed(hid::start, 400);
            }
        }
    }

    // ------------------------------------------------------------ permission

    private boolean hasBluetoothPermission() {
        return true;
    }

    private void ensureBluetoothPermission() {
        if (hid != null) hid.start();
    }

    // ------------------------------------------------------------ UI state

    @Override
    public void onStateChanged(HidController.State state) {
        lastState = state;
        if (state.registered && state.deviceName != null) {
            String mac = hid.getSavedMac();
            if (mac != null) {
                prefs.edit().putString("last_mac", mac).apply();
            }
        }
        if (state.connected && !keepAliveStarted) {
            keepAliveStarted = true;
            KeepAliveService.start(this);
        }
        updateStatusUi(state);
    }

    @Override
    public void onMessage(String message) {
        if (message != null) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }
    }

    private void updateStatusUi(HidController.State s) {
        int dotColor;
        String text;
        if (!s.bluetoothOn) {
            dotColor = COLOR_BAD;
            text = "未连接";
        } else if (s.connected) {
            dotColor = COLOR_CYAN;
            text = "已连接";
        } else if (s.connecting) {
            dotColor = COLOR_WARN;
            text = "搜索中…";
        } else if (!s.profileReady) {
            dotColor = COLOR_WARN;
            text = "启动中…";
        } else if (!s.registered) {
            dotColor = COLOR_BAD;
            text = "未就绪";
        } else {
            dotColor = COLOR_WARN;
            text = "未连接";
        }
        statusText.setText(text);
        connectAction.setText(s.connected ? "断开" : "搜索");
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(dotColor);
        statusDot.setBackground(dot);
        statusDot.setScaleX(s.connected ? 1.25f : 1f);
        statusDot.setScaleY(s.connected ? 1.25f : 1f);
    }

    // ------------------------------------------------------------ dialogs

    private void showIntro() {
        if (isFinishing()) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("把手机变成 Switch 手柄")
                .setMessage("使用前：1）手机和电脑连接同一个 Wi-Fi/路由器；2）电脑打开「手机手柄接收器」，APP 会自动搜索并连接，不需要蓝牙配对。然后在 Eden 里把玩家 1 设为 Pro Controller，输入设备选择 Xbox 360 Controller，再按屏幕按键逐项映射。布局不顺手可以在「设置 → 编辑按键布局」里拖动和缩放。")
                .setPositiveButton("知道了", null)
                .create();
        dialog.setOnDismissListener(d -> prefs.edit().putBoolean("intro_seen", true).apply());
        dialog.show();
    }

    private void showEnableBluetoothDialog() {
        new AlertDialog.Builder(this)
                .setTitle("蓝牙未开启")
                .setMessage("需要打开蓝牙才能连接电脑。")
                .setPositiveButton("去打开", (d, w) -> {
                    try {
                        startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
                    } catch (Throwable t) {
                        openBluetoothSettings();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showPanel(Dialog dialog, LinearLayout content) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A1D24);
        bg.setCornerRadius(dp(20));
        content.setBackground(bg);
        dialog.setContentView(content);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        int width = Math.min((int) (getResources().getDisplayMetrics().widthPixels * 0.78f), dp(820));
        int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.86f);
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.width = width;
        lp.height = height;
        lp.gravity = Gravity.CENTER;
        lp.dimAmount = 0.65f;
        window.setAttributes(lp);
        window.setLayout(width, height);
    }

    private void showDeviceDialog() {
        String detail = lastState.connected
                ? "已连接：" + (lastState.deviceName == null ? "电脑" : lastState.deviceName)
                : "正在同一 Wi-Fi 搜索接收器…";
        new AlertDialog.Builder(this)
                .setTitle("Wi-Fi 连接")
                .setMessage(detail + "。手机和电脑必须连接同一个路由器/局域网。不需要蓝牙配对；接收器会自动发现手机。如果搜不到，请确认路由器没有开启 AP 隔离。")
                .setPositiveButton("重新搜索", (d, w) -> {
                    if (hid != null) hid.connect(null);
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void startPairScan() {
        if (!hasBluetoothPermission()) {
            pendingPairScan = true;
            ensureBluetoothPermission();
            return;
        }
        if (hid != null && !hid.isBluetoothEnabled()) {
            showEnableBluetoothDialog();
            return;
        }
        if (!hasScanPermission()) {
            pendingPairScan = true;
            String permission = Build.VERSION.SDK_INT >= 31
                    ? Manifest.permission.BLUETOOTH_SCAN
                    : Manifest.permission.ACCESS_FINE_LOCATION;
            requestPermissions(new String[]{permission}, REQ_BT_SCAN);
            return;
        }
        if (hid != null) hid.start();
        showScanDialog();
    }

    private boolean hasScanPermission() {
        String permission = Build.VERSION.SDK_INT >= 31
                ? Manifest.permission.BLUETOOTH_SCAN
                : Manifest.permission.ACCESS_FINE_LOCATION;
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private BluetoothAdapter btAdapter() {
        BluetoothManager manager =
                (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    private void showScanDialog() {
        if (scanDialog != null && scanDialog.isShowing()) return;
        pendingPairScan = false;
        pairingAddress = null;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(8));

        TextView title = new TextView(this);
        title.setText("搜索附近的电脑");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(19f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        box.addView(title);

        scanStatus = new TextView(this);
        scanStatus.setTextColor(COLOR_MUTED);
        scanStatus.setTextSize(12f);
        scanStatus.setLineSpacing(dp(2), 1f);
        scanStatus.setText("正在准备搜索…");
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(3);
        box.addView(scanStatus, statusLp);

        scanDevices.clear();
        scanAdapter = new DeviceAdapter(scanDevices, false, null);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setPadding(0, dp(2), 0, 0);
        list.setAdapter(scanAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < scanDevices.size()) {
                chooseScanDevice(scanDevices.get(position));
            }
        });
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        listLp.topMargin = dp(2);
        box.addView(list, listLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        TextView rescan = new TextView(this);
        rescan.setText("重新扫描");
        rescan.setTextColor(COLOR_CYAN);
        rescan.setTextSize(14f);
        rescan.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        rescan.setGravity(Gravity.CENTER);
        rescan.setPadding(0, dp(7), 0, dp(4));
        actions.addView(rescan, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(this);
        close.setText("关闭");
        close.setTextColor(COLOR_MUTED);
        close.setTextSize(14f);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(7), 0, dp(4));
        actions.addView(close, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(actions);

        scanDialog = new Dialog(this);
        rescan.setOnClickListener(v -> startDiscovery());
        close.setOnClickListener(v -> scanDialog.dismiss());
        scanDialog.setOnDismissListener(d -> {
            stopScan();
            scanDialog = null;
            scanAdapter = null;
            scanStatus = null;
        });
        showPanel(scanDialog, box);
        startDiscovery();
    }

    private void startDiscovery() {
        BluetoothAdapter adapter = btAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            if (scanStatus != null) scanStatus.setText("蓝牙未开启，无法搜索。");
            return;
        }
        registerScanReceiver();
        try {
            adapter.cancelDiscovery();
        } catch (Throwable ignored) {
        }
        scanDevices.clear();
        if (scanAdapter != null) scanAdapter.notifyDataSetChanged();
        if (scanStatus != null) {
            scanStatus.setText("正在搜索…\n先在 Windows 打开：设置 → 蓝牙和其他设备 → 添加设备 → 蓝牙，"
                    + "并保持这个页面，让电脑可被发现。");
        }
        boolean started;
        try {
            started = adapter.startDiscovery();
        } catch (Throwable t) {
            started = false;
        }
        if (!started && scanStatus != null) {
            scanStatus.setText("无法开始搜索。请确认蓝牙已开启，并在系统设置里允许“附近的设备”权限。");
        }
    }

    private void chooseScanDevice(BluetoothDevice device) {
        if (device == null) return;
        if (device.getBondState() == BluetoothDevice.BOND_BONDED) {
            if (scanDialog != null) scanDialog.dismiss();
            if (hid != null) hid.connect(device);
            return;
        }
        pairingAddress = device.getAddress();
        BluetoothAdapter adapter = btAdapter();
        if (adapter != null) {
            try {
                adapter.cancelDiscovery();
            } catch (Throwable ignored) {
            }
        }
        boolean started;
        try {
            started = device.createBond();
        } catch (Throwable t) {
            started = false;
        }
        if (scanStatus != null) {
            scanStatus.setText(started
                    ? "正在配对… 请在手机和电脑上点“配对/允许”。"
                    : "无法发起配对。请先在 Windows 和手机两边删除旧配对，再重新搜索。");
        }
        if (!started) pairingAddress = null;
    }

    private void registerScanReceiver() {
        if (scanReceiver != null) return;
        scanReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                    if (device == null || device.getBondState() == BluetoothDevice.BOND_BONDED) return;
                    String address = safeAddress(device);
                    for (BluetoothDevice existing : scanDevices) {
                        if (safeAddress(existing).equals(address)) return;
                    }
                    scanDevices.add(device);
                    if (scanAdapter != null) scanAdapter.notifyDataSetChanged();
                    if (scanStatus != null) {
                        scanStatus.setText("已找到 " + scanDevices.size() + " 台设备，点选你的电脑。");
                    }
                } else if (BluetoothDevice.ACTION_NAME_CHANGED.equals(action)) {
                    if (scanAdapter != null) scanAdapter.notifyDataSetChanged();
                } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                    if (scanStatus != null) {
                        scanStatus.setText(scanDevices.isEmpty()
                                ? "搜索完成，没有找到电脑。\n请确认 Windows 已打开“添加设备”页面，再点“重新扫描”。"
                                : "搜索完成，点选你的电脑。");
                    }
                } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                    if (device == null) return;
                    int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,
                            BluetoothDevice.ERROR);
                    String address = safeAddress(device);
                    if (state == BluetoothDevice.BOND_BONDED
                            && address.equals(pairingAddress)) {
                        if (scanStatus != null) scanStatus.setText("配对成功，正在连接电脑…");
                        if (scanDialog != null) scanDialog.dismiss();
                        final BluetoothDevice paired = device;
                        new Handler(Looper.getMainLooper()).postDelayed(() -> {
                            if (hid != null) {
                                hid.start();
                                hid.connect(paired);
                            }
                        }, 900);
                        Toast.makeText(MainActivity.this, "配对成功，正在连接电脑",
                                Toast.LENGTH_SHORT).show();
                    } else if (state == BluetoothDevice.BOND_NONE
                            && address.equals(pairingAddress)) {
                        pairingAddress = null;
                        if (scanStatus != null) {
                            scanStatus.setText("配对没有完成。请删除两边旧配对，再点“重新扫描”。");
                        }
                    }
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(scanReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(scanReceiver, filter);
            }
        } catch (Throwable t) {
            scanReceiver = null;
        }
    }

    private void stopScan() {
        BluetoothAdapter adapter = btAdapter();
        if (adapter != null) {
            try {
                adapter.cancelDiscovery();
            } catch (Throwable ignored) {
            }
        }
        if (scanReceiver != null) {
            try {
                unregisterReceiver(scanReceiver);
            } catch (Throwable ignored) {
            }
            scanReceiver = null;
        }
        pairingAddress = null;
    }

    private static String safeAddress(BluetoothDevice device) {
        try {
            String address = device.getAddress();
            return address == null ? "" : address;
        } catch (Throwable t) {
            return "";
        }
    }

    private boolean isComputer(BluetoothDevice device) {
        try {
            BluetoothClass cls = device.getBluetoothClass();
            return cls != null
                    && cls.getMajorDeviceClass() == BluetoothClass.Device.Major.COMPUTER;
        } catch (Throwable t) {
            return false;
        }
    }

    private String deviceName(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name == null || name.trim().isEmpty() ? "未命名设备" : name;
        } catch (Throwable t) {
            return "未知设备";
        }
    }

    private String deviceType(BluetoothDevice device) {
        try {
            BluetoothClass cls = device.getBluetoothClass();
            if (cls == null) return "蓝牙设备";
            switch (cls.getMajorDeviceClass()) {
                case BluetoothClass.Device.Major.COMPUTER:
                    return "电脑";
                case BluetoothClass.Device.Major.AUDIO_VIDEO:
                    return "音频设备";
                case BluetoothClass.Device.Major.PHONE:
                    return "手机";
                case BluetoothClass.Device.Major.PERIPHERAL:
                    return "外设";
                default:
                    return "蓝牙设备";
            }
        } catch (Throwable t) {
            return "蓝牙设备";
        }
    }

    private String badgeLabel(BluetoothDevice device) {
        try {
            BluetoothClass cls = device.getBluetoothClass();
            if (cls == null) return "蓝牙";
            switch (cls.getMajorDeviceClass()) {
                case BluetoothClass.Device.Major.COMPUTER:
                    return "电脑";
                case BluetoothClass.Device.Major.AUDIO_VIDEO:
                    return "耳机";
                case BluetoothClass.Device.Major.PHONE:
                    return "手机";
                case BluetoothClass.Device.Major.PERIPHERAL:
                    return "外设";
                case BluetoothClass.Device.Major.WEARABLE:
                    return "穿戴";
                case BluetoothClass.Device.Major.IMAGING:
                    return "影像";
                case BluetoothClass.Device.Major.NETWORKING:
                    return "网络";
                default:
                    return "蓝牙";
            }
        } catch (Throwable t) {
            return "蓝牙";
        }
    }

    private final class DeviceAdapter extends BaseAdapter {
        private final List<BluetoothDevice> devices;
        private final boolean connected;
        private final String connectedName;

        DeviceAdapter(List<BluetoothDevice> devices, boolean connected, String connectedName) {
            this.devices = devices;
            this.connected = connected;
            this.connectedName = connectedName;
        }

        @Override
        public int getCount() {
            return devices.size() + (connected ? 1 : 0);
        }

        @Override
        public Object getItem(int position) {
            if (connected && position == 0) return null;
            return devices.get(position - (connected ? 1 : 0));
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            boolean disconnectRow = connected && position == 0;
            BluetoothDevice device = disconnectRow ? null : devices.get(position - (connected ? 1 : 0));
            boolean isConnected = connected && !disconnectRow
                    && connectedName != null && connectedName.equals(deviceName(device));

            LinearLayout outer = new LinearLayout(MainActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(0, dp(2), 0, dp(2));

            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(7), dp(10), dp(7));

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(13));
            bg.setColor(disconnectRow ? 0xF21E151B : (isConnected ? 0xF2142229 : 0xF21A1F28));
            bg.setStroke(dp(1), disconnectRow ? 0x66FF2D78
                    : (isConnected ? 0x9900E5C0 : 0x2EFFFFFF));
            card.setBackground(bg);

            TextView badge = new TextView(MainActivity.this);
            badge.setText(disconnectRow ? "断" : badgeLabel(device));
            badge.setTextSize(10.5f);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(disconnectRow ? 0xFFFF6B95
                    : (isConnected ? 0xFF0A0C10 : 0xFF5DE1FF));
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(disconnectRow ? 0x33FF2D78
                    : (isConnected ? 0xFF5DE1FF : 0xFF16222C));
            badge.setBackground(badgeBg);
            card.addView(badge, new LinearLayout.LayoutParams(dp(32), dp(32)));

            LinearLayout block = new LinearLayout(MainActivity.this);
            block.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams blockLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            blockLp.leftMargin = dp(10);
            card.addView(block, blockLp);

            TextView title = new TextView(MainActivity.this);
            title.setText(disconnectRow ? "断开当前连接" : deviceName(device));
            title.setTextColor(COLOR_TEXT);
            title.setTextSize(15f);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            block.addView(title);

            TextView sub = new TextView(MainActivity.this);
            if (disconnectRow) {
                sub.setText(connectedName == null ? "已连接" : "当前 · " + connectedName);
            } else {
                sub.setText(device.getAddress() + " · " + deviceType(device));
            }
            sub.setTextColor(COLOR_MUTED);
            sub.setTextSize(11f);
            sub.setPadding(0, dp(2), 0, 0);
            block.addView(sub);

            TextView state = new TextView(MainActivity.this);
            state.setText(disconnectRow ? "断开" : (isConnected ? "已连接" : "›"));
            state.setTextSize(isConnected ? 11f : 18f);
            state.setTextColor(disconnectRow ? COLOR_PINK
                    : (isConnected ? COLOR_CYAN : 0xFF6D7686));
            state.setPadding(dp(6), 0, dp(1), 0);
            card.addView(state);

            outer.addView(card, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return outer;
        }
    }

    private void openBluetoothSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
