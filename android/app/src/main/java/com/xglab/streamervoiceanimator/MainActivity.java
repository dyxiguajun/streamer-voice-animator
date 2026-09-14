package com.xglab.streamervoiceanimator;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;

import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int REQUEST_RUNTIME_PERMISSIONS = 100;
    private static final int REQUEST_BACKGROUND_IMAGE = 101;

    private AvatarView avatarView;
    private BubbleView bubbleView;
    private FrameLayout mainRoot;
    private TextView permissionHint;
    private Dialog settingsDialog;
    private Button settingsButton;
    private Button endPreviewButton;
    private boolean hasStartedOnce;
    private boolean overlayExplanationShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildMainScreen();
        enterImmersiveMode();
        startOverlayService();
        requestRuntimePermissionsIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterImmersiveMode();
        AvatarEngine.get().start(this);
        CaptionEngine.get().start(this);
        startOverlayService();
        OverlayService.send(this, OverlayService.ACTION_HIDE);
        refreshPermissionHint();
        if (hasStartedOnce && !Settings.canDrawOverlays(this)) {
            permissionHint.setVisibility(View.VISIBLE);
        }
        hasStartedOnce = true;
    }

    @Override
    protected void onPause() {
        if (!isChangingConfigurations()) {
            try {
                OverlayService.send(this, OverlayService.ACTION_SHOW);
            } catch (RuntimeException ignored) {
                // Some vendors temporarily reject service messages while their permission UI opens.
            }
        }
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersiveMode();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RUNTIME_PERMISSIONS) {
            AvatarEngine.get().startAudioIfPermitted();
            CaptionEngine.get().start(this);
            startOverlayService();
            refreshPermissionHint();
            explainOverlayPermissionIfNeeded();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_BACKGROUND_IMAGE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    getContentResolver().takePersistableUriPermission(uri, flags);
                } catch (SecurityException ignored) {
                    // Some gallery apps grant read access without supporting persistable URI permissions.
                }
                AppPreferences.get(this).edit()
                        .putString(AppPreferences.KEY_BACKGROUND_IMAGE, uri.toString())
                        .putString(AppPreferences.KEY_BACKGROUND_MODE, "image")
                        .apply();
                avatarView.refreshBackgroundImage();
            }
        }
    }

    private void buildMainScreen() {
        FrameLayout root = new FrameLayout(this);
        mainRoot = root;
        avatarView = new AvatarView(this, false);
        root.addView(avatarView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        bubbleView = new BubbleView(this, false);
        bubbleView.setLayoutUpdateListener(view -> updateMainBubbleLayout());
        bubbleView.setDragListener((deltaXDp, deltaYDp, finished) -> {
            SharedPreferences preferences = AppPreferences.get(this);
            preferences.edit()
                    .putFloat(AppPreferences.KEY_BUBBLE_POSITION_X,
                            preferences.getFloat(AppPreferences.KEY_BUBBLE_POSITION_X,
                                    AppPreferences.DEFAULT_BUBBLE_POSITION_X) + deltaXDp)
                    .putFloat(AppPreferences.KEY_BUBBLE_POSITION_Y,
                            preferences.getFloat(AppPreferences.KEY_BUBBLE_POSITION_Y,
                                    AppPreferences.DEFAULT_BUBBLE_POSITION_Y) + deltaYDp)
                    .apply();
        });
        root.addView(bubbleView, new FrameLayout.LayoutParams(
                bubbleView.getAnimatedWidthPx(), bubbleView.getAnimatedHeightPx(), Gravity.CENTER
        ));

        settingsButton = new Button(this);
        settingsButton.setText("设置");
        settingsButton.setTextColor(Color.WHITE);
        settingsButton.setTextSize(14f);
        settingsButton.setAllCaps(false);
        settingsButton.setBackground(roundedBackground(0x990B2424, dp(18), 0));
        settingsButton.setOnClickListener(view -> {
            AdvancedHaptics.settings(this);
            showSettingsDialog();
        });
        FrameLayout.LayoutParams settingsParams = new FrameLayout.LayoutParams(dp(74), dp(42));
        settingsParams.gravity = Gravity.TOP | Gravity.END;
        settingsParams.setMargins(0, dp(22), dp(18), 0);
        root.addView(settingsButton, settingsParams);

        endPreviewButton = new Button(this);
        endPreviewButton.setText("结束预览");
        endPreviewButton.setTextColor(Color.WHITE);
        endPreviewButton.setTextSize(14f);
        endPreviewButton.setAllCaps(false);
        endPreviewButton.setBackground(roundedBackground(0xCC087E70, dp(18), 0));
        endPreviewButton.setVisibility(View.GONE);
        FrameLayout.LayoutParams previewParams = new FrameLayout.LayoutParams(dp(112), dp(42));
        previewParams.gravity = Gravity.TOP | Gravity.END;
        previewParams.setMargins(0, dp(22), dp(18), 0);
        root.addView(endPreviewButton, previewParams);

        permissionHint = new TextView(this);
        permissionHint.setTextColor(Color.WHITE);
        permissionHint.setTextSize(13f);
        permissionHint.setGravity(Gravity.CENTER);
        permissionHint.setPadding(dp(16), dp(9), dp(16), dp(9));
        permissionHint.setBackground(roundedBackground(0xB3142525, dp(16), 0));
        permissionHint.setOnClickListener(view -> openMissingPermission());
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        hintParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        hintParams.setMargins(dp(20), 0, dp(20), dp(24));
        root.addView(permissionHint, hintParams);

        setContentView(root);
    }

    private void updateMainBubbleLayout() {
        if (bubbleView == null) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bubbleView.getLayoutParams();
        params.width = bubbleView.getAnimatedWidthPx();
        params.height = bubbleView.getAnimatedHeightPx();
        params.gravity = Gravity.CENTER;
        SharedPreferences preferences = AppPreferences.get(this);
        bubbleView.setTranslationX(dp(preferences.getFloat(
                AppPreferences.KEY_BUBBLE_POSITION_X,
                AppPreferences.DEFAULT_BUBBLE_POSITION_X
        )));
        bubbleView.setTranslationY(dp(preferences.getFloat(
                AppPreferences.KEY_BUBBLE_POSITION_Y,
                AppPreferences.DEFAULT_BUBBLE_POSITION_Y
        )));
        bubbleView.setLayoutParams(params);
    }

    private void requestRuntimePermissionsIfNeeded() {
        List<String> missing = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQUEST_RUNTIME_PERMISSIONS);
        } else {
            explainOverlayPermissionIfNeeded();
        }
    }

    private void explainOverlayPermissionIfNeeded() {
        if (Settings.canDrawOverlays(this) || overlayExplanationShown || isFinishing()) return;
        overlayExplanationShown = true;
        new AlertDialog.Builder(this)
                .setTitle("允许后台悬浮窗")
                .setMessage("切到其他应用后，角色会变成透明的可拖动悬浮窗。请在系统页面中允许“显示在其他应用上层”。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("去授权", (dialog, which) -> openOverlayPermission())
                .show();
    }

    private void refreshPermissionHint() {
        boolean micMissing = checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED;
        boolean overlayMissing = !Settings.canDrawOverlays(this);
        if (micMissing && overlayMissing) {
            permissionHint.setText("点击完成麦克风和悬浮窗授权");
            permissionHint.setVisibility(View.VISIBLE);
        } else if (micMissing) {
            permissionHint.setText("点击允许麦克风，启用嘴型检测");
            permissionHint.setVisibility(View.VISIBLE);
        } else if (overlayMissing) {
            permissionHint.setText("点击允许悬浮窗，启用后台角色");
            permissionHint.setVisibility(View.VISIBLE);
        } else {
            permissionHint.setVisibility(View.GONE);
        }
    }

    private void openMissingPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RUNTIME_PERMISSIONS);
        } else if (!Settings.canDrawOverlays(this)) {
            openOverlayPermission();
        }
    }

    private void openOverlayPermission() {
        try {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private void startOverlayService() {
        try {
            OverlayService.send(this, OverlayService.ACTION_START);
        } catch (RuntimeException error) {
            Toast.makeText(this, "无法启动后台悬浮窗：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showSettingsDialog() {
        if (settingsDialog != null && settingsDialog.isShowing()) return;
        Dialog dialog = new Dialog(this);
        settingsDialog = dialog;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        SharedPreferences preferences = AppPreferences.get(this);
        Map<String, ?> settingsSnapshot = new java.util.HashMap<>(preferences.getAll());
        boolean[] saved = {false};

        LinearLayout dialogRoot = new LinearLayout(this);
        dialogRoot.setOrientation(LinearLayout.VERTICAL);
        dialogRoot.setBackgroundColor(0xFFF4FAF8);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(18), dp(24), dp(28));
        content.setBackgroundColor(0xFFF4FAF8);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        LinearLayout titleRow = horizontalRow();
        TextView title = text("设置", 23f, 0xFF153D3A);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        titleRow.addView(title, weightedParams());
        Button cancel = compactButton("不保存");
        Button save = compactButton("保存");
        Button preview = compactButton("预览");
        save.setTextColor(Color.WHITE);
        save.setBackground(roundedBackground(0xFF087E70, dp(12), 0));
        titleRow.addView(preview, new LinearLayout.LayoutParams(dp(76), dp(44)));
        titleRow.addView(cancel, new LinearLayout.LayoutParams(dp(92), dp(44)));
        titleRow.addView(save, new LinearLayout.LayoutParams(dp(82), dp(44)));
        titleRow.setPadding(dp(24), dp(14), dp(20), dp(12));
        titleRow.setBackgroundColor(0xFFF4FAF8);
        dialogRoot.addView(titleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        dialogRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        addSectionTitle(content, "输入与嘴型");
        Switch microphoneSwitch = addSwitchSetting(content, "启用输入",
                preferences.getBoolean(AppPreferences.KEY_MICROPHONE_ENABLED, true),
                checked -> {
                    preferences.edit().putBoolean(AppPreferences.KEY_MICROPHONE_ENABLED, checked).apply();
                    if (checked) AvatarEngine.get().startAudioIfPermitted();
                });
        addSeekSetting(
                content,
                "讲话触发阈值",
                100,
                preferences.getInt(AppPreferences.KEY_THRESHOLD, AppPreferences.DEFAULT_THRESHOLD),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_THRESHOLD, value).apply()
        );
        LinearLayout meterLabelRow = horizontalRow();
        meterLabelRow.addView(text("实时输入音量", 16f, 0xFF173B39), weightedParams());
        TextView inputMeterValue = text("0%", 14f, 0xFF3D6663);
        inputMeterValue.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        meterLabelRow.addView(inputMeterValue, new LinearLayout.LayoutParams(dp(96), dp(40)));
        content.addView(meterLabelRow, verticalMargins(0, 5, 0, 0));
        LevelMeterView inputMeter = new LevelMeterView(this);
        content.addView(inputMeter, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(28)));
        AvatarEngine.Listener meterListener = frame -> {
            inputMeter.setLevel(frame.level);
            inputMeterValue.setText(Math.round(frame.level) + "%");
        };
        AvatarEngine.get().addListener(meterListener);
        addSeekSetting(
                content,
                "输入增益",
                30,
                preferences.getInt(AppPreferences.KEY_INPUT_GAIN_DB,
                        AppPreferences.DEFAULT_INPUT_GAIN_DB) + 15,
                value -> {
                    int gain = value - 15;
                    return (gain > 0 ? "+" : "") + gain + " dB";
                },
                value -> preferences.edit()
                        .putInt(AppPreferences.KEY_INPUT_GAIN_DB, value - 15).apply()
        );
        addSeekSetting(
                content,
                "采样间隔",
                500,
                preferences.getInt(AppPreferences.KEY_SAMPLING_HOLD_MS, AppPreferences.DEFAULT_SAMPLING_HOLD_MS),
                value -> String.format(Locale.CHINA, "%.3f 秒", value / 1000f),
                value -> preferences.edit().putInt(AppPreferences.KEY_SAMPLING_HOLD_MS, value).apply()
        );

        addSectionTitle(content, "角色");
        addSeekSetting(
                content,
                "角色大小",
                200,
                preferences.getInt(AppPreferences.KEY_AVATAR_PERCENT, AppPreferences.DEFAULT_AVATAR_PERCENT),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_AVATAR_PERCENT, value).apply()
        );
        addSeekSetting(
                content,
                "不透明度",
                100,
                preferences.getInt(AppPreferences.KEY_AVATAR_OPACITY,
                        AppPreferences.DEFAULT_AVATAR_OPACITY),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_AVATAR_OPACITY, value).apply()
        );
        addSwitchSetting(content, "锁定角色（后台悬浮窗点击穿透）",
                preferences.getBoolean(AppPreferences.KEY_OVERLAY_POSITION_LOCKED, false),
                checked -> preferences.edit()
                        .putBoolean(AppPreferences.KEY_OVERLAY_POSITION_LOCKED, checked)
                        .apply());
        addSwitchSetting(content, "角色镜像",
                preferences.getBoolean(AppPreferences.KEY_AVATAR_MIRRORED, false),
                checked -> preferences.edit().putBoolean(AppPreferences.KEY_AVATAR_MIRRORED, checked).apply());

        addSectionTitle(content, "背景（前台全屏）");
        LinearLayout backgroundButtons = horizontalRow();
        Button colorMode = compactButton("纯色");
        Button imageMode = compactButton("图片");
        backgroundButtons.addView(colorMode, weightedParams());
        backgroundButtons.addView(imageMode, weightedParams());
        content.addView(backgroundButtons, verticalMargins(0, 8, 0, 8));

        LinearLayout colorRow = horizontalRow();
        EditText colorText = new EditText(this);
        colorText.setSingleLine(true);
        colorText.setHint("#E1F1ED");
        colorText.setText(String.format(Locale.US, "#%06X",
                0xFFFFFF & preferences.getInt(AppPreferences.KEY_BACKGROUND_COLOR,
                        AppPreferences.DEFAULT_BACKGROUND_COLOR)));
        Button applyColor = compactButton("应用颜色");
        colorRow.addView(colorText, weightedParams());
        colorRow.addView(applyColor, new LinearLayout.LayoutParams(dp(112), dp(48)));
        content.addView(colorRow, verticalMargins(0, 0, 0, 8));

        Button chooseImage = compactButton("选择背景图片");
        content.addView(chooseImage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
        ));

        colorMode.setOnClickListener(view -> preferences.edit()
                .putString(AppPreferences.KEY_BACKGROUND_MODE, "color").apply());
        imageMode.setOnClickListener(view -> {
            String existing = preferences.getString(AppPreferences.KEY_BACKGROUND_IMAGE, "");
            if (existing == null || existing.isEmpty()) chooseBackgroundImage();
            preferences.edit().putString(AppPreferences.KEY_BACKGROUND_MODE, "image").apply();
        });
        applyColor.setOnClickListener(view -> {
            try {
                String raw = colorText.getText().toString().trim();
                if (!raw.startsWith("#")) raw = "#" + raw;
                int color = Color.parseColor(raw);
                preferences.edit()
                        .putInt(AppPreferences.KEY_BACKGROUND_COLOR, color)
                        .putString(AppPreferences.KEY_BACKGROUND_MODE, "color")
                        .apply();
            } catch (IllegalArgumentException error) {
                Toast.makeText(this, "请输入六位十六进制颜色，例如 #E1F1ED", Toast.LENGTH_SHORT).show();
            }
        });
        chooseImage.setOnClickListener(view -> chooseBackgroundImage());

        addSeekSetting(
                content,
                "背景图片模糊度",
                100,
                preferences.getInt(AppPreferences.KEY_BACKGROUND_BLUR, AppPreferences.DEFAULT_BACKGROUND_BLUR),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_BACKGROUND_BLUR, value).apply()
        );

        LinearLayout shadowControls = new LinearLayout(this);
        shadowControls.setOrientation(LinearLayout.VERTICAL);
        Switch shadowSwitch = addSwitchSetting(content, "角色阴影",
                preferences.getBoolean(AppPreferences.KEY_SHADOW, true),
                checked -> {
                    preferences.edit().putBoolean(AppPreferences.KEY_SHADOW, checked).apply();
                    shadowControls.setVisibility(checked ? View.VISIBLE : View.GONE);
                });
        addSeekSetting(shadowControls, "阴影不透明度", 100,
                preferences.getInt(AppPreferences.KEY_SHADOW_OPACITY,
                        AppPreferences.DEFAULT_SHADOW_OPACITY),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_SHADOW_OPACITY, value).apply());
        addSeekSetting(shadowControls, "阴影模糊度", 100,
                preferences.getInt(AppPreferences.KEY_SHADOW_BLUR,
                        AppPreferences.DEFAULT_SHADOW_BLUR),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_SHADOW_BLUR, value).apply());
        shadowControls.setVisibility(shadowSwitch.isChecked() ? View.VISIBLE : View.GONE);
        content.addView(shadowControls);

        addSectionTitle(content, "动作参数");
        addFloatSetting(content, "X 轴震动强度（像素）", AppPreferences.KEY_SHAKE_X,
                AppPreferences.DEFAULT_SHAKE_X, 0f, Float.MAX_VALUE);
        addFloatSetting(content, "Y 轴震动强度（像素）", AppPreferences.KEY_SHAKE_Y,
                AppPreferences.DEFAULT_SHAKE_Y, 0f, Float.MAX_VALUE);
        addFloatSetting(content, "震动频率（次/秒）", AppPreferences.KEY_SHAKE_FREQUENCY,
                AppPreferences.DEFAULT_SHAKE_FREQUENCY, 0.1f, Float.MAX_VALUE);
        addSpinnerSetting(content, "震动动画",
                new String[]{"无动画", "线性", "缓入", "缓出"},
                new String[]{"none", "linear", "ease-in", "ease-out"},
                AppPreferences.KEY_SHAKE_EASING, AppPreferences.DEFAULT_SHAKE_EASING);
        addFloatSetting(content, "眨眼间隔最短（秒）", AppPreferences.KEY_BLINK_INTERVAL_MIN,
                AppPreferences.DEFAULT_BLINK_INTERVAL_MIN, 0.01f, Float.MAX_VALUE);
        addFloatSetting(content, "眨眼间隔最长（秒）", AppPreferences.KEY_BLINK_INTERVAL_MAX,
                AppPreferences.DEFAULT_BLINK_INTERVAL_MAX, 0.01f, Float.MAX_VALUE);
        addFloatSetting(content, "闭眼时长最短（秒）", AppPreferences.KEY_BLINK_DURATION_MIN,
                AppPreferences.DEFAULT_BLINK_DURATION_MIN, 0.01f, Float.MAX_VALUE);
        addFloatSetting(content, "闭眼时长最长（秒）", AppPreferences.KEY_BLINK_DURATION_MAX,
                AppPreferences.DEFAULT_BLINK_DURATION_MAX, 0.01f, Float.MAX_VALUE);
        addFloatSetting(content, "快速眨眼概率（%）", AppPreferences.KEY_DOUBLE_BLINK_PROBABILITY,
                AppPreferences.DEFAULT_DOUBLE_BLINK_PROBABILITY, 0f, 100f);
        addFloatSetting(content, "快速眨眼间隔最短（秒）", AppPreferences.KEY_DOUBLE_BLINK_GAP_MIN,
                AppPreferences.DEFAULT_DOUBLE_BLINK_GAP_MIN, 0.01f, Float.MAX_VALUE);
        addFloatSetting(content, "快速眨眼间隔最长（秒）", AppPreferences.KEY_DOUBLE_BLINK_GAP_MAX,
                AppPreferences.DEFAULT_DOUBLE_BLINK_GAP_MAX, 0.01f, Float.MAX_VALUE);

        addSectionTitle(content, "实时字幕气泡");
        addSwitchSetting(content, "启用气泡",
                preferences.getBoolean(AppPreferences.KEY_BUBBLE_ENABLED,
                        AppPreferences.DEFAULT_BUBBLE_ENABLED),
                checked -> {
                    preferences.edit().putBoolean(AppPreferences.KEY_BUBBLE_ENABLED, checked).apply();
                    CaptionEngine.get().start(this);
                });
        addSpinnerSetting(content, "气泡形状",
                new String[]{"对话气泡", "思考云气泡", "矩形气泡", "椭圆气泡", "圆角矩形气泡", "爆炸气泡", "美式细长气泡"},
                new String[]{"dialogue", "thought", "rectangle", "ellipse", "rounded", "explosion", "american"},
                AppPreferences.KEY_BUBBLE_SHAPE, AppPreferences.DEFAULT_BUBBLE_SHAPE);
        addColorSetting(content, "气泡描边颜色", AppPreferences.KEY_BUBBLE_STROKE_COLOR,
                AppPreferences.DEFAULT_BUBBLE_STROKE_COLOR);
        addSeekSetting(content, "描边不透明度", 100,
                preferences.getInt(AppPreferences.KEY_BUBBLE_STROKE_OPACITY,
                        AppPreferences.DEFAULT_BUBBLE_STROKE_OPACITY),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_BUBBLE_STROKE_OPACITY, value).apply());
        addColorSetting(content, "气泡背景颜色", AppPreferences.KEY_BUBBLE_BACKGROUND_COLOR,
                AppPreferences.DEFAULT_BUBBLE_BACKGROUND_COLOR);
        addSeekSetting(content, "背景不透明度", 100,
                preferences.getInt(AppPreferences.KEY_BUBBLE_BACKGROUND_OPACITY,
                        AppPreferences.DEFAULT_BUBBLE_BACKGROUND_OPACITY),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_BUBBLE_BACKGROUND_OPACITY, value).apply());
        addColorSetting(content, "文字颜色", AppPreferences.KEY_BUBBLE_TEXT_COLOR,
                AppPreferences.DEFAULT_BUBBLE_TEXT_COLOR);
        addSpinnerSetting(content, "文字字体",
                new String[]{"系统默认", "无衬线", "衬线", "等宽", "手写风格"},
                new String[]{"sans", "sans-serif", "serif", "monospace", "cursive"},
                AppPreferences.KEY_BUBBLE_FONT_FAMILY, AppPreferences.DEFAULT_BUBBLE_FONT_FAMILY);
        addSeekSetting(content, "文字大小", 64,
                preferences.getInt(AppPreferences.KEY_BUBBLE_FONT_SIZE, AppPreferences.DEFAULT_BUBBLE_FONT_SIZE),
                value -> Math.max(8, value) + " sp",
                value -> preferences.edit().putInt(AppPreferences.KEY_BUBBLE_FONT_SIZE, Math.max(8, value)).apply());
        addFloatSetting(content, "气泡 X 位置", AppPreferences.KEY_BUBBLE_POSITION_X,
                AppPreferences.DEFAULT_BUBBLE_POSITION_X, -Float.MAX_VALUE, Float.MAX_VALUE);
        addFloatSetting(content, "气泡 Y 位置", AppPreferences.KEY_BUBBLE_POSITION_Y,
                AppPreferences.DEFAULT_BUBBLE_POSITION_Y, -Float.MAX_VALUE, Float.MAX_VALUE);
        addSeekSetting(content, "气泡大小", 200,
                preferences.getInt(AppPreferences.KEY_BUBBLE_SCALE, AppPreferences.DEFAULT_BUBBLE_SCALE),
                value -> Math.max(20, value) + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_BUBBLE_SCALE, Math.max(20, value)).apply());
        addSwitchSetting(content, "镜像气泡（文字不镜像）",
                preferences.getBoolean(AppPreferences.KEY_BUBBLE_MIRRORED, false),
                checked -> preferences.edit().putBoolean(AppPreferences.KEY_BUBBLE_MIRRORED, checked).apply());
        addSwitchSetting(content, "锁定气泡位置",
                preferences.getBoolean(AppPreferences.KEY_BUBBLE_POSITION_LOCKED, false),
                checked -> preferences.edit().putBoolean(AppPreferences.KEY_BUBBLE_POSITION_LOCKED, checked).apply());
        addSeekSetting(content, "字幕排版动画时长", 1500,
                preferences.getInt(AppPreferences.KEY_BUBBLE_ANIMATION_MS,
                        AppPreferences.DEFAULT_BUBBLE_ANIMATION_MS),
                value -> String.format(Locale.CHINA, "%.2f 秒", Math.max(50, value) / 1000f),
                value -> preferences.edit().putInt(AppPreferences.KEY_BUBBLE_ANIMATION_MS,
                        Math.max(50, value)).apply());
        addSpinnerSetting(content, "识别语言",
                new String[]{"中英自动（普通话优先）", "中文普通话", "英语"},
                new String[]{"auto", "zh-CN", "en-US"},
                AppPreferences.KEY_CAPTION_LANGUAGE, "auto");

        LinearLayout modelRow = horizontalRow();
        TextView modelStatus = text(CaptionEngine.get().currentFrame().status, 14f, 0xFF3D6663);
        modelRow.addView(modelStatus, weightedParams());
        Button prepareModel = compactButton("检查/准备");
        modelRow.addView(prepareModel, new LinearLayout.LayoutParams(dp(112), dp(46)));
        content.addView(modelRow, verticalMargins(0, 8, 0, 2));
        ProgressBar modelProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        modelProgress.setMax(100);
        modelProgress.setProgress(CaptionEngine.get().currentFrame().modelProgress);
        content.addView(modelProgress, verticalMargins(0, 0, 0, 5));
        CaptionEngine.Listener captionStatusListener = frame -> {
            modelStatus.setText(frame.status);
            modelProgress.setProgress(frame.modelProgress);
        };
        CaptionEngine.get().addListener(captionStatusListener);
        prepareModel.setOnClickListener(view -> CaptionEngine.get().requestModelDownload());
        Button speechServiceSettings = compactButton("打开系统语音服务设置");
        speechServiceSettings.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
            } catch (ActivityNotFoundException error) {
                Toast.makeText(this, "当前手机没有可打开的语音服务设置", Toast.LENGTH_SHORT).show();
            }
        });
        content.addView(speechServiceSettings, matchButtonMargins());

        addSectionTitle(content, "权限");
        Button overlayPermission = compactButton("授予悬浮窗权限");
        overlayPermission.setOnClickListener(view -> openOverlayPermission());
        content.addView(overlayPermission, matchButtonMargins());

        addSectionTitle(content, "重置");
        Button resetPosition = compactButton("恢复位置与大小");
        resetPosition.setOnClickListener(view -> {
            AppPreferences.resetPositionAndSize(this);
            Toast.makeText(this, "已恢复角色位置和 100% 大小", Toast.LENGTH_SHORT).show();
        });
        content.addView(resetPosition, matchButtonMargins());

        Button resetAll = compactButton("全局重置");
        resetAll.setTextColor(0xFF9C2323);
        resetAll.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("全局重置")
                .setMessage("将恢复所有 Android 设置，包括背景、阈值、位置和大小。")
                .setNegativeButton("取消", null)
                .setPositiveButton("重置", (confirm, which) -> {
                    AppPreferences.resetAll(this);
                    avatarView.refreshBackgroundImage();
                    saved[0] = true;
                    dialog.dismiss();
                    Toast.makeText(this, "已恢复全部默认设置", Toast.LENGTH_SHORT).show();
                })
                .show());
        content.addView(resetAll, matchButtonMargins());

        Button about = compactButton("关于作者");
        about.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("关于作者")
                .setMessage("开发：XG_LarryChancen\n项目：github.com/dyxiguajun/streamer-voice-animator")
                .setPositiveButton("完成", null)
                .show());
        content.addView(about, verticalMargins(0, 18, 0, 0));

        int[] previewScrollY = {0};
        preview.setOnClickListener(view -> {
            previewScrollY[0] = scroll.getScrollY();
            dialog.hide();
            settingsButton.setVisibility(View.GONE);
            endPreviewButton.setVisibility(View.VISIBLE);
            endPreviewButton.setOnClickListener(endView -> {
                endPreviewButton.setVisibility(View.GONE);
                settingsButton.setVisibility(View.VISIBLE);
                dialog.show();
                scroll.post(() -> scroll.scrollTo(0, previewScrollY[0]));
            });
        });

        cancel.setOnClickListener(view -> {
            AdvancedHaptics.notSaved(this);
            Toast.makeText(this, "未保存", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
        save.setOnClickListener(view -> {
            saved[0] = true;
            AdvancedHaptics.saved(this);
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });

        dialog.setContentView(dialogRoot);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(
                    Math.min(dp(520), getResources().getDisplayMetrics().widthPixels - dp(24)),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.88f)
            );
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.setOnDismissListener(ignored -> {
            AvatarEngine.get().removeListener(meterListener);
            CaptionEngine.get().removeListener(captionStatusListener);
            if (!saved[0]) {
                restorePreferences(preferences, settingsSnapshot);
                avatarView.refreshBackgroundImage();
            }
            endPreviewButton.setVisibility(View.GONE);
            settingsButton.setVisibility(View.VISIBLE);
            endPreviewButton.setOnClickListener(null);
            settingsDialog = null;
        });
        dialog.show();
        if (window != null) {
            window.setLayout(
                    Math.min(dp(520), getResources().getDisplayMetrics().widthPixels - dp(24)),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.88f)
            );
        }
    }

    private void chooseBackgroundImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_BACKGROUND_IMAGE);
    }

    private Switch addSwitchSetting(LinearLayout parent, String label, boolean initial,
                                    BooleanConsumer consumer) {
        Switch control = new Switch(this);
        control.setText(label);
        control.setTextSize(16f);
        control.setTextColor(0xFF173B39);
        control.setChecked(initial);
        control.setOnCheckedChangeListener((buttonView, checked) -> consumer.accept(checked));
        parent.addView(control, verticalMargins(0, 8, 0, 4));
        return control;
    }

    private EditText addFloatSetting(LinearLayout parent, String label, String key,
                                     float defaultValue, float minimum, float maximum) {
        LinearLayout row = horizontalRow();
        row.addView(text(label, 15f, 0xFF173B39), weightedParams());
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(String.format(Locale.US, "%s", trimFloat(
                AppPreferences.get(this).getFloat(key, defaultValue))));
        input.setTextSize(15f);
        input.setSelectAllOnFocus(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        row.addView(input, new LinearLayout.LayoutParams(dp(116), dp(48)));
        parent.addView(row, verticalMargins(0, 3, 0, 2));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable editable) {
                try {
                    float value = Float.parseFloat(editable.toString());
                    if (!Float.isFinite(value)) return;
                    value = Math.max(minimum, Math.min(maximum, value));
                    AppPreferences.get(MainActivity.this).edit().putFloat(key, value).apply();
                } catch (NumberFormatException ignored) {
                    // Allow a temporary empty or minus-only value while the user is typing.
                }
            }
        });
        return input;
    }

    private void addSpinnerSetting(LinearLayout parent, String label, String[] labels,
                                   String[] values, String key, String defaultValue) {
        LinearLayout row = horizontalRow();
        row.addView(text(label, 15f, 0xFF173B39), weightedParams());
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        String selected = AppPreferences.get(this).getString(key, defaultValue);
        int selectedIndex = 0;
        for (int index = 0; index < values.length; index++) {
            if (values[index].equals(selected)) selectedIndex = index;
        }
        spinner.setSelection(selectedIndex, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parentView, View view, int position, long id) {
                AppPreferences.get(MainActivity.this).edit()
                        .putString(key, values[Math.max(0, Math.min(values.length - 1, position))])
                        .apply();
            }

            @Override public void onNothingSelected(AdapterView<?> parentView) {}
        });
        row.addView(spinner, new LinearLayout.LayoutParams(dp(210), dp(52)));
        parent.addView(row, verticalMargins(0, 4, 0, 2));
    }

    private void addColorSetting(LinearLayout parent, String label, String key, int defaultColor) {
        LinearLayout row = horizontalRow();
        row.addView(text(label, 15f, 0xFF173B39), weightedParams());
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(String.format(Locale.US, "#%06X",
                0xFFFFFF & AppPreferences.get(this).getInt(key, defaultColor)));
        input.setSelectAllOnFocus(true);
        Button apply = compactButton("应用");
        row.addView(input, new LinearLayout.LayoutParams(dp(118), dp(48)));
        row.addView(apply, new LinearLayout.LayoutParams(dp(72), dp(46)));
        parent.addView(row, verticalMargins(0, 3, 0, 2));
        apply.setOnClickListener(view -> {
            try {
                String raw = input.getText().toString().trim();
                if (!raw.startsWith("#")) raw = "#" + raw;
                AppPreferences.get(this).edit().putInt(key, Color.parseColor(raw)).apply();
            } catch (IllegalArgumentException error) {
                Toast.makeText(this, "请输入颜色，例如 #FFFFFF", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void restorePreferences(SharedPreferences preferences, Map<String, ?> snapshot) {
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : snapshot.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean) editor.putBoolean(entry.getKey(), (Boolean) value);
            else if (value instanceof Integer) editor.putInt(entry.getKey(), (Integer) value);
            else if (value instanceof Long) editor.putLong(entry.getKey(), (Long) value);
            else if (value instanceof Float) editor.putFloat(entry.getKey(), (Float) value);
            else if (value instanceof String) editor.putString(entry.getKey(), (String) value);
            else if (value instanceof java.util.Set) {
                @SuppressWarnings("unchecked")
                java.util.Set<String> values = (java.util.Set<String>) value;
                editor.putStringSet(entry.getKey(), values);
            }
        }
        editor.apply();
    }

    private String trimFloat(float value) {
        if (value == Math.round(value)) return Integer.toString(Math.round(value));
        return Float.toString(value);
    }

    private void addSeekSetting(LinearLayout parent, String name, int max, int initial,
                                ValueFormatter formatter, ValueConsumer consumer) {
        LinearLayout labelRow = horizontalRow();
        TextView label = text(name, 16f, 0xFF173B39);
        TextView valueLabel = text(formatter.format(initial), 14f, 0xFF3D6663);
        valueLabel.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        labelRow.addView(label, weightedParams());
        labelRow.addView(valueLabel, new LinearLayout.LayoutParams(dp(96), dp(40)));
        parent.addView(labelRow, verticalMargins(0, 8, 0, 0));

        SeekBar seekBar = new SeekBar(this);
        seekBar.setMax(max);
        seekBar.setProgress(Math.max(0, Math.min(max, initial)));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seek, int value, boolean fromUser) {
                valueLabel.setText(formatter.format(value));
                if (fromUser) consumer.accept(value);
            }

            @Override public void onStartTrackingTouch(SeekBar seek) {}
            @Override public void onStopTrackingTouch(SeekBar seek) {}
        });
        parent.addView(seekBar, verticalMargins(0, 0, 0, 3));
    }

    private void addSectionTitle(LinearLayout parent, String title) {
        TextView view = text(title, 18f, 0xFF124D48);
        view.setTypeface(null, android.graphics.Typeface.BOLD);
        parent.addView(view, verticalMargins(0, 22, 0, 2));
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private Button compactButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(15f);
        button.setTextColor(0xFF173B39);
        button.setAllCaps(false);
        button.setBackground(roundedBackground(0xFFE2F0ED, dp(12), 0x22087E70));
        return button;
    }

    private LinearLayout horizontalRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout.LayoutParams weightedParams() {
        return new LinearLayout.LayoutParams(0, dp(48), 1f);
    }

    private LinearLayout.LayoutParams matchButtonMargins() {
        return verticalMargins(ViewGroup.LayoutParams.MATCH_PARENT, 6, 0, 0, dp(48));
    }

    private LinearLayout.LayoutParams verticalMargins(int left, int top, int right, int bottom) {
        return verticalMargins(ViewGroup.LayoutParams.MATCH_PARENT, top, right, bottom,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams verticalMargins(int width, int top, int right, int bottom, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(dp(0), dp(top), dp(right), dp(bottom));
        return params;
    }

    private GradientDrawable roundedBackground(int fill, int radius, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeColor != 0) drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private void enterImmersiveMode() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                );
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            );
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private interface ValueFormatter {
        String format(int value);
    }

    private interface ValueConsumer {
        void accept(int value);
    }

    private interface BooleanConsumer {
        void accept(boolean value);
    }
}
