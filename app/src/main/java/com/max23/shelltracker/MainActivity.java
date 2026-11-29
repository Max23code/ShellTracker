package com.max23.shelltracker;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;



public class MainActivity extends AppCompatActivity {

    // 弹位状态常量
    private static final int STATE_UNKNOWN = 0; // 未标记（空白轮廓）
    private static final int STATE_EMPTY = 1;   // 空弹（蓝色）
    private static final int STATE_LIVE = 2;    // 实弹（红色）

    private static final int MAX_ROUNDS = 10;   // 实弹 + 空弹 合计上限（游戏真实设定）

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
    private static final int COLOR_DISABLED_TEXT = 0xFFBDBDBD; // 不可点格子的文字灰
    private static final int COLOR_DISABLED_LINE = 0xFFE0E0E0; // 不可点格子的描边浅灰

    // ===== 第一层：装填配置页 =====
    /** 四列格子的总容器 */
    private LinearLayout pickerColumns;
    /** 实弹区容器（内含两列：1-5 / 6-10） */
    private LinearLayout liveGroup;
    /** 空弹区容器（内含两列：1-5 / 6-10） */
    private LinearLayout emptyGroup;
    /** 实弹左列 1~5，下标 i 对应数字 i+1 */
    private final java.util.List<TextView> liveCellsLow = new java.util.ArrayList<>();
    /** 实弹右列 6~10，下标 i 对应数字 i+6 */
    private final java.util.List<TextView> liveCellsHigh = new java.util.ArrayList<>();
    /** 空弹左列 1~5，下标 i 对应数字 i+1 */
    private final java.util.List<TextView> emptyCellsLow = new java.util.ArrayList<>();
    /** 空弹右列 6~10，下标 i 对应数字 i+6 */
    private final java.util.List<TextView> emptyCellsHigh = new java.util.ArrayList<>();
    /** 当前已选的实弹 / 空弹数量（-1 表示尚未选择该列） */
    private int pickedLive = -1;
    private int pickedEmpty = -1;
    private TextView tvLiveFrac, tvEmptyFrac;
    private Button btnConfirm;

    // ===== 第二层：膛内状态页 =====
    private LinearLayout gridContainer;
    private TextView tvProb;
    /** 膛内页右上角统计：「[x实,x空][剩余/总数]」 */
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
     * 构建四列格子选择器（issue #5）。
     * 布局：实弹区两列(1-5 / 6-10) + 空弹区两列(1-5 / 6-10) = 四列。
     *
     * 每个区内部左右并排两列，数字从下往上：
     *   左列底部是 1，顶部是 5
     *   右列底部是 6，顶部是 10
     */
    private void buildPickerColumns() {
        pickerColumns.removeAllViews();
        liveCellsLow.clear();
        liveCellsHigh.clear();
        emptyCellsLow.clear();
        emptyCellsHigh.clear();

        pickerColumns.addView(buildTypeGroup(true));
        pickerColumns.addView(buildTypeGroup(false));
    }

    /**
     * 构建一个弹药区（实弹或空弹），内含左右两列。
     *
     * @param isLive true=实弹红区，false=空弹蓝区
     */
    private LinearLayout buildTypeGroup(final boolean isLive) {
        final java.util.List<TextView> lowCells  = isLive ? liveCellsLow  : emptyCellsLow;
        final java.util.List<TextView> highCells = isLive ? liveCellsHigh : emptyCellsHigh;

        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams groupParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        groupParams.setMargins(dp(2), 0, dp(2), 0);
        group.setLayoutParams(groupParams);
        group.setBaselineAligned(false);

        // 左列 1~5
        group.addView(buildRangeColumn(isLive, 1, 5, lowCells));
        // 右列 6~10
        group.addView(buildRangeColumn(isLive, 6, 10, highCells));

        return group;
    }

    /**
     * 构建一列，数字范围 [from, to]，from 在底部、to 在顶部。
     * cells 列表下标 0 对应 from，依次递增。
     */
    private LinearLayout buildRangeColumn(final boolean isLive, final int from, final int to,
                                          final java.util.List<TextView> cells) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        colParams.setMargins(dp(2), 0, dp(2), 0);
        column.setLayoutParams(colParams);

