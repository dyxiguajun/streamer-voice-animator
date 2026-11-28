package com.xglab.streamervoiceanimator;

enum UiTheme {
    COLOR_OS("oppo-coui", "OPPO ColorOS / COUI", 32, 650, 16, 18, 16, 12,
            new Palette(0xFFF2F5F5, 0xFFFFFFFF, 0xFF162526, 0xFF485D5E,
                    0xFF006B62, 0xFFFFFFFF, 0xFFCCEEE8, 0xFF06463F, 0xFFD4DFDD),
            new Palette(0xFF101718, 0xFF1B2627, 0xFFEBF5F3, 0xFFB7C9C6,
                    0xFF7DE1D3, 0xFF003830, 0xFF254A45, 0xFFBAF6EA, 0xFF3A4E4C)),
    ORIGIN_OS("vivo-originos", "vivo OriginOS", 32, 700, 16, 24, 18, 16,
            new Palette(0xFFF2F1FA, 0xFFFFFFFF, 0xFF25223A, 0xFF56536D,
                    0xFF4D47A3, 0xFFFFFFFF, 0xFFE5E2FA, 0xFF362C77, 0xFFDDD9EC),
            new Palette(0xFF161526, 0xFF262539, 0xFFF5F2FF, 0xFFC8C4DF,
                    0xFFC3BCFF, 0xFF2A215D, 0xFF3E365F, 0xFFE9E2FF, 0xFF494560)),
    HARMONY_OS("huawei-harmonyos", "华为 HarmonyOS", 30, 650, 20, 20, 16, 12,
            new Palette(0xFFF0F4FA, 0xFFFFFFFF, 0xFF15273D, 0xFF4C6076,
                    0xFF1457AA, 0xFFFFFFFF, 0xFFDCEBFD, 0xFF163F7D, 0xFFD5E0EE),
            new Palette(0xFF101827, 0xFF1D2A3B, 0xFFE9F2FF, 0xFFB8C9DF,
                    0xFF9FC8FF, 0xFF112F64, 0xFF263F64, 0xFFDAE9FF, 0xFF3D526F)),
    HYPER_OS("xiaomi-hyperos", "小米 HyperOS", 30, 700, 14, 20, 12, 8,
            new Palette(0xFFF6F3EF, 0xFFFFFEFC, 0xFF2A231D, 0xFF625448,
                    0xFFA03820, 0xFFFFFFFF, 0xFFF9DFD3, 0xFF752714, 0xFFE4D9CF),
            new Palette(0xFF1A1613, 0xFF2A231E, 0xFFFFF2E8, 0xFFD4C1B4,
                    0xFFFFAF98, 0xFF4F1C0E, 0xFF55332B, 0xFFFFE3D7, 0xFF5B483E)),
    MATERIAL_3("material-3", "Material 3", 32, 600, 999, 20, 16, 12,
            new Palette(0xFFF8F6FC, 0xFFF0ECF8, 0xFF231F31, 0xFF5C556A,
                    0xFF5B4597, 0xFFFFFFFF, 0xFFE9DEFF, 0xFF322360, 0xFFDBD2E7),
            new Palette(0xFF171421, 0xFF262232, 0xFFF4ECFF, 0xFFCFC4DF,
                    0xFFCFBEFF, 0xFF2D1B60, 0xFF423465, 0xFFF0E4FF, 0xFF514760)),
    LIQUID_GLASS("apple-liquid-glass", "Apple Liquid Glass", 32, 650, 999, 22, 16, 12,
            new Palette(0xFFF2F4F8, 0xFFFFFFFF, 0xFF202A3A, 0xFF4C5D72,
                    0xFF2156A4, 0xFFFFFFFF, 0xFFDCE9FB, 0xFF1C427B, 0xFFD5DEED),
            new Palette(0xFF111722, 0xFF202C3D, 0xFFEDF5FF, 0xFFB8C7DD,
                    0xFFA8CDFF, 0xFF142E58, 0xFF2C4165, 0xFFDFEBFF, 0xFF47556C));

    static final UiTheme DEFAULT = MATERIAL_3;

    final String id;
    final String label;
    final int titleSize;
    final int titleWeight;
    final int controlRadius;
    final int cardRadius;
    final int cardPadding;
    final int cardGap;
    private final Palette light;
    private final Palette dark;

    UiTheme(String id, String label, int titleSize, int titleWeight, int controlRadius,
            int cardRadius, int cardPadding, int cardGap, Palette light, Palette dark) {
        this.id = id;
        this.label = label;
        this.titleSize = titleSize;
        this.titleWeight = titleWeight;
        this.controlRadius = controlRadius;
        this.cardRadius = cardRadius;
        this.cardPadding = cardPadding;
        this.cardGap = cardGap;
        this.light = light;
        this.dark = dark;
    }

    Palette palette(boolean nightMode) {
        return nightMode ? dark : light;
    }

    static UiTheme fromId(String id) {
        for (UiTheme theme : values()) {
            if (theme.id.equals(id)) return theme;
        }
        return DEFAULT;
    }

    record Palette(int background, int surface, int text, int muted, int primary,
                   int onPrimary, int container, int onContainer, int outline) {}
}
