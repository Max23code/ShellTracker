package com.max23.shelltracker;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import static com.max23.shelltracker.common.Rules.MAX_ROUNDS;
import static com.max23.shelltracker.common.Rules.STATE_EMPTY;
import static com.max23.shelltracker.common.Rules.STATE_LIVE;
import static com.max23.shelltracker.common.Rules.STATE_UNKNOWN;
import static com.max23.shelltracker.common.Ui.COLOR_BLANK_FILL;
import static com.max23.shelltracker.common.Ui.COLOR_DISABLED_LINE;
import static com.max23.shelltracker.common.Ui.COLOR_DISABLED_TEXT;
import static com.max23.shelltracker.common.Ui.COLOR_EMPTY;
import static com.max23.shelltracker.common.Ui.COLOR_LIVE;
import static com.max23.shelltracker.common.Ui.COLOR_NUMBER;
import static com.max23.shelltracker.common.Ui.COLOR_NUMBER_CURRENT;
import static com.max23.shelltracker.common.Ui.COLOR_OUTLINE;
import static com.max23.shelltracker.common.Ui.COLOR_POINTER;
import static com.max23.shelltracker.common.Ui.COLOR_PROB_HIGH;
import static com.max23.shelltracker.common.Ui.COLOR_PROB_LOW;
import static com.max23.shelltracker.common.Ui.dp;
import static com.max23.shelltracker.common.Ui.makeCellBg;


public class MainActivity extends AppCompatActivity {

    // ===== 第一层：装填配置页 =====
    /** 两列格子的容器（左=实弹红，右=空弹蓝） */
    private LinearLayout pickerColumns;
    /** 左列（实弹）11 个格子，下标 0..10，对应数量 0..10 */
    private final java.util.List<TextView> liveCells = new java.util.ArrayList<>();
    /** 右列（空弹）11 个格子，下标 0..10，对应数量 0..10 */
    private final java.util.List<TextView> emptyCells = new java.util.ArrayList<>();
    /** 当前已选的实弹 / 空弹数量（-1 表示尚未选择该列） */
    private int pickedLive = -1;
    private int pickedEmpty = -1;
    private TextView tvLiveFrac, tvEmptyFrac;
    private Button btnConfirm;

    // ===== 第二层：膛内状态页 =====
    private LinearLayout gridContainer;
    private TextView tvProb;
    /** 标题右侧的实时弹药统计：[x实,x空]剩余数量/总数 */
    private TextView tvStat;
    private Button btnUndo, btnReload;

    // ===== 数据 =====
    private int totalLive = 0;    // 实弹总数
    private int totalEmpty = 0;   // 空弹总数
    private int shellCount = 0;   // 本轮弹位数 = totalLive + totalEmpty
    private int[] cellStates;     // 每个格子的类型：UNKNOWN / EMPTY / LIVE
    /**
     * 每个格子是否已「确认击发」（100% 不透明度）。
     * 仅在 cellStates[i] != STATE_UNKNOWN 时有意义：
     *   false = 50% 半透明（预填 / 待确认）
     *   true  = 100% 实心（已确认，锁死）
     */
    private boolean[] cellConfirmed;
    /** 指针所在格子下标（始终指向第一个未确认的格子；等于 shellCount 表示全部确定） */
    private int pointer = 0;
    // 撤销栈（手写，避开泛型）：
    // 每条记录 = [index, oldState, oldConfirmed(0/1), oldPointer]
    private int[][] undoLog = new int[0][];
    private int undoTop = 0;   // 栈内元素个数

