package com.xglab.streamervoiceanimator;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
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
        MOTION("动作参数"), CAPTIONS("实时字幕气泡"), PERMISSIONS("权限"), RESET("重置"),
        APPEARANCE("界面风格");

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
    private final Map<Group, Integer> couiDetailScroll = new EnumMap<>(Group.class);
    private int couiOverviewScroll;
    private Group couiPage;
    private int renderGeneration;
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
        if (ui.theme() == UiTheme.COLOR_OS && couiPage != null) {
            openCouiPage(null);
            return true;
        }
        if (ui.theme() == UiTheme.MATERIAL_3 && page != 0) {
            selectPage(0);
            return true;
        }
        return false;
    }

    void render() {
        UiComponents layout = new UiComponents(getContext(), ui.theme());
        removeAllViews();
        content.removeAllViews();
        int offset = ui.theme() == UiTheme.COLOR_OS ? renderCoui(layout) : renderMaterial(layout);
        int generation = ++renderGeneration;
        scroll.post(() -> {
            if (generation == renderGeneration) scroll.scrollTo(0, offset);
        });
    }

    private int renderCoui(UiComponents layout) {
        int width = getResources().getConfiguration().screenWidthDp;
        int inset = ui.dp(Math.max(16, (width - 660) / 2));
        LinearLayout header = new LinearLayout(getContext());
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPaddingRelative(Math.max(0, inset - ui.dp(4)), ui.dp(6), inset, ui.dp(10));
        ImageButton back = layout.backButton();
        back.setOnClickListener(view -> {
            if (!navigateBack()) cancel.performClick();
        });
        header.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = layout.title(couiPage == null ? "设置" : couiPage.title);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
        titleParams.setMarginStart(ui.dp(8));
        header.addView(title, titleParams);
        addView(header, full(0));

        content.setPaddingRelative(inset, ui.dp(4), inset, ui.dp(16));
        if (couiPage == null) {
            buildCouiOverview(layout);
        } else if (couiPage == Group.APPEARANCE) {
            content.addView(couiThemeChoices(layout), full(0));
        } else {
            content.addView(sections.get(couiPage), full(0));
        }
        addView(detach(scroll), new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));

        LinearLayout footer = actions(false);
        footer.setPaddingRelative(inset, ui.dp(4), inset, ui.dp(6));
        addView(footer, full(0));
        return couiPage == null ? couiOverviewScroll : couiDetailScroll.getOrDefault(couiPage, 0);
    }

    private void buildCouiOverview(UiComponents layout) {
        LinearLayout features = layout.preferenceGroup();
        addPreference(layout, features, Group.INPUT.title, null, () -> openCouiPage(Group.INPUT));
        addPreference(layout, features, Group.AVATAR.title, "大小、不透明度和镜像",
                () -> openCouiPage(Group.AVATAR));
        addPreference(layout, features, "背景", null, () -> openCouiPage(Group.BACKGROUND));
        addPreference(layout, features, Group.MOTION.title, null, () -> openCouiPage(Group.MOTION));
        addPreference(layout, features, Group.CAPTIONS.title, "识别语言和气泡样式",
                () -> openCouiPage(Group.CAPTIONS));
        content.addView(features, full(0));

        LinearLayout appearance = layout.preferenceGroup();
        addPreference(layout, appearance, Group.APPEARANCE.title, ui.theme().label,
                () -> openCouiPage(Group.APPEARANCE));
        content.addView(appearance, full(ui.theme().cardGap));

        LinearLayout app = layout.preferenceGroup();
        addPreference(layout, app, Group.PERMISSIONS.title, null, () -> openCouiPage(Group.PERMISSIONS));
        addPreference(layout, app, Group.RESET.title, null, () -> openCouiPage(Group.RESET));
        addPreference(layout, app, "关于作者", null, about::performClick);
        content.addView(app, full(ui.theme().cardGap));
    }

    private void addPreference(UiComponents layout, LinearLayout group, String label,
                               String summary, Runnable action) {
        if (group.getChildCount() > 0) layout.preferenceDivider(group);
        Button entry = layout.preference(label, summary);
        entry.setOnClickListener(view -> action.run());
        group.addView(entry, full(0));
    }

    private LinearLayout couiThemeChoices(UiComponents layout) {
        LinearLayout card = layout.preferenceGroup();
        RadioGroup choices = new RadioGroup(getContext());
        choices.setOrientation(VERTICAL);
        RadioButton coui = themeOption(layout, UiTheme.COLOR_OS);
        RadioButton material = themeOption(layout, UiTheme.MATERIAL_3);
        choices.addView(coui, new RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        layout.preferenceDivider(choices);
        choices.addView(material, new RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        choices.check(coui.getId());
        choices.setOnCheckedChangeListener((group, id) -> {
            if (id == material.getId()) selectTheme(UiTheme.MATERIAL_3);
        });
        card.addView(choices, full(0));
        return card;
    }

    private RadioButton themeOption(UiComponents layout, UiTheme theme) {
        RadioButton button = new RadioButton(getContext());
        button.setId(View.generateViewId());
        button.setText(theme.label);
        button.setTextSize(16f);
        UiTheme.Palette colors = UiTheme.COLOR_OS.palette(layout.isDark());
        button.setTextColor(colors.text());
        button.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{colors.primary(), colors.muted()}));
        button.setMinimumHeight(ui.dp(56));
        button.setPaddingRelative(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        return button;
    }

    private int renderMaterial(UiComponents layout) {
        Configuration configuration = getResources().getConfiguration();
        boolean rail = configuration.screenWidthDp >= 680 && configuration.fontScale <= 1.4f;
        boolean inline = configuration.screenWidthDp >= 490 && configuration.fontScale <= 1.4f;
        addView(materialHeader(layout, inline), full(0));
        addView(stylePicker(layout), full(0));

        LinearLayout body = new LinearLayout(getContext());
        if (rail) body.addView(navigation(layout, true),
                new LinearLayout.LayoutParams(ui.dp(148), MATCH_PARENT));
        body.addView(detach(scroll), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1f));
        addView(body, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));
        if (!rail) addView(navigation(layout, false), full(0));

        content.setPaddingRelative(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(16));
        for (Group group : PAGES[page]) {
            content.addView(sections.get(group), full(content.getChildCount() == 0 ? 0 : ui.theme().cardGap));
        }
        if (page == 2) content.addView(detach(about), full(8));
        return materialScroll[page];
    }

    private LinearLayout materialHeader(UiComponents layout, boolean inline) {
        LinearLayout header = inline ? new LinearLayout(getContext()) : column();
        layout.toolbar(header);
        header.setPaddingRelative(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = layout.title("设置");
        title.setTextSize(26f);
        header.addView(title, inline ? new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) : full(0));
        header.addView(actions(inline), inline ? new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT) : full(6));
        return header;
    }

    private LinearLayout actions(boolean inline) {
        LinearLayout actions = new LinearLayout(getContext());
        actions.setGravity(Gravity.CENTER_VERTICAL);
        for (Button button : new Button[]{preview, cancel, save}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    WRAP_CONTENT, WRAP_CONTENT, inline ? 0f : 1f);
            if (actions.getChildCount() > 0) params.setMarginStart(ui.dp(6));
            actions.addView(detach(button), params);
        }
        return actions;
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
        couiPage = null;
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

    private void openCouiPage(Group destination) {
        rememberScroll();
        couiPage = destination;
        render();
    }

    private void rememberScroll() {
        int offset = scroll.getScrollY();
        if (ui.theme() != UiTheme.COLOR_OS) {
            materialScroll[page] = offset;
        } else if (couiPage == null) {
            couiOverviewScroll = offset;
        } else {
            couiDetailScroll.put(couiPage, offset);
        }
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
