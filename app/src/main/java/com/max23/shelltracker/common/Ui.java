package com.max23.shelltracker.common;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;

/**
 * 视图工具 + 配色常量。
 * 只依赖 Android 框架，不含业务逻辑（common 层）。
 */
public final class Ui {

    // 颜色常量（统一配色：蓝 #084E83，红 #D11F23）
    public static final int COLOR_LIVE = 0xFFD11F23;       // 实弹红
    public static final int COLOR_EMPTY = 0xFF084E83;      // 空弹蓝
    public static final int COLOR_BLANK_FILL = Color.WHITE; // 未装填填充
    public static final int COLOR_OUTLINE = 0xFFBDBDBD;    // 未装填轮廓
    public static final int COLOR_POINTER = 0xFFFFC107;    // 当前子弹黄框
    public static final int COLOR_PROB_HIGH = 0xFFD11F23;  // 概率 > 50% 红
    public static final int COLOR_PROB_LOW = 0xFF2E7D32;   // 概率 < 50% 绿
    public static final int COLOR_NUMBER = 0xFF9E9E9E;     // 格子编号灰
    public static final int COLOR_NUMBER_CURRENT = 0xFFF57F17; // 黄框格子编号
    public static final int COLOR_DISABLED_TEXT = 0xFFBDBDBD; // 不可点格子的文字灰
    public static final int COLOR_DISABLED_LINE = 0xFFE0E0E0; // 不可点格子的描边浅灰

    private Ui() {
    }

    /** 生成"填充色 + 描边"的格子背景，未装填时只留轮廓 */
    public static GradientDrawable makeCellBg(Context context, int fillColor, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setStroke(dp(context, strokeDp), strokeColor);
        drawable.setCornerRadius(dp(context, 3));
        return drawable;
    }

    public static int dp(Context context, int value) {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        return Math.round(value * dm.density);
    }
}
