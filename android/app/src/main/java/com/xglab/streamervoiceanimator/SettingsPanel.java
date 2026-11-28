package com.xglab.streamervoiceanimator;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class SettingsPanel extends Dialog {
    final UiComponents ui;
    final ScrollView scroll;
    final Button preview;
    final Button cancel;
    final Button save;
    private final LinearLayout toolbar;
    private final TextView heading;
    private final LinearLayout actions;
    private final LinearLayout content;
    private final List<LinearLayout> rows = new ArrayList<>();

    SettingsPanel(Context context, UiTheme theme) {
        super(context);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        ui = new UiComponents(context, theme);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipToOutline(true);
        root.setFocusableInTouchMode(true);
        ui.page(root);

        toolbar = new LinearLayout(context);
        ui.toolbar(toolbar);
        toolbar.setPaddingRelative(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        heading = ui.title("设置");
        toolbar.addView(heading);

        actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        preview = ui.button("预览", UiComponents.Action.SECONDARY);
        cancel = ui.button("不保存", UiComponents.Action.TEXT);
        save = ui.button("保存", UiComponents.Action.PRIMARY);
        actions.addView(preview);
        actions.addView(cancel);
        actions.addView(save);
        toolbar.addView(actions);
        LinearLayout.LayoutParams toolbarParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        toolbarParams.setMargins(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        root.addView(toolbar, toolbarParams);

        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPaddingRelative(ui.dp(10), 0, ui.dp(10), ui.dp(14));
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));
        setContentView(root);
        root.requestFocus();

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setDimAmount(0.42f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
    }

    LinearLayout sectionRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.TOP);
        content.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        rows.add(row);
        return row;
    }

    LinearLayout section(LinearLayout row, String label, boolean inputPanel) {
        LinearLayout section = ui.section(label, inputPanel);
        row.addView(section, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return section;
    }

    void applyTheme(UiTheme theme) {
        ui.apply(theme);
        updateLayout();
    }

    @Override protected void onStart() {
        super.onStart();
        updateLayout();
    }

    private void updateLayout() {
        Configuration configuration = getContext().getResources().getConfiguration();
        int margin = configuration.screenWidthDp < 360 ? 8 : 12;
        int width = Math.min(760, configuration.screenWidthDp - 2 * margin);
        boolean inlineToolbar = width >= 490 && configuration.fontScale <= 1.4f;
        toolbar.setOrientation(inlineToolbar ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        heading.setLayoutParams(inlineToolbar
                ? new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                inlineToolbar ? WRAP_CONTENT : MATCH_PARENT, WRAP_CONTENT);
        actionParams.topMargin = inlineToolbar ? 0 : ui.dp(8);
        actions.setLayoutParams(actionParams);
        for (int i = 0; i < actions.getChildCount(); i++) {
            LinearLayout.LayoutParams params = inlineToolbar
                    ? new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1f);
            if (i > 0) params.setMarginStart(ui.dp(6));
            actions.getChildAt(i).setLayoutParams(params);
        }

        int gap = ui.dp(ui.theme().cardGap);
        boolean twoColumns = width >= 680 && configuration.fontScale <= 1.35f;
        for (LinearLayout row : rows) {
            boolean sideBySide = twoColumns && row.getChildCount() > 1;
            row.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            for (int i = 0; i < row.getChildCount(); i++) {
                LinearLayout.LayoutParams params = sideBySide
                        ? new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                        : new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
                params.bottomMargin = gap;
                if (sideBySide && i > 0) params.setMarginStart(gap);
                View section = row.getChildAt(i);
                section.setLayoutParams(params);
            }
        }

        Window window = getWindow();
        if (window != null) {
            window.setLayout(ui.dp(width), ui.dp(Math.round(configuration.screenHeightDp * 0.91f)));
        }
    }
}
