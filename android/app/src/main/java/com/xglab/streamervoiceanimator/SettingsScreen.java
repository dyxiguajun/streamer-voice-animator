package com.xglab.streamervoiceanimator;

import android.content.Context;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class SettingsScreen extends LinearLayout {
    enum Group {
        INPUT("输入与嘴型"), AVATAR("角色"), BACKGROUND("背景（前台全屏）"),
        MOTION("动作参数"), CAPTIONS("实时字幕气泡"), PERMISSIONS("权限"), RESET("重置");

        final String title;

        Group(String title) {
            this.title = title;
        }
    }

    private static final String[] NAVIGATION = {"输入", "画面", "字幕与应用"};
    private static final Group[][] PAGES = {
            {Group.INPUT},
            {Group.AVATAR, Group.BACKGROUND, Group.MOTION},
            {Group.CAPTIONS, Group.PERMISSIONS, Group.RESET}
    };

    final UiComponents ui;
    final Button preview;
    final Button cancel;
    final Button save;
    private final Consumer<UiTheme> onThemeChanged;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final Map<Group, LinearLayout> sections = new EnumMap<>(Group.class);
    private final int[] materialScroll = new int[NAVIGATION.length];
    private int couiScroll;
    private int page;
    private Button about;

    SettingsScreen(Context context, UiTheme theme, Consumer<UiTheme> onThemeChanged) {
        super(context);
        this.onThemeChanged = onThemeChanged;
        setOrientation(VERTICAL);
        ui = new UiComponents(context, theme);
        ui.screen(this);
        preview = ui.button("预览", UiComponents.Action.SECONDARY);
        cancel = ui.button("不保存", UiComponents.Action.TEXT);
        save = ui.button("保存", UiComponents.Action.PRIMARY);
        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        content = column();
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    LinearLayout section(Group group) {
        LinearLayout view = ui.section(group.title);
        sections.put(group, view);
        return view;
    }

    void setAbout(Button button) {
        about = button;
    }

    void refreshConfiguration() {
        rememberScroll();
        ui.apply(ui.theme());
        render();
    }

    boolean navigateBack() {
        if (ui.theme() == UiTheme.MATERIAL_3 && page != 0) {
            selectPage(0);
            return true;
        }
        return false;
    }

    void render() {
        UiTheme theme = ui.theme();
        UiComponents layout = new UiComponents(getContext(), theme);
        Configuration configuration = getResources().getConfiguration();
        boolean coui = theme == UiTheme.COLOR_OS;
        boolean rail = !coui && configuration.screenWidthDp >= 680 && configuration.fontScale <= 1.4f;
        boolean inlineActions = configuration.screenWidthDp >= 490 && configuration.fontScale <= 1.4f;

        removeAllViews();
        content.removeAllViews();
        addView(header(layout, coui, inlineActions), full(0));
        addView(stylePicker(layout), full(0));

        LinearLayout body = new LinearLayout(getContext());
        if (rail) body.addView(navigation(layout, true),
                new LinearLayout.LayoutParams(ui.dp(148), MATCH_PARENT));
        body.addView(detach(scroll), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1f));
        addView(body, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));
        if (!coui && !rail) addView(navigation(layout, false), full(0));

        int inset = coui ? 16 : 20;
        content.setPaddingRelative(ui.dp(inset), ui.dp(8), ui.dp(inset), ui.dp(16));
        for (Group group : coui ? Group.values() : PAGES[page]) {
            LinearLayout existing = sections.get(group);
            content.addView(existing, full(content.getChildCount() == 0 ? 0 : theme.cardGap));
        }
        if (coui || page == 2) content.addView(detach(about), full(8));
        int offset = coui ? couiScroll : materialScroll[page];
        scroll.post(() -> scroll.scrollTo(0, offset));
    }

    private LinearLayout header(UiComponents layout, boolean coui, boolean inline) {
        LinearLayout header = column();
        layout.toolbar(header);
        header.setPaddingRelative(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        LinearLayout bar = inline ? new LinearLayout(getContext()) : column();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = layout.title("设置");
        if (coui) title.setTextSize(36f);
        else title.setTextSize(26f);
        bar.addView(title, inline ? new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) : full(0));
        LinearLayout actions = new LinearLayout(getContext());
        actions.setGravity(Gravity.CENTER_VERTICAL);
        for (Button button : new Button[]{preview, cancel, save}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    WRAP_CONTENT, WRAP_CONTENT, inline ? 0f : 1f);
            if (actions.getChildCount() > 0) params.setMarginStart(ui.dp(6));
            actions.addView(detach(button), params);
        }
        bar.addView(actions, inline ? new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) : full(6));
        header.addView(bar, full(0));
        return header;
    }

    private LinearLayout stylePicker(UiComponents layout) {
        LinearLayout appearance = column();
        appearance.setPaddingRelative(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        appearance.addView(layout.text("界面风格", 14f, true), full(0));
        LinearLayout options = new LinearLayout(getContext());
        for (UiTheme theme : new UiTheme[]{UiTheme.COLOR_OS, UiTheme.MATERIAL_3}) {
            Button option = layout.button(theme.label, UiComponents.Action.SEGMENT);
            option.setSelected(theme == ui.theme());
            option.setOnClickListener(view -> selectTheme(theme));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
            if (options.getChildCount() > 0) params.setMarginStart(ui.dp(6));
            options.addView(option, params);
        }
        appearance.addView(options, full(4));
        return appearance;
    }

    private LinearLayout navigation(UiComponents layout, boolean vertical) {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(vertical ? VERTICAL : HORIZONTAL);
        layout.toolbar(bar);
        bar.setPaddingRelative(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
        int[] icons = {R.drawable.ic_settings_audio, R.drawable.ic_settings_scene, R.drawable.ic_settings_caption};
        for (int i = 0; i < NAVIGATION.length; i++) {
            int target = i;
            Button button = layout.button(NAVIGATION[i], UiComponents.Action.NAVIGATION);
            button.setSelected(page == i);
            layout.navigationIcon(button, icons[i]);
            button.setOnClickListener(view -> selectPage(target));
            bar.addView(button, vertical ? full(4)
                    : new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        }
        return bar;
    }

    private void selectTheme(UiTheme theme) {
        if (ui.theme() == theme) return;
        rememberScroll();
        ui.apply(theme);
        onThemeChanged.accept(theme);
        render();
    }

    private void selectPage(int target) {
        if (page == target) return;
        rememberScroll();
        page = target;
        render();
    }

    private void rememberScroll() {
        if (ui.theme() == UiTheme.COLOR_OS) couiScroll = scroll.getScrollY();
        else materialScroll[page] = scroll.getScrollY();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(VERTICAL);
        return layout;
    }

    private LinearLayout.LayoutParams full(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = ui.dp(top);
        return params;
    }

    private static View detach(View view) {
        if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
        return view;
    }
}
