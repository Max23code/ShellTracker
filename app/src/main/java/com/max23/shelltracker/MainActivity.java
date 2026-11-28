package com.max23.shelltracker;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.Stack;

public class MainActivity extends AppCompatActivity {

    // 弹位状态常量
    private static final int STATE_UNKNOWN = 0; // 未标记（空白轮廓）
    private static final int STATE_EMPTY = 1;   // 空弹（蓝色）
    private static final int STATE_LIVE = 2;    // 实弹（红色）

    private static final int MAX_ROUNDS = 8;    // 实弹 + 空弹 合计上限

    // 颜色常量（统一配色：蓝 #084E83，红 #D11F23）
    private static final int COLOR_LIVE = 0xFFD11F23;       // 实弹红
    private static final int COLOR_EMPTY = 0xFF084E83;      // 空弹蓝
    private static final int COLOR_BLANK_FILL = Color.WHITE;// 未装填填充
    private static final int COLOR_OUTLINE = 0xFFBDBDBD;    // 未装填轮廓
    private static final int COLOR_POINTER = 0xFFFFC107;    // 当前子弹黄框
    private static final int COLOR_PROB_HIGH = 0xFFD11F23;  // 概率 > 50% 红
    private static final int COLOR_PROB_LOW = 0xFF2E7D32;   // 概率 < 50% 绿
    private static final int COLOR_NUMBER = 0xFF9E9E9E;     // 格子编号灰
    private static final int COLOR_NUMBER_CURRENT = 0xFFF57F17; // 黄框格子编号

    // ===== 第一层：装填配置页 =====
    private LinearLayout configGrid;
    private SeekBar seekbarLive, seekbarEmpty;
    private TextView tvLiveFrac, tvEmptyFrac;
    private Button btnConfirm;

    // ===== 第二层：膛内状态页 =====
    private LinearLayout gridContainer;
    private TextView tvProb;
    private Button btnUndo, btnReload;

    // ===== 数据 =====
    private int totalLive = 0;    // 实弹总数
    private int totalEmpty = 0;   // 空弹总数
    private int shellCount = 0;   // 本轮弹位数 = totalLive + totalEmpty
    private int[] cellStates;     // 每个格子的状态
    private int pointer = 0;      // 黄框所在格子下标，等于 shellCount 表示全部已确定
    private Stack<int[]> historyStack; // 撤销栈，存 [index, oldState, oldPointer]

