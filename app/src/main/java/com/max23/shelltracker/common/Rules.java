package com.max23.shelltracker.common;

/**
 * 领域常量：弹位状态 + 装填上限。
 * 纯常量，不依赖任何业务模块（common 层）。
 */
public final class Rules {

    // 弹位状态常量
    public static final int STATE_UNKNOWN = 0; // 未标记（空白轮廓）
    public static final int STATE_EMPTY = 1;   // 空弹（蓝色）
    public static final int STATE_LIVE = 2;    // 实弹（红色）

    public static final int MAX_ROUNDS = 10;   // 实弹 + 空弹 合计上限（游戏真实设定）

    private Rules() {
    }
}
