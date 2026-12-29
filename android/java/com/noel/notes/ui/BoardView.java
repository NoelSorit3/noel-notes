package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Superfície de um quadro: blocos retangulares com texto e cor, ligados por curvas com seta.
 * Pan no vazio, pinça para zoom, arrastar bloco move, toque abre o editor (quem decide é o BoardScreen).
 * Coordenadas do mundo em dp; a tela converte por densidade × escala + translação.
 */
public final class BoardView extends View {

    public interface Listener {
        void onNodeTap(long id);

        void onEdgeTap(long edgeId);

        void onNodeMoved(long id, float x, float y);

        void onBlankTap();
    }

    public static final class Node {
        public long id;
        public float x, y, w, h;
        public String text = "";
        public String color = "";
    }

    public static final class Edge {
        public long id;
        public long from, to;
        public String label = "";
        public String color = "";
    }

    private static final float MIN_SCALE = 0.45f;
    private static final float MAX_SCALE = 2.2f;
    private static final int MODE_NONE = 0;
    private static final int MODE_PAN = 1;
    private static final int MODE_DRAG_NODE = 2;
    private static final int MODE_PINCH = 3;
    private static final float GRID_DP = 28f;

    private final float density;
    private final int slop;
    private final List<Node> nodes = new ArrayList<Node>();
    private final List<Edge> edges = new ArrayList<Edge>();
    private final ScaleGestureDetector scaleDet;

    private Listener listener;
    private float scale = 1f;
    private float tx = 0f, ty = 0f;
    private int insetTop = 0;
    private int insetBottom = 0;
    private boolean fitPending = true;

    private long selectedId = 0;
    private boolean linkMode = false;
    private long linkFromId = 0;

    private int mode = MODE_NONE;
    private float downX, downY, lastX, lastY;
    private long pendingNode = 0;
    private long pendingEdge = 0;
    private long dragNodeId = 0;
    private float dragOriginX, dragOriginY;
    private boolean dragMoved = false;

    // pincéis
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final float[] ptA = new float[2];
    private final float[] ptB = new float[2];

