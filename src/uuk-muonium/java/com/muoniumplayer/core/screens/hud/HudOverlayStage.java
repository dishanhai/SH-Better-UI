package com.muoniumplayer.core.screens.hud;

import com.dishanhai.sh_better_ui.client.gui.scaled.PointerDrag;
import com.muoniumplayer.core.settings.HudConfig;
import com.muoniumplayer.core.settings.HudSetting;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 叠加层（歌曲信息卡 / 桌面歌词 / 灵动岛）在编辑器里的「舞台」：点选、拖动、边缘缩放与吸附的
 * 状态机与几何。只做判定与数值，不画一笔 —— 渲染由 {@link GuiHudEditorPro} 拿这里的几何去画，
 * 「一份几何、两处消费」与设置面板那条纪律一致。
 *
 * <p>交互模型（对应桌面窗口的手感）：</p>
 * <ul>
 *   <li><b>按下不动、位移小于 {@link #SELECT_THRESHOLD} 再松开 = 选中/取消选中。</b>
 *       按下即拖走 = 移动。选中之前边缘没有把手，选中后四边四角出现把手。</li>
 *   <li><b>拖把手 = 只改对应轴的尺寸，对边/对角固定。</b>歌词卡写
 *       {@code lyricWidth/lyricHeight}（未缩放单位，区间来自 {@link HudSetting} 的滑条声明，
 *       与设置页同一条钳制）；信息卡没有独立宽高，边缘拖拽改整体 {@code infoScale}，
 *       锚在对面那条边/角。</li>
 *   <li><b>吸附 = 中心线 + 屏幕边缘 + 两块互相之间的边缘对齐</b>，全部是弱磁吸并画参考线。
 *       中心线沿用既有 {@link #SNAP_STRENGTH} 弱磁吸语义（贴近辅助、可无感拖离）。</li>
 *   <li>所有改动只在松手时由调用方落一次盘（{@code HudConfig.save()}）。</li>
 * </ul>
 *
 * <p>绘制与鼠标事件均使用布局坐标。信息卡与歌词用可移动范围比例；灵动岛沿用顶部像素偏移，横向存中心比例。</p>
 */
final class HudOverlayStage {

    /** 灵动岛由内容决定尺寸，只接收移动，不复用信息卡或歌词的缩放/快捷面板。 */
    enum Kind {
        NONE, INFO, LYRICS, ISLAND
    }

    /** 拖拽进行中的角色：移动，或某个方向的缩放。 */
    enum Zone {
        MOVE, N, S, E, W, NE, NW, SE, SW
    }

    /** 点按位移超过这一像素才算拖动；以内松开算「点选」。 */
    private static final int SELECT_THRESHOLD = 4;
    private static final int INFO_BASE_W = 230;
    private static final int INFO_BASE_H = 56;
    /** 边缘/角落把手的命中带（从矩形边线往内外各延这么多像素）。 */
    private static final int HANDLE_BAND = 7;
    /** 吸附判定阈值（像素）。 */
    static final int SNAP_THRESHOLD = 8;
    /** 弱磁吸强度：越接近目标被拉得越狠，但永远拉不满（可无感拖离）。 */
    private static final double SNAP_STRENGTH = 0.35;

    /** 当前选中的叠加层；NONE = 无选中（两块都只画虚线框）。 */
    private Kind selected = Kind.NONE;
    /** 本轮按住的是哪一块。 */
    private Kind engaged = Kind.NONE;
    private Zone zone = Zone.MOVE;
    private final PointerDrag pointer = new PointerDrag();
    private boolean moved;
    /** 缩放起点的各原始值（换算回配置单位），用于「对边固定」的反算。 */
    private float originX;
    private float originY;
    private float originW;
    private float originH;
    private float originScale;
    private int[] originRect;
    private double[] island;
    private double[] islandOrigin;
    private double islandBase;
    private boolean islandFocused;
    private float undoIslandX, undoIslandY;
    private boolean canUndoIsland;
    /** 本帧要画的参考线（1px 横/竖线）。 */
    final List<int[]> guides = new ArrayList<int[]>();
    /** 缩放期间跟随的尺寸读数（如 {@code 480 × 160}）；非缩放期间为 null。 */
    String bubble;

    Kind selected() {
        return selected;
    }

    boolean hasSelection() {
        return selected != Kind.NONE;
    }

    void clearSelection() {
        cancelGesture();
        selected = Kind.NONE;
        islandFocused = false;
    }

    /** 由真实绘制结果更新热区；不拿紧凑锚点猜 FPS/时钟/下载行宽度。 */
    void presentIsland(double[] bounds, double defaultTop) {
        island = bounds;
        islandBase = defaultTop;
        if (bounds == null) {
            if (engaged == Kind.ISLAND) cancelGesture();
            blurIsland();
        }
    }

    void blurIsland() {
        islandFocused = false;
        canUndoIsland = false;
    }

    boolean overIsland(int mx, int my) {
        if (island == null) return false;
        double radius = Math.min(island[4], Math.min(island[2], island[3]) * .5);
        double dx = Math.max(0, Math.abs(mx - island[0] - island[2] * .5) - island[2] * .5 + radius);
        double dy = Math.max(0, Math.abs(my - island[1] - island[3] * .5) - island[3] * .5 + radius);
        return dx * dx + dy * dy <= radius * radius;
    }

    boolean overlapsIsland(int x, int y, int width, int height) {
        return island != null && island[0] < x + width && island[0] + island[2] > x
                && island[1] < y + height && island[1] + island[3] > y;
    }

    boolean movingIsland() {
        return moved && engaged == Kind.ISLAND;
    }

    boolean islandFocused() {
        return islandFocused;
    }

    boolean toggleIslandFocus() {
        if (island == null || engaged != Kind.NONE) return false;
        selected = Kind.NONE;
        islandFocused = !islandFocused;
        return true;
    }

    boolean canUndoIsland() {
        return canUndoIsland && islandFocused && engaged == Kind.NONE;
    }

    boolean undoIsland() {
        if (!canUndoIsland()) return false;
        HudConfig.dynamicIslandX = undoIslandX;
        HudConfig.dynamicIslandY = undoIslandY;
        canUndoIsland = false;
        return true;
    }

    private void rememberIsland(float x, float y) {
        undoIslandX = x;
        undoIslandY = y;
        canUndoIsland = true;
    }

    boolean nudgeIsland(int dx, int dy, int screenW, int screenH) {
        if (!islandFocused || island == null || engaged != Kind.NONE || screenW <= 0 || screenH <= 0) return false;
        float x = HudConfig.dynamicIslandX, y = HudConfig.dynamicIslandY;
        if (dx == 0 && dy == 0) {
            HudConfig.dynamicIslandX = .5f;
            HudConfig.dynamicIslandY = 0f;
        } else {
            // 连续按键可能在同一绘制帧内到达，基于刚更新的配置而不是旧帧的左上角。
            if (dx != 0) {
                double cx = clampIslandCenter(x * (double) screenW, screenW);
                HudConfig.dynamicIslandX = (float) (clampIslandCenter(cx + dx, screenW) / screenW);
            }
            if (dy != 0) {
                double top = clampIslandTop(y + islandBase, screenH);
                HudConfig.dynamicIslandY = (float) (clampIslandTop(top + dy, screenH) - islandBase);
            }
        }
        if (x == HudConfig.dynamicIslandX && y == HudConfig.dynamicIslandY) return false;
        rememberIsland(x, y);
        return true;
    }

    private double clampIslandCenter(double center, int width) {
        double half = Math.min(width, island[2]) * .5;
        return Math.max(half, Math.min(width - half, center));
    }

    private double clampIslandTop(double top, int height) {
        return Math.max(0, Math.min(height - island[3], top));
    }

    boolean isEngaged(Kind kind) {
        return engaged == kind;
    }

    static int[] widgetRect(Kind kind, int screenW, int screenH) {
        boolean info = kind == Kind.INFO;
        float scale = info ? HudConfig.infoScale : HudConfig.lyricScale;
        int w = (int) ((info ? INFO_BASE_W : HudConfig.lyricWidth) * scale);
        int h = (int) ((info ? INFO_BASE_H : HudConfig.lyricHeight) * scale);
        return new int[] { (int) ((info ? HudConfig.infoX : HudConfig.lyricX) * (screenW - w)),
                (int) ((info ? HudConfig.infoY : HudConfig.lyricY) * (screenH - h)), w, h };
    }

    static int labelY(int[] rect) {
        return Math.max(14, rect[1] - 6);
    }

    void press(int mx, int my, int screenW, int screenH, int infoTitleWidth, int lyricsTitleWidth) {
        cancelGesture();
        islandFocused = overIsland(mx, my);
        if (islandFocused) {
            selected = Kind.NONE;
            engaged = Kind.ISLAND;
            pointer.begin(0, mx, my);
            islandOrigin = island;
            originX = HudConfig.dynamicIslandX;
            originY = HudConfig.dynamicIslandY;
            return;
        }
        int[] info = widgetRect(Kind.INFO, screenW, screenH);
        int[] lyrics = widgetRect(Kind.LYRICS, screenW, screenH);
        Kind hit;
        Zone hitZone = Zone.MOVE;
        if (insideLabel(mx, my, info, infoTitleWidth)) {
            hit = Kind.INFO;
        } else if (insideLabel(mx, my, lyrics, lyricsTitleWidth)) {
            hit = Kind.LYRICS;
        } else {
            if (hasSelection()) hitZone = zoneAt(rectOf(selected, info, lyrics), mx, my);
            hit = hitZone != Zone.MOVE ? selected : kindAt(mx, my, info, lyrics);
        }
        if (hit == Kind.NONE) {
            selected = Kind.NONE;
            return;
        }
        pointer.begin(0, mx, my);
        engaged = hit;
        zone = hitZone;
        originRect = rectOf(hit, info, lyrics);
        snapshotOrigin(hit);
    }

    void updatePointer(boolean leftDown, int mx, int my, int screenW, int screenH) {
        if (leftDown) drag(mx, my, screenW, screenH);
        // 失去松手事件时不能把悬空预览带到下一次按下，更不能擅自保存。
        else if (engaged == Kind.ISLAND) cancelGesture();
    }

    void drag(int mx, int my, int screenW, int screenH) {
        if (pointer.move(0, mx, my) != null) applyDrag(screenW, screenH);
    }

    private void applyDrag(int screenW, int screenH) {
        int dx = (int) pointer.offsetX();
        int dy = (int) pointer.offsetY();
        if (!moved && Math.abs(dx) <= SELECT_THRESHOLD && Math.abs(dy) <= SELECT_THRESHOLD) return;
        moved = true;
        guides.clear();
        if (engaged == Kind.ISLAND) {
            moveIsland(dx, dy, screenW, screenH);
        } else if (zone == Zone.MOVE) {
            applyMove(engaged, dx, dy, screenW, screenH);
        } else {
            applyResize(engaged, dx, dy, screenW, screenH);
        }
    }

    /** 一次完整的拖拽在松手时提交。直接使用松手坐标以补上两帧之间的位移。 */
    boolean release(int mx, int my, int screenW, int screenH) {
        if (pointer.release(0, mx, my) == null) return false;
        applyDrag(screenW, screenH);
        boolean dirty = moved && positionOrSizeChanged();
        if (dirty && engaged == Kind.ISLAND) rememberIsland(originX, originY);
        if (engaged != Kind.ISLAND && !moved && zone == Zone.MOVE) selected = selected == engaged ? Kind.NONE : engaged;
        endGesture();
        return dirty;
    }

    boolean cancelGesture() {
        if (engaged == Kind.NONE) return false;
        if (moved) restoreOrigin();
        pointer.cancel();
        endGesture();
        return true;
    }

    private void endGesture() {
        engaged = Kind.NONE;
        islandOrigin = null;
        zone = Zone.MOVE;
        moved = false;
        guides.clear();
        bubble = null;
    }

    // ==================== 命中判定 ====================

    private static int[] rectOf(Kind kind, int[] info, int[] lyrics) {
        return kind == Kind.INFO ? info : lyrics;
    }

    /** 两块重叠时选中的那块优先，其次信息卡优先（与既有的命中顺序一致）。 */
    private Kind kindAt(int mx, int my, int[] info, int[] lyrics) {
        boolean inInfo = inside(mx, my, info);
        boolean inLyrics = inside(mx, my, lyrics);
        if (selected == Kind.INFO && inInfo) return Kind.INFO;
        if (selected == Kind.LYRICS && inLyrics) return Kind.LYRICS;
        if (inInfo) return Kind.INFO;
        if (inLyrics) return Kind.LYRICS;
        return Kind.NONE;
    }

    private static boolean inside(int mx, int my, int[] r) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    private static boolean insideLabel(int mx, int my, int[] r, int titleWidth) {
        int y = labelY(r);
        return mx >= r[0] && mx < r[0] + 21 + titleWidth && my >= y - 7 && my < y + 15;
    }

    /** 已选中矩形上的把手判定：先四角后四边（角比边窄，优先命中角）。 */
    static Zone zoneAt(int[] r, int mx, int my) {
        int x2 = r[0] + r[2];
        int y2 = r[1] + r[3];
        boolean nearL = Math.abs(mx - r[0]) <= HANDLE_BAND;
        boolean nearR = Math.abs(mx - x2) <= HANDLE_BAND;
        boolean nearT = Math.abs(my - r[1]) <= HANDLE_BAND;
        boolean nearB = Math.abs(my - y2) <= HANDLE_BAND;
        boolean inBox = mx >= r[0] - HANDLE_BAND && mx <= x2 + HANDLE_BAND
                && my >= r[1] - HANDLE_BAND && my <= y2 + HANDLE_BAND;
        if (!inBox) return Zone.MOVE;
        if (nearL && nearT) return Zone.NW;
        if (nearR && nearT) return Zone.NE;
        if (nearL && nearB) return Zone.SW;
        if (nearR && nearB) return Zone.SE;
        if (nearT) return Zone.N;
        if (nearB) return Zone.S;
        if (nearL) return Zone.W;
        if (nearR) return Zone.E;
        return Zone.MOVE;
    }

    // ==================== 移动与吸附 ====================

    private void snapshotOrigin(Kind kind) {
        if (kind == Kind.INFO) {
            originX = HudConfig.infoX;
            originY = HudConfig.infoY;
            originScale = HudConfig.infoScale;
        } else {
            originX = HudConfig.lyricX;
            originY = HudConfig.lyricY;
            originW = HudConfig.lyricWidth;
            originH = HudConfig.lyricHeight;
            originScale = HudConfig.lyricScale;
        }
    }

    private boolean positionOrSizeChanged() {
        if (engaged == Kind.ISLAND) return HudConfig.dynamicIslandX != originX || HudConfig.dynamicIslandY != originY;
        return engaged == Kind.INFO
                ? HudConfig.infoX != originX || HudConfig.infoY != originY || HudConfig.infoScale != originScale
                : HudConfig.lyricX != originX || HudConfig.lyricY != originY || HudConfig.lyricScale != originScale
                        || HudConfig.lyricWidth != originW || HudConfig.lyricHeight != originH;
    }

    private void restoreOrigin() {
        if (engaged == Kind.ISLAND) {
            HudConfig.dynamicIslandX = originX;
            HudConfig.dynamicIslandY = originY;
        } else if (engaged == Kind.INFO) {
            HudConfig.infoX = originX;
            HudConfig.infoY = originY;
            HudConfig.infoScale = originScale;
        } else {
            HudConfig.lyricX = originX;
            HudConfig.lyricY = originY;
            HudConfig.lyricScale = originScale;
            HudConfig.lyricWidth = originW;
            HudConfig.lyricHeight = originH;
        }
    }

    private void moveIsland(int dx, int dy, int screenW, int screenH) {
        if (screenW <= 0 || screenH <= 0) return;
        // 用按下时的实绘轮廓保留抓取偏移，按最新轮廓限位。
        // 中线仅作视觉参考，不让吸附改变光标下的读数位置。
        double cx = islandOrigin[0] + islandOrigin[2] * .5 + dx;
        double top = islandOrigin[1] + dy;
        HudConfig.dynamicIslandX = dx == 0 ? originX
                : (float) (clampIslandCenter(cx, screenW) / screenW);
        HudConfig.dynamicIslandY = dy == 0 ? originY
                : (float) (clampIslandTop(top, screenH) - islandBase);
    }

    private void applyMove(Kind kind, int dx, int dy, int screenW, int screenH) {
        int[] r = originRect;
        int maxX = Math.max(0, screenW - r[2]);
        int maxY = Math.max(0, screenH - r[3]);
        int nx = clamp(r[0] + dx, 0, maxX);
        int ny = clamp(r[1] + dy, 0, maxY);
        int[] other = widgetRect(kind == Kind.INFO ? Kind.LYRICS : Kind.INFO, screenW, screenH);

        nx = clamp(snapAxis(nx, new int[] { maxX / 2, 0, maxX, other[0], other[0] + other[2] }, screenH, true), 0, maxX);
        ny = clamp(snapAxis(ny, new int[] { maxY / 2, 0, maxY, other[1], other[1] + other[3] }, screenW, false), 0, maxY);

        if (kind == Kind.INFO) {
            HudConfig.infoX = maxX > 0 ? (float) nx / maxX : 0f;
            HudConfig.infoY = maxY > 0 ? (float) ny / maxY : 0f;
        } else {
            HudConfig.lyricX = maxX > 0 ? (float) nx / maxX : 0f;
            HudConfig.lyricY = maxY > 0 ? (float) ny / maxY : 0f;
        }
    }

    /**
     * 单轴吸附：候选点集 = 中心线、屏幕两侧、另一块的两侧。命中候选就把参考线加进
     * {@link #guides}，并用弱磁吸拉近。返回吸附后的坐标。
     */
    private int snapAxis(int value, int[] candidates, int screenSpan, boolean horizontal) {
        int best = Integer.MIN_VALUE;
        int bestDelta = Integer.MAX_VALUE;
        for (int candidate : candidates) {
            int delta = Math.abs(value - candidate);
            if (delta < SNAP_THRESHOLD && delta < bestDelta) {
                best = candidate;
                bestDelta = delta;
            }
        }
        if (best == Integer.MIN_VALUE) return value;
        int softened = softenSnap(value, best);
        if (horizontal) {
            guides.add(new int[] { softened, 0, 1, screenSpan });
        } else {
            guides.add(new int[] { 0, softened, screenSpan, 1 });
        }
        return softened;
    }

    /** 中心吸附从硬跳降级为弱磁吸：贴近时辅助对齐，仍可无感拖离。 */
    private static int softenSnap(int value, int target) {
        int delta = target - value;
        int distance = Math.abs(delta);
        if (distance >= SNAP_THRESHOLD) return value;
        if (distance <= 1) return target;
        return value + (int) Math.round(delta * SNAP_STRENGTH);
    }

    // ==================== 缩放 ====================

    private void applyResize(Kind kind, int dx, int dy, int screenW, int screenH) {
        int[] r = originRect;
        boolean east = zone == Zone.E || zone == Zone.NE || zone == Zone.SE;
        boolean west = zone == Zone.W || zone == Zone.NW || zone == Zone.SW;
        boolean south = zone == Zone.S || zone == Zone.SE || zone == Zone.SW;
        boolean north = zone == Zone.N || zone == Zone.NE || zone == Zone.NW;

        if (kind == Kind.INFO) {
            // 信息卡没有独立宽高：按拖拽方向从按下时的像素跨度缩放整体，锚在对面那条边/角。
            float ratioW = 1f + (east ? dx : -dx) / (float) Math.max(1, r[2]);
            float ratioH = 1f + (south ? dy : -dy) / (float) Math.max(1, r[3]);
            boolean horizontal = east || west;
            boolean vertical = north || south;
            float ratio = horizontal && vertical ? (ratioW + ratioH) / 2f : horizontal ? ratioW : ratioH;
            float scale = HudConfig.clampScale(originScale * Math.max(0.1f, ratio));
            int newW = (int) (INFO_BASE_W * scale);
            int newH = (int) (INFO_BASE_H * scale);
            // 对边固定：按被拖的那条边反推左上角（纯缩放方向居中收缩），再归一化。
            int left = west ? (r[0] + r[2] - newW) : east ? r[0] : r[0] + (r[2] - newW) / 2;
            int top = north ? (r[1] + r[3] - newH) : south ? r[1] : r[1] + (r[3] - newH) / 2;
            int maxX = Math.max(0, screenW - newW);
            int maxY = Math.max(0, screenH - newH);
            HudConfig.infoScale = scale;
            HudConfig.infoX = maxX > 0 ? clamp(left, 0, maxX) / (float) maxX : 0f;
            HudConfig.infoY = maxY > 0 ? clamp(top, 0, maxY) / (float) maxY : 0f;
            bubble = Math.round(newW) + " × " + Math.round(newH) + " · " + String.format("%.2f×", scale);
            return;
        }

        // 歌词卡：写未缩放的 lyricWidth/lyricHeight（与设置页同一条钳制），对边固定。
        float scale = originScale;
        float width = originW;
        float height = originH;
        float minX = HudSetting.OSD_WIDTH.getMin();
        float maxXv = HudSetting.OSD_WIDTH.getMax();
        float minY = HudSetting.OSD_HEIGHT.getMin();
        float maxYv = HudSetting.OSD_HEIGHT.getMax();
        int fixedRight = r[0] + r[2];
        int fixedBottom = r[1] + r[3];
        if (east || west) width = clamp(originW + (east ? dx : -dx) / scale, minX, maxXv);
        if (south || north) height = clamp(originH + (south ? dy : -dy) / scale, minY, maxYv);
        HudConfig.lyricWidth = width;
        HudConfig.lyricHeight = height;
        int newW = (int) (width * scale);
        int newH = (int) (height * scale);
        int left = west ? fixedRight - newW : r[0];
        int top = north ? fixedBottom - newH : r[1];
        int maxPx = Math.max(0, screenW - newW);
        int maxPy = Math.max(0, screenH - newH);
        HudConfig.lyricX = maxPx > 0 ? clamp(left, 0, maxPx) / (float) maxPx : 0f;
        HudConfig.lyricY = maxPy > 0 ? clamp(top, 0, maxPy) / (float) maxPy : 0f;
        bubble = Math.round(width) + " × " + Math.round(height);
    }

    boolean scroll(int wheel, int mx, int my, int screenW, int screenH) {
        if (wheel == 0 || engaged != Kind.NONE || overIsland(mx, my)) return false;
        int[] info = widgetRect(Kind.INFO, screenW, screenH);
        int[] lyrics = widgetRect(Kind.LYRICS, screenW, screenH);
        Kind over = kindAt(mx, my, info, lyrics);
        if (over == Kind.NONE) return false;
        float delta = wheel > 0 ? 0.05f : -0.05f;
        if (over == Kind.INFO) {
            HudConfig.infoScale = HudConfig.clampScale(HudConfig.infoScale + delta);
        } else {
            HudConfig.lyricScale = HudConfig.clampScale(HudConfig.lyricScale + delta);
        }
        return true;
    }

    // ==================== 供渲染查询的几何 ====================

    /** 选中块上的 8 个把手矩形（角 12×12、边按轴向拉长），画与命中共用。 */
    List<int[]> handleRects(int[] r) {
        List<int[]> handles = new ArrayList<int[]>();
        int grip = 6;
        handles.add(new int[] { r[0] - grip, r[1] - grip, grip * 2, grip * 2 });          // NW
        handles.add(new int[] { r[0] + r[2] - grip, r[1] - grip, grip * 2, grip * 2 });   // NE
        handles.add(new int[] { r[0] - grip, r[1] + r[3] - grip, grip * 2, grip * 2 });   // SW
        handles.add(new int[] { r[0] + r[2] - grip, r[1] + r[3] - grip, grip * 2, grip * 2 }); // SE
        handles.add(new int[] { r[0] + r[2] / 2 - grip, r[1] - grip, grip * 2, grip * 2 });    // N
        handles.add(new int[] { r[0] + r[2] / 2 - grip, r[1] + r[3] - grip, grip * 2, grip * 2 }); // S
        handles.add(new int[] { r[0] - grip, r[1] + r[3] / 2 - grip, grip * 2, grip * 2 });    // W
        handles.add(new int[] { r[0] + r[2] - grip, r[1] + r[3] / 2 - grip, grip * 2, grip * 2 }); // E
        return handles;
    }

    /**
     * 快捷配置小窗的矩形 {@code [x,y,w,h]}：优先放选中块的右侧，放不下换左侧、下方、上方；
     * 四个方向都放不下（极端小屏）就贴着屏幕右缘盖在块旁边，保证永远出得来。
     */
    static int[] popoverBounds(int[] r, int popW, int popH, int screenW, int screenH) {
        int gap = 10;
        int x = r[0] + r[2] + gap;
        if (x + popW > screenW - 4) x = r[0] - popW - gap;
        if (x < 4) x = r[0] + r[2] + gap >= screenW - 4 ? 4 : Math.min(screenW - popW - 4, r[0] + r[2] + gap);
        int y = r[1];
        if (y + popH > screenH - 4) y = Math.max(4, screenH - popH - 4);
        return new int[] { Math.max(4, x), y, popW, popH };
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