    private boolean onConfigPage = true; // 当前所在页面

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }
        // targetSdk 33+ 起 Activity.onBackPressed() 已废弃，
        // 统一走 OnBackPressedDispatcher（AppCompat 1.6+ 内置支持）。
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!onConfigPage) {
                    // 状态页：彻底吞掉返回（物理键与侧滑手势都走这里），
                    // 唯一出口是点「重新装弹」按钮
                    return;
                }
                // 已在配置页：交回系统默认行为（退出）
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        });
        showConfigPage();
    }

    // ==================== 第一层：装填配置页 ====================

    private void showConfigPage() {
        onConfigPage = true;
        setContentView(R.layout.activity_main);

        pickerColumns = findViewById(R.id.picker_columns);
        tvLiveFrac = findViewById(R.id.tv_live_frac);
        tvEmptyFrac = findViewById(R.id.tv_empty_frac);
        btnConfirm = findViewById(R.id.btn_confirm);

        // 重新装填回到本页时重置所有状态
        totalLive = 0;
        totalEmpty = 0;
        shellCount = 0;
        cellStates = null;
        undoLog = new int[0][];
        undoTop = 0;
        pointer = 0;
        pickedLive = -1;
        pickedEmpty = -1;

        buildPickerColumns();
        btnConfirm.setOnClickListener(v -> confirmLoad());
        refreshConfigPage();
    }

    /**
     * 构建两列格子选择器（issue #2）。
     * 左列：实弹（红），右列：空弹（蓝）。
     * 每列 11 格，从下往上数 0..10。
     */
    private void buildPickerColumns() {
        pickerColumns.removeAllViews();
        liveCells.clear();
        emptyCells.clear();

        pickerColumns.addView(buildOneColumn(true));
        pickerColumns.addView(buildOneColumn(false));
    }

    /**
     * 生成一列（11 格，视觉上自下而上 0..10）。
     *
     * 关键约定：
     *   cells.get(i) 一定对应「数字 i」的格子；
     *   显示时把 i 大的排在上面、i 小的排在下面（0 在最底部）。
     *
     * 实现方式：先按 0..10 顺序建好每一行，再倒序插进 column，
     * 这样数组下标与数字严格一致，同时视觉上 0 在底部。
     *
     * @param isLive true=实弹红列，false=空弹蓝列
     */
    private LinearLayout buildOneColumn(final boolean isLive) {
        final java.util.List<TextView> cells = isLive ? liveCells : emptyCells;

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        colParams.setMargins(dp(this, 6), 0, dp(this, 6), 0);
        column.setLayoutParams(colParams);

        // 按数字 0..10 顺序创建，保证 cells.get(n) 就是数字 n
        for (int n = 0; n <= MAX_ROUNDS; n++) {
            final int value = n;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
            rowParams.setMargins(0, dp(this, 1), 0, dp(this, 1));
            row.setLayoutParams(rowParams);

            // 单一序号：只显示在格子里，不再另加左侧数字
            TextView cell = new TextView(this);
            cell.setGravity(Gravity.CENTER);
            cell.setTypeface(Typeface.DEFAULT_BOLD);
            cell.setTextSize(13);
            cell.setText(String.valueOf(n));
            LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT);
            cell.setLayoutParams(cellParams);
            cell.setOnClickListener(v -> onPickerCellClick(isLive, value));
            row.addView(cell);

            // 倒序插入：n 越大越靠前（顶部），n=0 最后插入 -> 位于最底部
            column.addView(row, 0);
            cells.add(cell);
        }
        return column;
    }

    /**
     * 点击某列第 value 格 -> 该列数量设为 value。
     *
     * 约束：
     *   - 两列总数不超过 MAX_ROUNDS；
     *   - value = 0 永远可点（相当于清零）。
     */
    private void onPickerCellClick(boolean isLive, int value) {
        int otherPicked = isLive ? pickedEmpty : pickedLive;

        // 超过「剩余可分配数量」的格子不可点；0 永远放行
        if (value > 0) {
            int budget = (otherPicked >= 0) ? MAX_ROUNDS - otherPicked : MAX_ROUNDS;
            if (value > budget) return;
        }

        if (isLive) {
            pickedLive = value;
            totalLive = value;
        } else {
            pickedEmpty = value;
            totalEmpty = value;
        }

        refreshConfigPage();
    }

    /** 刷新两列格子的配色、禁用状态、数量标签与确认按钮 */
    private void refreshConfigPage() {
        // 数量标签
        tvLiveFrac.setText("实弹 " + Math.max(0, pickedLive));
        tvEmptyFrac.setText("空弹 " + Math.max(0, pickedEmpty));
        btnConfirm.setEnabled(totalLive + totalEmpty > 0);

        // 两列各自的可选上限
        int liveLimit = (pickedEmpty >= 0) ? MAX_ROUNDS - pickedEmpty : MAX_ROUNDS;
        int emptyLimit = (pickedLive >= 0) ? MAX_ROUNDS - pickedLive : MAX_ROUNDS;

        applyPickerColumn(liveCells, true, pickedLive, liveLimit);
        applyPickerColumn(emptyCells, false, pickedEmpty, emptyLimit);
    }

    /**
     * 给一列格子涂色。
     *
     * 规则：
     *   - 数字 1..picked 的格子涂满色（已占用量）；
     *   - 数字 0 永远可点（清零）；
     *   - 数字 > limit 的格子变灰且不可点。
     *
     * cells.get(i) 的 i 就是该格显示的数字。
     *
     * @param cells   该列所有格子（下标即数字）
     * @param isLive  true=红列，false=蓝列
     * @param picked  已选数量（-1 表示未选）
     * @param limit   本列可点的最大数字（受另一列限制）
     */
    private void applyPickerColumn(java.util.List<TextView> cells, boolean isLive,
                                   int picked, int limit) {
        int color = isLive ? COLOR_LIVE : COLOR_EMPTY;

        for (int i = 0; i < cells.size(); i++) {
            TextView cell = cells.get(i);

            // 0 永远可点；其余受 limit 限制
            boolean selectable = (i == 0) || (i <= limit);

            if (picked >= 1 && i >= 1 && i <= picked) {
                // 已占用：实心满色 + 白字
                cell.setTextColor(Color.WHITE);
                cell.setBackground(makeCellBg(this, color, color, 1));
            } else {
                // 未占用：白底 + 彩色描边
                cell.setTextColor(selectable ? color : COLOR_DISABLED_TEXT);
                cell.setBackground(makeCellBg(this, COLOR_BLANK_FILL,
                        selectable ? color : COLOR_DISABLED_LINE, 1));
            }

            cell.setAlpha(selectable ? 1.0f : 0.35f);
            cell.setEnabled(selectable);
            cell.setClickable(selectable);
        }
    }

    private void confirmLoad() {
        if (totalLive + totalEmpty == 0) return;
        if (totalLive + totalEmpty > MAX_ROUNDS) return;
        showStatePage();
    }

    // ==================== 第二层：膛内状态页 ====================

    private void showStatePage() {
        onConfigPage = false;
        setContentView(R.layout.page_state);

        tvProb = findViewById(R.id.tv_prob);
        tvStat = findViewById(R.id.tv_stat);
        gridContainer = findViewById(R.id.grid_container);
        btnUndo = findViewById(R.id.btn_undo);
        btnReload = findViewById(R.id.btn_reload);

        shellCount = totalLive + totalEmpty;
        cellStates = new int[shellCount];        // 默认全为 STATE_UNKNOWN(0)
        cellConfirmed = new boolean[shellCount]; // 默认全为 false
        pointer = 0;                             // 指针默认在第一格
        undoLog = new int[Math.max(8, shellCount * 6)][];
        undoTop = 0;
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
            colParams.setMargins(dp(this, 3), dp(this, 3), dp(this, 3), dp(this, 3));
            column.setLayoutParams(colParams);

            TextView cell = new TextView(this);
            cell.setGravity(Gravity.CENTER);
            cell.setTypeface(Typeface.DEFAULT_BOLD);
            cell.setTextSize(14);
            cell.setPadding(dp(this, 1), dp(this, 1), dp(this, 1), dp(this, 1));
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
            numParams.topMargin = dp(this, 4);
            number.setLayoutParams(numParams);
            column.addView(number);

            gridContainer.addView(column);
        }
    }

    /** 该格是否因「隔格锁死」而不可操作（指针之前、且与指针之间至少隔一格） */
    private boolean isLocked(int index) {
        return index < pointer - 1;
    }

    /** 指针之后（不含指针）的格子 = 预填区 */
    private boolean isPreFillZone(int index) {
        return index > pointer;
    }

    /**
     * 点击格子的总入口，按规则分派：
     *  - 锁死格（隔格）            -> 忽略
     *  - 指针所在的未知格          -> 循环：未知 -> 实50% -> 空50% -> 实50% ...
     *  - 指针所在的 50% 格         -> 确认击发：变 100% + 指针步进
     *  - 指针所在的 100% 格        -> 理论上不会出现，忽略
     *  - 紧邻指针前一格（可改）    -> 100% 时重置为未知；50% 时切换颜色/重置
     *  - 指针之后的预填区          -> 50% 循环切换（未知 -> 实50% -> 空50% -> 未知）
     */
    /**
     * 统一的点击入口。
     *
     * 全部格子共用同一套三态循环：未知 -> 实弹(红) -> 空弹(蓝) -> 未知 -> ...
     *
     * 区别只在「透明度」与「是否推进指针」：
     *   - 指针所在格：100% 实心，点击后指针自动前进到下一格
     *   - 紧邻指针前一格：保持原透明度，可继续循环修改，指针不动
     *   - 预填区（指针之后）：50% 半透明，指针不动
     *   - 更早的格子：锁死，不可点
     */
    private void onCellClick(int index) {
        if (cellStates == null || index < 0 || index >= cellStates.length) return;

        int oldState = cellStates[index];
        boolean oldConfirmed = cellConfirmed[index];
        int oldPointer = pointer;

        if (isLocked(index)) {
            return; // 隔格锁死，不响应
        }

        boolean isPointerCell = (index == pointer);
        boolean isPreFill = (index > pointer);

        // ===== 特例：指针选中「50% 预填格」-> 直接转正为 100% 并前进 =====
        // 这是「预填转正 / 确认击发」，不进入三态循环。
        if (isPointerCell && oldState != STATE_UNKNOWN && !oldConfirmed) {
            cellConfirmed[index] = true;   // 50% -> 100%
            advancePointerAfterConfirm(index);
            pushUndo(index, oldState, 0, oldPointer);
            btnUndo.setEnabled(true);
            refreshAll();
            return;
        }

        // ===== 统一三态循环：未知 -> 红 -> 蓝 -> 未知 =====
        int target;
        if (oldState == STATE_UNKNOWN) {
            target = STATE_LIVE;           // 未知 -> 红
        } else if (oldState == STATE_LIVE) {
            target = STATE_EMPTY;          // 红 -> 蓝
        } else {
            target = STATE_UNKNOWN;        // 蓝 -> 未知
        }

        // 目标类型已达上限时，跳过它继续往后走（避免超出装填配置）
        if (target != STATE_UNKNOWN && !isStateAvailable(target)) {
            if (target == STATE_LIVE && isStateAvailable(STATE_EMPTY)) {
                target = STATE_EMPTY;
            } else {
                target = STATE_UNKNOWN;
            }
        }

        cellStates[index] = target;

        // 透明度：指针格与紧邻格为 100%，预填区为 50%
        if (target == STATE_UNKNOWN) {
            cellConfirmed[index] = false;
        } else if (isPointerCell) {
            cellConfirmed[index] = true;   // 指针格赋值即 100%
        } else if (isPreFill) {
            cellConfirmed[index] = false;  // 预填区 50%
        } else {
            // 紧邻指针前一格：沿用原透明度
            cellConfirmed[index] = oldConfirmed;
        }

        // ===== 指针推进 / 回退 =====
        if (isPointerCell && target != STATE_UNKNOWN) {
            // 指针格被赋值 -> 指针前进到下一格
            advancePointerAfterConfirm(index);
        } else if (index == oldPointer - 1 && target == STATE_UNKNOWN) {
            // 紧邻指针前一格被重置为「未知」-> 指针被动回退到这一格
            pointer = index;
        }

        pushUndo(index, oldState, oldConfirmed ? 1 : 0, oldPointer);
        btnUndo.setEnabled(true);
        refreshAll();
    }

    /**
     * 指针确认击发后往前推进：
     * 指针始终指向「第一个未确认的格子」。
     */
    private void advancePointerAfterConfirm(int from) {
        int i = from + 1;
        while (i < shellCount && cellConfirmed[i]) {
            i++;
        }
        pointer = Math.min(i, shellCount);
        // 若后面有预填（50%）格，指针应停在那里等待确认
        for (int k = from + 1; k < shellCount; k++) {
            if (!cellConfirmed[k]) {
                pointer = k;
                return;
            }
        }
        pointer = shellCount;
    }

    /** 选一个可用的类型（优先 preferred），返回 -1 表示两种都满 */
    private int pickAvailableType(int preferred) {
        if (isStateAvailable(preferred)) return preferred;
        int other = (preferred == STATE_EMPTY) ? STATE_LIVE : STATE_EMPTY;
        if (isStateAvailable(other)) return other;
        return preferred;
    }

    /** 在「除 except 之外的另一种颜色 / 未知」中挑一个 */
    private int pickAvailableTypeExcept(int except) {
        int other = (except == STATE_EMPTY) ? STATE_LIVE : STATE_EMPTY;
        if (isStateAvailable(other)) return other;
        return -1;
    }

    private boolean isStateAvailable(int target) {
        if (target == STATE_UNKNOWN) return true;
        if (target == STATE_LIVE) {
            return countTypeAndConfirmed(STATE_LIVE, true) < totalLive
                    || countType(STATE_LIVE) < totalLive;
        }
        return countType(STATE_EMPTY) < totalEmpty;
    }

    /** 全量重绘：所有格子（含指针、编号）+ 顶部概率行 */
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
        updateHeaderStat();
        updateProbLine();
    }

    /**
     * 标题右侧统计：[剩余实弹实,剩余空弹空]剩余总数/总容量。
     * 指针之前的格子视为已击发，已击发的实弹/空弹从总数中扣除；
     * 剩余总数 = shellCount - pointer，恒等于剩余实弹 + 剩余空弹。
     */
    private void updateHeaderStat() {
        int firedLive = 0, firedEmpty = 0;
        for (int i = 0; i < pointer; i++) {
            if (cellStates[i] == STATE_LIVE) firedLive++;
            else if (cellStates[i] == STATE_EMPTY) firedEmpty++;
        }
        int remainLive = Math.max(0, totalLive - firedLive);
        int remainEmpty = Math.max(0, totalEmpty - firedEmpty);
        int remain = shellCount - pointer;
        tvStat.setText("[" + remainLive + "实," + remainEmpty + "空]" + remain + "/" + shellCount);
    }

    /**
     * 单格描边/填充：
     *  - 100% 确认：实心满色
     *  - 50% 预填：半透明色（叠白底）
     *  - 未知：白底 + 概率文字
     *  - 指针：黄色粗描边
     */
    private void applyCellStyle(TextView cell, int index) {
        int state = cellStates[index];
        boolean confirmed = cellConfirmed[index];
        boolean isCurrent = (index == pointer);
        boolean locked = isLocked(index);

        int strokeColor = isCurrent ? COLOR_POINTER : (locked ? COLOR_OUTLINE : COLOR_OUTLINE);
        int strokeWidth = isCurrent ? 3 : 1;

        if (state == STATE_UNKNOWN) {
            cell.setText(getProbabilityText());
            cell.setTextColor(getProbabilityColor());
            cell.setBackground(makeCellBg(this, COLOR_BLANK_FILL, strokeColor, strokeWidth));
            cell.setAlpha(locked ? 0.45f : 1.0f);
            return;
        }

        int baseColor = (state == STATE_LIVE) ? COLOR_LIVE : COLOR_EMPTY;
        String label = (state == STATE_LIVE) ? "实弹" : "空弹";

        if (confirmed) {
            // 100%：实心
            cell.setText(label);
            cell.setTextColor(Color.WHITE);
            cell.setBackground(makeCellBg(this, baseColor,
                    isCurrent ? COLOR_POINTER : baseColor, strokeWidth));
            cell.setAlpha(locked ? 0.55f : 1.0f);
        } else {
            // 50%：半透明（用 50% alpha 实现，底色仍是同一种红/蓝）
            cell.setText(label);
            cell.setTextColor(Color.WHITE);
            cell.setBackground(makeCellBg(this, baseColor,
                    isCurrent ? COLOR_POINTER : baseColor, strokeWidth));
            cell.setAlpha(0.5f);
        }
    }

    /** 顶部概率行：指针停在实弹格显示 100%，停在空弹格显示 0% */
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

    /**
     * 指针在未知格时：剩余实弹数 / 剩余未知数。
     * 「剩余实弹」= 总数 - 已标记的实弹数（含 50% 预填）
     * 「剩余未知」= 类型为 UNKNOWN 的格子数
     * 若指针所在格是未知，剩余未知已包含它。
     */
    private int poolProbability() {
        int unknown = countType(STATE_UNKNOWN);
        if (unknown <= 0) return -1;
        int remainLive = totalLive - countType(STATE_LIVE);
        if (remainLive < 0) remainLive = 0;
        return Math.round(remainLive * 100f / unknown);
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

    /** 统计某类型的格子数（不论 50% / 100%） */
    private int countType(int state) {
        int count = 0;
        for (int s : cellStates) {
            if (s == state) count++;
        }
        return count;
    }

    /** 统计某类型且已确认的格子数 */
    private int countTypeAndConfirmed(int state, boolean confirmed) {
        int count = 0;
        for (int i = 0; i < cellStates.length; i++) {
            if (cellStates[i] == state && cellConfirmed[i] == confirmed) count++;
        }
        return count;
    }

    /** 压入一条撤销记录；容量不够时自动扩容 */
    private void pushUndo(int index, int state, int confirmed, int oldPointer) {
        if (undoLog == null || undoTop >= undoLog.length) {
            int newCap = (undoLog == null || undoLog.length == 0) ? 32 : undoLog.length * 2;
            int[][] bigger = new int[newCap][];
            if (undoLog != null) {
                System.arraycopy(undoLog, 0, bigger, 0, undoTop);
            }
            undoLog = bigger;
        }
        undoLog[undoTop++] = new int[]{index, state, confirmed, oldPointer};
    }

    /** 撤销：从后往前逐个回退 */
    private void undoLast() {
        if (undoTop <= 0) return;

        int[] last = undoLog[--undoTop];
        cellStates[last[0]] = last[1];
        cellConfirmed[last[0]] = (last[2] != 0);
        pointer = last[3];

        refreshAll();
        btnUndo.setEnabled(undoTop > 0);
    }
}
