package com.xglab.streamervoiceanimator;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class UiComponents {
    enum Action { PRIMARY, SECONDARY, TEXT, DESTRUCTIVE, TOOLBAR, SEGMENT, MENU, NAVIGATION }

    private static final int[] DISABLED = {-android.R.attr.state_enabled};
    private static final int[] FOCUSED = {android.R.attr.state_focused};
    private static final int[] SELECTED = {android.R.attr.state_selected};
    private static final int[] FOCUSED_SELECTED = {android.R.attr.state_focused, android.R.attr.state_selected};
    private static final int[] CHECKED = {android.R.attr.state_checked};
    private static final int[] NORMAL = {};

    private final Context context;
    private final List<Runnable> styleUpdates = new ArrayList<>();
    private UiTheme theme;
    private UiTheme.Palette colors;
    private boolean dark;

    UiComponents(Context context, UiTheme theme) {
        this.context = context;
        apply(theme);
    }

    UiTheme theme() {
        return theme;
    }

    void apply(UiTheme theme) {
        this.theme = theme;
        dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        colors = theme.palette(dark);
        for (Runnable update : styleUpdates) update.run();
    }

    boolean isDark() {
        return dark;
    }

    void screen(View view) {
        bind(view, screen -> screen.setBackgroundColor(colors.background()));
    }

    void toolbar(View view) {
        bind(view, toolbar -> toolbar.setBackground(toolbarSurface()));
    }

    TextView title(String label) {
        TextView view = new TextView(context);
        view.setText(label);
        markHeading(view);
        return bind(view, title -> {
            title.setTextColor(colors.text());
            title.setTextSize(theme.titleSize);
            if (Build.VERSION.SDK_INT >= 28) {
                title.setTypeface(Typeface.create(Typeface.DEFAULT, theme.titleWeight, false));
            } else {
                title.setTypeface(Typeface.DEFAULT_BOLD);
            }
        });
    }

    TextView text(String label, float size, boolean muted) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return bind(view, text -> text.setTextColor(muted ? colors.muted() : colors.text()));
    }

    LinearLayout section(String label) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        TextView heading = text(label, 18f, false);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        markHeading(heading);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headingParams.bottomMargin = dp(8);
        card.addView(heading, headingParams);
        return bind(card, section -> {
            boolean coui = theme == UiTheme.COLOR_OS;
            heading.setVisibility(coui ? View.GONE : View.VISIBLE);
            int stroke = coui || theme == UiTheme.MATERIAL_3 ? 0 : colors.outline();
            section.setBackground(shape(colors.surface(), theme.cardRadius, stroke, 1));
            int padding = dp(theme.cardPadding);
            section.setPaddingRelative(padding, coui ? dp(8) : padding, padding, padding);
        });
    }

    LinearLayout preferenceGroup() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(shape(colors.surface(), theme.cardRadius, 0, 0));
        group.setClipToOutline(true);
        return group;
    }

    void preferenceDivider(LinearLayout group) {
        View divider = new View(context);
        divider.setBackgroundColor(colors.outline());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        params.setMarginStart(dp(theme.cardPadding));
        params.setMarginEnd(dp(theme.cardPadding));
        group.addView(divider, params);
    }

    Button preference(String label, String summary) {
        Button row = button(label, Action.MENU);
        row.setTextSize(16f);
        row.setTypeface(Typeface.DEFAULT);
        row.setMinimumHeight(dp(56));
        row.setPaddingRelative(dp(theme.cardPadding), dp(12), dp(theme.cardPadding), dp(12));
        if (summary != null) {
            SpannableString lines = new SpannableString(label + "\n" + summary);
            lines.setSpan(new RelativeSizeSpan(0.875f), label.length() + 1, lines.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            lines.setSpan(new ForegroundColorSpan(colors.muted()), label.length() + 1, lines.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setText(lines);
        }
        row.setTextColor(colors.text());
        return row;
    }

    ImageButton backButton() {
        ImageButton button = new ImageButton(context);
        button.setContentDescription("返回");
        button.setImageResource(R.drawable.ic_coui_back);
        button.setImageTintList(ColorStateList.valueOf(colors.text()));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        StateListDrawable states = new StateListDrawable();
        states.addState(FOCUSED, shape(colors.surface(), 24, colors.primary(), 2));
        states.addState(NORMAL, gradient(colors.surface(), colors.container(), 24, colors.outline(), 1));
        RippleDrawable circle = new RippleDrawable(ripple(colors.text()), states,
                shape(Color.WHITE, 24, 0, 0));
        button.setBackground(new InsetDrawable(circle, dp(4)));
        return button;
    }

    Button button(String label, Action action) {
        Button button = new Button(context);
        button.setText(label);
        button.setTextSize(14f);
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (action == Action.MENU) {
            button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            button.setCompoundDrawablePadding(dp(8));
        }
        return bind(button, control -> styleButton(control, action));
    }

    private void styleButton(Button button, Action action) {
        boolean couiRow = action == Action.MENU && theme == UiTheme.COLOR_OS;
        boolean selectable = action == Action.SEGMENT || action == Action.NAVIGATION;
        int fill = switch (action) {
            case PRIMARY -> colors.primary();
            case SECONDARY -> colors.container();
            case TEXT, DESTRUCTIVE, NAVIGATION -> Color.TRANSPARENT;
            case TOOLBAR, SEGMENT -> colors.surface();
            case MENU -> couiRow ? Color.TRANSPARENT : colors.surface();
        };
        int foreground = switch (action) {
            case PRIMARY -> colors.onPrimary();
            case SECONDARY -> colors.onContainer();
            case TEXT -> theme == UiTheme.COLOR_OS ? colors.text() : colors.primary();
            case DESTRUCTIVE -> dark ? 0xFFFFB4AB : 0xFF9E271D;
            case TOOLBAR, SEGMENT -> colors.text();
            case NAVIGATION -> colors.muted();
            case MENU -> couiRow ? colors.muted() : colors.text();
        };
        int radius = theme.controlRadius;
        int border = action == Action.SEGMENT || (action == Action.MENU && !couiRow)
                ? colors.outline() : 0;
        int focus = action == Action.PRIMARY ? colors.onPrimary() : colors.primary();
        StateListDrawable states = new StateListDrawable();
        states.addState(DISABLED, shape(colors.background(), radius, 0, 0));
        if (selectable) {
            states.addState(FOCUSED_SELECTED, shape(colors.container(), radius, focus, 2));
        }
        states.addState(FOCUSED, shape(fill, radius, focus, 2));
        if (selectable) {
            states.addState(SELECTED, shape(colors.container(), radius,
                    action == Action.SEGMENT ? colors.primary() : 0, 1));
        }
        states.addState(NORMAL, action == Action.TOOLBAR
                ? toolbarSurface() : shape(fill, radius, border, 1));
        button.setBackground(new RippleDrawable(ripple(foreground), states,
                shape(Color.WHITE, radius, 0, 0)));
        button.setTextColor(new ColorStateList(new int[][]{DISABLED, SELECTED, NORMAL},
                new int[]{colors.muted(), selectable
                        ? colors.onContainer() : foreground, foreground}));
        button.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
        if (action == Action.MENU) {
            int icon = couiRow ? R.drawable.ic_chevron_end : R.drawable.ic_expand_more;
            Drawable arrow = context.getDrawable(icon).mutate();
            arrow.setTint(colors.muted());
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, arrow, null);
        }
    }

    void navigationIcon(Button button, int icon) {
        Drawable drawable = context.getDrawable(icon).mutate();
        drawable.setTintList(new ColorStateList(new int[][]{SELECTED, NORMAL},
                new int[]{colors.onContainer(), colors.muted()}));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(null, drawable, null, null);
        button.setCompoundDrawablePadding(dp(4));
    }

    void divider(LinearLayout group) {
        if (group.getChildCount() <= 1) return;
        View line = new View(context);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        group.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        bind(line, divider -> {
            divider.setVisibility(theme == UiTheme.COLOR_OS ? View.VISIBLE : View.GONE);
            divider.setBackgroundColor(colors.outline());
        });
    }

    void fieldLayout(LinearLayout row, TextView label, View field) {
        bind(row, group -> {
            Configuration configuration = context.getResources().getConfiguration();
            boolean inline = theme == UiTheme.COLOR_OS && configuration.screenWidthDp >= 350
                    && configuration.fontScale <= 1.35f;
            group.setOrientation(inline ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            group.setGravity(Gravity.CENTER_VERTICAL);
            if (inline) {
                label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams value = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
                value.setMarginStart(dp(8));
                field.setLayoutParams(value);
            } else {
                label.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams value = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                value.topMargin = dp(4);
                field.setLayoutParams(value);
            }
            if (field instanceof Button button) {
                button.setGravity((inline ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
            }
        });
    }

    void input(EditText input) {
        input.setMinimumHeight(dp(48));
        input.setTextSize(16f);
        bind(input, field -> {
            int radius = Math.min(theme.controlRadius, theme.cardRadius);
            StateListDrawable states = new StateListDrawable();
            states.addState(FOCUSED, shape(colors.background(), radius, colors.primary(), 2));
            states.addState(NORMAL, shape(colors.background(), radius, colors.outline(), 1));
            field.setBackground(states);
            field.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
            field.setTextColor(colors.text());
            field.setHintTextColor(colors.muted());
            field.setHighlightColor(colors.container());
            if (Build.VERSION.SDK_INT >= 29 && field.getTextCursorDrawable() != null) {
                field.getTextCursorDrawable().mutate().setTint(colors.primary());
            }
        });
    }

    void toggle(Switch control) {
        control.setTextSize(16f);
        control.setMinimumHeight(dp(48));
        control.setSwitchPadding(dp(12));
        bind(control, view -> {
            view.setTextColor(colors.text());
            view.setSwitchMinWidth(dp(theme == UiTheme.COLOR_OS ? 42 : 52));
            view.setThumbTintList(checkedColors(colors.primary(), colors.muted()));
            view.setTrackTintList(checkedColors(colors.primary(), colors.muted()));
            StateListDrawable focus = new StateListDrawable();
            focus.addState(FOCUSED, shape(Color.TRANSPARENT, theme.controlRadius, colors.primary(), 2));
            view.setBackground(new RippleDrawable(ripple(colors.primary()), focus,
                    shape(Color.WHITE, theme.controlRadius, 0, 0)));
            view.setPaddingRelative(dp(4), dp(4), dp(4), dp(4));
        });
    }

    void slider(SeekBar view) {
        view.setMinimumHeight(dp(48));
        bind(view, slider -> {
            int trackHeight = theme == UiTheme.COLOR_OS ? 4 : 8;
            GradientDrawable inactive = shape(mix(colors.outline(), colors.muted(), 0.21f),
                    trackHeight, 0, 0);
            GradientDrawable active = shape(colors.primary(), trackHeight, 0, 0);
            LayerDrawable layers = new LayerDrawable(new Drawable[]{inactive,
                    new ClipDrawable(active, Gravity.START, ClipDrawable.HORIZONTAL)});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                layers.setLayerHeight(i, dp(trackHeight));
                layers.setLayerGravity(i, Gravity.FILL_HORIZONTAL | Gravity.CENTER_VERTICAL);
            }
            slider.setProgressDrawable(layers);
            int thumbSize = theme == UiTheme.COLOR_OS ? 16 : 20;
            GradientDrawable thumb = shape(colors.primary(), thumbSize, 0, 0);
            thumb.setSize(dp(thumbSize), dp(thumbSize));
            slider.setThumb(thumb);
            slider.setThumbTintList(null);
            slider.setPaddingRelative(dp(12), 0, dp(12), 0);
            slider.setBackgroundTintList(ColorStateList.valueOf(colors.primary()));
        });
    }

    void progress(ProgressBar view) {
        bind(view, progress -> {
            progress.setProgressTintList(ColorStateList.valueOf(colors.primary()));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(colors.outline()));
        });
    }

    void meter(LevelMeterView view) {
        bind(view, meter -> meter.setPalette(colors));
    }

    AlertDialog.Builder alert(String title) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
        return builder.setTitle(title);
    }

    void show(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new InsetDrawable(
                    shape(colors.surface(), theme.cardRadius, colors.outline(), 1), dp(12)));
        }
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextColor(colors.text());
        Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (positive != null) positive.setTextColor(colors.primary());
        if (negative != null) negative.setTextColor(colors.primary());
        if (dialog.getListView() != null) {
            dialog.getListView().setDivider(null);
            dialog.getListView().setSelector(new RippleDrawable(ripple(colors.primary()), null,
                    shape(Color.WHITE, 0, 0, 0)));
        }
    }

    void choose(String title, String[] labels, int selected, IntConsumer onSelect) {
        AlertDialog.Builder builder = alert(title);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                builder.getContext(), android.R.layout.simple_list_item_single_choice, labels) {
            @Override public View getView(int position, View view, ViewGroup parent) {
                CheckedTextView option = (CheckedTextView) super.getView(position, view, parent);
                option.setTextColor(colors.text());
                option.setCheckMarkTintList(ColorStateList.valueOf(colors.primary()));
                if (view == null) {
                    option.setSingleLine(false);
                    option.setMinimumHeight(dp(52));
                    option.setPaddingRelative(dp(20), dp(8), dp(20), dp(8));
                    option.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                return option;
            }
        };
        show(builder.setSingleChoiceItems(adapter, selected, (dialog, which) -> {
            dialog.dismiss();
            onSelect.accept(which);
        }).setNegativeButton("取消", null));
    }

    private Drawable toolbarSurface() {
        return switch (theme) {
            case COLOR_OS -> shape(colors.surface(), theme.cardRadius, colors.outline(), 1);
            case ORIGIN_OS -> shape(mix(colors.surface(), colors.container(), 0.55f),
                    theme.cardRadius, colors.outline(), 1);
            case HARMONY_OS -> gradient(colors.surface(), mix(colors.surface(), colors.container(), 0.6f),
                    theme.cardRadius, colors.outline(), 1);
            case HYPER_OS -> shape(colors.surface(), theme.controlRadius, colors.outline(), 1);
            case MATERIAL_3 -> shape(colors.surface(), theme.cardRadius, 0, 0);
            case LIQUID_GLASS -> gradient(mix(colors.surface(), Color.WHITE, dark ? 0.08f : 0.35f),
                    mix(colors.surface(), colors.container(), 0.65f), 28, colors.outline(), 1);
        };
    }

    private GradientDrawable shape(int fill, int radius, int stroke, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(strokeWidth), stroke);
        return drawable;
    }

    private GradientDrawable gradient(int start, int end, int radius, int stroke, int strokeWidth) {
        GradientDrawable drawable = shape(start, radius, stroke, strokeWidth);
        drawable.setOrientation(GradientDrawable.Orientation.TL_BR);
        drawable.setColors(new int[]{start, end});
        return drawable;
    }

    private static ColorStateList checkedColors(int checked, int normal) {
        return new ColorStateList(new int[][]{CHECKED, NORMAL}, new int[]{checked, normal});
    }

    private static ColorStateList ripple(int color) {
        return ColorStateList.valueOf((color & 0x00FFFFFF) | 0x29000000);
    }

    private static int mix(int first, int second, float weight) {
        return Color.rgb(
                Math.round(Color.red(first) + (Color.red(second) - Color.red(first)) * weight),
                Math.round(Color.green(first) + (Color.green(second) - Color.green(first)) * weight),
                Math.round(Color.blue(first) + (Color.blue(second) - Color.blue(first)) * weight));
    }


    private static void markHeading(View view) {
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    private <T extends View> T bind(T view, Consumer<T> renderer) {
        Runnable update = () -> renderer.accept(view);
        styleUpdates.add(update);
        update.run();
        return view;
    }

    int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
