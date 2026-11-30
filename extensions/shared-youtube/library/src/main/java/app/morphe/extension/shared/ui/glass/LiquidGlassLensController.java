/*
 * Copyright 2026 Morphe.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.ui.glass;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ui.Dim;

/**
 * Interactive draggable liquid glass lens overlay for the glass navigation bar (Android 13+).
 */
public final class LiquidGlassLensController {

    private static final float LENS_MAX_WIDTH = Dim.dp(92);
    private static final float LENS_MIN_WIDTH = Dim.dp(62);
    private static final float LENS_VERTICAL_EXPANSION = Dim.dp(4);
    private static final float MAX_STRETCH_PX = Dim.dp(12);

    private static final long POP_IN_DURATION_MS = 180;
    private static final long SNAP_DURATION_MS = 280;

    private final View pivotBar;
    private final GlassCapsuleDrawable.Host host;
    private final GlassCapsuleDrawable capsuleDrawable;
    private final int touchSlop;

    @Nullable
    private final ShaderRenderer shaderRenderer;

    private final Rect bounds = new Rect();
    private final RectF capsule = new RectF();
    private final int[] barLocation = new int[2];

    private boolean isTracking;
    private boolean isDragging;
    private boolean isDispatchingSyntheticTap;

    private float downX;
    private float downY;
    private float lastMoveX;
    private long lastMoveTime;

    private float lensCenterX;
    private float lensWidth;
    private float lensVelocityX;
    private float lensProgress; // 0 = hidden, 1 = active bubble

    private float snapStartCenterX;
    private float snapTargetCenterX;
    private float snapStartWidth;
    private float snapTargetWidth;
    private float snapStartProgress;

    @Nullable
    private ValueAnimator popAnimator;
    @Nullable
    private ValueAnimator snapAnimator;

    public LiquidGlassLensController(
            @NonNull View pivotBar,
            @NonNull GlassCapsuleDrawable.Host host,
            @NonNull GlassCapsuleDrawable capsuleDrawable) {
        this.pivotBar = pivotBar;
        this.host = host;
        this.capsuleDrawable = capsuleDrawable;
        this.touchSlop = ViewConfiguration.get(pivotBar.getContext()).getScaledTouchSlop();
        this.shaderRenderer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? new ShaderRenderer()
                : null;
    }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    public boolean isActive() {
        return shaderRenderer != null && (isDragging || lensProgress > 0.005f);
    }

    @NonNull
    public MotionEvent onTouchEvent(@NonNull MotionEvent event) {
        if (shaderRenderer == null || isDispatchingSyntheticTap) {
            return event;
        }
        if (!GlassNavigationBarLayout.isHorizontalBottomBar(pivotBar)) {
            resetDragState();
            return event;
        }

        final int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN -> {
                updateCapsuleBounds();
                final float x = event.getX();
                final float y = event.getY();
                if (capsule.width() > 0 && x >= capsule.left && x <= capsule.right
                        && y >= capsule.top - Dim.dp8 && y <= capsule.bottom + Dim.dp8) {
                    cancelAnimators();
                    isTracking = true;
                    isDragging = false;
                    downX = x;
                    downY = y;
                    lastMoveX = x;
                    lastMoveTime = SystemClock.uptimeMillis();
                    lensVelocityX = 0f;
                } else {
                    isTracking = false;
                    isDragging = false;
                }
            }

            case MotionEvent.ACTION_MOVE -> {
                if (!isTracking) return event;

                final float x = event.getX();
                final float y = event.getY();
                final float dx = x - downX;
                final float dy = y - downY;

                if (!isDragging) {
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 0.75f) {
                        startDragging(x);
                        return makeCancelEvent(event);
                    }
                    return event;
                }

                updateDragPosition(x);
                return makeCancelEvent(event);
            }