    private boolean seekGuard = false;   // 防止 setMax/setProgress 触发递归回调
    private boolean onConfigPage = true; // 当前所在页面

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }
        showConfigPage();
    }

    // ==================== 第一层：装填配置页 ====================

    private void showConfigPage() {
        onConfigPage = true;
        setContentView(R.layout.activity_main);

        configGrid = findViewById(R.id.config_grid);
        seekbarLive = findViewById(R.id.seekbar_live);
        seekbarEmpty = findViewById(R.id.seekbar_empty);
        tvLiveFrac = findViewById(R.id.tv_live_frac);
        tvEmptyFrac = findViewById(R.id.tv_empty_frac);
        btnConfirm = findViewById(R.id.btn_confirm);

        // 重新装填回到本页时回到 0/8 初始状态
        totalLive = 0;
        totalEmpty = 0;
        shellCount = 0;
        cellStates = null;
        historyStack = null;
        pointer = 0;

        seekGuard = true;
        try {
            seekbarLive.setMax(MAX_ROUNDS);
            seekbarEmpty.setMax(MAX_ROUNDS);
            seekbarLive.setProgress(0);
            seekbarEmpty.setProgress(0);
        } finally {
            seekGuard = false;
        }

        buildConfigGrid();
        setupConfigListeners();
        refreshConfigPage();
    }

    /** 8 个竖长方形预览格，横向排列 */
    private void buildConfigGrid() {
        configGrid.removeAllViews();
        for (int i = 0; i < MAX_ROUNDS; i++) {
            TextView cell = new TextView(this);
            cell.setGravity(Gravity.CENTER);
            cell.setTypeface(Typeface.DEFAULT_BOLD);
            cell.setTextSize(11);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            params.setMargins(dp(2), dp(2), dp(2), dp(2));
            cell.setLayoutParams(params);

            configGrid.addView(cell);
        }
    }

    private void setupConfigListeners() {
        seekbarLive.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (seekGuard) return;
                seekGuard = true;
                try {
                    totalLive = progress;
                    // 空弹上限 = 8 - 实弹，上限收缩时把空弹进度一起压下来
                    int emptyMax = MAX_ROUNDS - totalLive;
                    if (seekbarEmpty.getMax() != emptyMax) {
                        seekbarEmpty.setMax(emptyMax);
                        if (totalEmpty > emptyMax) {
                            totalEmpty = emptyMax;
                            seekbarEmpty.setProgress(emptyMax);
                        }
                    }
                } finally {
                    seekGuard = false;
                }
                refreshConfigPage();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekbarEmpty.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (seekGuard) return;
                seekGuard = true;
                try {
                    totalEmpty = progress;
                    // 实弹上限 = 8 - 空弹
                    int liveMax = MAX_ROUNDS - totalEmpty;
                    if (seekbarLive.getMax() != liveMax) {
                        seekbarLive.setMax(liveMax);
                        if (totalLive > liveMax) {
                            totalLive = liveMax;
                            seekbarLive.setProgress(liveMax);
                        }
                    }
                } finally {
                    seekGuard = false;
                }
                refreshConfigPage();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        btnConfirm.setOnClickListener(v -> confirmLoad());
    }

    /** 分数标签 + 预览格涂色 + 确认按钮可用性 */
    private void refreshConfigPage() {
        tvLiveFrac.setText(totalLive + "/" + (MAX_ROUNDS - totalEmpty));
        tvEmptyFrac.setText(totalEmpty + "/" + (MAX_ROUNDS - totalLive));
        btnConfirm.setEnabled(totalLive + totalEmpty > 0);

        // 实弹从左侧起涂红，空弹从右侧起涂蓝，中间留白。
        // 这样减少任一滑块时，恢复空白的正好是多出来的那几格，其余格子不会跳动。
        for (int i = 0; i < configGrid.getChildCount(); i++) {
            TextView cell = (TextView) configGrid.getChildAt(i);
            int fill;
            int stroke = COLOR_OUTLINE;
            if (i < totalLive) {
                fill = COLOR_LIVE;
                stroke = COLOR_LIVE;
            } else if (i >= MAX_ROUNDS - totalEmpty) {
                fill = COLOR_EMPTY;
                stroke = COLOR_EMPTY;
            } else {
                fill = COLOR_BLANK_FILL;
            }
            cell.setBackground(makeCellBg(fill, stroke, 1));
        }
    }

    private void confirmLoad() {
        if (totalLive + totalEmpty == 0) return;
        showStatePage();
    }

    // ==================== 第二层：膛内状态页 ====================

    private void showStatePage() {
        onConfigPage = false;
        setContentView(R.layout.page_state);

        tvProb = findViewById(R.id.tv_prob);
        gridContainer = findViewById(R.id.grid_container);
        btnUndo = findViewById(R.id.btn_undo);
        btnReload = findViewById(R.id.btn_reload);

        shellCount = totalLive + totalEmpty;
        cellStates = new int[shellCount];   // 默认全为 STATE_UNKNOWN(0)
        pointer = 0;                        // 黄框默认在第一格
        historyStack = new Stack<>();
        btnUndo.setEnabled(false);

        buildGrid();
        refreshAll();

        btnUndo.setOnClickListener(v -> undoLast());
        btnReload.setOnClickListener(v -> showConfigPage());
    }

    /** 每个格子 = 竖列（弹位方块 + 下方编号 #1 / #2 ...） */
    private void buildGrid() {
        gridContainer.removeAllViews();

        for (int i = 0; i < shellCount; i++) {
            final int index = i;

            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            colParams.setMargins(dp(3), dp(3), dp(3), dp(3));
            column.setLayoutParams(colParams);

            TextView cell = new TextView(this);
            cell.setGravity(Gravity.CENTER);
            cell.setTypeface(Typeface.DEFAULT_BOLD);
            cell.setTextSize(14);
            cell.setPadding(dp(1), dp(1), dp(1), dp(1));
            LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
            cell.setLayoutParams(cellParams);
            cell.setOnClickListener(v -> onCellClick(index));
            column.addView(cell);

            TextView number = new TextView(this);
            number.setGravity(Gravity.CENTER);
            number.setText("#" + (index + 1));
            number.setTextSize(11);
            number.setTextColor(COLOR_NUMBER);
            LinearLayout.LayoutParams numParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            numParams.topMargin = dp(4);
            number.setLayoutParams(numParams);
            column.addView(number);

            gridContainer.addView(column);
        }
    }

    private void onCellClick(int index) {
        if (cellStates == null || index < 0 || index >= cellStates.length) return;

        int oldState = cellStates[index];
        int newState = nextState(oldState);

        // 没有可切换的目标时不动作，也不写入撤销栈
        if (newState == oldState) return;

        historyStack.push(new int[]{index, oldState, pointer});
        btnUndo.setEnabled(true);
        cellStates[index] = newState;

        // 只有黄框所在格子被标记（空弹或实弹）时，黄框才往后推进
        if (index == pointer && newState != STATE_UNKNOWN) {
            advancePointer();
        }

        // 黄框推到末尾后用户又把某格点回空白：把黄框拉回第一个未标记格，
        // 否则顶部概率会停在"—"，而实际还有未确定的子弹
        if (pointer >= shellCount) {
            int first = firstUnmarked();
            if (first >= 0) {
                pointer = first;
            }
        }

        refreshAll();
    }

    /** 第一个未标记格下标，没有则返回 -1 */
    private int firstUnmarked() {
        for (int i = 0; i < shellCount; i++) {
            if (cellStates[i] == STATE_UNKNOWN) return i;
        }
        return -1;
    }

    /** 黄框往后找到下一个未标记的格子；全部标记完则 pointer = shellCount */
    private void advancePointer() {
        int i = pointer + 1;
        while (i < shellCount && cellStates[i] != STATE_UNKNOWN) {
            i++;
        }
        pointer = i;
    }

    /**
     * 按 未知 → 空弹 → 实弹 → 未知 的顺序循环切换。
     * 候选状态必然与当前状态不同，所以 countMarked(target) 不含本格，可直接比较。
     * 达到配置上限的类型自动跳过；三类都不可用时返回原状态，由调用方判定为"不动作"。
     */
    private int nextState(int current) {
        for (int step = 1; step <= 2; step++) {
            int candidate = (current + step) % 3;
            if (isStateAvailable(candidate)) {
                return candidate;
            }
        }
        return current;
    }

    private boolean isStateAvailable(int target) {
        if (target == STATE_UNKNOWN) return true;
        if (target == STATE_LIVE) return countMarked(STATE_LIVE) < totalLive;
        return countMarked(STATE_EMPTY) < totalEmpty;
    }

    /** 全量重绘：所有格子（含黄框、编号）+ 顶部概率行 */
    private void refreshAll() {
        for (int i = 0; i < gridContainer.getChildCount(); i++) {
            LinearLayout column = (LinearLayout) gridContainer.getChildAt(i);
            TextView cell = (TextView) column.getChildAt(0);
            TextView number = (TextView) column.getChildAt(1);

            applyCellStyle(cell, i);

            boolean isCurrent = (i == pointer);
            number.setTextColor(isCurrent ? COLOR_NUMBER_CURRENT : COLOR_NUMBER);
            number.setTypeface(isCurrent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        updateProbLine();
    }

    private void applyCellStyle(TextView cell, int index) {
        int state = cellStates[index];
        boolean isCurrent = (index == pointer);
        int stroke = isCurrent ? COLOR_POINTER : COLOR_OUTLINE;
        int strokeWidth = isCurrent ? 3 : 1;

        switch (state) {
            case STATE_LIVE:
                cell.setText("实弹");
                cell.setTextColor(Color.WHITE);
                cell.setBackground(makeCellBg(COLOR_LIVE,
                        isCurrent ? COLOR_POINTER : COLOR_LIVE, strokeWidth));
                break;
            case STATE_EMPTY:
                cell.setText("空弹");
                cell.setTextColor(Color.WHITE);
                cell.setBackground(makeCellBg(COLOR_EMPTY,
                        isCurrent ? COLOR_POINTER : COLOR_EMPTY, strokeWidth));
                break;
            case STATE_UNKNOWN:
            default:
                cell.setText(getProbabilityText());
                cell.setTextColor(getProbabilityColor());
                cell.setBackground(makeCellBg(COLOR_BLANK_FILL, stroke, strokeWidth));
                break;
        }
    }

    /** 顶部概率行：始终跟随黄框所在格子 */
    private void updateProbLine() {
        if (pointer >= shellCount) {
            tvProb.setText("当前概率：—");
            tvProb.setTextColor(Color.BLACK);
            return;
        }

        int state = cellStates[pointer];
        if (state == STATE_LIVE) {
            setProbText(100);
            return;
        }
        if (state == STATE_EMPTY) {
            setProbText(0);
            return;
        }

        int pct = poolProbability();
        if (pct < 0) {
            tvProb.setText("当前概率：—");
            tvProb.setTextColor(Color.BLACK);
        } else {
            setProbText(pct);
        }
    }

    private void setProbText(int pct) {
        tvProb.setText("当前概率：" + pct + "%");
        if (pct > 50) {
            tvProb.setTextColor(COLOR_PROB_HIGH);
        } else if (pct < 50) {
            tvProb.setTextColor(COLOR_PROB_LOW);
        } else {
            tvProb.setTextColor(Color.BLACK);
        }
    }

    /** 未标记格子的概率 = 剩余实弹数 ÷ 剩余未确定弹数；无法计算返回 -1 */
    private int poolProbability() {
        int unknown = countUnknown();
        if (unknown <= 0) return -1;
        return Math.round(countRemainingLive() * 100f / unknown);
    }

    private String getProbabilityText() {
        int pct = poolProbability();
        return pct < 0 ? "—" : pct + "%";
    }

    private int getProbabilityColor() {
        int pct = poolProbability();
        if (pct < 0) return Color.BLACK;
        if (pct > 50) return COLOR_PROB_HIGH;
        if (pct < 50) return COLOR_PROB_LOW;
        return Color.BLACK;
    }

    private int countMarked(int state) {
        int count = 0;
        for (int s : cellStates) {
            if (s == state) count++;
        }
        return count;
    }

    private int countRemainingLive() {
        return totalLive - countMarked(STATE_LIVE);
    }

    private int countUnknown() {
        return countMarked(STATE_UNKNOWN);
    }

    private void undoLast() {
        if (historyStack == null || historyStack.isEmpty()) return;

        int[] last = historyStack.pop();
        cellStates[last[0]] = last[1];
        pointer = last[2];   // 黄框位置一起回退

        refreshAll();
        btnUndo.setEnabled(!historyStack.isEmpty());
    }

    // ==================== 通用工具 ====================

    /** 生成"填充色 + 描边"的格子背景，未装填时只留轮廓 */
    private GradientDrawable makeCellBg(int fillColor, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setStroke(dp(strokeDp), strokeColor);
        drawable.setCornerRadius(dp(3));
        return drawable;
    }

    private int dp(int value) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return Math.round(value * dm.density);
    }

    // ==================== 返回键：状态页先回配置页 ====================

    @Override
    public void onBackPressed() {
        if (!onConfigPage) {
            showConfigPage();
            return;
        }
        super.onBackPressed();
    }
}