    public BoardView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        gridPaint.setColor(0x26FFFFFF);
        gridPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x66000000);
        strokePaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeCap(Paint.Cap.ROUND);
        edgeGlow.setStyle(Paint.Style.STROKE);
        edgeGlow.setStrokeCap(Paint.Cap.ROUND);
        edgeGlow.setColor(0x22000000);
        arrowPaint.setStyle(Paint.Style.FILL);
        textPaint.setTypeface(Ui.font(Ui.MEDIUM));
        setFocusable(true);
        scaleDet = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                cancelNodeDrag();
                mode = MODE_PINCH;
                pendingNode = 0;
                pendingEdge = 0;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float f = d.getScaleFactor();
                float ns = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * f));
                if (Math.abs(ns - scale) < 0.0001f) {
                    return true;
                }
                float fx = d.getFocusX();
                float fy = d.getFocusY();
                float k = density * scale;
                float wx = (fx - tx) / k;
                float wy = (fy - ty) / k;
                scale = ns;
                tx = fx - wx * density * scale;
                ty = fy - wy * density * scale;
                invalidate();
                return true;
            }
        });
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setInsets(int top, int bottom) {
        insetTop = Math.max(0, top);
        insetBottom = Math.max(0, bottom);
        if (fitPending) {
            invalidate();
        }
    }

    // ------------------------------------------------------------------ dados

    public void load(JSONArray nodesJson, JSONArray edgesJson) {
        nodes.clear();
        edges.clear();
        if (nodesJson != null) {
            for (int i = 0; i < nodesJson.length(); i++) {
                JSONObject o = nodesJson.optJSONObject(i);
                if (o != null) {
                    nodes.add(nodeFrom(o));
                }
            }
        }
        if (edgesJson != null) {
            for (int i = 0; i < edgesJson.length(); i++) {
                JSONObject o = edgesJson.optJSONObject(i);
                if (o != null) {
                    edges.add(edgeFrom(o));
                }
            }
        }
        if (selectedId != 0 && findNode(selectedId) == null) {
            selectedId = 0;
        }
        linkMode = false;
        linkFromId = 0;
        fitPending = true;
        requestLayout();
        invalidate();
    }

    public static Node nodeFrom(JSONObject o) {
        Node n = new Node();
        n.id = o.optLong("id", 0L);
        n.x = (float) o.optDouble("x", 0.0);
        n.y = (float) o.optDouble("y", 0.0);
        n.w = (float) o.optDouble("w", 200.0);
        n.h = (float) o.optDouble("h", 110.0);
        n.text = o.optString("text", "");
        n.color = o.optString("color", "");
        if (!Float.isFinite(n.x)) {
            n.x = 0f;
        }
        if (!Float.isFinite(n.y)) {
            n.y = 0f;
        }
        if (n.w < 40f || !Float.isFinite(n.w)) {
            n.w = 200f;
        }
        if (n.h < 30f || !Float.isFinite(n.h)) {
            n.h = 110f;
        }
        return n;
    }

    public static Edge edgeFrom(JSONObject o) {
        Edge e = new Edge();
        e.id = o.optLong("id", 0L);
        e.from = o.optLong("from", 0L);
        e.to = o.optLong("to", 0L);
        e.label = o.optString("label", "");
        e.color = o.optString("color", "");
        return e;
    }

    public Node findNode(long id) {
        for (Node n : nodes) {
            if (n.id == id) {
                return n;
            }
        }
        return null;
    }

    public Edge findEdge(long id) {
        for (Edge e : edges) {
            if (e.id == id) {
                return e;
            }
        }
        return null;
    }

    public void putNode(Node n) {
        if (n == null) {
            return;
        }
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).id == n.id) {
                nodes.set(i, n);
                invalidate();
                return;
            }
        }
        nodes.add(n);
        invalidate();
    }

    public void putEdge(Edge e) {
        if (e == null || e.from == e.to) {
            return;
        }
        for (int i = 0; i < edges.size(); i++) {
            if (edges.get(i).id == e.id) {
                edges.set(i, e);
                invalidate();
                return;
            }
        }
        edges.add(e);
        invalidate();
    }

    public void removeNodeLocal(long id) {
        for (int i = nodes.size() - 1; i >= 0; i--) {
            if (nodes.get(i).id == id) {
                nodes.remove(i);
            }
        }
        removeEdgesOf(id);
        if (selectedId == id) {
            selectedId = 0;
        }
        if (linkFromId == id) {
            linkMode = false;
            linkFromId = 0;
        }
        invalidate();
    }

    public void removeEdgesOf(long nodeId) {
        for (int i = edges.size() - 1; i >= 0; i--) {
            Edge e = edges.get(i);
            if (e.from == nodeId || e.to == nodeId) {
                edges.remove(i);
            }
        }
    }

    public void removeEdgeLocal(long id) {
        for (int i = edges.size() - 1; i >= 0; i--) {
            if (edges.get(i).id == id) {
                edges.remove(i);
            }
        }
        invalidate();
    }

    public void select(long id) {
        if (selectedId != id) {
            selectedId = id;
            invalidate();
        }
    }

    public long selected() {
        return selectedId;
    }

    public void setLinkMode(boolean on, long fromId) {
        linkMode = on;
        linkFromId = on ? fromId : 0;
        if (on) {
            selectedId = fromId;
        }
        invalidate();
    }

    public boolean isLinkMode() {
        return linkMode;
    }

    public long linkFrom() {
        return linkFromId;
    }

    public boolean hasNodes() {
        return !nodes.isEmpty();
    }

    // ------------------------------------------------------------------ câmera

    private float areaLeft() {
        return 0f;
    }

    private float areaTop() {
        return insetTop;
    }

    private float areaRight() {
        return getWidth();
    }

    private float areaBottom() {
        return getHeight() - insetBottom;
    }

    public float[] worldCenter() {
        float k = density * scale;
        float cx = (areaLeft() + areaRight()) / 2f;
        float cy = (areaTop() + areaBottom()) / 2f;
        return new float[]{(cx - tx) / k, (cy - ty) / k};
    }

    /** Enquadra os blocos na área visível; sem blocos, centraliza o mundo na origem. */
    public void fit() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            fitPending = true;
            return;
        }
        fitPending = false;
        float pad = Ui.dp(28f);
        float left = areaLeft() + pad;
        float top = areaTop() + pad;
        float right = areaRight() - pad;
        float bottom = areaBottom() - pad;
        if (right - left < Ui.dp(80f)) {
            left = areaLeft();
            right = areaRight();
        }
        if (bottom - top < Ui.dp(80f)) {
            top = areaTop();
            bottom = areaBottom();
        }
        if (nodes.isEmpty()) {
            scale = 1f;
            tx = (left + right) / 2f;
            ty = (top + bottom) / 2f;
            invalidate();
            return;
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (Node n : nodes) {
            minX = Math.min(minX, n.x);
            minY = Math.min(minY, n.y);
            maxX = Math.max(maxX, n.x + n.w);
            maxY = Math.max(maxY, n.y + n.h);
        }
        float bw = Math.max(1f, maxX - minX) * density;
        float bh = Math.max(1f, maxY - minY) * density;
        float s = Math.min((right - left) / bw, (bottom - top) / bh);
        s = Math.max(MIN_SCALE, Math.min(1.15f, s));
        scale = s;
        float worldCx = (minX + maxX) / 2f;
        float worldCy = (minY + maxY) / 2f;
        float k = density * scale;
        tx = (left + right) / 2f - worldCx * k;
        ty = (top + bottom) / 2f - worldCy * k;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw || h != oldh || fitPending) {
            fit();
        }
    }

    private float sx(float worldX) {
        return tx + worldX * density * scale;
    }

    private float sy(float worldY) {
        return ty + worldY * density * scale;
    }

    // ------------------------------------------------------------------ toque

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDet.onTouchEvent(e);
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                lastX = downX;
                lastY = downY;
                mode = MODE_NONE;
                pendingNode = hitNode(downX, downY);
                pendingEdge = pendingNode == 0 ? hitEdge(downX, downY) : 0;
                if (pendingNode != 0) {
                    Node n = findNode(pendingNode);
                    if (n != null) {
                        dragOriginX = n.x;
                        dragOriginY = n.y;
                    }
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                cancelNodeDrag();
                mode = MODE_PINCH;
                pendingNode = 0;
                pendingEdge = 0;
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (scaleDet.isInProgress() || e.getPointerCount() > 1) {
                    mode = MODE_PINCH;
                    return true;
                }
                float x = e.getX();
                float y = e.getY();
                if (mode == MODE_PINCH) {
                    // soltou um dos dedos: continua como pan até o UP (nada de tap)
                    lastX = x;
                    lastY = y;
                    mode = MODE_PAN;
                    return true;
                }
                if (mode == MODE_NONE) {
                    float dx = x - downX;
                    float dy = y - downY;
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        if (pendingNode != 0) {
                            mode = MODE_DRAG_NODE;
                            dragNodeId = pendingNode;
                            dragMoved = true;
                            selectedId = pendingNode;
                            invalidate();
                        } else {
                            mode = MODE_PAN;
                            lastX = x;
                            lastY = y;
                        }
                    }
                }
                if (mode == MODE_DRAG_NODE) {
                    Node n = findNode(dragNodeId);
                    if (n != null) {
                        float k = density * scale;
                        n.x = dragOriginX + (x - downX) / k;
                        n.y = dragOriginY + (y - downY) / k;
                        invalidate();
                    }
                } else if (mode == MODE_PAN) {
                    tx += x - lastX;
                    ty += y - lastY;
                    lastX = x;
                    lastY = y;
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (mode == MODE_DRAG_NODE && dragMoved) {
                    Node n = findNode(dragNodeId);
                    if (n != null && listener != null) {
                        listener.onNodeMoved(n.id, n.x, n.y);
                    }
                } else if (mode == MODE_NONE) {
                    if (pendingNode != 0) {
                        if (listener != null) {
                            listener.onNodeTap(pendingNode);
                        }
                    } else if (pendingEdge != 0) {
                        if (listener != null) {
                            listener.onEdgeTap(pendingEdge);
                        }
                    } else if (listener != null) {
                        listener.onBlankTap();
                    }
                }
                resetGesture();
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancelNodeDrag();
                resetGesture();
                return true;
            default:
                return true;
        }
    }

    private void cancelNodeDrag() {
        if (mode == MODE_DRAG_NODE && dragMoved) {
            Node n = findNode(dragNodeId);
            if (n != null) {
                n.x = dragOriginX;
                n.y = dragOriginY;
                invalidate();
            }
        }
        dragNodeId = 0;
        dragMoved = false;
    }

    private void resetGesture() {
        mode = MODE_NONE;
        pendingNode = 0;
        pendingEdge = 0;
        dragNodeId = 0;
        dragMoved = false;
    }

    public long hitNode(float x, float y) {
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Node n = nodes.get(i);
            float l = sx(n.x);
            float t = sy(n.y);
            float r = l + n.w * density * scale;
            float b = t + n.h * density * scale;
            if (x >= l && x <= r && y >= t && y <= b) {
                return n.id;
            }
        }
        return 0;
    }

    private long hitEdge(float x, float y) {
        float limit = Ui.dp(18f);
        long best = 0;
        float bestDist = limit;
        for (Edge e : edges) {
            if (!edgeGeometry(e, ptA, ptB)) {
                continue;
            }
            float d = bezierDistance(x, y, ptA, ptB);
            if (d < bestDist) {
                bestDist = d;
                best = e.id;
            }
        }
        return best;
    }

    /**
     * Preenche ptA = [p0x,p0y, c1x,c1y, c2x,c2y, p3x,p3y] e devolve false se algum nó some.
     * Também usa ptB como [a.x,a.y, b.x,b.y, ...] temporário? Não: recalcula direto.
     */
    private boolean edgeGeometry(Edge e, float[] out, float[] scratch) {
        Node a = findNode(e.from);
        Node b = findNode(e.to);
        if (a == null || b == null) {
            return false;
        }
        float ax = sx(a.x + a.w / 2f), ay = sy(a.y + a.h / 2f);
        float bx = sx(b.x + b.w / 2f), by = sy(b.y + b.h / 2f);
        float dx = bx - ax, dy = by - ay;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 1f) {
            return false;
        }
        float ux = dx / dist, uy = dy / dist;
        float aHalfW = a.w * density * scale / 2f, aHalfH = a.h * density * scale / 2f;
        float bHalfW = b.w * density * scale / 2f, bHalfH = b.h * density * scale / 2f;
        float ta = edgeT(ux, uy, aHalfW, aHalfH);
        float tb = edgeT(ux, uy, bHalfW, bHalfH);
        float p0x = ax + ux * ta, p0y = ay + uy * ta;
        float p3x = bx - ux * tb, p3y = by - uy * tb;
        float cdist = Math.min(Ui.dp(30f) * Math.max(0.6f, scale), dist * 0.22f);
        float nx = -uy, ny = ux;
        float bend = cdist;
        float p1x = p0x + ux * (dist * 0.26f) + nx * bend;
        float p1y = p0y + uy * (dist * 0.26f) + ny * bend;
        float p2x = p3x - ux * (dist * 0.26f) + nx * bend;
        float p2y = p3y - uy * (dist * 0.26f) + ny * bend;
        if (out.length < 8) {
            return false;
        }
        out[0] = p0x;
        out[1] = p0y;
        out[2] = p1x;
        out[3] = p1y;
        out[4] = p2x;
        out[5] = p2y;
        out[6] = p3x;
        out[7] = p3y;
        if (scratch != null && scratch.length >= 4) {
            scratch[0] = p2x;
            scratch[1] = p2y;
            scratch[2] = p3x;
            scratch[3] = p3y;
        }
        return true;
    }

    /** Distância ao longo da direção até a borda do retângulo do nó. */
    private static float edgeT(float ux, float uy, float halfW, float halfH) {
        float tx = Math.abs(ux) < 1e-4f ? Float.MAX_VALUE : halfW / Math.abs(ux);
        float ty = Math.abs(uy) < 1e-4f ? Float.MAX_VALUE : halfH / Math.abs(uy);
        return Math.min(tx, ty);
    }

    private float[] sample = new float[8];

    private static float bezierDistance(float x, float y, float[] g, float[] unused) {
        // g = [p0x,p0y,c1x,c1y,c2x,c2y,p3x,p3y]
        float best = Float.MAX_VALUE;
        float prevX = g[0], prevY = g[1];
        for (int i = 1; i <= 20; i++) {
            float t = i / 20f;
            float mt = 1f - t;
            float mt2 = mt * mt, t2 = t * t;
            float px = mt2 * mt * g[0] + 3 * mt2 * t * g[2] + 3 * mt * t2 * g[4] + t2 * t * g[6];
            float py = mt2 * mt * g[1] + 3 * mt2 * t * g[3] + 3 * mt * t2 * g[5] + t2 * t * g[7];
            float d = pointSegmentDistance(x, y, prevX, prevY, px, py);
            if (d < best) {
                best = d;
            }
            prevX = px;
            prevY = py;
        }
        return best;
    }

    private static float pointSegmentDistance(float px, float py, float ax, float ay, float bx, float by) {
        float vx = bx - ax, vy = by - ay;
        float len2 = vx * vx + vy * vy;
        float t = len2 <= 1e-6f ? 0f : ((px - ax) * vx + (py - ay) * vy) / len2;
        t = Math.max(0f, Math.min(1f, t));
        float cx = ax + vx * t, cy = ay + vy * t;
        return (float) Math.hypot(px - cx, py - cy);
    }

    // ------------------------------------------------------------------ desenho

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        drawGrid(canvas);
        for (Edge e : edges) {
            drawEdge(canvas, e);
        }
        for (Node n : nodes) {
            drawNode(canvas, n);
        }
    }

    private void drawGrid(Canvas canvas) {
        float step = GRID_DP * density * scale;
        if (step < Ui.dp(14f)) {
            step *= 2f;
        }
        if (step <= 0f) {
            return;
        }
        float r = Math.max(1.1f, Ui.dp(1.2f));
        float startX = tx - (float) Math.ceil(tx / step) * step;
        float startY = ty - (float) Math.ceil(ty / step) * step;
        int maxDots = 2600;
        int count = 0;
        for (float x = startX; x < getWidth() && count < maxDots; x += step) {
            for (float y = startY; y < getHeight() && count < maxDots; y += step) {
                if (y < insetTop - 2) {
                    continue;
                }
                canvas.drawCircle(x, y, r, gridPaint);
                count++;
            }
        }
    }

    private void drawEdge(Canvas canvas, Edge e) {
        if (!edgeGeometry(e, ptA, ptB)) {
            return;
        }
        int col = ExtrasKit.colorOf(e.color);
        if (col == 0) {
            col = 0xFF8C99B8;
        }
        if (linkMode) {
            col = Ui.alpha(col, 0.55f);
        }
        float w = Math.max(1.4f, Ui.dp(1.9f));
        edgePaint.setColor(col);
        edgePaint.setStrokeWidth(w);
        edgeGlow.setStrokeWidth(w * 4f);
        path.reset();
        path.moveTo(ptA[0], ptA[1]);
        path.cubicTo(ptA[2], ptA[3], ptA[4], ptA[5], ptA[6], ptA[7]);
        canvas.drawPath(path, edgeGlow);
        canvas.drawPath(path, edgePaint);

        // seta na chegada (direção p3 - c2)
        float dx = ptA[6] - ptA[4];
        float dy = ptA[7] - ptA[5];
        float len = (float) Math.hypot(dx, dy);
        if (len > 0.001f) {
            dx /= len;
            dy /= len;
            float size = Math.max(Ui.dp(7f), Math.min(Ui.dp(13f), Ui.dp(10f) * scale));
            float bx = ptA[6] - dx * size;
            float by = ptA[7] - dy * size;
            float px = -dy * size * 0.5f;
            float py = dx * size * 0.5f;
            arrowPaint.setColor(col);
            path.reset();
            path.moveTo(ptA[6], ptA[7]);
            path.lineTo(bx + px, by + py);
            path.lineTo(bx - px, by - py);
            path.close();
            canvas.drawPath(path, arrowPaint);
        }
    }

    private void drawNode(Canvas canvas, Node n) {
        float k = density * scale;
        float l = tx + n.x * k;
        float t = ty + n.y * k;
        float w = n.w * k;
        float h = n.h * k;
        if (l > getWidth() || t > getHeight() || l + w < 0 || t + h < 0) {
            return;
        }
        float radius = Math.max(Ui.dp(5f), Math.min(Ui.dp(22f), Ui.dp(14f) * scale));
        int col = ExtrasKit.colorOf(n.color);
        rect.set(l, t, l + w, t + h);

        // sombra
        rect.offset(0f, Ui.dp(2.5f));
        canvas.drawRoundRect(rect, radius, radius, shadowPaint);
        rect.offset(0f, -Ui.dp(2.5f));

        int fill;
        int stroke;
        if (col != 0) {
            fill = Ui.withAlpha(Ui.mix(col, 0xFF0B101C, 0.80f), 0xF2);
            stroke = Ui.alpha(col, 0.92f);
        } else {
            fill = 0xF0182032;
            stroke = 0x46FFFFFF;
        }
        fillPaint.setColor(fill);
        canvas.drawRoundRect(rect, radius, radius, fillPaint);

        boolean isSelected = selectedId == n.id;
        boolean isLinkSource = linkMode && linkFromId == n.id;
        boolean isLinkTarget = linkMode && n.id != linkFromId;
        if (isSelected || isLinkSource) {
            glowPaint.setColor(0x40FFFFFF);
            glowPaint.setStrokeWidth(Ui.dp(7f));
            canvas.drawRoundRect(rect, radius, radius, glowPaint);
        }
        strokePaint.setStrokeWidth(Ui.dp(1.3f));
        strokePaint.setColor(stroke);
        canvas.drawRoundRect(rect, radius, radius, strokePaint);

        if (isSelected || isLinkSource) {
            strokePaint.setStrokeWidth(Ui.dp(2.1f));
            strokePaint.setColor(isLinkSource ? Ui.CYAN : Ui.INK);
            canvas.drawRoundRect(rect, radius, radius, strokePaint);
        } else if (isLinkTarget) {
            strokePaint.setStrokeWidth(Ui.dp(1.9f));
            strokePaint.setColor(Ui.alpha(Ui.CYAN, 0.85f));
            canvas.drawRoundRect(rect, radius, radius, strokePaint);
        }

        // texto
        float pad = Ui.dp(11f) * Math.max(0.6f, scale);
        pad = Math.min(pad, Math.min(w, h) * 0.22f);
        float textSize = Ui.sp(13.5f) * Math.max(0.55f, scale);
        textPaint.setTextSize(textSize);
        float lineH = textSize * 1.32f;
        String txt = n.text == null ? "" : n.text.trim();
        if (txt.isEmpty()) {
            textPaint.setColor(Ui.alpha(Ui.INK3, 0.9f));
            textPaint.setTypeface(Ui.font(Ui.REGULAR));
            canvas.drawText("Bloco vazio", l + pad, t + pad + textSize * 0.85f, textPaint);
            return;
        }
        textPaint.setColor(Ui.INK);
        textPaint.setTypeface(Ui.font(Ui.MEDIUM));
        float maxW = w - pad * 2f;
        float maxH = h - pad * 2f;
        int maxLines = Math.max(1, (int) Math.floor((maxH + (lineH - textSize) * 0.5f) / lineH));
        if (maxLines > 12) {
            maxLines = 12;
        }
        if (maxW <= 4f) {
            return;
        }
        List<String> lines = wrap(txt, textPaint, maxW, maxLines);
        float baseline = t + pad + textSize * 0.88f;
        for (int i = 0; i < lines.size(); i++) {
            canvas.drawText(lines.get(i), l + pad, baseline + i * lineH, textPaint);
        }
    }

    private static String ellipsize(String s, Paint p, float maxW) {
        if (p.measureText(s) <= maxW) {
            return s;
        }
        String ell = "…";
        int end = s.length();
        while (end > 0 && p.measureText(s.substring(0, end) + ell) > maxW) {
            end--;
        }
        return end <= 0 ? ell : s.substring(0, end).trim() + ell;
    }

    /** Quebra o texto em até maxLines linhas; a última ganha reticências se sobrou conteúdo. */
    static List<String> wrap(String text, Paint p, float maxW, int maxLines) {
        List<String> out = new ArrayList<String>();
        if (maxLines <= 0) {
            return out;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] paras = normalized.split("\n", -1);
        boolean truncated = false;
        for (int pi = 0; pi < paras.length && !truncated; pi++) {
            String para = paras[pi];
            if (para.trim().isEmpty()) {
                if (out.size() >= maxLines) {
                    truncated = true;
                    break;
                }
                out.add("");
                continue;
            }
            String[] words = para.trim().split("\\s+");
            StringBuilder line = new StringBuilder();
            for (int wi = 0; wi < words.length; wi++) {
                String wd = words[wi];
                String cand = line.length() == 0 ? wd : line.toString() + " " + wd;
                if (p.measureText(cand) <= maxW) {
                    line.setLength(0);
                    line.append(cand);
                    continue;
                }
                if (line.length() > 0) {
                    if (out.size() >= maxLines) {
                        truncated = true;
                        break;
                    }
                    out.add(line.toString());
                    line.setLength(0);
                }
                String rest = wd;
                while (p.measureText(rest) > maxW && rest.length() > 1) {
                    int n = p.breakText(rest, true, maxW, null);
                    if (n <= 0) {
                        n = 1;
                    }
                    if (out.size() >= maxLines) {
                        truncated = true;
                        break;
                    }
                    out.add(rest.substring(0, n));
                    rest = rest.substring(n);
                }
                if (truncated) {
                    break;
                }
                line.append(rest);
            }
            if (truncated) {
                break;
            }
            if (line.length() > 0) {
                if (out.size() >= maxLines) {
                    truncated = true;
                    break;
                }
                out.add(line.toString());
            }
        }
        if (truncated && !out.isEmpty()) {
            int last = out.size() - 1;
            out.set(last, ellipsize(out.get(last) + "…", p, maxW));
        }
        return out;
    }
}