            case MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    finishDragging(event.getX());
                    return makeCancelEvent(event);
                }
                isTracking = false;
            }

            case MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    cancelDragging();
                } else {
                    isTracking = false;
                }
            }
        }

        return event;
    }

    private void startDragging(float touchX) {
        isDragging = true;
        updateCapsuleBounds();

        View targetTab = findTabAtX(touchX);
        lensWidth = computeLensWidth(targetTab);
        lensCenterX = clampCenterX(touchX, lensWidth);
        lastMoveX = touchX;
        lastMoveTime = SystemClock.uptimeMillis();

        cancelAnimators();
        popAnimator = ValueAnimator.ofFloat(lensProgress, 1f);
        popAnimator.setDuration(POP_IN_DURATION_MS);
        popAnimator.setInterpolator(new OvershootInterpolator(1.3f));
        popAnimator.addUpdateListener(anim -> {
            lensProgress = (float) anim.getAnimatedValue();
            capsuleDrawable.setIndicatorAlphaScale(Math.max(0f, 1f - lensProgress * 1.3f));
            pivotBar.invalidate();
        });
        popAnimator.start();
    }

    private void updateDragPosition(float touchX) {
        updateCapsuleBounds();
        final long now = SystemClock.uptimeMillis();
        final float dt = Math.max(1f, now - lastMoveTime);
        final float instantVel = (touchX - lastMoveX) / dt * 16f; // px per frame (~60fps normalized)
        lensVelocityX = lensVelocityX * 0.65f + instantVel * 0.35f;
        lastMoveX = touchX;
        lastMoveTime = now;

        View hoveredTab = findTabAtX(touchX);
        float desiredWidth = computeLensWidth(hoveredTab);
        lensWidth = lensWidth * 0.8f + desiredWidth * 0.2f;
        lensCenterX = clampCenterX(touchX, lensWidth);
        pivotBar.invalidate();
    }

    private void finishDragging(float releaseX) {
        isTracking = false;
        isDragging = false;
        updateCapsuleBounds();

        View targetTab = findTabAtX(releaseX);
        if (targetTab != null) {
            final float targetLeft = GlassNavigationBarLayout.getLeftIn(targetTab, pivotBar);
            snapTargetWidth = computeLensWidth(targetTab);
            snapTargetCenterX = Float.isNaN(targetLeft)
                    ? clampCenterX(releaseX, snapTargetWidth)
                    : clampCenterX(targetLeft + targetTab.getWidth() / 2f, snapTargetWidth);
            dispatchSyntheticTap(targetTab);
        } else {
            snapTargetWidth = lensWidth;
            snapTargetCenterX = lensCenterX;
        }
        startSnapOutAnimation();
    }

    private void cancelDragging() {
        isTracking = false;
        isDragging = false;
        updateCapsuleBounds();

        View selected = host.getSelectedTabView();
        if (selected != null) {
            final float left = GlassNavigationBarLayout.getLeftIn(selected, pivotBar);
            snapTargetWidth = computeLensWidth(selected);
            snapTargetCenterX = Float.isNaN(left)
                    ? lensCenterX
                    : clampCenterX(left + selected.getWidth() / 2f, snapTargetWidth);
        } else {
            snapTargetWidth = lensWidth;
            snapTargetCenterX = lensCenterX;
        }
        startSnapOutAnimation();
    }

    private void startSnapOutAnimation() {
        cancelAnimators();
        snapStartCenterX = lensCenterX;
        snapStartWidth = lensWidth;
        snapStartProgress = lensProgress;
        lensVelocityX = 0f;

        snapAnimator = ValueAnimator.ofFloat(0f, 1f);
        snapAnimator.setDuration(SNAP_DURATION_MS);
        snapAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        snapAnimator.addUpdateListener(anim -> {
            final float t = (float) anim.getAnimatedValue();
            // Move swiftly to target tab first, then shrink smoothly into resting indicator
            final float moveT = Math.min(1f, t * 1.45f);
            lensCenterX = snapStartCenterX + (snapTargetCenterX - snapStartCenterX) * moveT;
            lensWidth = snapStartWidth + (snapTargetWidth - snapStartWidth) * moveT;

            final float fadeT = Math.max(0f, (t - 0.15f) / 0.85f);
            lensProgress = snapStartProgress * (1f - fadeT);
            capsuleDrawable.setIndicatorAlphaScale(Math.max(0f, Math.min(1f, 1f - lensProgress)));
            pivotBar.invalidate();
        });
        snapAnimator.start();
    }

    private void dispatchSyntheticTap(@NonNull View targetTab) {
        if (!targetTab.isShown() || targetTab.getWidth() <= 0 || targetTab.getHeight() <= 0) return;

        final float localTabLeft = GlassNavigationBarLayout.getLeftIn(targetTab, pivotBar);
        if (Float.isNaN(localTabLeft)) return;

        final float localX = localTabLeft + targetTab.getWidth() / 2f;
        final float localY = capsule.height() > 0
                ? capsule.centerY()
                : pivotBar.getHeight() / 2f;

        pivotBar.getLocationOnScreen(barLocation);
        final float rawX = barLocation[0] + localX;
        final float rawY = barLocation[1] + localY;
        final long downTime = SystemClock.uptimeMillis();

        MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, rawX, rawY, 0);
        MotionEvent up = MotionEvent.obtain(downTime, downTime + 10, MotionEvent.ACTION_UP, rawX, rawY, 0);
        down.offsetLocation(-barLocation[0], -barLocation[1]);
        up.offsetLocation(-barLocation[0], -barLocation[1]);

        isDispatchingSyntheticTap = true;
        try {
            pivotBar.dispatchTouchEvent(down);
            pivotBar.dispatchTouchEvent(up);
        } finally {
            isDispatchingSyntheticTap = false;
            down.recycle();
            up.recycle();
        }
    }

    private void resetDragState() {
        isTracking = false;
        isDragging = false;
        lensProgress = 0f;
        lensVelocityX = 0f;
        cancelAnimators();
        capsuleDrawable.setIndicatorAlphaScale(1f);
    }

    private void cancelAnimators() {
        if (popAnimator != null) {
            popAnimator.cancel();
            popAnimator = null;
        }
        if (snapAnimator != null) {
            snapAnimator.cancel();
            snapAnimator = null;
        }
    }

    private void updateCapsuleBounds() {
        bounds.set(0, 0, pivotBar.getWidth(), pivotBar.getHeight());
        host.getCapsule(bounds, capsule);
    }

    @Nullable
    private View findTabAtX(float x) {
        if (!(pivotBar instanceof ViewGroup bar) || bar.getChildCount() == 0) return null;
        if (!(bar.getChildAt(0) instanceof ViewGroup tabs)) return null;

        View closest = null;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0, count = tabs.getChildCount(); i < count; i++) {
            View child = tabs.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getWidth() <= 0) continue;

            final float left = GlassNavigationBarLayout.getLeftIn(child, pivotBar);
            if (Float.isNaN(left)) continue;
            final float right = left + child.getWidth();
            if (x >= left && x <= right) {
                return child;
            }
            final float center = (left + right) / 2f;
            final float dist = Math.abs(x - center);
            if (dist < bestDist) {
                bestDist = dist;
                closest = child;
            }
        }
        return closest;
    }

    private float computeLensWidth(@Nullable View tab) {
        if (tab == null || tab.getWidth() <= 0) return LENS_MAX_WIDTH;
        return Math.max(LENS_MIN_WIDTH, Math.min(LENS_MAX_WIDTH, tab.getWidth() * 0.92f));
    }

    private float clampCenterX(float x, float width) {
        final float halfW = width / 2f;
        final float minX = capsule.left + halfW - Dim.dp2;
        final float maxX = capsule.right - halfW + Dim.dp2;
        if (minX >= maxX) return capsule.centerX();
        return Math.max(minX, Math.min(maxX, x));
    }

    @NonNull
    private static MotionEvent makeCancelEvent(@NonNull MotionEvent original) {
        MotionEvent cancel = MotionEvent.obtain(original);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        return cancel;
    }

    /**
     * Called at the end of PivotBar.dispatchDraw(Canvas) to composite the refractive lens bubble.
     */
    public void afterDispatchDraw(@NonNull Canvas canvas) {
        if (shaderRenderer == null || !isActive() || !canvas.isHardwareAccelerated()) {
            return;
        }
        if (shaderRenderer.isRecording()) {
            return;
        }

        final int width = pivotBar.getWidth();
        final int height = pivotBar.getHeight();
        if (width <= 0 || height <= 0) return;

        updateCapsuleBounds();
        if (capsule.width() <= 0 || capsule.height() <= 0) return;

        try {
            // Subtle velocity stretch when dragging rapidly
            final float stretchX = Math.min(MAX_STRETCH_PX, Math.abs(lensVelocityX) * 0.45f) * lensProgress;
            final float baseHeight = Math.max(Dim.dp(40), capsule.height() - Dim.dp4);
            final float expandedHeight = Math.min(
                    height - Dim.dp2,
                    baseHeight + LENS_VERTICAL_EXPANSION * 2f * lensProgress);

            final float halfW = (lensWidth * (0.88f + 0.16f * lensProgress) + stretchX) / 2f;
            final float halfH = expandedHeight / 2f;
            final float centerY = Math.max(halfH + Dim.dp1,
                    Math.min(height - halfH - Dim.dp1, capsule.centerY()));
            final float cornerRadius = Math.min(halfW, halfH);

            final boolean isDark = host.isOverDarkPlayer() || host.isOverVideo()
                    || app.morphe.extension.shared.Utils.isDarkModeEnabled();

            shaderRenderer.render(
                    pivotBar, canvas, width, height,
                    lensCenterX, centerY, halfW, halfH, cornerRadius,
                    lensProgress, isDark);

            // Smoothly decay velocity toward zero if finger pauses while held down
            if (isDragging && Math.abs(lensVelocityX) > 0.25f) {
                lensVelocityX *= 0.8f;
                pivotBar.postInvalidateOnAnimation();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "LiquidGlassLensController draw failure", ex);
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class ShaderRenderer {

        private static final String LIQUID_GLASS_AGSL = """
                uniform shader content;
                uniform float2 center;
                uniform float2 halfSize;
                uniform float cornerRadius;
                uniform float progress;
                uniform float isDark;

                float sdRoundedBox(float2 p, float2 b, float r) {
                    float2 q = abs(p) - b + r;
                    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
                }

                half4 main(float2 fragCoord) {
                    if (progress <= 0.001) {
                        return half4(0.0);
                    }

                    float2 p = fragCoord - center;
                    float d = sdRoundedBox(p, halfSize, cornerRadius);

                    // Soft drop shadow outside the lens
                    if (d > 0.0) {
                        float shadowRange = 18.0 * progress;
                        if (d > shadowRange) {
                            return half4(0.0);
                        }
                        float2 sp = fragCoord - (center + float2(0.0, 5.0 * progress));
                        float sd = sdRoundedBox(sp, halfSize, cornerRadius);
                        float shadow = exp(-max(sd, 0.0) * 0.22) * 0.22 * progress;
                        shadow *= smoothstep(0.0, 1.5, d);
                        return half4(0.0, 0.0, 0.0, shadow);
                    }

                    float aa = smoothstep(1.0, -1.0, d);
                    float minHalf = max(1.0, min(halfSize.x, halfSize.y));
                    float edgeBand = minHalf * 0.56;
                    float edgeT = clamp(1.0 - (-d / edgeBand), 0.0, 1.0);
                    float rimCurve = edgeT * edgeT * edgeT;

                    float eps = 1.5;
                    float2 grad = float2(
                        sdRoundedBox(p + float2(eps, 0.0), halfSize, cornerRadius)
                            - sdRoundedBox(p - float2(eps, 0.0), halfSize, cornerRadius),
                        sdRoundedBox(p + float2(0.0, eps), halfSize, cornerRadius)
                            - sdRoundedBox(p - float2(0.0, eps), halfSize, cornerRadius)
                    );
                    float2 normal = grad / max(length(grad), 0.0001);

                    // Center magnification + curved edge refraction
                    float zoom = mix(1.0, 1.16, progress);
                    float2 magnifiedOffset = p / zoom;
                    float refractStrength = minHalf * 0.34 * rimCurve * progress;
                    float2 baseSample = center + magnifiedOffset - normal * refractStrength;

                    // Subtle chromatic dispersion along the glass rim
                    float disp = 2.6 * rimCurve * progress;
                    half4 colR = content.eval(baseSample + normal * disp);
                    half4 colG = content.eval(baseSample);
                    half4 colB = content.eval(baseSample - normal * disp);
                    float3 refractedRgb = float3(colR.r, colG.g, colB.b);
                    float sampledAlpha = clamp(colG.a, 0.0, 1.0);

                    // Glass body tint + sheen + specular rim
                    float tintAlpha = (isDark > 0.5 ? 0.07 : 0.14) * progress;
                    float verticalT = clamp((p.y + halfSize.y) / max(1.0, 2.0 * halfSize.y), 0.0, 1.0);
                    float sheen = pow(1.0 - verticalT, 2.2) * (isDark > 0.5 ? 0.14 : 0.24) * progress;

                    float rimGlow = exp(d * 0.34) * (isDark > 0.5 ? 0.44 : 0.68) * progress;
                    float lightDir = clamp(0.65 - normal.y * 0.45 + abs(normal.x) * 0.25, 0.2, 1.2);
                    rimGlow *= lightDir;

                    float innerBevel = exp(-abs(d + 2.5) * 0.9) * (isDark > 0.5 ? 0.14 : 0.08) * progress;

                    float glassAlpha = clamp(tintAlpha + sheen + rimGlow * 0.75, 0.0, 1.0);
                    float3 glassRgb = float3(1.0) * (tintAlpha + sheen + rimGlow * 0.75);

                    float3 finalRgb = glassRgb + refractedRgb * (1.0 - glassAlpha);
                    finalRgb *= (1.0 - innerBevel);
                    float outAlpha = clamp(glassAlpha + sampledAlpha * (1.0 - glassAlpha), 0.0, 1.0);

                    return half4(clamp(finalRgb, 0.0, 1.0) * aa, outAlpha * aa);
                }
                """;

        private final RenderNode contentNode = new RenderNode("LiquidGlassContent");
        private final RenderNode lensNode = new RenderNode("LiquidGlassLens");
        private final RuntimeShader shader = new RuntimeShader(LIQUID_GLASS_AGSL);
        private boolean recording;

        boolean isRecording() {
            return recording;
        }

        void render(
                @NonNull View pivotBar,
                @NonNull Canvas canvas,
                int width,
                int height,
                float centerX,
                float centerY,
                float halfW,
                float halfH,
                float cornerRadius,
                float progress,
                boolean isDark) {
            contentNode.setPosition(0, 0, width, height);
            recording = true;
            RecordingCanvas contentCanvas = contentNode.beginRecording(width, height);
            try {
                pivotBar.draw(contentCanvas);
            } finally {
                contentNode.endRecording();
                recording = false;
            }

            shader.setFloatUniform("center", centerX, centerY);
            shader.setFloatUniform("halfSize", halfW, halfH);
            shader.setFloatUniform("cornerRadius", cornerRadius);
            shader.setFloatUniform("progress", progress);
            shader.setFloatUniform("isDark", isDark ? 1.0f : 0.0f);

            lensNode.setPosition(0, 0, width, height);
            RecordingCanvas lensCanvas = lensNode.beginRecording(width, height);
            try {
                lensCanvas.drawRenderNode(contentNode);
            } finally {
                lensNode.endRecording();
            }
            lensNode.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"));

            canvas.drawRenderNode(lensNode);
        }
    }
}