        // 从 from 到 to 顺序创建，每行 addView(row, 0) 插到顶部，
        // 结果就是 from 在底部、to 在顶部。
        for (int n = from; n <= to; n++) {
            final int value = n;

            TextView cell = new TextView(this);
            cell.setGravity(Gravity.CENTER);
            cell.setTypeface(Typeface.DEFAULT_BOLD);
            cell.setTextSize(13);
            cell.setText(String.valueOf(n));
            LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
            cellParams.setMargins(0, dp(1), 0, dp(1));
            cell.setLayoutParams(cellParams);
            cell.setOnClickListener(v -> onPickerCellClick(isLive, value));

            column.addView(cell, 0);
            cells.add(cell);
        }
        return column;
    }

    /**
     * 点击某区的数字 value 格。
     *
     * 交互：
     *   - 点击新数字 -> 设为该数量；
     *   - 再次点击已选中的数字 -> 清零（取消选择）。
     *
     * 约束：实弹 + 空弹 <= MAX_ROUNDS。
     */
    private void onPickerCellClick(boolean isLive, int value) {
        int otherPicked = isLive ? pickedEmpty : pickedLive;
        int currentPicked = isLive ? pickedLive : pickedEmpty;

        // 再次点击同一个数字 -> 清零
        if (currentPicked == value) {
            if (isLive) {
                pickedLive = -1;
                totalLive = 0;
            } else {
                pickedEmpty = -1;
                totalEmpty = 0;
            }
            refreshConfigPage();
            return;
        }

        // 超出剩余可分配数量则拦截
        int budget = (otherPicked >= 0) ? MAX_ROUNDS - otherPicked : MAX_ROUNDS;
        if (value > budget) return;

        if (isLive) {
            pickedLive = value;
            totalLive = value;
        } else {
            pickedEmpty = value;
            totalEmpty = value;
        }

        refreshConfigPage();
    }

    /** 刷新四列格子的配色、禁用状态、数量标签与确认按钮 */
    private void refreshConfigPage() {
        // 数量标签
        tvLiveFrac.setText("实弹 " + Math.max(0, pickedLive));
        tvEmptyFrac.setText("空弹 " + Math.max(0, pickedEmpty));
        btnConfirm.setEnabled(totalLive + totalEmpty > 0);

        // 各自的可选上限
        int liveLimit = (pickedEmpty >= 0) ? MAX_ROUNDS - pickedEmpty : MAX_ROUNDS;
        int emptyLimit = (pickedLive >= 0) ? MAX_ROUNDS - pickedLive : MAX_ROUNDS;

        applyRangeColumn(liveCellsLow,   1,  true,  pickedLive,  liveLimit);
        applyRangeColumn(liveCellsHigh,  6,  true,  pickedLive,  liveLimit);
        applyRangeColumn(emptyCellsLow,  1,  false, pickedEmpty, emptyLimit);
        applyRangeColumn(emptyCellsHigh, 6,  false, pickedEmpty, emptyLimit);
    }

    /**
     * 给一列格子涂色。
     *
     * cells 下标 0 对应数字 startFrom，依次递增。
     *
     * 规则：
     *   - 数字 <= picked 的格子涂满色（已占用量的一部分）；
     *   - 数字 > limit 的格子变灰且不可点；
     *   - 当前选中的那个数字加粗描边，提示"再点一次可清零"。
     *
     * @param cells     该列格子
     * @param startFrom 该列起始数字（1 或 6）
     * @param isLive    true=红，false=蓝
     * @param picked    已选数量（-1 表示未选）
     * @param limit     本列可点的最大数字
     */
    private void applyRangeColumn(java.util.List<TextView> cells, int startFrom, boolean isLive,
                                  int picked, int limit) {
        int color = isLive ? COLOR_LIVE : COLOR_EMPTY;

        for (int i = 0; i < cells.size(); i++) {
            TextView cell = cells.get(i);
            int num = startFrom + i;

            boolean selectable = (num <= limit);
            boolean filled = (picked >= 1 && num <= picked);

            if (filled) {
                cell.setTextColor(Color.WHITE);
                cell.setBackground(makeCellBg(color, color, 1));
            } else {
                cell.setTextColor(selectable ? color : COLOR_DISABLED_TEXT);
                cell.setBackground(makeCellBg(COLOR_BLANK_FILL,
                        selectable ? color : COLOR_DISABLED_LINE, 1));
            }

            // 当前选中数字加粗描边，方便识别"点它会清零"
            if (num == picked) {
                cell.setBackground(makeCellBg(color, Color.WHITE, 3));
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
     *  - 指针所在的未知格          -> 循环：未知 -> 空50% -> 实50% -> 空50% ...
     *  - 指针所在的 50% 格         -> 确认击发：变 100% + 指针步进
     *  - 指针所在的 100% 格        -> 理论上不会出现，忽略
     *  - 紧邻指针前一格（可改）    -> 100% 时重置为未知；50% 时切换颜色/重置
     *  - 指针之后的预填区          -> 50% 循环切换（未知 -> 空50% -> 实50% -> 未知）
     */
    /**
     * 统一的点击入口。
     *
     * 全部格子共用同一套三态循环：未知 -> 空弹(蓝) -> 实弹(红) -> 未知 -> ...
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

        // ===== 统一三态循环：未知 -> 红(实弹) -> 蓝(空弹) -> 未知 =====
        int target;
        if (oldState == STATE_UNKNOWN) {
            target = STATE_LIVE;           // 未知 -> 红
        } else if (oldState == STATE_LIVE) {
            target = STATE_EMPTY;          // 红 -> 蓝
        } else {
            target = STATE_UNKNOWN;        // 蓝 -> 未知
        }

        // 目标类型已达上限时，跳过它继续往后走（避免超出装填配置）
        // 循环顺序为 红->蓝->未知，所以红满了就往蓝走，蓝满了就往未知走。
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
        updateProbLine();
        updateStatLine();
    }

    /**
     * 刷新膛内页顶部统计：「[x实,x空][剩余/总数]」
     *   x实 = 尚未确认击发的实弹数
     *   x空 = 尚未确认击发的空弹数
     *   剩余 = 尚未确认击发的总弹数
     *   总数 = 本轮弹位数
     */
    private void updateStatLine() {
        if (tvStat == null || cellStates == null) return;

        int remainLive = 0;
        int remainEmpty = 0;
        for (int i = 0; i < cellStates.length; i++) {
            if (cellConfirmed[i]) continue;   // 已确认击发的不算剩余
            if (cellStates[i] == STATE_LIVE) {
                remainLive++;
            } else if (cellStates[i] == STATE_EMPTY) {
                remainEmpty++;
            } else {
                // 未知格：按配置比例估算不出精确值，这里只统计已确定的
                // 为了让剩余数准确，未知格用「总配置 - 已确定」推算
            }
        }

        // 未知格部分：总配置数 - 已确认 - 已预填
        int markedLive = 0, markedEmpty = 0, confirmedLive = 0, confirmedEmpty = 0;
        int unknown = 0;
        for (int i = 0; i < cellStates.length; i++) {
            if (cellStates[i] == STATE_LIVE) {
                markedLive++;
                if (cellConfirmed[i]) confirmedLive++;
            } else if (cellStates[i] == STATE_EMPTY) {
                markedEmpty++;
                if (cellConfirmed[i]) confirmedEmpty++;
            } else {
                unknown++;
            }
        }

        // 剩余数 = 配置总数 - 已确认数（因为未知的还没用掉）
        int leftLive = totalLive - confirmedLive;
        int leftEmpty = totalEmpty - confirmedEmpty;
        int left = leftLive + leftEmpty;

        if (left < 0) left = 0;

        tvStat.setText("[" + leftLive + "实," + leftEmpty + "空][" + left + "/" + shellCount + "]");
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
            cell.setBackground(makeCellBg(COLOR_BLANK_FILL, strokeColor, strokeWidth));
            cell.setAlpha(locked ? 0.45f : 1.0f);
            return;
        }

        int baseColor = (state == STATE_LIVE) ? COLOR_LIVE : COLOR_EMPTY;
        String label = (state == STATE_LIVE) ? "实弹" : "空弹";

        if (confirmed) {
            // 100%：实心
            cell.setText(label);
            cell.setTextColor(Color.WHITE);
            cell.setBackground(makeCellBg(baseColor,
                    isCurrent ? COLOR_POINTER : baseColor, strokeWidth));
            cell.setAlpha(locked ? 0.55f : 1.0f);
        } else {
            // 50%：半透明（用 50% alpha 实现，底色仍是同一种红/蓝）
            cell.setText(label);
            cell.setTextColor(Color.WHITE);
            cell.setBackground(makeCellBg(baseColor,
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
}
