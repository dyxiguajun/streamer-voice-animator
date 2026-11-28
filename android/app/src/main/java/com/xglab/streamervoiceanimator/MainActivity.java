package com.xglab.streamervoiceanimator;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.xglab.streamervoiceanimator.SettingsScreen.Group;

public final class MainActivity extends Activity {
    private static final int REQUEST_RUNTIME_PERMISSIONS = 100;
    private static final int REQUEST_BACKGROUND_IMAGE = 101;

    private AvatarView avatarView;
    private BubbleView bubbleView;
    private Button permissionHint;
    private UiComponents mainUi;
    private FrameLayout activityRoot;
    private FrameLayout stage;
    private SettingsScreen settingsScreen;
    private Consumer<Boolean> settingsCleanup;
    private OnBackInvokedCallback settingsBack;
    private Button settingsButton;
    private Button endPreviewButton;
    private boolean hasStartedOnce;
    private boolean overlayExplanationShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildMainScreen();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        updateWindowMode();
        startOverlayService();
        requestRuntimePermissionsIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateWindowMode();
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
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        mainUi.apply(mainUi.theme());
        if (settingsScreen != null) settingsScreen.refreshConfiguration();
        updateWindowMode();
    }

    @Override
    protected void onDestroy() {
        closeSettings(false);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (settingsScreen == null) {
            super.onBackPressed();
        } else if (settingsScreen.getVisibility() != View.VISIBLE) {
            setStagePreview(false);
        } else if (!settingsScreen.navigateBack()) {
            closeSettings(false);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) updateWindowMode();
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
        activityRoot = new FrameLayout(this);
        FrameLayout root = new FrameLayout(this);
        stage = root;
        activityRoot.addView(stage, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        mainUi = new UiComponents(this, AppPreferences.uiTheme(this));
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

        FrameLayout controls = new FrameLayout(this);
        root.addView(controls, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        controls.setOnApplyWindowInsetsListener((view, insets) -> {
            applyMainControlInsets(view, insets);
            return insets;
        });

        settingsButton = mainUi.button("设置", UiComponents.Action.TOOLBAR);
        settingsButton.setOnClickListener(view -> {
            AdvancedHaptics.settings(this);
            showSettings();
        });
        controls.addView(settingsButton, stageActionParams());

        endPreviewButton = mainUi.button("结束预览", UiComponents.Action.PRIMARY);
        endPreviewButton.setVisibility(View.GONE);
        controls.addView(endPreviewButton, stageActionParams());

        permissionHint = mainUi.button("", UiComponents.Action.TOOLBAR);
        permissionHint.setOnClickListener(view -> openMissingPermission());
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintParams.setMargins(dp(20), 0, dp(20), dp(24));
        controls.addView(permissionHint, hintParams);

        setContentView(activityRoot);
    }

    private FrameLayout.LayoutParams stageActionParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = dp(16);
        params.setMarginEnd(dp(16));
        return params;
    }

    private void applyMainControlInsets(View view, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            Insets cutout = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout());
            Insets safe = Insets.max(bars, cutout);
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
        } else if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout cutout = insets.getDisplayCutout();
            if (cutout == null) view.setPadding(0, 0, 0, 0);
            else view.setPadding(cutout.getSafeInsetLeft(), cutout.getSafeInsetTop(),
                    cutout.getSafeInsetRight(), cutout.getSafeInsetBottom());
        }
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
        mainUi.show(mainUi.alert("允许后台悬浮窗")
                .setMessage("切到其他应用后，角色会变成透明的可拖动悬浮窗。请在系统页面中允许“显示在其他应用上层”。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("去授权", (dialog, which) -> openOverlayPermission()));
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

    private void showSettings() {
        if (settingsScreen != null) return;
        SharedPreferences preferences = AppPreferences.get(this);
        Map<String, ?> snapshot = new HashMap<>(preferences.getAll());
        SettingsScreen screen = new SettingsScreen(this, AppPreferences.uiTheme(this), mainUi::apply);
        settingsScreen = screen;
        UiComponents ui = screen.ui;
        AvatarEngine.Listener meterListener = addInputSettings(screen.section(Group.INPUT), preferences);
        SeekBar avatarSize = addAvatarSettings(screen.section(Group.AVATAR), preferences);
        SharedPreferences.OnSharedPreferenceChangeListener backgroundListener =
                addBackgroundSettings(screen.section(Group.BACKGROUND), preferences);
        addMotionSettings(screen.section(Group.MOTION));
        CaptionEngine.Listener captionStatusListener =
                addCaptionSettings(screen.section(Group.CAPTIONS), preferences);

        LinearLayout permissions = screen.section(Group.PERMISSIONS);
        Button overlayPermission = ui.button("授予悬浮窗权限", UiComponents.Action.SECONDARY);
        overlayPermission.setOnClickListener(view -> openOverlayPermission());
        permissions.addView(overlayPermission, fullWidthMargins(0, 0));

        LinearLayout reset = screen.section(Group.RESET);
        Button resetPosition = ui.button("恢复位置与大小", UiComponents.Action.SECONDARY);
        resetPosition.setOnClickListener(view -> {
            AppPreferences.resetPositionAndSize(this);
            avatarSize.setProgress(AppPreferences.DEFAULT_AVATAR_PERCENT);
            Toast.makeText(this, "已恢复角色位置和 100% 大小", Toast.LENGTH_SHORT).show();
        });
        reset.addView(resetPosition, fullWidthMargins(0, 0));

        Button resetAll = ui.button("全局重置", UiComponents.Action.DESTRUCTIVE);
        resetAll.setOnClickListener(view -> ui.show(ui.alert("全局重置")
                .setMessage("将恢复所有 Android 设置，包括界面风格、背景、阈值、位置和大小。")
                .setNegativeButton("取消", null)
                .setPositiveButton("重置", (confirm, which) -> {
                    AppPreferences.resetAll(this);
                    avatarView.refreshBackgroundImage();
                    closeSettings(true);
                    Toast.makeText(this, "已恢复全部默认设置", Toast.LENGTH_SHORT).show();
                })));
        reset.addView(resetAll, fullWidthMargins(6, 0));

        Button about = ui.button("关于作者", UiComponents.Action.TEXT);
        about.setOnClickListener(view -> ui.show(ui.alert("关于作者")
                .setMessage("开发：XG_LarryChancen\n项目：github.com/dyxiguajun/streamer-voice-animator")
                .setPositiveButton("完成", null)));
        screen.setAbout(about);

        screen.preview.setOnClickListener(view -> setStagePreview(true));
        endPreviewButton.setOnClickListener(view -> setStagePreview(false));
        screen.cancel.setOnClickListener(view -> {
            AdvancedHaptics.notSaved(this);
            Toast.makeText(this, "未保存", Toast.LENGTH_SHORT).show();
            closeSettings(false);
        });
        screen.save.setOnClickListener(view -> {
            preferences.edit().putString(AppPreferences.KEY_UI_THEME, ui.theme().id).apply();
            AdvancedHaptics.saved(this);
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
            closeSettings(true);
        });

        settingsCleanup = committed -> {
            AvatarEngine.get().removeListener(meterListener);
            CaptionEngine.get().removeListener(captionStatusListener);
            preferences.unregisterOnSharedPreferenceChangeListener(backgroundListener);
            if (!committed) restorePreferences(preferences, snapshot);
            avatarView.refreshBackgroundImage();
        };
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            applySettingsInsets(view, insets);
            return insets;
        });
        screen.render();
        activityRoot.addView(screen, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 33) {
            settingsBack = this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, settingsBack);
        }
        setStagePreview(false);
    }

    private void setStagePreview(boolean preview) {
        if (preview) hideKeyboard(settingsScreen);
        settingsScreen.setVisibility(preview ? View.GONE : View.VISIBLE);
        stage.setVisibility(preview ? View.VISIBLE : View.GONE);
        settingsButton.setVisibility(View.GONE);
        endPreviewButton.setVisibility(preview ? View.VISIBLE : View.GONE);
        updateWindowMode();
    }

    private void closeSettings(boolean committed) {
        SettingsScreen screen = settingsScreen;
        if (screen == null) return;
        hideKeyboard(screen);
        settingsScreen = null;
        if (Build.VERSION.SDK_INT >= 33 && settingsBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(settingsBack);
            settingsBack = null;
        }
        if (settingsCleanup != null) {
            settingsCleanup.accept(committed);
            settingsCleanup = null;
        }
        activityRoot.removeView(screen);
        mainUi.apply(AppPreferences.uiTheme(this));
        endPreviewButton.setVisibility(View.GONE);
        endPreviewButton.setOnClickListener(null);
        settingsButton.setVisibility(View.VISIBLE);
        stage.setVisibility(View.VISIBLE);
        updateWindowMode();
    }

    private void hideKeyboard(View view) {
        InputMethodManager keyboard = getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private AvatarEngine.Listener addInputSettings(LinearLayout content, SharedPreferences preferences) {
        addSwitchSetting(content, "启用输入",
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
        TextView inputMeterValue = settingsScreen.ui.text("0%", 14f, true);
        inputMeterValue.setFontFeatureSettings("'tnum'");
        meterLabelRow.addView(settingsScreen.ui.text("实时输入音量", 16f, false), weightedParams());
        meterLabelRow.addView(inputMeterValue, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        content.addView(meterLabelRow, fullWidthMargins(8, 0));
        LevelMeterView inputMeter = new LevelMeterView(this);
        settingsScreen.ui.meter(inputMeter);
        content.addView(inputMeter, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(28)));
        AvatarEngine.Listener meterListener = frame -> {
            inputMeter.setLevel(frame.level);
            String value = Math.round(frame.level) + "%";
            if (!value.contentEquals(inputMeterValue.getText())) inputMeterValue.setText(value);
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
        return meterListener;
    }

    private SeekBar addAvatarSettings(LinearLayout content, SharedPreferences preferences) {
        SeekBar avatarSize = addSeekSetting(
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
        return avatarSize;
    }

    private SharedPreferences.OnSharedPreferenceChangeListener addBackgroundSettings(
            LinearLayout content, SharedPreferences preferences) {
        UiComponents ui = settingsScreen.ui;
        LinearLayout backgroundButtons = horizontalRow();
        Button colorMode = ui.button("纯色", UiComponents.Action.SEGMENT);
        Button imageMode = ui.button("图片", UiComponents.Action.SEGMENT);
        backgroundButtons.addView(colorMode, weightedParams());
        LinearLayout.LayoutParams imageParams = weightedParams();
        imageParams.setMarginStart(dp(8));
        backgroundButtons.addView(imageMode, imageParams);
        content.addView(backgroundButtons, fullWidthMargins(0, 8));

        Runnable updateMode = () -> {
            boolean image = "image".equals(preferences.getString(AppPreferences.KEY_BACKGROUND_MODE, "color"));
            colorMode.setSelected(!image);
            imageMode.setSelected(image);
        };
        SharedPreferences.OnSharedPreferenceChangeListener listener = (store, key) -> {
            if (key == null || AppPreferences.KEY_BACKGROUND_MODE.equals(key)) updateMode.run();
        };
        preferences.registerOnSharedPreferenceChangeListener(listener);
        updateMode.run();

        colorMode.setOnClickListener(view -> preferences.edit()
                .putString(AppPreferences.KEY_BACKGROUND_MODE, "color").apply());
        imageMode.setOnClickListener(view -> {
            String existing = preferences.getString(AppPreferences.KEY_BACKGROUND_IMAGE, "");
            if (existing == null || existing.isEmpty()) chooseBackgroundImage();
            preferences.edit().putString(AppPreferences.KEY_BACKGROUND_MODE, "image").apply();
        });

        addColorField(content, "背景颜色", "应用颜色",
                preferences.getInt(AppPreferences.KEY_BACKGROUND_COLOR, AppPreferences.DEFAULT_BACKGROUND_COLOR),
                color -> preferences.edit()
                        .putInt(AppPreferences.KEY_BACKGROUND_COLOR, color)
                        .putString(AppPreferences.KEY_BACKGROUND_MODE, "color")
                        .apply());

        Button chooseImage = ui.button("选择背景图片", UiComponents.Action.SECONDARY);
        chooseImage.setOnClickListener(view -> chooseBackgroundImage());
        content.addView(chooseImage, fullWidthMargins(8, 0));

        addSeekSetting(content, "背景图片模糊度", 100,
                preferences.getInt(AppPreferences.KEY_BACKGROUND_BLUR, AppPreferences.DEFAULT_BACKGROUND_BLUR),
                value -> value + "%",
                value -> preferences.edit().putInt(AppPreferences.KEY_BACKGROUND_BLUR, value).apply());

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
        return listener;
    }

    private void addMotionSettings(LinearLayout content) {
        addFloatSetting(content, "X 轴震动强度（像素）", AppPreferences.KEY_SHAKE_X,
                AppPreferences.DEFAULT_SHAKE_X, 0f, Float.MAX_VALUE);
        addFloatSetting(content, "Y 轴震动强度（像素）", AppPreferences.KEY_SHAKE_Y,
                AppPreferences.DEFAULT_SHAKE_Y, 0f, Float.MAX_VALUE);
        addFloatSetting(content, "震动频率（次/秒）", AppPreferences.KEY_SHAKE_FREQUENCY,
                AppPreferences.DEFAULT_SHAKE_FREQUENCY, 0.1f, Float.MAX_VALUE);
        addChoiceSetting(content, "震动动画",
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
    }

    private CaptionEngine.Listener addCaptionSettings(LinearLayout content, SharedPreferences preferences) {
        UiComponents ui = settingsScreen.ui;
        addSwitchSetting(content, "启用气泡",
                preferences.getBoolean(AppPreferences.KEY_BUBBLE_ENABLED,
                        AppPreferences.DEFAULT_BUBBLE_ENABLED),
                checked -> {
                    preferences.edit().putBoolean(AppPreferences.KEY_BUBBLE_ENABLED, checked).apply();
                    CaptionEngine.get().start(this);
                });
        addChoiceSetting(content, "气泡形状",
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
        addChoiceSetting(content, "文字字体",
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
        addChoiceSetting(content, "识别语言",
                new String[]{"中英自动（普通话优先）", "中文普通话", "英语"},
                new String[]{"auto", "zh-CN", "en-US"},
                AppPreferences.KEY_CAPTION_LANGUAGE, "auto");

        LinearLayout modelRow = horizontalRow();
        TextView modelStatus = ui.text(CaptionEngine.get().currentFrame().status, 14f, true);
        modelStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        modelRow.addView(modelStatus, weightedParams());
        Button prepareModel = ui.button("检查/准备", UiComponents.Action.SECONDARY);
        modelRow.addView(prepareModel, trailingControlParams());
        content.addView(modelRow, fullWidthMargins(8, 4));
        ProgressBar modelProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        modelProgress.setMax(100);
        modelProgress.setProgress(CaptionEngine.get().currentFrame().modelProgress);
        ui.progress(modelProgress);
        content.addView(modelProgress, fullWidthMargins(0, 6));
        CaptionEngine.Listener captionStatusListener = frame -> {
            if (!frame.status.contentEquals(modelStatus.getText())) modelStatus.setText(frame.status);
            modelProgress.setProgress(frame.modelProgress);
        };
        CaptionEngine.get().addListener(captionStatusListener);
        prepareModel.setOnClickListener(view -> CaptionEngine.get().requestModelDownload());
        Button speechServiceSettings = ui.button("打开系统语音服务设置", UiComponents.Action.SECONDARY);
        speechServiceSettings.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
            } catch (ActivityNotFoundException error) {
                Toast.makeText(this, "当前手机没有可打开的语音服务设置", Toast.LENGTH_SHORT).show();
            }
        });
        content.addView(speechServiceSettings, fullWidthMargins(6, 0));
        return captionStatusListener;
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
        settingsScreen.ui.toggle(control);
        settingsScreen.ui.divider(parent);
        control.setText(label);
        control.setChecked(initial);
        control.setOnCheckedChangeListener((buttonView, checked) -> consumer.accept(checked));
        parent.addView(control, fullWidthMargins(4, 4));
        return control;
    }

    private void addFloatSetting(LinearLayout parent, String label, String key,
                                 float defaultValue, float minimum, float maximum) {
        LinearLayout row = horizontalRow();
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        SharedPreferences preferences = AppPreferences.get(this);
        input.setText(trimFloat(preferences.getFloat(key, defaultValue)));
        settingsScreen.ui.input(input);

        TextView name = labelFor(label, input);
        row.addView(name);
        row.addView(input);
        settingsScreen.ui.fieldLayout(row, name, input);
        settingsScreen.ui.divider(parent);
        parent.addView(row, fullWidthMargins(8, 8));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable editable) {
                try {
                    float value = Float.parseFloat(editable.toString());
                    if (!Float.isFinite(value)) return;
                    value = Math.max(minimum, Math.min(maximum, value));
                    preferences.edit().putFloat(key, value).apply();
                } catch (NumberFormatException ignored) {
                    // Allow a temporary empty or minus-only value while the user is typing.
                }
            }
        });
    }

    private void addChoiceSetting(LinearLayout parent, String label, String[] labels,
                                  String[] values, String key, String defaultValue) {
        UiComponents ui = settingsScreen.ui;
        SharedPreferences preferences = AppPreferences.get(this);
        String current = preferences.getString(key, defaultValue);
        int initial = 0;
        for (int index = 0; index < values.length; index++) {
            if (values[index].equals(current)) initial = index;
        }
        Button control = ui.button(labels[initial], UiComponents.Action.MENU);
        int[] selected = {initial};
        control.setOnClickListener(view -> ui.choose(label, labels, selected[0], index -> {
            selected[0] = index;
            preferences.edit().putString(key, values[index]).apply();
            control.setText(labels[index]);
        }));
        TextView name = labelFor(label, control);
        LinearLayout row = horizontalRow();
        row.addView(name);
        row.addView(control);
        ui.fieldLayout(row, name, control);
        ui.divider(parent);
        parent.addView(row, fullWidthMargins(8, 4));
    }

    private void addColorSetting(LinearLayout parent, String label, String key, int defaultColor) {
        SharedPreferences preferences = AppPreferences.get(this);
        addColorField(parent, label, "应用", preferences.getInt(key, defaultColor),
                color -> preferences.edit().putInt(key, color).apply());
    }

    private void addColorField(LinearLayout parent, String label, String action, int initial,
                               ValueConsumer consumer) {
        LinearLayout row = horizontalRow();
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(String.format(Locale.US, "#%06X", 0xFFFFFF & initial));
        input.setSelectAllOnFocus(true);
        settingsScreen.ui.input(input);
        Button apply = settingsScreen.ui.button(action, UiComponents.Action.SECONDARY);
        row.addView(input, weightedParams());
        row.addView(apply, trailingControlParams());
        settingsScreen.ui.divider(parent);
        parent.addView(labelFor(label, input), fullWidthMargins(8, 4));
        parent.addView(row, fullWidthMargins(0, 4));
        apply.setOnClickListener(view -> {
            try {
                String raw = input.getText().toString().trim();
                if (!raw.startsWith("#")) raw = "#" + raw;
                consumer.accept(Color.parseColor(raw));
                input.setError(null);
            } catch (IllegalArgumentException error) {
                input.setError("请输入颜色，例如 #E1F1ED");
            }
        });
    }

    private TextView labelFor(String label, View control) {
        TextView text = settingsScreen.ui.text(label, 16f, false);
        control.setId(View.generateViewId());
        text.setLabelFor(control.getId());
        return text;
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

    private SeekBar addSeekSetting(LinearLayout parent, String name, int max, int initial,
                                   ValueFormatter formatter, ValueConsumer consumer) {
        UiComponents ui = settingsScreen.ui;
        int progress = Math.max(0, Math.min(max, initial));
        ui.divider(parent);
        LinearLayout labelRow = horizontalRow();
        TextView label = ui.text(name, 16f, false);
        TextView valueLabel = ui.text(formatter.format(progress), 14f, true);
        valueLabel.setFontFeatureSettings("'tnum'");
        labelRow.addView(label, weightedParams());
        labelRow.addView(valueLabel, trailingControlParams());
        parent.addView(labelRow, fullWidthMargins(8, 0));

        SeekBar seekBar = new SeekBar(this);
        ui.slider(seekBar);
        seekBar.setContentDescription(name);
        seekBar.setMax(max);
        seekBar.setProgress(progress);
        if (Build.VERSION.SDK_INT >= 30) seekBar.setStateDescription(valueLabel.getText());
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seek, int value, boolean fromUser) {
                String formatted = formatter.format(value);
                valueLabel.setText(formatted);
                if (Build.VERSION.SDK_INT >= 30) seek.setStateDescription(formatted);
                if (fromUser) consumer.accept(value);
            }

            @Override public void onStartTrackingTouch(SeekBar seek) {}
            @Override public void onStopTrackingTouch(SeekBar seek) {}
        });
        parent.addView(seekBar, fullWidthMargins(0, 0));
        return seekBar;
    }

    private LinearLayout horizontalRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout.LayoutParams weightedParams() {
        return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams trailingControlParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params.setMarginStart(dp(8));
        return params;
    }

    private LinearLayout.LayoutParams fullWidthMargins(int top, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(top);
        params.bottomMargin = dp(bottom);
        return params;
    }

    private void updateWindowMode() {
        Window window = getWindow();
        boolean editing = settingsScreen != null && settingsScreen.getVisibility() == View.VISIBLE;
        boolean lightBars = editing && !settingsScreen.ui.isDark();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int bars = WindowInsets.Type.systemBars();
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(lightBars ? light : 0, light);
                if (editing) controller.show(bars);
                else controller.hide(bars);
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (!editing) {
                flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
            } else if (lightBars) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }
        activityRoot.requestApplyInsets();
    }

    private void applySettingsInsets(View view, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
        } else {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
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
