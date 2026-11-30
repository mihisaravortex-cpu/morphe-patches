/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/4338
 * https://github.com/MorpheApp/morphe-patches/pull/4621
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.ui.glass;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.Dim;

/**
 * Draws a navigation bar or a miniplayer as a floating, rounded, translucent capsule, shared by the apps.
 * <p>
 * No extra copy of the content behind the bar is made. If the app draws its own blurred background,
 * that background is kept and clipped to the capsule. The frosted look otherwise comes from a tinted fill,
 * a soft gradient, a rim lit from outside, a dark line inside it and a shadow, all drawn by this drawable,
 * which is set as the background of the navigation bar. Everything outside the capsule is left transparent.
 * The selected button has a rounded indicator, which moves to the next selected button.
 */
@SuppressWarnings("deprecation")
public final class GlassCapsuleDrawable extends Drawable {

    /**
     * What the app tells the drawable.
     */
    public interface Host {
        /**
         * Sets where the capsule is drawn.
         *
         * @param bounds  The bounds of the drawable, the size of the navigation bar.
         * @param capsule Set to the capsule.
         */
        void getCapsule(Rect bounds, RectF capsule);

        /**
         * @return The view of the selected button, or null if none.
         */
        @Nullable
        View getSelectedTabView();

        /**
         * @return If the bar is over a player that is always dark, whatever the app theme,
         *         such as the Shorts player. The bar is then kept black around the capsule.
         */
        default boolean isOverDarkPlayer() {
            return false;
        }

        /**
         * @return If the capsule is drawn over a playing video, such as a miniplayer that shows the video
         *         behind its controls. The capsule then has the colors it has over a dark player,
         *         but nothing is drawn around it.
         */
        default boolean isOverVideo() {
            return false;
        }

        /**
         * Draws what is behind the bar, such as blurred, if the app does not give the bar a blurred
         * background. The canvas is clipped to the capsule, and the fill of the glass is drawn over it.
         */
        default void drawBackdrop(Canvas canvas) {
        }

        /**
         * @return The corner radius of the capsule, by default half its height.
         */
        default float getCornerRadius(RectF capsule) {
            return capsule.height() / 2;
        }
    }

    private static final int STYLE_UNKNOWN = -1;
    private static final int STYLE_LIGHT = 0;
    private static final int STYLE_DARK = 1;
    private static final int STYLE_DARK_PLAYER = 2;

    private static final int SHADOW_LAYERS = 3;

    private static final long INDICATOR_ANIMATION_MILLISECONDS = 200;

    private static final int INDICATOR_INSET = Dim.dp4;
    private static final int INDICATOR_MAX_WIDTH = Dim.dp(96);
    private static final float STROKE_WIDTH = Dim.dp1;

    /**
     * The rim of the capsule, lit from outside, and the dark line inside it, which give the glass its thickness.
     */
    private static final float RIM_WIDTH = Dim.dp(1.5f);
    private static final float BEVEL_WIDTH = Dim.dp1;

    /**
     * The view the drawable is the background of.
     */
    private final View view;
    private final Host host;

    /**
     * How opaque the glass is: 1 keeps the default alphas, 0 is fully clear, 2 doubles them.
     */
    private float opacityScale;

    /**
     * If the glass is tinted white with the dark theme.
     */
    private boolean lightTint;

    /**
     * How bright the rim is: 1 keeps the default alphas, 0 draws no rim, 2 doubles them.
     */
    private float rimScale;

    /**
     * The color the glass is tinted with, such as of the album art, or 0 for the colors of the theme.
     */
    @ColorInt
    private int tintColor;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF capsule = new RectF();
    private final Path capsulePath = new Path();

    /**
     * The blurred background of the app, drawn inside the capsule, or null if the app
     * gave the bar a plain color.
     */
    @Nullable
    private Drawable appBackground;

    /**
     * If drawing the background of the app failed, so it is no longer drawn.
     */
    private static boolean appBackgroundFailed;

    private final Drawable.Callback appBackgroundCallback = new Drawable.Callback() {
        @Override
        public void invalidateDrawable(@NonNull Drawable who) {
            invalidateSelf();
        }

        @Override
        public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
            scheduleSelf(what, when);
        }

        @Override
        public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
            unscheduleSelf(what);
        }
    };

    private final RectF scratch = new RectF();

    private int style = STYLE_UNKNOWN;
    private int shadowAlpha;

    @ColorInt
    private int sheenTopColor;

    @ColorInt
    private int strokeTopColor;

    @ColorInt
    private int strokeBottomColor;

    /**
     * The rim is brightest at the rounded ends of the capsule, where the light hits the edge.
     */
    @ColorInt
    private int rimEndColor;

    @ColorInt
    private int rimMiddleColor;

    /**
     * The edges of the capsule the gradients were made for.
     */
    private float shaderTop = Float.NaN;
    private float shaderBottom = Float.NaN;
    private float shaderLeft = Float.NaN;
    private float shaderRight = Float.NaN;

    @ColorInt
    private int fillColor;

    /**
     * There is no fill over the blurred background of the app, which has its own tint.
     */
    private boolean fillOverBlur;

    private final ValueAnimator indicatorAnimator = ValueAnimator.ofFloat(0, 1);
    private float animationFromLeft;
    private float animationFromRight;
    private boolean animationFromValid;

    /**
     * The horizontal edges of the selected tab indicator in the last frame.
     */
    private float lastIndicatorLeft;
    private float lastIndicatorRight;
    private boolean lastIndicatorValid;

    private float indicatorAlphaScale = 1f;
    private int baseIndicatorAlpha = 255;

    /**
     * @param view         The view the drawable is set as the background of.
     * @param opacityScale How opaque the glass is: 1 keeps the default alphas, 0 is fully clear, 2 doubles them.
     */
    public GlassCapsuleDrawable(View view, Host host, float opacityScale) {
        this(view, host, opacityScale, false);
    }

    /**
     * @param lightTint If the glass is tinted white with the dark theme, a lighter and clearer glass,
     *                  instead of with a lighter shade of the background.
     */
    public GlassCapsuleDrawable(View view, Host host, float opacityScale, boolean lightTint) {
        this(view, host, opacityScale, lightTint, 1);
    }

    /**
     * @param rimScale How bright the rim is: 1 keeps the default alphas, 0 draws no rim, 2 doubles them.
     */
    public GlassCapsuleDrawable(View view, Host host, float opacityScale, boolean lightTint, float rimScale) {
        this.view = view;
        this.host = host;
        this.opacityScale = opacityScale;
        this.lightTint = lightTint;
        this.rimScale = rimScale;

        fillPaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(Color.BLACK);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(STROKE_WIDTH);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(RIM_WIDTH);
        bevelPaint.setStyle(Paint.Style.STROKE);
        bevelPaint.setStrokeWidth(BEVEL_WIDTH);
        indicatorPaint.setStyle(Paint.Style.FILL);

        indicatorAnimator.setDuration(INDICATOR_ANIMATION_MILLISECONDS);
        indicatorAnimator.setInterpolator(new DecelerateInterpolator());
        indicatorAnimator.addUpdateListener(animation -> invalidateSelf());

        updateStyle();
    }

    /**
     * @return The alpha scaled by the opacity, at most fully opaque.
     */
    public static float scaledAlpha(float alpha, float opacityScale) {
        return Math.max(0, Math.min(1, alpha * opacityScale));
    }

    private float scaledAlpha(float alpha) {
        return scaledAlpha(alpha, opacityScale);
    }

    @ColorInt
    private static int withAlpha(@ColorInt int color, float alpha) {
        return (color & 0x00FFFFFF) | (Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24);
    }

    @ColorInt
    private static int blend(@ColorInt int from, float fraction) {
        final float inverse = 1 - fraction;
        return Color.rgb(
                Math.round(Color.red(from) * inverse + Color.red(Color.WHITE) * fraction),
                Math.round(Color.green(from) * inverse + Color.green(Color.WHITE) * fraction),
                Math.round(Color.blue(from) * inverse + Color.blue(Color.WHITE) * fraction)
        );
    }

    /**
     * Makes a color vivid and bright enough to tint the glass, so a dark or dull color of an album art
     * still gives a clear tint.
     */
    @ColorInt
    public static int toTintColor(@ColorInt int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] > 0.06f) {
            hsv[1] = Math.max(0.48f, Math.min(0.88f, hsv[1] * 1.3f));
            hsv[2] = Math.max(0.58f, Math.min(0.88f, hsv[2] * 1.4f));
        } else {
            // Gray stays gray.
            hsv[2] = Math.max(0.50f, Math.min(0.80f, hsv[2]));
        }
        return Color.HSVToColor(hsv);
    }

    /**
     * Changes how opaque the glass is, if it is tinted white and how bright the rim is,
     * such as after the settings changed.
     */
    public void setStyle(float opacityScale, boolean lightTint, float rimScale) {
        if (this.opacityScale == opacityScale && this.lightTint == lightTint && this.rimScale == rimScale) return;
        this.opacityScale = opacityScale;
        this.lightTint = lightTint;
        this.rimScale = rimScale;
        style = STYLE_UNKNOWN;
        updateStyle();
    }

    /**
     * Tints the glass with a color, such as of the album art.
     *
     * @param color The color, made vivid with {@link #toTintColor(int)}, or 0 for the colors of the theme.
     */
    public void setTintColor(@ColorInt int color) {
        final int newTint = color == 0 ? 0 : toTintColor(color);
        if (newTint == tintColor) return;
        tintColor = newTint;
        style = STYLE_UNKNOWN;
        updateStyle();
    }

    /**
     * Scales the opacity of the resting tab indicator (used while the interactive liquid glass lens is active).
     */
    public void setIndicatorAlphaScale(float scale) {
        final float clamped = Math.max(0f, Math.min(1f, scale));
        if (this.indicatorAlphaScale == clamped) return;
        this.indicatorAlphaScale = clamped;
        invalidateSelf();
    }

    /**
     * Updates the colors if the theme changed or the bar moved over or away from a dark player.
     */
    public void updateStyle() {
        final int newStyle = host.isOverDarkPlayer() || host.isOverVideo()
                ? STYLE_DARK_PLAYER
                : Utils.isDarkModeEnabled() ? STYLE_DARK : STYLE_LIGHT;
        if (newStyle == style) return;
        style = newStyle;

        if (tintColor != 0) {
            // The tint is drawn over the blurred background of the app as well.
            final int base = lightTint ? blend(tintColor, 0.55f) : tintColor;
            fillColor = withAlpha(base, scaledAlpha(lightTint ? 0.44f : 0.54f));
            sheenTopColor = withAlpha(blend(tintColor, lightTint ? 0.75f : 0.45f), lightTint ? 0.28f : 0.18f);
            strokeTopColor = withAlpha(blend(tintColor, 0.70f), 0.40f * rimScale);
            strokeBottomColor = withAlpha(tintColor, 0.12f * rimScale);
            rimEndColor = withAlpha(blend(tintColor, 0.80f), 0.60f * rimScale);
            rimMiddleColor = withAlpha(blend(tintColor, 0.50f), 0.18f * rimScale);
            bevelPaint.setColor(withAlpha(Color.BLACK, (lightTint ? 0.18f : 0.30f) * rimScale));
            indicatorPaint.setColor(withAlpha(blend(tintColor, lightTint ? 0.65f : 0.35f), 0.30f));
            shadowAlpha = Math.round(0.14f * 255);
        } else switch (newStyle) {
            case STYLE_DARK_PLAYER -> {
                // The player is always dark, whatever the app theme.
                fillColor = withAlpha(Color.BLACK, scaledAlpha(0.45f));
                sheenTopColor = withAlpha(Color.WHITE, 0.06f);
                strokeTopColor = withAlpha(Color.WHITE, 0.20f * rimScale);
                strokeBottomColor = withAlpha(Color.WHITE, 0.05f * rimScale);
                rimEndColor = withAlpha(Color.WHITE, 0.45f * rimScale);
                rimMiddleColor = withAlpha(Color.WHITE, 0.10f * rimScale);
                bevelPaint.setColor(withAlpha(Color.BLACK, 0.35f * rimScale));
                indicatorPaint.setColor(withAlpha(Color.WHITE, 0.15f));
                shadowAlpha = Math.round(0.10f * 255);
            }
            case STYLE_DARK -> {
                final int background = ThemeUtils.getAppBackgroundColor();
                fillColor = lightTint
                        ? withAlpha(Color.WHITE, scaledAlpha(0.30f))
                        : withAlpha(blend(background, 0.14f), scaledAlpha(0.50f));
                sheenTopColor = withAlpha(Color.WHITE, lightTint ? 0.16f : 0.10f);
                strokeTopColor = withAlpha(Color.WHITE, 0.30f * rimScale);
                strokeBottomColor = withAlpha(Color.WHITE, 0.06f * rimScale);
                rimEndColor = withAlpha(Color.WHITE, 0.50f * rimScale);
                rimMiddleColor = withAlpha(Color.WHITE, 0.12f * rimScale);
                bevelPaint.setColor(withAlpha(Color.BLACK, 0.35f * rimScale));
                indicatorPaint.setColor(withAlpha(Color.WHITE, 0.15f));
                shadowAlpha = Math.round(0.10f * 255);
            }
            default -> {
                final int background = ThemeUtils.getAppBackgroundColor();
                fillColor = withAlpha(blend(background, 0.6f), scaledAlpha(0.50f));
                sheenTopColor = withAlpha(Color.WHITE, 0.35f);
                strokeTopColor = withAlpha(Color.WHITE, 0.95f * rimScale);
                strokeBottomColor = withAlpha(Color.BLACK, 0.07f * rimScale);
                rimEndColor = withAlpha(Color.WHITE, 0.95f * rimScale);
                rimMiddleColor = withAlpha(Color.WHITE, 0.50f * rimScale);
                bevelPaint.setColor(withAlpha(Color.BLACK, 0.08f * rimScale));
                indicatorPaint.setColor(withAlpha(Color.BLACK, 0.08f));
                shadowAlpha = Math.round(0.05f * 255);
            }
        }

        baseIndicatorAlpha = Color.alpha(indicatorPaint.getColor());
        updateFillPaint();

        // The gradients are made again with the new colors.
        shaderTop = Float.NaN;
        invalidateSelf();
    }

    /**
     * @param background The background the app gave the navigation bar.
     */
    public void setAppBackground(@Nullable Drawable background) {
        if (appBackground != null && appBackground != background) {
            appBackground.setCallback(null);
        }

        // A plain color or an opaque background is the solid bar of the app, such as in
        // the Shorts player, and is left out so the capsule stays translucent.
        appBackground = background == null || appBackgroundFailed
                || background instanceof ColorDrawable
                || background.getOpacity() == PixelFormat.OPAQUE
                ? null
                : background;
        if (appBackground != null) {
            appBackground.setCallback(appBackgroundCallback);
            appBackground.setVisible(true, false);
            appBackground.setBounds(getBounds());
        }
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        if (appBackground != null) {
            appBackground.setBounds(bounds);
        }
    }

    /**
     * Moves the indicator to the selected button.
     */
    public void onSelectedTabChanged() {
        animationFromValid = lastIndicatorValid;
        animationFromLeft = lastIndicatorLeft;
        animationFromRight = lastIndicatorRight;

        indicatorAnimator.cancel();
        if (animationFromValid) {
            indicatorAnimator.start();
        } else {
            invalidateSelf();
        }
    }

    private void updateShaders() {
        if (capsule.top == shaderTop && capsule.bottom == shaderBottom
                && capsule.left == shaderLeft && capsule.right == shaderRight) return;
        shaderTop = capsule.top;
        shaderBottom = capsule.bottom;
        shaderLeft = capsule.left;
        shaderRight = capsule.right;

        final float radius = host.getCornerRadius(capsule);
        capsulePath.reset();
        capsulePath.addRoundRect(capsule, radius, radius, Path.Direction.CW);

        // Only made again when the size of the capsule or the colors change, not on every frame.
        sheenPaint.setShader(new LinearGradient(0, capsule.top, 0, capsule.bottom,
                sheenTopColor, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        strokePaint.setShader(new LinearGradient(0, capsule.top, 0, capsule.bottom,
                strokeTopColor, strokeBottomColor, Shader.TileMode.CLAMP));
        final float end = Math.min(0.5f, radius / capsule.width());
        rimPaint.setShader(new LinearGradient(capsule.left, 0, capsule.right, 0,
                new int[]{rimEndColor, rimMiddleColor, rimMiddleColor, rimEndColor},
                new float[]{0, end, 1 - end, 1}, Shader.TileMode.CLAMP));
    }

    private void updateFillPaint() {
        // The blurred background of the app is already tinted, unless the glass has a tint of its own.
        fillPaint.setColor(fillOverBlur && tintColor == 0 ? Color.TRANSPARENT : fillColor);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        try {
            host.getCapsule(getBounds(), capsule);
            if (capsule.width() <= 0 || capsule.height() <= 0) return;

            final float radius = host.getCornerRadius(capsule);
            updateShaders();

            // The dark player can end above the navigation bar, so the background of the window
            // would show around the capsule, which is white with the light theme.
            // The player is always dark, so the bar is kept black around the capsule.
            if (style == STYLE_DARK_PLAYER && !host.isOverVideo()) {
                canvas.drawColor(Color.BLACK);
            }

            // Soft shadow below the capsule.
            for (int i = SHADOW_LAYERS; i >= 1; i--) {
                scratch.set(capsule);
                scratch.inset(-i * 0.5f * STROKE_WIDTH, -i * 0.5f * STROKE_WIDTH);
                scratch.offset(0, i * STROKE_WIDTH);
                shadowPaint.setAlpha(shadowAlpha / i);
                final float shadowRadius = host.getCornerRadius(scratch);
                canvas.drawRoundRect(scratch, shadowRadius, shadowRadius, shadowPaint);
            }

            final boolean overBlur = appBackground != null && style != STYLE_DARK_PLAYER;
            if (overBlur != fillOverBlur) {
                fillOverBlur = overBlur;
                updateFillPaint();
            }
            if (overBlur) {
                // The blurred background of the app, only inside the capsule.
                final int saveCount = canvas.save();
                try {
                    canvas.clipPath(capsulePath);
                    appBackground.draw(canvas);
                } catch (Exception ex) {
                    // The background of the app may expect to be drawn by the bar itself.
                    Logger.printException(() -> "Glass navigation bar app background failure", ex);
                    appBackgroundFailed = true;
                    setAppBackground(null);
                } finally {
                    canvas.restoreToCount(saveCount);
                }
            } else if (style != STYLE_DARK_PLAYER) {
                final int saveCount = canvas.save();
                try {
                    canvas.clipPath(capsulePath);
                    host.drawBackdrop(canvas);
                } finally {
                    canvas.restoreToCount(saveCount);
                }
            }

            if (Color.alpha(fillPaint.getColor()) != 0) {
                canvas.drawRoundRect(capsule, radius, radius, fillPaint);
            }
            canvas.drawRoundRect(capsule, radius, radius, sheenPaint);

            drawIndicator(canvas);

            if (rimScale <= 0) return;

            // The dark line inside the rim, with corners that follow the capsule.
            final float bevelInset = RIM_WIDTH + BEVEL_WIDTH / 2;
            scratch.set(capsule);
            scratch.inset(bevelInset, bevelInset);
            final float bevelRadius = Math.max(0, radius - bevelInset);
            canvas.drawRoundRect(scratch, bevelRadius, bevelRadius, bevelPaint);

            // The rim lit from outside, brighter at the top.
            scratch.set(capsule);
            scratch.inset(RIM_WIDTH / 2, RIM_WIDTH / 2);
            final float rimRadius = Math.max(0, radius - RIM_WIDTH / 2);
            canvas.drawRoundRect(scratch, rimRadius, rimRadius, rimPaint);
            canvas.drawRoundRect(scratch, rimRadius, rimRadius, strokePaint);
        } catch (Exception ex) {
            Logger.printException(() -> "Glass navigation bar draw failure", ex);
        }
    }

    private void drawIndicator(Canvas canvas) {
        lastIndicatorValid = false;

        View tab = host.getSelectedTabView();
        if (tab == null || tab.getVisibility() != View.VISIBLE || tab.getWidth() <= 0) return;

        // The position of the tab inside the navigation bar.
        final float tabLeft = GlassNavigationBarLayout.getLeftIn(tab, view);
        if (Float.isNaN(tabLeft)) return;

        final float minLeft = capsule.left + INDICATOR_INSET;
        final float maxRight = capsule.right - INDICATOR_INSET;
        float targetLeft = tabLeft + INDICATOR_INSET;
        float targetRight = tabLeft + tab.getWidth() - INDICATOR_INSET;
        if (targetRight - targetLeft > INDICATOR_MAX_WIDTH) {
            final float center = (targetLeft + targetRight) / 2;
            targetLeft = center - INDICATOR_MAX_WIDTH / 2f;
            targetRight = center + INDICATOR_MAX_WIDTH / 2f;
        }
        targetLeft = Math.max(targetLeft, minLeft);
        targetRight = Math.min(targetRight, maxRight);

        float left = targetLeft;
        float right = targetRight;
        if (animationFromValid && indicatorAnimator.isRunning()) {
            final float fraction = (float) indicatorAnimator.getAnimatedValue();
            left = animationFromLeft + (targetLeft - animationFromLeft) * fraction;
            right = animationFromRight + (targetRight - animationFromRight) * fraction;
        }
        if (right - left <= 0) return;

        scratch.set(left, capsule.top + INDICATOR_INSET, right, capsule.bottom - INDICATOR_INSET);
        if (scratch.height() <= 0) return;

        // The corners follow the corners of the capsule, half the height with a round capsule.
        final float radius = getIndicatorRadius(host.getCornerRadius(capsule), scratch.height());
        if (indicatorAlphaScale > 0.01f) {
            indicatorPaint.setAlpha(Math.round(baseIndicatorAlpha * indicatorAlphaScale));
            canvas.drawRoundRect(scratch, radius, radius, indicatorPaint);
        }

        lastIndicatorLeft = left;
        lastIndicatorRight = right;
        lastIndicatorValid = true;
    }

    /**
     * @return The corner radius of the selected button indicator inside a capsule with this corner radius.
     */
    public static float getIndicatorRadius(float capsuleRadius, float indicatorHeight) {
        return Math.max(0, Math.min(indicatorHeight / 2, capsuleRadius - INDICATOR_INSET));
    }

    @Override
    public void setAlpha(int alpha) {
        // The glass keeps its own translucency.
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        // The colors come from the theme.
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
File 3: YouTubeGlassNavigationBar.java
Path: extensions/youtube/src/main/java/app/morphe/extension/youtube/patches/YouTubeGlassNavigationBar.java
(මුළු file එකම delete කරලා මේක paste කරන්න)
Java
/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/4338
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.settings.preference.SeekBarPreference;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.glass.GlassCapsuleDrawable;
import app.morphe.extension.shared.ui.glass.GlassNavigationBarLayout;
import app.morphe.extension.shared.ui.glass.LiquidGlassLensController;
import app.morphe.extension.youtube.patches.NavigationBarPatch.NavigationBarStyle;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.shared.NavigationBar;
import app.morphe.extension.youtube.shared.NavigationBar.NavigationButton;
import app.morphe.extension.youtube.shared.ShortsPlayerState;

/**
 * Draws the bottom navigation bar as a floating, rounded, translucent capsule.
 * <p>
 * No extra copy of the content behind the bar is made. If the app draws its own blurred background
 * (the translucent navigation bar style, Android 12 and later, blurred only from Android 14), that
 * background is kept and clipped to the capsule. The frosted look otherwise comes from a tinted fill,
 * a soft gradient, a gradient edge and a shadow, all drawn by one drawable that is set as the
 * background of the navigation bar.
 * The bar keeps its height and vertical layout, and everything outside the capsule is left transparent.
 */
@SuppressWarnings("unused")
public final class YouTubeGlassNavigationBar {

    private static final int PIVOT_BAR = NavigationBarPatch.PIVOT_BAR;

    /**
     * The opaque style wins if both are turned on.
     */
    private static final boolean ENABLED = Settings.NAVIGATION_BAR_GLASS.get()
            && Settings.NAVIGATION_BAR_STYLE.get() != NavigationBarStyle.OPAQUE
            && !Settings.HIDE_NAVIGATION_BAR.get()
            && PIVOT_BAR != 0;

    /**
     * The views of the navigation buttons, by button.
     */
    private static final Map<NavigationButton, WeakReference<View>> tabViews =
            new EnumMap<>(NavigationButton.class);

    @Nullable
    private static volatile NavigationButton selectedButton;

    /**
     * The drawable of the navigation bar currently on screen.
     */
    private static WeakReference<GlassCapsuleDrawable> currentDrawable = new WeakReference<>(null);

    /**
     * The navigation bar the glass was last applied to.
     */
    private static WeakReference<View> currentPivotBar = new WeakReference<>(null);

    /**
     * The interactive liquid glass lens controller for the current navigation bar.
     */
    private static WeakReference<LiquidGlassLensController> currentLensController = new WeakReference<>(null);

    static {
        if (ENABLED) {
            NavigationBar.addOnNavigationButtonChangedListener(button -> {
                selectedButton = button;
                Logger.printDebug(() -> "Glass selected tab: " + button);
                Utils.runOnMainThread(() -> {
                    GlassCapsuleDrawable drawable = currentDrawable.get();
                    if (drawable != null) {
                        drawable.onSelectedTabChanged();
                    }
                });
            });
        }
    }

    static boolean isEnabled() {
        return ENABLED;
    }

    private static boolean isInteractiveLiquidGlassEnabled() {
        return ENABLED
                && LiquidGlassLensController.isSupported()
                && Settings.NAVIGATION_BAR_INTERACTIVE_LIQUID_GLASS.get();
    }

    static MotionEvent onTouchEvent(MotionEvent event) {
        if (!isInteractiveLiquidGlassEnabled()) return event;

        LiquidGlassLensController controller = currentLensController.get();
        return controller != null ? controller.onTouchEvent(event) : event;
    }

    static void afterDispatchDraw(View navigationBar, Canvas canvas) {
        if (!isInteractiveLiquidGlassEnabled()) return;

        LiquidGlassLensController controller = currentLensController.get();
        if (controller != null && navigationBar == currentPivotBar.get()) {
            controller.afterDispatchDraw(canvas);
        }
    }

    /**
     * The least room between the bottom of the capsule and the bottom of the bar,
     * so the capsule floats above the bottom of the screen.
     */
    private static final int FLOATING_ROOM = Dim.dp10;

    /**
     * The least room between the ends of the capsule and the edges of the screen.
     * Also used by the preview in the settings.
     */
    public static final int MARGIN_HORIZONTAL = Dim.dp12;

    /**
     * The corner radius of the capsule, in parts of its height: less round by default, with corners like the
     * glass miniplayer, or with round ends. Also used by the preview in the settings.
     */
    public static float getCornerRadiusFraction() {
        return Settings.NAVIGATION_BAR_GLASS_ROUND.get() ? 0.5f : 0.3f;
    }

    private static final float CORNER_RADIUS_FRACTION = getCornerRadiusFraction();

    /**
     * How bright the edge of the capsule is: 1 draws its light edge, 0 draws none.
     * Also used by the preview in the settings.
     */
    public static float getRimScale() {
        return Settings.NAVIGATION_BAR_GLASS_EDGE.get() ? 1 : 0;
    }

    /**
     * Room added between the bottom of the capsule and the system navigation buttons, gesture handle
     * or bottom of the screen, so the capsule floats higher.
     */
    private static final int BOTTOM_MARGIN = Dim.dp(SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_BOTTOM_MARGIN));

    /**
     * The rooms below the buttons last returned by {@link #getFloatingRoom(View, int)} with the bottom margin,
     * which already include it. The padding is set again from several places with the room it already has.
     */
    private static final int[] floatingRooms = new int[4];
    private static int floatingRoomIndex;

    /**
     * The most alpha of the tint the app draws over its blurred background.
     */
    private static final float LIGHT_BLUR_TINT_ALPHA = 0.50f;
    private static final float DARK_BLUR_TINT_ALPHA = 0.40f;

    /**
     * How opaque the glass is, from the opacity slider. Every alpha is scaled by it: 50 keeps the
     * default alphas, 0 is fully clear and 100 doubles them. The slider is at 20 by default, a clear glass.
     */
    private static final float OPACITY_SCALE = SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_OPACITY) / 50f;

    /**
     * Height of the capsule, in percent of the height the app gives the bar
     * or of the height its buttons need, if they need more.
     */
    private static final int HEIGHT_PERCENT = SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_HEIGHT);

    /**
     * The most width of the capsule, in percent of the width of the bar.
     */
    private static final int WIDTH_PERCENT = SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_WIDTH);

    /**
     * Room between the content (icon and label) of two buttons.
     */
    private static final int BUTTON_SPACING = Dim.dp(SeekBarPreference.clampToRange(Settings.NAVIGATION_BAR_GLASS_BUTTON_SPACING));

    /**
     * Views of a button that hold its content, the icon and the label. Other views of the button,
     * such as the badge of the new content count, are left out. Also used by the preview in the settings.
     * The buttons without a label hold their icon in an image view, except the You button.
     */
    public static final int[] BUTTON_ICONS = {
            ResourceUtils.getIdentifier(ResourceType.ID, "thumbnail_layout"),
            ResourceUtils.getIdentifier(ResourceType.ID, "image")
    };
    public static final int BUTTON_LABEL = ResourceUtils.getIdentifier(ResourceType.ID, "text");

    /**
     * Buttons hidden because they do not fit in the width of the bar, shown again when they fit,
     * such as after a rotation.
     */
    private static final Set<View> hiddenButtons = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * How much taller the bar is than the height the app gives it, to hold the capsule.
     * Less than zero if the capsule is lower.
     */
    private static volatile int heightDelta;

    private static boolean floatingRoomLogged;

    /**
     * The room below the buttons the app last added to the height of the bar itself,
     * the room for the system navigation buttons.
     */
    private static volatile int appRoom;

    /**
     * The full height the app gives the bar, without the room below the buttons.
     */
    private static volatile int baseHeight;

    static void setAppRoom(int room) {
        appRoom = room;
    }

    /**
     * The room below the buttons the app was seen adding to the height of the bar,
     * and the bottom padding it was seen with.
     */
    private static volatile int seenAppRoom;
    private static volatile int seenAppRoomPadding;
    private static volatile boolean seenAppRoomKnown;

    /**
     * How far the room the app adds to the height may differ from the bottom padding.
     */
    private static final int SEEN_ROOM_TOLERANCE = Dim.dp2;

    /**
     * Some configurations, such as with the layout updates of the app disabled, add the room
     * for the system navigation buttons to the height of the bar another way, so it is not known
     * as the room the app added, and it would be added twice. The bar is then given its full
     * height plus exactly its bottom padding, which is remembered for as long as the padding
     * stays the same, also while the app animates the height to hide the bar.
     */
    private static void updateSeenAppRoom(View navigationBar, int height) {
        final int padding = navigationBar.getPaddingBottom();
        if (padding != seenAppRoomPadding) {
            seenAppRoom = 0;
            seenAppRoomPadding = padding;
            seenAppRoomKnown = false;
        }

        // The app can round the room it adds differently from the padding, such as 109 for a padding of 110.
        final int base = baseHeight;
        final int room = height - base;
        if (base > 0 && padding > 0 && isAppRoom(room, padding) && (seenAppRoom != room || !seenAppRoomKnown)) {
            seenAppRoom = room;
            seenAppRoomKnown = true;
            Logger.printDebug(() -> "Glass navigation bar room added by the app: " + room + " padding: " + padding);
        }
    }

    /**
     * @param room    The height the app gives the bar, less its height without the room below the buttons.
     * @param padding The bottom padding of the bar.
     * @return If the room is the room the app added for that padding: the padding itself, or with the bottom
     *         margin, the room for the system navigation buttons the margin was added to.
     */
    private static boolean isAppRoom(int room, int padding) {
        if (Math.abs(room - padding) <= SEEN_ROOM_TOLERANCE) return true;
        return BOTTOM_MARGIN > 0 && room >= 0
                && Math.abs(Math.max(room, FLOATING_ROOM) + BOTTOM_MARGIN - padding) <= SEEN_ROOM_TOLERANCE;
    }

    /**
     * @return The room below the buttons the app added to the height of the bar itself.
     */
    private static int getAppRoom(View navigationBar) {
        final int padding = navigationBar.getPaddingBottom();
        // With the bottom margin, the app adds only the room for the system navigation buttons to the height,
        // not the margin, so the room seen is the room it added.
        if (BOTTOM_MARGIN > 0 && padding == seenAppRoomPadding && seenAppRoomKnown) {
            return seenAppRoom;
        }

        final int seenRoom = padding == seenAppRoomPadding ? seenAppRoom : 0;
        // The stored room can still be the room of a previous bar, such as after switching between
        // gesture and 3-button navigation, and the app never adds more room than the padding.
        return Math.max(0, Math.min(Math.max(padding, seenRoom), Math.max(appRoom, seenRoom)));
    }

    /**
     * Injection point helper.
     * <p>
     * The room below the buttons that the app did not add to the height of the bar, such as the
     * floating room without system navigation buttons, is added when the bar is measured.
     * The app also animates the height of the bar to hide it, so the room is added in proportion,
     * and the animation is left as it is.
     */
    static int getHeightMeasureSpec(View navigationBar, int heightMeasureSpec) {
        if (!ENABLED) return heightMeasureSpec;

        try {
            if (View.MeasureSpec.getMode(heightMeasureSpec) != View.MeasureSpec.EXACTLY) {
                return heightMeasureSpec;
            }

            final int height = View.MeasureSpec.getSize(heightMeasureSpec);
            updateSeenAppRoom(navigationBar, height);
            final int added = getAddedRoom(navigationBar, height);
            if (added == 0) return heightMeasureSpec;

            return View.MeasureSpec.makeMeasureSpec(Math.max(0, height + added), View.MeasureSpec.EXACTLY);
        } catch (Exception ex) {
            Logger.printException(() -> "getHeightMeasureSpec failure", ex);
            return heightMeasureSpec;
        }
    }

    /**
     * Injection point helper.
     * <p>
     * The app moves the bar out of the screen by the height it gives the bar: by translation while
     * the player is dragged, and by a negative bottom margin when the bar is hidden on scroll.
     * The room added to the height is not part of it, so the top of the capsule would stay on screen.
     * The bar is moved down by the same part of that room, and is not moved while it is shown.
     */
    static float getTranslationY(View navigationBar, float translationY) {
        if (!ENABLED) return translationY;

        try {
            ViewGroup.LayoutParams params = navigationBar.getLayoutParams();
            if (params == null || params.height <= 0) return translationY;

            final int added = getAddedRoom(navigationBar, params.height);
            if (added == 0) return translationY;

            final int marginOffset = params instanceof ViewGroup.MarginLayoutParams margins
                    ? Math.max(0, -margins.bottomMargin)
                    : 0;
            final float hidden = Math.min(1, Math.max(0, translationY + marginOffset) / params.height);
            return translationY + added * hidden;
        } catch (Exception ex) {
            Logger.printException(() -> "getTranslationY failure", ex);
            return translationY;
        }
    }

    /**
     * @param height The height the app gives the bar.
     * @return The room below the buttons that the app did not add to the height of the bar, and the
     *         height the capsule adds to the bar (less than zero if the capsule is lower), in proportion
     *         to that height, as the app also animates the height of the bar to hide it.
     */
    private static int getAddedRoom(View navigationBar, int height) {
        final int base = baseHeight;
        final int extra = navigationBar.getPaddingBottom() - getAppRoom(navigationBar) + heightDelta;
        if (base <= 0 || extra == 0 || height <= 0) return 0;

        // A navigation rail along the side.
        if (navigationBar.getWidth() > 0 && navigationBar.getWidth() <= 2 * Math.min(height, base)) {
            return 0;
        }

        return height >= base ? extra : Math.round(extra * (float) height / base);
    }

    /**
     * Called from {@link NativeSnackbarPatch}. The app lays the snackbars out above the height it
     * gives the navigation bar, so they would overlap the room added to it.
     *
     * @return The room added to the height of the navigation bar on screen.
     */
    static int getAddedRoomOnScreen() {
        if (!ENABLED) return 0;

        View pivotBar = currentPivotBar.get();
        if (pivotBar == null || !pivotBar.isShown()) return 0;

        ViewGroup.LayoutParams params = pivotBar.getLayoutParams();
        return params != null && params.height > 0 ? getAddedRoom(pivotBar, params.height) : 0;
    }

    /**
     * Injection point helper.
     * <p>
     * The room below the buttons is the room the app leaves for the system navigation buttons.
     * Without them, such as with the gesture handle hidden, the capsule would touch the bottom
     * of the screen, so some room is added, the same way the app adds the room for the system
     * navigation buttons to the height of the bar. Pages laid out behind the bar follow its height.
     *
     * @param room The room the app leaves below the buttons.
     * @return The room below the buttons.
     */
    static int getFloatingRoom(View navigationBar, int room) {
        if (!ENABLED || (BOTTOM_MARGIN == 0 && room >= FLOATING_ROOM)) return room;

        try {
            final int width = navigationBar.getWidth();
            if (width > 0 && !GlassNavigationBarLayout.isHorizontalBottomBar(navigationBar)) return room;

            if (BOTTOM_MARGIN > 0) {
                synchronized (floatingRooms) {
                    for (int floatingRoom : floatingRooms) {
                        if (floatingRoom != 0 && floatingRoom == room) return room;
                    }
                    final int newRoom = Math.max(room, FLOATING_ROOM) + BOTTOM_MARGIN;
                    floatingRooms[floatingRoomIndex] = newRoom;
                    floatingRoomIndex = (floatingRoomIndex + 1) % floatingRooms.length;
                    if (!floatingRoomLogged) {
                        floatingRoomLogged = true;
                        Logger.printDebug(() -> "Glass navigation bar floating room with bottom margin: "
                                + room + " -> " + newRoom);
                    }
                    return newRoom;
                }
            }

            if (!floatingRoomLogged) {
                floatingRoomLogged = true;
                Logger.printDebug(() -> "Glass navigation bar floating room: " + room + " -> " + FLOATING_ROOM);
            }
            return FLOATING_ROOM;
        } catch (Exception ex) {
            Logger.printException(() -> "getFloatingRoom failure", ex);
            return room;
        }
    }

    /**
     * Injection point helper.
     * <p>
     * The tint the app draws over its blurred background makes the capsule dark, so its alpha
     * is set from the opacity slider, and by default more of the blurred content shows.
     */
    static void lightenBlurTint(Paint tint) {
        if (!ENABLED) return;

        final int alpha = tint.getAlpha();
        // Only the translucent tint, not a solid bar color.
        if (alpha <= 0 || alpha >= 255) return;

        final int newAlpha = Math.round(255 * GlassCapsuleDrawable.scaledAlpha(
                Utils.isDarkModeEnabled() ? DARK_BLUR_TINT_ALPHA : LIGHT_BLUR_TINT_ALPHA, OPACITY_SCALE));
        if (alpha != newAlpha) {
            Logger.printDebug(() -> "Glass navigation bar blur tint alpha: " + alpha + " -> " + newAlpha);
            tint.setAlpha(newAlpha);
        }
    }

    private static final int[] capsuleLocation = new int[2];

    /**
     * Called from {@link MinimalMiniplayerPatch}, which keeps the minimal miniplayer as wide as the capsule
     * in landscape.
     *
     * @param out Set to the left and the right of the capsule in the window.
     * @return If the navigation bar is drawn as a capsule. It still is while the app slides the bar away.
     */
    static boolean getCapsuleSpanInWindow(int[] out) {
        if (!ENABLED) return false;

        View pivotBar = currentPivotBar.get();
        if (pivotBar == null || !pivotBar.isAttachedToWindow() || pivotBar.getWidth() <= 0
                || pivotBar.getVisibility() != View.VISIBLE
                || !(pivotBar.getBackground() instanceof GlassCapsuleDrawable)) {
            return false;
        }

        // The same edges as the capsule host.
        float left = pivotBar.getPaddingLeft();
        float right = pivotBar.getWidth() - pivotBar.getPaddingRight();
        if (pivotBar instanceof ViewGroup bar && bar.getChildCount() > 0
                && bar.getChildAt(0) instanceof ViewGroup tabs && tabs.getWidth() > 0) {
            left = Math.max(left, tabs.getLeft() + tabs.getTranslationX());
            right = Math.min(right, tabs.getRight() + tabs.getTranslationX());
        }
        if (right <= left) return false;

        pivotBar.getLocationInWindow(capsuleLocation);
        out[0] = capsuleLocation[0] + Math.round(left);
        out[1] = capsuleLocation[0] + Math.round(right);
        return true;
    }

    public static final class GlassAvailability implements Setting.Availability {
        @Override
        public boolean isAvailable() {
            return Settings.NAVIGATION_BAR_STYLE.get() != NavigationBarStyle.OPAQUE;
        }
    }

    public static final class InteractiveLiquidGlassAvailability implements Setting.Availability {
        @Override
        public boolean isAvailable() {
            return LiquidGlassLensController.isSupported()
                    && Settings.NAVIGATION_BAR_GLASS.get()
                    && Settings.NAVIGATION_BAR_STYLE.get() != NavigationBarStyle.OPAQUE;
        }
    }

    static void navigationTabCreated(NavigationButton button, View tabView) {
        if (!ENABLED) return;

        synchronized (tabViews) {
            tabViews.put(button, new WeakReference<>(tabView));
        }
    }

    @Nullable
    private static View getSelectedTabView() {
        NavigationButton button = selectedButton;
        if (button == null) return null;

        WeakReference<View> reference;
        synchronized (tabViews) {
            reference = tabViews.get(button);
        }
        return reference == null ? null : reference.get();
    }

    static void apply(View bottomBarContainer) {
        View pivotBar = bottomBarContainer.findViewById(PIVOT_BAR);
        if (pivotBar == null || pivotBar == currentPivotBar.get()) return;
        currentPivotBar = new WeakReference<>(pivotBar);

        CapsuleHost capsuleHost = new CapsuleHost(pivotBar);
        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(pivotBar, capsuleHost, OPACITY_SCALE, false, getRimScale());
        currentDrawable = new WeakReference<>(glass);

        if (isInteractiveLiquidGlassEnabled()) {
            currentLensController = new WeakReference<>(
                    new LiquidGlassLensController(pivotBar, capsuleHost, glass));
        } else {
            currentLensController = new WeakReference<>(null);
        }

        // The height the app gives the bar, without the room below the buttons.
        ViewGroup.LayoutParams params = pivotBar.getLayoutParams();
        // The room of this bar, not the stored room, which can be the room of a previous bar,
        // such as after switching between gesture and 3-button navigation.
        final int barRoom = pivotBar instanceof NavigationBarPatch.PivotBarAccess access
                ? Math.max(0, access.patch_getSystemButtonsRoom())
                : appRoom;
        baseHeight = params != null && params.height > 0 ? params.height - barRoom : 0;
        Logger.printDebug(() -> "Glass navigation bar base height: " + baseHeight + " app room: " + barRoom);

        // The background the app gave the navigation bar, which is put back if the bar
        // is not a horizontal bar at the bottom, such as a navigation rail on large screens.
        Drawable[] appBackground = {pivotBar.getBackground()};
        boolean[] logged = {false, false};
        int[] skippedFrames = {0};
        // The left, top and right padding the app gave the navigation bar.
        int[] appPadding = {pivotBar.getPaddingLeft(), pivotBar.getPaddingTop(), pivotBar.getPaddingRight()};

        // The app hands the navigation bar its own background again, such as on a configuration
        // change or in the Shorts player, so the glass is put back whenever that happens.
        pivotBar.getViewTreeObserver().addOnPreDrawListener(() -> {
            boolean layoutChanged = false;
            try {
                Drawable background = pivotBar.getBackground();
                if (GlassNavigationBarLayout.isHorizontalBottomBar(pivotBar)) {
                    if (background != glass) {
                        appBackground[0] = background;
                        pivotBar.setBackground(glass);
                        // Set after the bar let go of its old background.
                        glass.setAppBackground(background);
                        if (!logged[0]) {
                            logged[0] = true;
                            Logger.printDebug(() -> {
                                int[] location = new int[2];
                                pivotBar.getLocationInWindow(location);
                                View parent = (View) pivotBar.getParent();
                                return "Glass navigation bar applied, height: " + pivotBar.getHeight()
                                        + " bottom padding: " + pivotBar.getPaddingBottom()
                                        + " room below: " + (pivotBar.getRootView().getHeight() - location[1] - pivotBar.getHeight())
                                        + " container height: " + parent.getHeight()
                                        + " container bottom padding: " + parent.getPaddingBottom()
                                        + " app background: " + (background == null ? null : background.getClass().getName());
                            });
                        }
                    }
                    glass.updateStyle();

                    // Without system navigation buttons, the app never sets the room below the buttons,
                    // so it is set here, for the capsule to float above the bottom of the screen.
                    // The padding is kept by the patched setPadding of the bar. If it is still reset,
                    // it is put back right before the frame is drawn, so no frame is drawn with the
                    // buttons moved down.
                    // The room is added to the height of the bar when it is measured.
                    // The padding can also still be the room for the system navigation buttons without
                    // the bottom margin, if it was set before the bar had a size, so the margin is added to it.
                    final int room = pivotBar.getPaddingBottom();
                    final int newRoom = getFloatingRoom(pivotBar, room);
                    if (newRoom != room) {
                        Logger.printDebug(() -> "Glass navigation bar floating room set: " + room + " -> " + newRoom);
                        // The patched setPadding keeps this room, as it already includes the bottom margin.
                        pivotBar.setPadding(pivotBar.getPaddingLeft(), pivotBar.getPaddingTop(),
                                pivotBar.getPaddingRight(), newRoom);
                        layoutChanged = true;
                    }

                    // The capsule is as wide as the buttons, so the indicator of the first and the last button
                    // has the same room from the ends of the capsule as from its top and bottom.
                    // The size of the buttons comes from their content, the icon and the label, so it follows
                    // the density, the font size and the language, and the buttons that do not fit in the width
                    // of the bar are hidden.
                    if (pivotBar instanceof ViewGroup bar && bar.getChildCount() > 0
                            && bar.getChildAt(0) instanceof ViewGroup tabs) {
                        GlassNavigationBarLayout.Buttons buttons = GlassNavigationBarLayout.measureButtons(
                                tabs, BUTTON_ICONS, BUTTON_LABEL, hiddenButtons);
                        final int contentWidth = buttons.contentWidth;
                        final int contentTop = buttons.contentTop;

                        if (buttons.isValid()) {
                            final int[] layout = GlassNavigationBarLayout.getButtonsLayout(pivotBar.getWidth(),
                                    buttons.views.size(), contentWidth, buttons.minWidth, WIDTH_PERCENT, BUTTON_SPACING,
                                    MARGIN_HORIZONTAL);
                            final int shown = layout[0];

                            // The buttons that do not fit are hidden from the end, but never the selected one.
                            if (GlassNavigationBarLayout.fitButtons(buttons.views, shown,
                                    getSelectedTabView(), hiddenButtons)) {
                                layoutChanged = true;
                            }
                            if (buttons.views.size() > shown && !logged[1]) {
                                logged[1] = true;
                                Logger.printDebug(() -> "Glass navigation bar buttons shown: " + shown
                                        + " of " + buttons.views.size());
                            }

                            // The content is in the middle of the capsule. The bar is laid out taller or lower,
                            // so the pages laid out behind it follow the height of the capsule.
                            final int contentHeight = buttons.contentHeight();
                            final int capsuleHeight = GlassNavigationBarLayout.getCapsuleHeight(
                                    baseHeight, contentHeight, HEIGHT_PERCENT);
                            final int shift = (capsuleHeight - contentHeight) / 2 - contentTop;
                            final int paddingTop = Math.max(0, shift);
                            capsuleHost.capsuleTop = Math.max(0, -shift);
                            final int delta = baseHeight > 0 ? capsuleHeight + capsuleHost.capsuleTop - baseHeight : 0;
                            if (delta != heightDelta) {
                                heightDelta = delta;
                                pivotBar.requestLayout();
                                layoutChanged = true;
                            }

                            final int horizontalPadding = Math.max(MARGIN_HORIZONTAL,
                                    (pivotBar.getWidth() - shown * layout[1]) / 2);
                            if (pivotBar.getPaddingLeft() != horizontalPadding || pivotBar.getPaddingRight() != horizontalPadding
                                    || pivotBar.getPaddingTop() != paddingTop) {
                                if (pivotBar.getPaddingLeft() != horizontalPadding) appPadding[0] = pivotBar.getPaddingLeft();
                                if (pivotBar.getPaddingTop() != paddingTop) appPadding[1] = pivotBar.getPaddingTop();
                                if (pivotBar.getPaddingRight() != horizontalPadding) appPadding[2] = pivotBar.getPaddingRight();
                                pivotBar.setPadding(horizontalPadding, paddingTop,
                                        horizontalPadding, pivotBar.getPaddingBottom());
                                layoutChanged = true;
                            }

                            GlassNavigationBarLayout.lastContentWidth = contentWidth;
                            GlassNavigationBarLayout.lastMinButtonWidth = buttons.minWidth;
                            GlassNavigationBarLayout.lastContentHeight = contentHeight;
                            GlassNavigationBarLayout.lastBaseHeight = baseHeight;
                            GlassNavigationBarLayout.setLastButtons(buttons.views);
                        }
                    }
                } else if (background == glass) {
                    glass.setAppBackground(null);
                    pivotBar.setBackground(appBackground[0]);
                    pivotBar.setPadding(appPadding[0], appPadding[1],
                            appPadding[2], pivotBar.getPaddingBottom());
                    GlassNavigationBarLayout.showHiddenButtons(hiddenButtons);
                    heightDelta = 0;
                    capsuleHost.capsuleTop = 0;
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Glass navigation bar pre draw failure", ex);
            }

            // The frame is drawn again after the new layout, instead of once with the old one.
            // Only a few frames in a row are skipped, so the bar can never stop drawing.
            if (layoutChanged && skippedFrames[0] < 2) {
                skippedFrames[0]++;
                return false;
            }
            skippedFrames[0] = 0;
            return true;
        });
    }

    /**
     * Where the capsule is drawn in the navigation bar.
     */
    private static final class CapsuleHost implements GlassCapsuleDrawable.Host {
        /**
         * How far the capsule reaches into the room below the buttons.
         */
        private static final int MAX_MARGIN_BOTTOM = Dim.dp4;

        private final View host;

        /**
         * The room between the top of the bar and the top of the capsule, if the capsule is lower than the
         * content of the buttons laid out by the app would need, as the content is not moved above the bar.
         */
        int capsuleTop;

        CapsuleHost(View host) {
            this.host = host;
        }

        @Override
        public void getCapsule(Rect bounds, RectF capsule) {
            // The bottom padding of the navigation bar is the room for the system navigation
            // buttons or gesture handle. The capsule holds the whole height of the buttons
            // and reaches only slightly into that room, so it floats above the gesture handle.
            final int bottomRoom = host.getPaddingBottom();
            float bottom = bounds.bottom - bottomRoom
                    + Math.max(0, Math.min(bottomRoom - FLOATING_ROOM - BOTTOM_MARGIN, MAX_MARGIN_BOTTOM));
            // Some accounts lay the slim status bar ("No connection", "You're incognito") out over the room
            // below the buttons, and it is drawn over the bar. The capsule then does not reach into the room
            // the slim status bar covers, or its edge is cut. The bar's own translation is left out,
            // so the capsule keeps its size while the bar is moved behind the slim status bar to hide it.
            View slimStatusBar = host.getParent() instanceof ViewGroup container
                    ? container.findViewById(NavigationBarPatch.SLIM_STATUS_BAR)
                    : null;
            if (slimStatusBar != null && slimStatusBar.getParent() == host.getParent()
                    && slimStatusBar.getVisibility() == View.VISIBLE) {
                final float slimStatusBarTop = bounds.top + slimStatusBar.getTop()
                        + slimStatusBar.getTranslationY() - host.getTop();
                bottom = Math.min(bottom, Math.max(bounds.bottom - bottomRoom, slimStatusBarTop));
            }
            // The capsule ends at the edges of the buttons. The narrow buttons don't fill the bar,
            // and are in the middle of it.
            float left = bounds.left + host.getPaddingLeft();
            float right = bounds.right - host.getPaddingRight();
            View tab = getSelectedTabView();
            if (tab != null && tab.getParent() instanceof View tabs && tabs.getParent() == host
                    && tabs.getWidth() > 0) {
                left = Math.max(left, tabs.getLeft() + tabs.getTranslationX());
                right = Math.min(right, tabs.getRight() + tabs.getTranslationX());
            }
            capsule.set(left, bounds.top + capsuleTop, right, bottom);
        }

        @Nullable
        @Override
        public View getSelectedTabView() {
            return YouTubeGlassNavigationBar.getSelectedTabView();
        }

        @Override
        public boolean isOverDarkPlayer() {
            // The Shorts player is always dark, whatever the app theme.
            return ShortsPlayerState.isOpen();
        }

        @Override
        public float getCornerRadius(RectF capsule) {
            return capsule.height() * CORNER_RADIUS_FRACTION;
        }
    }

    private YouTubeGlassNavigationBar() {
    }
}
මේ files දෙක replace කරලා commit කළාම "හරි" කියලා කියන්න. ඊළඟ message එකේ NavigationBarPatch.java සහ NavigationBarPatch.kt මුළු files දෙකම දෙන්නම්!
Citations

http://reukiodo.duckdns.org/software/android/sdk/sources/android-28/android/graphics/drawable/AnimatedVectorDrawable.java
Model 4:05 PM
ThinkingThoughts
Expand to view model thoughts

නියමයි! File එක කැපෙන්නේ නැතුව සම්පූර්ණයෙන්ම දෙන්න ඕන නිසා, දැන් **File 4 (`NavigationBarPatch.java`)** දෙන්නම්. මේක paste කරලා **"හරි"** කිව්ව ගමන් **File 5 (`NavigationBarPatch.kt`)** මුළු file එකම දෙනවා.

---

### File 4: `NavigationBarPatch.java`
**Path:** `extensions/youtube/src/main/java/app/morphe/extension/youtube/patches/NavigationBarPatch.java`

*(මුළු file එකම delete කරලා මේක paste කරන්න)*

```java
/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Original hard forked code:
 * https://github.com/ReVanced/revanced-patches/commit/724e6d61b2ecd868c1a9a37d465a688e83a74799
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */

package app.morphe.extension.youtube.patches;

import static app.morphe.extension.shared.StringRef.str;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewStub;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ChecksSdkIntAtLeast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.apps.youtube.app.application.Shell_SettingsActivity;
import com.google.protobuf.ExtensionRegistryLite;
import com.google.protobuf.MessageLite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.settings.StringSetting;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.Accessibility;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.AccessibilityData;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.BrowseEndpoint;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.ButtonRenderer;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.ButtonRendererAccessibilityData;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.ButtonSheetRenderer;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.Buttons;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationEntrySheetEndpoint;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationMode;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationModesCommand;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationModesControlsRenderer;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationModesControlsRendererHolder;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationModesSwitcherRenderer;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.CreationModesSwitcherRendererHolder;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.NavigationEndpoint;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.NavigationType;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.PivotBarIconOnlyItemRendererBytes;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.PivotBarItemBytes;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.PivotBarItemRenderer;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.PivotBarItemRendererBytes;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.RendererAccessibilityData;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.Runs;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.SignInEndpoint;
import app.morphe.extension.shared.innertube.GuideResponseOuterClass.Title;
import app.morphe.extension.shared.innertube.IconOuterClass.Icon;
import app.morphe.extension.shared.innertube.IconOuterClass.YTIconType;
import app.morphe.extension.youtube.patches.spoof.SpoofOSNamePatch;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.settings.YouTubeActivityHook;
import app.morphe.extension.youtube.shared.NavigationBar;
import app.morphe.extension.youtube.shared.PlayerType;
import app.morphe.extension.youtube.shared.ShortsPlayerState;

@SuppressWarnings("unused")
public final class NavigationBarPatch {

    private static final Map<NavigationBar.NavigationButton, Boolean> shouldHideMap =
            new EnumMap<>(NavigationBar.NavigationButton.class) {
        {
            put(NavigationBar.NavigationButton.HOME, Settings.HIDE_HOME_BUTTON.get());
            put(NavigationBar.NavigationButton.CREATE, Settings.HIDE_CREATE_BUTTON.get());
            put(NavigationBar.NavigationButton.NOTIFICATIONS, Settings.HIDE_NOTIFICATIONS_BUTTON.get());
            put(NavigationBar.NavigationButton.SHORTS, Settings.HIDE_SHORTS_BUTTON.get());
            put(NavigationBar.NavigationButton.SUBSCRIPTIONS, Settings.HIDE_SUBSCRIPTIONS_BUTTON.get());
        }
    };

    private static final boolean SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON = Settings.SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON.get();

    public static final class HideCreateButtonAvailability implements Setting.Availability {
        @Override
        public boolean isAvailable() {
            return !Settings.HIDE_NAVIGATION_BAR.get() && !Settings.SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON.get();
        }

        @Override
        public List<Setting<?>> getParentSettings() {
            return List.of(Settings.HIDE_NAVIGATION_BAR, Settings.SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON);
        }
    }

    public static final class HideNotificationsButtonAvailability implements Setting.Availability {
        @Override
        public boolean isAvailable() {
            return !Settings.HIDE_NAVIGATION_BAR.get() && Settings.SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON.get();
        }

        @Override
        public List<Setting<?>> getParentSettings() {
            return List.of(Settings.HIDE_NAVIGATION_BAR, Settings.SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON);
        }
    }

    public enum NavigationBarStyle {
        /**
         * The feature flags of the translucent navigation bar are left to the account,
         * and the fixes for what they break are off.
         */
        DEFAULT,
        TRANSLUCENT,
        /**
         * Translucent, without the blurred background.
         */
        TRANSPARENT,
        /**
         * Transparent, painted over with the app background.
         */
        OPAQUE
    }

    /**
     * The flags of the translucent navigation bar are also overridden without this patch,
     * see {@link #isNavigationBarBehindSystemButtons(boolean)}. They are then left to the account.
     * <p>
     * The glass navigation bar floats over the pages, so with the default style it uses the translucent
     * style, which lays the pages out behind the navigation bar. Otherwise, for an account without the
     * translucent navigation bar, the pages end above the navigation bar, and the room around the capsule
     * and behind the system navigation buttons is an empty band.
     */
    private static final NavigationBarStyle NAVIGATION_BAR_STYLE = !isPatchIncluded()
            ? NavigationBarStyle.DEFAULT
            : Settings.NAVIGATION_BAR_STYLE.get() == NavigationBarStyle.DEFAULT
                    && Settings.NAVIGATION_BAR_GLASS.get() && !Settings.HIDE_NAVIGATION_BAR.get()
                    ? NavigationBarStyle.TRANSLUCENT
                    : Settings.NAVIGATION_BAR_STYLE.get();

    /**
     * The glass navigation bar floats over the pages, so the pages are laid out behind it also where it does not
     * cover the system navigation buttons, such as before Android 12, where the window is not drawn behind them,
     * or without the edge to edge top bar before Android 15. Otherwise, the room around the capsule is an empty band
     * (<a href="https://github.com/MorpheApp/morphe-patches/issues/4413">...</a>).
     * Only the pages are laid out behind it: the navigation bar still covers the system navigation buttons only
     * where the window is drawn behind them, see {@link #isNavigationBarBehindSystemButtons(boolean)}.
     */
    private static final boolean PAGES_BEHIND_GLASS_NAVIGATION_BAR = isPatchIncluded()
            && Settings.NAVIGATION_BAR_GLASS.get() && !Settings.HIDE_NAVIGATION_BAR.get()
            && NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE;

    private static final boolean NARROW_NAVIGATION_BUTTONS = Settings.NARROW_NAVIGATION_BUTTONS.get();

    private static final boolean DISABLE_AUTO_HIDE_NAVIGATION_BAR = Settings.DISABLE_AUTO_HIDE_NAVIGATION_BAR.get();

    private static final boolean HIDE_NAVIGATION_BAR = Settings.HIDE_NAVIGATION_BAR.get();

    private static final boolean HIDE_SHORTS_NAVIGATION_BAR = Settings.HIDE_SHORTS_NAVIGATION_BAR.get();

    /**
     * The view the Shorts player is in, inside the layout of the Shorts player fragment.
     */
    private static final int shortsPlayerContainerId = HIDE_SHORTS_NAVIGATION_BAR
            ? ResourceUtils.getIdentifier(ResourceType.ID, "fragment_container_view")
            : 0;

    /**
     * If the room below the Shorts player is set by {@link #setShortsPlayerBottomInset(View)}.
     * The system navigation buttons are read from the window insets, available from Android 11.
     */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.R)
    private static final boolean SETS_SHORTS_PLAYER_BOTTOM_ROOM = HIDE_SHORTS_NAVIGATION_BAR
            && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;

    private static final boolean HIDE_NAVIGATION_NEW_CONTENT_DOT = Settings.HIDE_NAVIGATION_NEW_CONTENT_DOT.get();

    private static final int newContentDotId = HIDE_NAVIGATION_NEW_CONTENT_DOT
            ? ResourceUtils.getIdentifier(ResourceType.ID, "new_content_dot")
            : 0;

    @SuppressWarnings("SameReturnValue")
    public static boolean isPatchIncluded() {
        return false;
    }

    /**
     * Injection point.
     */
    public static String swapCreateWithNotificationButton(String osName) {
        return SpoofOSNamePatch.getOSName(SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON);
    }

    /**
     * Injection point.
     */
    public static void navigationTabCreated(NavigationBar.NavigationButton button, View tabView) {
        YouTubeGlassNavigationBar.navigationTabCreated(button, tabView);

        if (button == NavigationBar.NavigationButton.NOTIFICATIONS) {
            notificationsTabCreated = true;
        }

        if (SHOW_SEARCH_BUTTON && button == NavigationBar.NavigationButton.SEARCH) {
            Utils.runOnMainThread(() -> tabView.setOnClickListener(openSearchBarOnClickListener));
            return;
        }

        if (SHOW_SETTINGS_BUTTON && button == NavigationBar.NavigationButton.SETTINGS) {
            settingsTabRef = new WeakReference<>(tabView);
            Utils.runOnMainThread(() -> {
                if (SHOW_SETTINGS_BUTTON_TYPE) {
                    tabView.setOnClickListener(NavigationBarPatch::openMorpheSettings);
                    setTabLongPressAction(tabView, NavigationBarPatch::openYouTubeSettings);
                } else {
                    tabView.setOnClickListener(NavigationBarPatch::openYouTubeSettings);
                    setTabLongPressAction(tabView, NavigationBarPatch::openMorpheSettings);
                }
            });
            return;
        }

        if (YOU_BUTTON_ACCOUNT_SWITCHER && button == NavigationBar.NavigationButton.LIBRARY) {
            youTabRef = new WeakReference<>(tabView);
            // The app sets its own long press listener on the button after the button is created.
            Utils.runOnMainThread(() -> setTabLongPressAction(tabView, NavigationBarPatch::openAccountSwitcher));
        }

        // The dot is a stub that is inflated when the tab has new content, and the app shows and
        // hides it again later. It is hidden right before every draw, so no frame shows it. The
        // theme patch keeps the color of the dot the same way.
        if (HIDE_NAVIGATION_NEW_CONTENT_DOT && newContentDotId != 0) {
            try {
                tabView.getViewTreeObserver().addOnPreDrawListener(() -> {
                    View dot = tabView.findViewById(newContentDotId);
                    if (dot != null && !(dot instanceof ViewStub) && dot.getVisibility() == View.VISIBLE) {
                        dot.setVisibility(View.INVISIBLE);
                    }
                    return true;
                });
            } catch (Exception ex) {
                Logger.printException(() -> "navigationTabCreated new content dot failure", ex);
            }
        }

        if (Boolean.TRUE.equals(shouldHideMap.get(button))) {
            tabView.setVisibility(View.GONE);
        }
    }

    /**
     * Injection point.
     */
    public static void hideNavigationButtonLabels(TextView navigationLabelsView) {
        Utils.hideViewUnderCondition(Settings.HIDE_NAVIGATION_BUTTON_LABELS, navigationLabelsView);
    }

    /**
     * Injection point.
     */
    public static boolean useAnimatedNavigationButtons(boolean original) {
        return Settings.NAVIGATION_BAR_ANIMATIONS.get();
    }

    /**
     * Injection point.
     * <p>
     * The glass navigation bar sets the width of the buttons itself, from their content and spacing.
     */
    public static boolean enableNarrowNavigationButton(boolean original) {
        return (NARROW_NAVIGATION_BUTTONS && !YouTubeGlassNavigationBar.isEnabled()) || original;
    }

    /**
     * Injection point.
     */
    public static boolean disableAutoHidingNavigationBar() {
        return DISABLE_AUTO_HIDE_NAVIGATION_BAR;
    }

    /**
     * Feed scroll behavior of the navigation bar of a page that does not set it, with which it is always shown.
     */
    private static final int FEED_SCROLL_KEEPS_NAVIGATION_BAR = 1;

    /**
     * Injection point.
     * <p>
     * The server sets for each feed page if the app hides the navigation bar while scrolling, and how
     * the app hides it depends on the account, so some accounts never get the bar hidden.
     * The app never hides it, and the bar is hidden while scrolling by {@link #onListScrolled(View, int)}.
     */
    @SuppressWarnings("SameReturnValue")
    public static int getFeedScrollNavigationBarBehavior() {
        return FEED_SCROLL_KEEPS_NAVIGATION_BAR;
    }

    /**
     * If the navigation bar is hidden while scrolling the pages.
     */
    private static final boolean HIDE_NAVIGATION_BAR_ON_SCROLL = !DISABLE_AUTO_HIDE_NAVIGATION_BAR && !HIDE_NAVIGATION_BAR;

    private static final long NAVIGATION_BAR_SCROLL_ANIMATION_MILLISECONDS = 250;

    /**
     * Bottom bar container, which holds the navigation bar of any layout the app uses.
     */
    private static WeakReference<View> bottomBarContainerRef = new WeakReference<>(null);

    /**
     * Distance the lists scrolled in the same direction since the last change, accessed only on the main thread.
     */
    private static int listScrollDistance;

    /**
     * Distance in pixels a touch can move before it scrolls, or -1 if not yet read.
     */
    private static int listScrollTouchSlop = -1;

    /**
     * If the navigation bar is hidden by scrolling, accessed only on the main thread.
     */
    private static boolean navigationBarHiddenOnScroll;

    @Nullable
    private static ObjectAnimator navigationBarScrollAnimator;

    private static boolean navigationBarScrollObserversAdded;

    /**
     * Container of the pages, whose bottom padding is the room the app leaves for the navigation bar
     * when the pages are not laid out behind it.
     */
    private static final int paneFragmentContainerId = HIDE_NAVIGATION_BAR_ON_SCROLL
            ? ResourceUtils.getIdentifier(ResourceType.ID, "pane_fragment_container")
            : 0;

    /**
     * Container of the pages whose room for the navigation bar was removed while the bar is hidden,
     * the room removed, and the padding it was left with.
     */
    private static WeakReference<View> pageRoomViewRef = new WeakReference<>(null);
    private static int pageRoomRemoved;
    private static int pageRoomPadding;

    /**
     * The heights the app keeps of the views at the bottom of the screen, with a method added during patching.
     */
    public interface BottomUiHeightsAccess {
        /**
         * Sets the height of a view at the bottom of the screen.
         */
        void patch_setBottomUiHeight(Enum<?> view, int height);
    }

    /**
     * Name of the navigation bar in the views at the bottom of the screen.
     */
    private static final String BOTTOM_UI_NAVIGATION_BAR = "PIVOT_BAR";

    /**
     * The navigation bar in the views at the bottom of the screen.
     */
    @Nullable
    private static Enum<?> bottomUiNavigationBar;

    /**
     * The heights the app set the height of the navigation bar in, as it keeps the heights in more than one place,
     * each with the last height the app set. Accessed only on the main thread.
     */
    private static final Map<BottomUiHeightsAccess, Integer> bottomUiNavigationBarHeights = new WeakHashMap<>();

    /**
     * Injection point.
     * <p>
     * The app places the miniplayer and other views above the height it keeps for the navigation bar,
     * which it sets to none only when it hides the bar itself. While the bar is hidden on scroll,
     * the height of the bar is none.
     *
     * @return The height of the view to set.
     */
    public static int getBottomUiHeight(BottomUiHeightsAccess heights, Enum<?> view, int height) {
        if (!HIDE_NAVIGATION_BAR_ON_SCROLL) return height;

        try {
            if (view != bottomUiNavigationBar) {
                if (!BOTTOM_UI_NAVIGATION_BAR.equals(view.name())) return height;
                bottomUiNavigationBar = view;
            }
            bottomUiNavigationBarHeights.put(heights, height);
            return navigationBarHiddenOnScroll ? 0 : height;
        } catch (Exception ex) {
            Logger.printException(() -> "getBottomUiHeight failure", ex);
        }

        return height;
    }

    /**
     * Injection point.
     * <p>
     * Called on the main thread when any list scrolls, before its scroll listeners.
     * The navigation bar is hidden when the list of a page scrolls down, and shown when it scrolls up.
     *
     * @param dy The vertical distance scrolled, more than zero when scrolling down.
     */
    public static void onListScrolled(View list, int dy) {
        if (!HIDE_NAVIGATION_BAR_ON_SCROLL || dy == 0) return;

        try {
            if ((dy > 0) != (listScrollDistance > 0)) {
                listScrollDistance = 0;
            }
            listScrollDistance += dy;
            if (listScrollTouchSlop < 0) {
                listScrollTouchSlop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
            }
            if (Math.abs(listScrollDistance) < listScrollTouchSlop) return;

            final boolean hide = listScrollDistance > 0;
            listScrollDistance = 0;
            if (hide == navigationBarHiddenOnScroll) return;

            View container = bottomBarContainerRef.get();
            if (container == null || (hide && !canHideNavigationBarOnScroll(list, container))) return;

            if (!navigationBarScrollObserversAdded) {
                navigationBarScrollObserversAdded = true;
                // Opening the player, the Shorts, or another tab shows the navigation bar again.
                // The feed videos that play while scrolling, and the miniplayer, do not.
                PlayerType.getOnChange().addObserver(type -> {
                    if (!type.isNoneHiddenOrMinimized() && type != PlayerType.INLINE_MINIMAL) {
                        Utils.runOnMainThreadNowOrLater(NavigationBarPatch::showNavigationBarHiddenOnScroll);
                    }
                });
                ShortsPlayerState.getOnChange().addObserver(open ->
                        Utils.runOnMainThreadNowOrLater(NavigationBarPatch::showNavigationBarHiddenOnScroll));
                NavigationBar.addOnNavigationButtonChangedListener(button ->
                        Utils.runOnMainThreadNowOrLater(NavigationBarPatch::showNavigationBarHiddenOnScroll));
            }
            animateNavigationBarOnScroll(container, list, hide);
        } catch (Exception ex) {
            Logger.printException(() -> "onListScrolled failure", ex);
        }
    }

    /**
     * Only the lists of the pages behind or above the navigation bar hide it, also while the miniplayer is shown,
     * not the lists of the player, the Shorts or other windows, and not the navigation rail along the side.
     */
    private static boolean canHideNavigationBarOnScroll(View list, View container) {
        PlayerType playerType = PlayerType.getCurrent();
        if ((!playerType.isNoneHiddenOrMinimized() && playerType != PlayerType.INLINE_MINIMAL) || ShortsPlayerState.isOpen()) {
            return false;
        }
        if (!container.isShown() || !list.isShown() || list.getRootView() != container.getRootView()
                || container.getWidth() < container.getHeight()) {
            return false;
        }

        int[] location = new int[2];
        list.getLocationOnScreen(location);
        final int listBottom = location[1] + list.getHeight();
        container.getLocationOnScreen(location);
        return listBottom >= location[1];
    }

    /**
     * The navigation bar slides out of the screen, and is then removed from the layout, as the app does
     * when it hides the bar. It is added back before it slides in.
     * The page fills the room of the bar while the bar slides over it, so the room is removed before the bar
     * slides out, and added back after the bar has slid in. Otherwise, the empty room shows behind the sliding bar.
     */
    private static void animateNavigationBarOnScroll(View container, View list, boolean hide) {
        navigationBarHiddenOnScroll = hide;
        ObjectAnimator running = navigationBarScrollAnimator;
        if (running != null) {
            running.cancel();
        }
        setBottomUiNavigationBarHeight();

        if (hide) {
            removePageRoom(list, container);
        } else {
            if (container.getVisibility() == View.GONE) {
                container.setTranslationY(container.getHeight());
            }
            container.setVisibility(View.VISIBLE);
        }
        ObjectAnimator animator = ObjectAnimator.ofFloat(container, View.TRANSLATION_Y,
                hide ? container.getHeight() : 0);
        animator.setDuration(NAVIGATION_BAR_SCROLL_ANIMATION_MILLISECONDS);
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled) return;
                if (hide) {
                    container.setVisibility(View.GONE);
                } else {
                    restorePageRoom();
                }
            }
        });
        navigationBarScrollAnimator = animator;
        animator.start();
    }

    /**
     * Shows at once the navigation bar hidden by scrolling. Called on the main thread.
     */
    private static void showNavigationBarHiddenOnScroll() {
        if (!navigationBarHiddenOnScroll) return;

        try {
            navigationBarHiddenOnScroll = false;
            listScrollDistance = 0;
            ObjectAnimator running = navigationBarScrollAnimator;
            if (running != null) {
                running.cancel();
            }
            restorePageRoom();
            setBottomUiNavigationBarHeight();
            View container = bottomBarContainerRef.get();
            if (container != null) {
                container.setTranslationY(0);
                container.setVisibility(View.VISIBLE);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "showNavigationBarHiddenOnScroll failure", ex);
        }
    }

    /**
     * Sets again the height of the navigation bar the app last set, which is none while the bar is hidden on scroll.
     */
    private static void setBottomUiNavigationBarHeight() {
        Enum<?> view = bottomUiNavigationBar;
        if (view == null) return;

        for (Map.Entry<BottomUiHeightsAccess, Integer> entry : new ArrayList<>(bottomUiNavigationBarHeights.entrySet())) {
            BottomUiHeightsAccess heights = entry.getKey();
            if (heights != null) {
                heights.patch_setBottomUiHeight(view, entry.getValue());
            }
        }
    }

    /**
     * The pages that are not laid out behind the navigation bar keep the room for it below them,
     * which the app removes only when it hides the bar itself. The room of the bar is removed from the
     * container of the pages of the scrolled list, so the page fills the room the bar leaves while it slides out.
     */
    private static void removePageRoom(View list, View container) {
        // The room is still removed if the bar was hidden again before it had slid in.
        if (pageRoomViewRef.get() != null) return;

        for (View view = list; view != null; view = view.getParent() instanceof View parent ? parent : null) {
            if (view.getId() != paneFragmentContainerId) continue;

            final int padding = view.getPaddingBottom();
            final int removed = Math.min(padding, container.getHeight());
            if (removed > 0) {
                pageRoomViewRef = new WeakReference<>(view);
                pageRoomRemoved = removed;
                pageRoomPadding = padding - removed;
                view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), pageRoomPadding);
            }
            return;
        }
    }

    /**
     * The room of the navigation bar is added back, unless the app set another room meanwhile.
     */
    private static void restorePageRoom() {
        View view = pageRoomViewRef.get();
        pageRoomViewRef = new WeakReference<>(null);
        if (view != null && view.getPaddingBottom() == pageRoomPadding) {
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(),
                    pageRoomPadding + pageRoomRemoved);
        }
    }

    /**
     * Injection point.
     * <p>
     * Before 21.20 this flag also hides the navigation bar while scrolling, whatever the page sets,
     * so it is turned off and only {@link #getFeedScrollNavigationBarBehavior()} decides.
     */
    @SuppressWarnings("SameReturnValue")
    public static boolean useAutoHideNavigationBarFlag(boolean original) {
        return false;
    }

    /**
     * Injection point.
     */
    public static void hideNavigationBar(View view) {
        // The navigation bar of a recreated activity is shown.
        if (bottomBarContainerRef.get() != view) {
            showNavigationBarHiddenOnScroll();
        }
        bottomBarContainerRef = new WeakReference<>(view);
        Utils.hideViewUnderCondition(HIDE_NAVIGATION_BAR, view);
    }

    /**
     * Value of the navigation bar covering the system navigation buttons flag first read by the app,
     * or null if not read yet.
     */
    @Nullable
    private static volatile Boolean accountCoversSystemButtons;

    /**
     * Value of the feed behind the navigation bar flag first read by the app, or null if not read yet.
     */
    @Nullable
    private static volatile Boolean accountFeedBehindNavigationBar;

    /**
     * Value of the blurred, translucent background flag first read by the app with
     * {@link NavigationBarStyle#DEFAULT}, or null if not read yet.
     */
    @Nullable
    private static volatile Boolean accountTranslucentBackground;

    /**
     * Value of the translucent navigation bar style flag first read by the app with
     * {@link NavigationBarStyle#DEFAULT}, or null if not read yet.
     */
    @Nullable
    private static volatile Boolean accountTranslucentStyle;

    /**
     * The translucent navigation bar comes from feature flags that not every account gets, so they
     * are turned on to make the bar look the same on every account. With the navigation bar covering
     * the system navigation buttons and the feed laid out behind it, the navigation bar and the pages
     * make room for the system navigation buttons, which is only right when the window is drawn behind
     * them. That comes from the edge to edge top bar feature flag, so without it the room is added twice:
     * the navigation bar is raised and an empty bar is left at the bottom
     * (<a href="https://github.com/MorpheApp/morphe-patches/issues/3825">...</a>), or the pages and
     * the Shorts player end the height of the navigation bar above it
     * (<a href="https://github.com/MorpheApp/morphe-patches/issues/4159">...</a>,
     * <a href="https://github.com/MorpheApp/morphe-patches/issues/4173">...</a>).
     * <p>
     * The app draws the window behind the system navigation buttons only on Android 12 and later,
     * so on older versions the flags are always turned off, or the room is added twice
     * (<a href="https://github.com/MorpheApp/morphe-patches/issues/3864">...</a>).
     * <p>
     * Android 15 and later always draw the window of the app behind the system navigation buttons,
     * as the app targets Android 15 or later, so there the flags do not need the edge to edge top bar.
     * The Hide status bar patch turns that flag off, and the pages then ended above the navigation bar,
     * with an empty band behind the translucent navigation bar and the system navigation buttons.
     * <p>
     * With {@link NavigationBarStyle#DEFAULT} the flags are left to the account, but they are still
     * turned off if the window is not drawn behind the system navigation buttons.
     *
     * @param original The value the account first got, so all the classes that read the flag
     *                 use the same value even if the account value changes while the app starts,
     *                 the same as the edge to edge top bar flag.
     */
    private static boolean isNavigationBarBehindSystemButtons(boolean original) {
        try {
            // Some devices keep the window above the system navigation buttons also with the edge
            // to edge layout, as found at a previous app start by the Hide status bar patch.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || HideStatusBarPatch.isWindowAboveNavigationBar()) {
                return false;
            }

            final boolean windowBehindSystemButtons;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                windowBehindSystemButtons = true;
            } else {
                Boolean edgeToEdge = HideStatusBarPatch.isEdgeToEdgeTopBar();
                // Null if not known yet, or the Hide status bar patch is not included.
                // The edge to edge layout is then the one of the account, which the flags of the account follow.
                if (edgeToEdge == null) {
                    return original;
                }
                windowBehindSystemButtons = edgeToEdge;
            }

            return windowBehindSystemButtons && (original || NAVIGATION_BAR_STYLE != NavigationBarStyle.DEFAULT);
        } catch (Exception ex) {
            Logger.printException(() -> "isNavigationBarBehindSystemButtons failure", ex);
            return original;
        }
    }

    /**
     * Injection point.
     * <p>
     * The navigation bar covers the system navigation buttons, see
     * {@link #isNavigationBarBehindSystemButtons(boolean)}.
     */
    public static boolean useTranslucentNavigationBar(boolean original) {
        Boolean accountValue = accountCoversSystemButtons;
        final boolean firstRead = accountValue == null;
        if (firstRead) {
            accountValue = original;
            accountCoversSystemButtons = accountValue;
        }

        final boolean translucent = isNavigationBarBehindSystemButtons(accountValue);
        if (firstRead) {
            Logger.printDebug(() -> "Navigation bar covers system buttons: " + translucent + " (account: " + original
                    + ", edge to edge: " + HideStatusBarPatch.isEdgeToEdgeTopBar()
                    + ", window above navigation bar: " + HideStatusBarPatch.isWindowAboveNavigationBar()
                    + ", style: " + NAVIGATION_BAR_STYLE + ")");
        }
        translucentNavigationBarForced = NAVIGATION_BAR_STYLE != NavigationBarStyle.DEFAULT && translucent;
        navigationBarCoversSystemButtons = translucent;
        return translucent;
    }

    /**
     * If the app was last told the navigation bar covers the system navigation buttons,
     * with any navigation bar style.
     */
    private static volatile boolean navigationBarCoversSystemButtons;

    static boolean isNavigationBarCoveringSystemButtons() {
        return navigationBarCoversSystemButtons;
    }

    /**
     * Injection point.
     * <p>
     * The feed is laid out behind the navigation bar. It follows the navigation bar covering
     * the system navigation buttons: some pages add the navigation bar height below their content
     * when the navigation bar covers the system navigation buttons, as they are expected to be
     * laid out behind it, and the list padding for the navigation bar is only set with the edge
     * to edge layout. See {@link #isNavigationBarBehindSystemButtons(boolean)}.
     * The pages are always laid out behind the glass navigation bar, see {@link #PAGES_BEHIND_GLASS_NAVIGATION_BAR}.
     */
    public static boolean useFeedBehindNavigationBar(boolean original) {
        Boolean accountValue = accountFeedBehindNavigationBar;
        final boolean firstRead = accountValue == null;
        if (firstRead) {
            accountValue = original;
            accountFeedBehindNavigationBar = accountValue;
        }

        final boolean feedBehind = PAGES_BEHIND_GLASS_NAVIGATION_BAR
                || (isNavigationBarBehindSystemButtons(accountValue) && canPagesBeBehindDefaultNavigationBar());
        if (firstRead) {
            Logger.printDebug(() -> "Feed behind navigation bar: " + feedBehind + " (account: " + original
                    + ", translucent background: " + accountTranslucentBackground
                    + ", translucent style: " + accountTranslucentStyle + ")");
        }
        return feedBehind;
    }

    /**
     * The pages are laid out behind the navigation bar only if the bar tells them they can be seen
     * through it: from Android 12 with its blurred background, otherwise with the translucent style.
     * With the feed behind the navigation bar flag, the lists get the navigation bar height as bottom
     * padding, so without them the pages end above the navigation bar and the padding is an empty band
     * above it (<a href="https://github.com/MorpheApp/morphe-patches/issues/4797">...</a>).
     * The account can get the feed behind flag without them, such as with the feature flags
     * of an older app version (Spoof app version).
     * The other navigation bar styles turn on the background or the style themselves.
     *
     * @return False only if the account got neither the blurred background nor the translucent style.
     */
    private static boolean canPagesBeBehindDefaultNavigationBar() {
        return NAVIGATION_BAR_STYLE != NavigationBarStyle.DEFAULT
                || accountTranslucentBackground != Boolean.FALSE
                || accountTranslucentStyle != Boolean.FALSE;
    }

    /**
     * If {@link #useTranslucentNavigationBar(boolean)} turned the translucent navigation bar on.
     * The fixes for what its feature flags break are only needed then, and stay off if the flags
     * are no longer turned on by this patch.
     */
    private static volatile boolean translucentNavigationBarForced;

    /**
     * Injection point.
     */
    public static boolean isTranslucentNavigationBarForced() {
        return translucentNavigationBarForced;
    }

    /**
     * Injection point.
     * <p>
     * With the navigation bar covering the system navigation buttons, the room below the bar fixed
     * at the bottom of some pages, such as the reply bar of the comment replies, already holds
     * the system navigation buttons. The flag adds the navigation bar height to it as well, so an
     * empty band is left between the two bars (<a href="https://github.com/MorpheApp/morphe-patches/issues/2300">...</a>).
     */
    public static boolean useFixedBottomBarRoom(boolean original) {
        if (original && translucentNavigationBarForced) {
            Logger.printVerbose(() -> "useFixedBottomBarRoom turned off");
            return false;
        }
        return original;
    }

    /**
     * The container of the scroll to bottom button of the live chat.
     */
    private static final int liveChatScrollButtonContainerId = NAVIGATION_BAR_STYLE != NavigationBarStyle.DEFAULT
            ? ResourceUtils.getIdentifier(ResourceType.ID, "more_comments_icon_container")
            : 0;

    /**
     * Injection point.
     * <p>
     * The live chat hides its scroll to bottom button by moving it below its container, where the bottom
     * of the chat cuts it off. With the navigation bar covering the system navigation buttons, the chat
     * keeps the room for the system navigation buttons below the container, so half of the hidden button
     * is still shown there (<a href="https://github.com/MorpheApp/morphe-patches/issues/5100">...</a>).
     * The container cuts the button off at its own bounds instead.
     */
    public static void clipLiveChatScrollButton(@Nullable View button) {
        try {
            if (translucentNavigationBarForced && button != null
                    && button.getParent() instanceof View container
                    && container.getId() == liveChatScrollButtonContainerId) {
                container.setOutlineProvider(ViewOutlineProvider.BOUNDS);
                container.setClipToOutline(true);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "clipLiveChatScrollButton failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * The blurred, translucent background of the navigation bar only changes how the bar looks,
     * not the room left for the system navigation buttons, so it is turned on from Android 12 also
     * when the window is not drawn edge to edge. With {@link NavigationBarStyle#OPAQUE}, it follows
     * {@link #isNavigationBarBehindSystemButtons(boolean)} instead. With {@link NavigationBarStyle#DEFAULT}
     * it is left to the account.
     */
    public static boolean useTranslucentNavigationBarBackground(boolean original) {
        if (NAVIGATION_BAR_STYLE == NavigationBarStyle.DEFAULT) {
            // The value first read is kept, as for the other flags of the navigation bar,
            // so the pages are laid out the same way if the account value changes while the app runs.
            Boolean accountValue = accountTranslucentBackground;
            if (accountValue == null) {
                accountValue = original;
                accountTranslucentBackground = accountValue;
                Logger.printDebug(() -> "Navigation bar translucent background (account): " + original);
            }
            return accountValue;
        }

        final boolean translucent;
        if (NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            translucent = true;
        } else {
            // Before Android 12, the pages are laid out behind the navigation bar only with its translucent background.
            translucent = PAGES_BEHIND_GLASS_NAVIGATION_BAR || isNavigationBarBehindSystemButtons(original);
        }

        translucentNavigationBarBackgroundForced = translucent;
        if (translucent != original) {
            Logger.printVerbose(() -> "useTranslucentNavigationBarBackground: " + translucent + " (app: " + original + ")");
        }
        return translucent;
    }

    /**
     * Injection point.
     * <p>
     * Before Android 12, the navigation bar tells the pages that they can be seen through it, so they are
     * laid out behind it, only with this flag and its translucent background, see
     * {@link #PAGES_BEHIND_GLASS_NAVIGATION_BAR}. From Android 12 its blurred background tells it instead,
     * and this flag would replace the blurred background with a translucent color, so it is left to the account.
     */
    public static boolean useTranslucentNavigationBarStyle(boolean original) {
        if (NAVIGATION_BAR_STYLE == NavigationBarStyle.DEFAULT) {
            // The value first read is kept, see useTranslucentNavigationBarBackground.
            Boolean accountValue = accountTranslucentStyle;
            if (accountValue == null) {
                accountValue = original;
                accountTranslucentStyle = accountValue;
                Logger.printDebug(() -> "Navigation bar translucent style (account): " + original);
            }
            return accountValue;
        }
        if (!original && PAGES_BEHIND_GLASS_NAVIGATION_BAR && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Logger.printVerbose(() -> "useTranslucentNavigationBarStyle turned on");
            return true;
        }
        return original;
    }

    /**
     * If {@link #useTranslucentNavigationBarBackground(boolean)} turned the translucent background
     * of the navigation bar on. The fixes for what the blur and the feed behind the navigation bar
     * break are only needed then.
     */
    private static volatile boolean translucentNavigationBarBackgroundForced;

    /**
     * Injection point.
     */
    public static boolean isTranslucentNavigationBarBackgroundForced() {
        return translucentNavigationBarBackgroundForced;
    }

    /**
     * Injection point.
     * <p>
     * The blurred background of the navigation bar draws a copy of the watch layout, so the player
     * surface is drawn twice in every frame, at two positions. Android 12 and 13 send the two
     * positions to the surface from two threads at the same time, and the app crashes while
     * the player moves, such as when it is slowly dragged down to the miniplayer
     * (<a href="https://github.com/MorpheApp/morphe-patches/pull/3684#issuecomment-6322984709">...</a>).
     * With {@link NavigationBarStyle#TRANSPARENT} and {@link NavigationBarStyle#OPAQUE} the copy
     * is not drawn either, so the bar keeps its translucent color, without the blur.
     *
     * @param hardwareAccelerated If the canvas is hardware accelerated, which the blur is drawn for.
     */
    public static boolean useNavigationBarBlur(boolean hardwareAccelerated) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return false;
        }

        return hardwareAccelerated && !(translucentNavigationBarBackgroundForced
                && (NAVIGATION_BAR_STYLE == NavigationBarStyle.TRANSPARENT
                || NAVIGATION_BAR_STYLE == NavigationBarStyle.OPAQUE));
    }

    public static int getKeyboardMargin(int original) {
        return FixPagePaddingPatch.getKeyboardMargin(original);
    }

    static boolean isKeyboardMarginRemoved() {
        return FixPagePaddingPatch.isKeyboardMarginRemoved();
    }
    /**
     * Injection point.
     * <p>
     * When the navigation bar covers the system navigation buttons, the bottom window inset is
     * added to its height and bottom padding. With the keyboard open, that inset also holds
     * the keyboard, so the bar grows as tall as the keyboard and covers the page
     * (<a href="https://github.com/MorpheApp/morphe-patches/issues/3909">...</a>). The page above then ends
     * the height of the system bars below the top of the keyboard, so only that much room is left.
     * Only with the feature flags turned on by {@link #useTranslucentNavigationBar(boolean)}.
     */
    public static int getNavigationBarBottomPadding(View navigationBar, int original) {
        int padding = original;
        try {
            if (translucentNavigationBarForced && original != 0
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsets insets = navigationBar.getRootWindowInsets();
                if (insets != null && insets.isVisible(WindowInsets.Type.ime())) {
                    padding = Math.min(original, insets.getInsets(WindowInsets.Type.systemBars()).bottom);
                }
            }

            padding = setSlimStatusBarRoom(navigationBar, padding);
            padding = YouTubeGlassNavigationBar.getFloatingRoom(navigationBar, padding);
            // The value is also stored as the room the bar adds to its height.
            YouTubeGlassNavigationBar.setAppRoom(padding);
        } catch (Exception ex) {
            Logger.printException(() -> "getNavigationBarBottomPadding failure", ex);
        }
        return padding;
    }

    /**
     * The bar shown below the navigation bar when the connection is lost or comes back
     * ("No connection", "Back online"), and in incognito mode.
     */
    static final int SLIM_STATUS_BAR = ResourceUtils.getIdentifier(
            ResourceType.ID, "slim_status_bar");

    static final int PIVOT_BAR = ResourceUtils.getIdentifier(
            ResourceType.ID, "pivot_bar");

    /**
     * The navigation bar, with a method added during patching.
     */
    public interface PivotBarAccess {
        /**
         * Sets the room the navigation bar leaves below itself for the system navigation buttons,
         * which is added to its height.
         */
        void patch_setSystemButtonsRoom(int room);

        /**
         * @return The room the navigation bar leaves below itself for the system navigation buttons,
         *         which is added to its height.
         */
        int patch_getSystemButtonsRoom();
    }

    /**
     * If the slim status bar is shown below the navigation bar.
     */
    private static volatile boolean slimStatusBarShown;

    /**
     * The room for the system navigation buttons the app last gave the navigation bar.
     */
    private static volatile int systemButtonsRoom;

    /**
     * When the navigation bar covers the system navigation buttons, the slim status bar is laid out
     * below it, behind the buttons, which cover it. While the slim status bar is shown, the room for
     * the buttons is left below the slim status bar instead of below the navigation bar.
     * Only with the feature flags turned on by {@link #useTranslucentNavigationBar(boolean)}.
     *
     * @return The room the navigation bar leaves for the system navigation buttons.
     */
    private static int setSlimStatusBarRoom(View navigationBar, int room) {
        if (!translucentNavigationBarForced || !(navigationBar instanceof PivotBarAccess)) {
            return room;
        }

        systemButtonsRoom = room;
        View slimStatusBar = navigationBar.getParent() instanceof ViewGroup container
                ? container.findViewById(SLIM_STATUS_BAR)
                : null;
        final boolean moveRoom = slimStatusBarShown && slimStatusBar != null && room > 0;
        if (slimStatusBar != null) {
            // The top padding is the padding of the slim status bar itself.
            final int bottomPadding = slimStatusBar.getPaddingTop() + (moveRoom ? room : 0);
            if (slimStatusBar.getPaddingBottom() != bottomPadding) {
                slimStatusBar.setPadding(slimStatusBar.getPaddingLeft(), slimStatusBar.getPaddingTop(),
                        slimStatusBar.getPaddingRight(), bottomPadding);
            }
        }
        return moveRoom ? 0 : room;
    }

    /**
     * Injection point.
     * <p>
     * The window insets are not sent again when the slim status bar is shown or hidden,
     * so the room for the system navigation buttons is moved whenever that happens.
     *
     * @param bottomBarContainer The container of the navigation bar and the slim status bar.
     */
    public static void watchSlimStatusBar(View bottomBarContainer) {
        if (SLIM_STATUS_BAR == 0 || PIVOT_BAR == 0) return;

        try {
            bottomBarContainer.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                          oldLeft, oldTop, oldRight, oldBottom) -> {
                try {
                    View slimStatusBar = view.findViewById(SLIM_STATUS_BAR);
                    final boolean shown = slimStatusBar != null && slimStatusBar.getVisibility() == View.VISIBLE;

                    // The capsule of the glass navigation bar follows the slim status bar, see GlassDrawable.draw(),
                    // which moves without changing the navigation bar.
                    View navigationBar = view.findViewById(PIVOT_BAR);
                    if (YouTubeGlassNavigationBar.isEnabled() && navigationBar != null) {
                        navigationBar.invalidate();
                    }

                    if (shown == slimStatusBarShown) return;
                    slimStatusBarShown = shown;

                    if (translucentNavigationBarForced && navigationBar instanceof PivotBarAccess access) {
                        final int room = systemButtonsRoom;
                        view.post(() -> {
                            final int slimStatusBarRoom = setSlimStatusBarRoom(navigationBar, room);
                            // Without room for the system navigation buttons, such as with the gesture handle
                            // hidden, no room is moved. The room the app gives the bar is then kept as it is,
                            // or the floating room of the glass navigation bar would be taken as room the app
                            // added to the height, and the bar would lose it for as long as the app runs
                            // (https://github.com/MorpheApp/morphe-patches/issues/4907).
                            if (room <= 0) return;

                            final int navigationBarRoom = YouTubeGlassNavigationBar.getFloatingRoom(
                                    navigationBar, slimStatusBarRoom);
                            access.patch_setSystemButtonsRoom(navigationBarRoom);
                            YouTubeGlassNavigationBar.setAppRoom(navigationBarRoom);
                            navigationBar.setPadding(navigationBar.getPaddingLeft(), navigationBar.getPaddingTop(),
                                    navigationBar.getPaddingRight(), navigationBarRoom);
                        });
                    }
                } catch (Exception ex) {
                    Logger.printException(() -> "watchSlimStatusBar layout failure", ex);
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> "watchSlimStatusBar failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * With the translucent navigation bar turned on, the window is drawn behind the system
     * navigation buttons, the navigation bar makes room for them, and the pages end above
     * the navigation bar. With the navigation bar hidden in the Shorts player, nothing makes that
     * room, so the Shorts player is drawn behind the system navigation buttons
     * (<a href="https://github.com/MorpheApp/morphe-patches/issues/3908">...</a>). The Shorts player then makes
     * the room itself.
     * <p>
     * The room the Shorts player reserves for the navigation bar depends on how it's opened,
     * so with the navigation bar hidden that room is left out ({@link #getShortsPlayerBottomRoom(int)}),
     * and the Shorts player always ends a slight room above the system navigation buttons,
     * or the seekbar thumb at the bottom of the Shorts player overlaps them.
     *
     * @param shortsFragmentLayout The layout of the Shorts player fragment.
     */
    public static void setShortsPlayerBottomInset(View shortsFragmentLayout) {
        if (!SETS_SHORTS_PLAYER_BOTTOM_ROOM) {
            return;
        }

        try {
            shortsFragmentLayout.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                            oldLeft, oldTop, oldRight, oldBottom) -> {
                try {
                    WindowInsets insets = view.getRootWindowInsets();
                    View shortsPlayerContainer = view.findViewById(shortsPlayerContainerId);
                    if (insets == null || shortsPlayerContainer == null) return;

                    // The window can already end above the system navigation buttons, such as
                    // without the translucent navigation bar, so only the room still missing
                    // is added. The padding added here is left out, or the room would be counted twice.
                    final int navigationButtonsHeight = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                    int[] location = new int[2];
                    shortsPlayerContainer.getLocationInWindow(location);
                    final int roomBelow = view.getRootView().getHeight()
                            - (location[1] + shortsPlayerContainer.getHeight())
                            - view.getPaddingBottom();
                    final int padding = Math.max(0, navigationButtonsHeight + Dim.dp12 - roomBelow);

                    if (view.getPaddingBottom() != padding) {
                        view.post(() -> view.setPadding(view.getPaddingLeft(), view.getPaddingTop(),
                                view.getPaddingRight(), padding));
                    }

                    // The room is drawn with the background of the layout, which follows the app theme.
                    // The system navigation buttons over the Shorts player are light in both themes,
                    // so with the light theme they cannot be seen. The room is black like the Shorts player.
                    if (!(view.getBackground() instanceof ColorDrawable background)
                            || background.getColor() != Color.BLACK) {
                        view.setBackgroundColor(Color.BLACK);
                    }
                } catch (Exception ex) {
                    Logger.printException(() -> "setShortsPlayerBottomInset layout failure", ex);
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> "setShortsPlayerBottomInset failure", ex);
        }
    }

    /**
     * Injection point.
     *
     * @param original The room the Shorts player reserves below itself for the navigation bar.
     */
    public static int getShortsPlayerBottomRoom(int original) {
        return SETS_SHORTS_PLAYER_BOTTOM_ROOM ? 0 : original;
    }

    /**
     * Injection point.
     *
     * @param bottomBarContainer The container of the navigation bar, which also covers the area
     *                           behind the system navigation buttons or gesture handle.
     */
    public static void setNavigationBarOpaque(View bottomBarContainer) {
        if (NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE) return;

        try {
            OpaqueSystemBars.apply(bottomBarContainer);
        } catch (Exception ex) {
            Logger.printException(() -> "setNavigationBarOpaque failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called whenever the navigation bar is measured.
     */
    public static int getNavigationBarHeightMeasureSpec(View navigationBar, int heightMeasureSpec) {
        return YouTubeGlassNavigationBar.getHeightMeasureSpec(navigationBar, heightMeasureSpec);
    }

    /**
     * Injection point.
     * <p>
     * Called whenever the vertical translation of the navigation bar is set.
     */
    public static float getNavigationBarTranslationY(View navigationBar, float translationY) {
        return YouTubeGlassNavigationBar.getTranslationY(navigationBar, translationY);
    }

    /**
     * Injection point.
     * <p>
     * Called whenever the padding of the navigation bar is set.
     *
     * @param bottom The bottom padding, the room below the buttons.
     */
    public static int getNavigationBarPadding(View navigationBar, int bottom) {
        return YouTubeGlassNavigationBar.getFloatingRoom(navigationBar, bottom);
    }

    /**
     * Injection point.
     * <p>
     * Called when the app makes the tint paint drawn over the blurred background of the navigation bar.
     */
    public static void setNavigationBarBlurTint(Paint tint) {
        YouTubeGlassNavigationBar.lightenBlurTint(tint);
    }

    /**
     * Injection point.
     *
     * @param bottomBarContainer The container of the navigation bar.
     */
    public static void setNavigationBarGlass(View bottomBarContainer) {
        if (!YouTubeGlassNavigationBar.isEnabled()) return;

        try {
            YouTubeGlassNavigationBar.apply(bottomBarContainer);
        } catch (Exception ex) {
            Logger.printException(() -> "setNavigationBarGlass failure", ex);
        }
    }

    /**
     * Injection point.
     * <p>
     * Called after {@code PivotBar.dispatchDraw(Canvas)} to draw the interactive liquid glass lens.
     */
    public static void afterPivotBarDispatchDraw(View navigationBar, Canvas canvas) {
        if (!YouTubeGlassNavigationBar.isEnabled()) return;

        try {
            YouTubeGlassNavigationBar.afterDispatchDraw(navigationBar, canvas);
        } catch (Exception ex) {
            Logger.printException(() -> "afterPivotBarDispatchDraw failure", ex);
        }
    }

    /**
     * Injection point.
     *
     * @param original The color the app theme gives the system navigation buttons.
     */
    public static int getSystemNavigationBarColor(int original) {
        if (NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE) return original;

        try {
            return OpaqueSystemBars.systemNavigationBarColor(original);
        } catch (Exception ex) {
            Logger.printException(() -> "getSystemNavigationBarColor failure", ex);
            return original;
        }
    }

    // Navigation search and settings button
    private static final boolean SHOW_SEARCH_BUTTON = Settings.SHOW_SEARCH_BUTTON.get();

    private static volatile WeakReference<TextView> searchQueryRef = new WeakReference<>(null);

    public static final String SEARCH_PIVOT_IDENTIFIER = "morphe_search";
    private static Object pivotBarRenderer = null;
    private static View.OnClickListener openSearchBar = null;

    private static final boolean SHOW_SETTINGS_BUTTON = Settings.SHOW_SETTINGS_BUTTON.get();
    private static final boolean SHOW_SETTINGS_BUTTON_TYPE = Settings.SHOW_SETTINGS_BUTTON_TYPE.get();

    public static final String SETTINGS_PIVOT_IDENTIFIER = "morphe_settings";
    private static Object pivotBarSettingsRenderer = null;

    private static volatile WeakReference<View> settingsTabRef = new WeakReference<>(null);

    // 'You' button account switcher
    private static final boolean YOU_BUTTON_ACCOUNT_SWITCHER = Settings.YOU_BUTTON_ACCOUNT_SWITCHER.get();

    /**
     * The server rejects the request of versions before 21.35 for the content of the lite account
     * switcher, and the switcher closes right after it opens. These versions open the account dialog
     * of the 'Accounts' button of the 'You' page instead.
     */
    private static final boolean USE_LITE_ACCOUNT_SWITCHER = VersionCheckPatch.IS_21_35_OR_GREATER;

    private static final String SENDER_VIEW_KEY = "com.google.android.libraries.youtube.rendering.elements.sender_view";

    private static volatile WeakReference<View> youTabRef = new WeakReference<>(null);

    /**
     * The button with a long press that a touch of the navigation bar started on,
     * if the touch has not ended. Always accessed from the main thread.
     */
    private static WeakReference<View> touchedTabRef = new WeakReference<>(null);

    /**
     * If the touch of the button is a long press, so the tap it ends with does not click.
     * Always accessed from the main thread.
     */
    private static boolean tabLongPressed;

    private static float tabTouchX;
    private static float tabTouchY;

    @Nullable
    private static Handler tabLongPressHandler;

    private static final Runnable tabLongPress = () -> {
        View tab = touchedTabRef.get();
        // The long press of the navigation bar can already be called, if its feature flag is on.
        if (tab != null && !tabLongPressed && tab.isShown()) {
            tab.performLongClick();
        }
    };

    /**
     * The long press of the navigation bar and of the button itself can both be called for the
     * same touch.
     *
     * @return If the long press is the first one of the touch.
     */
    private static boolean isNewTabLongPress() {
        if (touchedTabRef.get() == null) {
            // Not from a touch, such as from accessibility services.
            return true;
        }
        if (tabLongPressed) return false;
        tabLongPressed = true;
        return true;
    }

    /**
     * Must be called from the main thread.
     */
    private static void setTabLongPressAction(View tab, View.OnClickListener action) {
        tab.setOnLongClickListener(v -> {
            if (isNewTabLongPress()) {
                action.onClick(v);
            }
            return true;
        });
    }

    /**
     * Runs the command of the account button of the 'You' tab. When signed in it opens the
     * account switcher, and when incognito it opens the incognito sheet.
     */
    private static void openAccountSwitcher(View view) {
        try {
            SignInEndpoint.Builder signInEndpoint = SignInEndpoint.newBuilder();
            if (USE_LITE_ACCOUNT_SWITCHER) {
                signInEndpoint.setUseAccountSwitcher(true);
            }
            byte[] command = NavigationEndpoint.newBuilder()
                    .setSignInEndpoint(signInEndpoint)
                    .build()
                    .toByteArray();
            Map<String, Object> context = new HashMap<>();
            // The app runs the command of the account button with the button as its sender.
            context.put(SENDER_VIEW_KEY, view);
            if (!CommandRouterPatch.executeCommand(command, context)) {
                Logger.printDebug(() -> "Could not open the account switcher, no activity is shown");
            }
        } catch (Exception ex) {
            Logger.printException(() -> "openAccountSwitcher failure", ex);
        }
    }

    @Nullable
    private static View getLongPressTab(MotionEvent event) {
        if (SHOW_SETTINGS_BUTTON) {
            View tab = settingsTabRef.get();
            if (tab != null && isTouchInView(event, tab)) return tab;
        }
        if (YOU_BUTTON_ACCOUNT_SWITCHER) {
            View tab = youTabRef.get();
            if (tab != null && isTouchInView(event, tab)) return tab;
        }
        return null;
    }

    /**
     * Injection point.
     * <p>
     * The navigation bar handles the touches of its buttons itself, with a gesture detector, so the buttons
     * do not get the touches and their own long press is never called. The gesture detector has long presses
     * turned off with a feature flag, and then a long press ends as a tap. The long press of the buttons
     * is found here instead, and the touch that ends it is changed to a cancel, so the button is not tapped.
     *
     * @return The touch the navigation bar handles.
     */
    public static MotionEvent navigationBarTouched(MotionEvent event) {
        event = YouTubeGlassNavigationBar.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            cancelTabLongPress();
            touchedTabRef = new WeakReference<>(null);
            tabLongPressed = false;
            return event;
        }

        if (!SHOW_SETTINGS_BUTTON && !YOU_BUTTON_ACCOUNT_SWITCHER) return event;

        try {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    cancelTabLongPress();
                    tabLongPressed = false;
                    View tab = getLongPressTab(event);
                    touchedTabRef = new WeakReference<>(tab);
                    if (tab != null) {
                        tabTouchX = event.getRawX();
                        tabTouchY = event.getRawY();
                        if (tabLongPressHandler == null) {
                            tabLongPressHandler = new Handler(Looper.getMainLooper());
                        }
                        tabLongPressHandler.postDelayed(tabLongPress, ViewConfiguration.getLongPressTimeout());
                    }
                }
                case MotionEvent.ACTION_MOVE -> {
                    View tab = touchedTabRef.get();
                    if (tab != null) {
                        final int touchSlop = ViewConfiguration.get(tab.getContext()).getScaledTouchSlop();
                        if (Math.abs(event.getRawX() - tabTouchX) > touchSlop
                                || Math.abs(event.getRawY() - tabTouchY) > touchSlop) {
                            cancelTabLongPress();
                        }
                    }
                }
                case MotionEvent.ACTION_POINTER_DOWN -> cancelTabLongPress();
                case MotionEvent.ACTION_UP -> {
                    cancelTabLongPress();
                    touchedTabRef = new WeakReference<>(null);
                    if (tabLongPressed) {
                        tabLongPressed = false;
                        // The original touch is still used by the views that dispatch it.
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        return cancel;
                    }
                }
                case MotionEvent.ACTION_CANCEL -> {
                    cancelTabLongPress();
                    touchedTabRef = new WeakReference<>(null);
                    tabLongPressed = false;
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "navigationBarTouched failure", ex);
        }

        return event;
    }

    private static void cancelTabLongPress() {
        if (tabLongPressHandler != null) {
            tabLongPressHandler.removeCallbacks(tabLongPress);
        }
    }

    private static boolean isTouchInView(MotionEvent event, View view) {
        if (!view.isShown()) return false;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        final float x = event.getRawX();
        final float y = event.getRawY();
        return x >= location[0] && x < location[0] + view.getWidth()
                && y >= location[1] && y < location[1] + view.getHeight();
    }

    private static final boolean SHOW_WATCH_LATER_BUTTON = Settings.SHOW_WATCH_LATER_BUTTON.get();
    public static final String WATCH_LATER_PIVOT_IDENTIFIER = "morphe_watch_later";
    private static final String WATCH_LATER_BROWSE_ID = "VLWL";

    @Nullable
    private static Object pivotBarWatchLaterRenderer = null;

    private static final View.OnClickListener openSearchBarOnClickListener = v -> {
        if (NavigationBar.isSearchBarActive() && searchQueryRef.get() != null) {
            // If the search bar is active, simply click on the search query view.
            searchQueryRef.get().callOnClick();
        } else if (openSearchBar != null) {
            // If the search bar is not active, click the OnClickListener of the search button.
            openSearchBar.onClick(v);
        } else {
            // If the OnClickListener of the search button is not initialized, execute the shortcut.
            Context context = v.getContext();
            Intent intent = new Intent();
            intent.setAction("com.google.android.youtube.action.open.search");
            intent.setPackage(context.getPackageName());
            context.startActivity(intent);
        }
    };

    /**
     * Injection point.
     *
     * @param searchQuery The text view of the search query shown in the search results.
     */
    public static void searchQueryViewLoaded(TextView searchQuery) {
        if (SHOW_SEARCH_BUTTON) {
            searchQueryRef = new WeakReference<>(searchQuery);
        }
    }

    /**
     * Injection point.
     *
     * @param messageLite MessageLite class of ButtonRenderer in topBarRenderer.
     * @param listener    OnClickListener for topBar buttons (Create, Notification, Search, Settings).
     */
    public static void setSearchBarOnClickListener(MessageLite messageLite, View.OnClickListener listener) {
        if (SHOW_SEARCH_BUTTON) {
            try {
                var buttonRenderer = ButtonRenderer.parseFrom(messageLite.toByteArray());
                if (buttonRenderer.hasIcon()) {
                    var iconName = buttonRenderer.getIcon().getYtIconType().name();

                    // Check the icon name to see if it is the OnClickListener of the search button.
                    if (NavigationBar.NavigationButton.SEARCH.ytEnumNames.contains(iconName)) {
                        openSearchBar = listener;
                    }
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Failed to set search bar OnClickListener", ex);
            }
        }
    }

    /**
     * Order of the navigation buttons, as their pivot identifiers. Empty to keep the order of the server.
     */
    private static final List<String> NAVIGATION_BUTTONS_ORDER = Settings.NAVIGATION_BUTTONS_ORDER.get().isEmpty()
            ? Collections.emptyList()
            : Arrays.asList(Settings.NAVIGATION_BUTTONS_ORDER.get().split(","));

    /**
     * Navigation buttons seen in the navigation bar, as id and label, in the order they were seen.
     * Synchronized on itself.
     */
    public static final Map<String, String> discoveredNavigationButtons =
            loadDiscoveredButtons(Settings.NAVIGATION_BUTTONS_DISCOVERED);

    /**
     * Ids of the navigation buttons of the last navigation bar, in their order.
     */
    public static volatile List<String> navigationButtons = Collections.emptyList();

    private static Map<String, String> loadDiscoveredButtons(StringSetting setting) {
        Map<String, String> buttons = new LinkedHashMap<>();
        if (setting.get().isEmpty()) return buttons;

        try {
            JSONArray array = new JSONArray(setting.get());
            for (int i = 0, length = array.length(); i < length; i++) {
                JSONObject button = array.getJSONObject(i);
                buttons.put(button.getString("id"), button.getString("label"));
            }
        } catch (Exception ex) {
            Logger.printException(() -> "loadDiscoveredButtons failure", ex);
        }
        return buttons;
    }

    /**
     * Saves a button that is seen for the first time, or whose label changed,
     * so the order setting can show it.
     * The caller holds the lock of {@code buttons}, which the settings also lock to read it.
     */
    private static void discoverButton(StringSetting setting, Map<String, String> buttons,
                                       String id, @Nullable String label) {
        if (label == null || label.isEmpty()) label = id;
        if (label.equals(buttons.get(id))) return;
        buttons.put(id, label);

        try {
            JSONArray array = new JSONArray();
            for (Map.Entry<String, String> button : buttons.entrySet()) {
                array.put(new JSONObject().put("id", button.getKey()).put("label", button.getValue()));
            }
            setting.save(array.toString());
        } catch (Exception ex) {
            Logger.printException(() -> "discoverButton failure", ex);
        }
    }

    /**
     * Injection point.
     * Called after {@link #createPivotBarItems(MessageLite)}.
     *
     * @param list Proto list containing PivotBarRenderer.
     */
    public static List<Object> getPivotBarRendererList(List<Object> list) {
        if (list == null || list.isEmpty()) return list;

        List<Object> newList = new ArrayList<>(list);

        // The buttons added by Morphe are before You, unless a navigation buttons order is set.
        int index = ClassicSubscriptionsLayoutPatch.indexOfLibraryButton(newList);
        if (SHOW_WATCH_LATER_BUTTON && pivotBarWatchLaterRenderer != null) {
            newList.add(index++, pivotBarWatchLaterRenderer);
        }
        if (SHOW_SEARCH_BUTTON && pivotBarRenderer != null) {
            newList.add(index++, pivotBarRenderer);
        }
        if (SHOW_SETTINGS_BUTTON && pivotBarSettingsRenderer != null) {
            newList.add(index, pivotBarSettingsRenderer);
        }

        String[] ids = new String[newList.size()];
        for (int i = 0; i < ids.length; i++) {
            var info = ClassicSubscriptionsLayoutPatch.getPivotBarItemInfo(newList.get(i));
            if (info == null || info.id().isEmpty()) continue;

            ids[i] = info.id();
            synchronized (discoveredNavigationButtons) {
                discoverButton(Settings.NAVIGATION_BUTTONS_DISCOVERED, discoveredNavigationButtons, info.id(), info.label());
            }
        }

        // The buttons in the order setting are sorted in the positions they take in the list.
        // Other buttons, such as the buttons of other patches, stay in their position.
        List<Integer> positions = new ArrayList<>(ids.length);
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] != null && NAVIGATION_BUTTONS_ORDER.contains(ids[i])) {
                positions.add(i);
            }
        }
        if (!positions.isEmpty()) {
            List<Integer> sortedPositions = new ArrayList<>(positions);
            sortedPositions.sort(Comparator.comparingInt(i -> NAVIGATION_BUTTONS_ORDER.indexOf(ids[i])));

            List<Object> items = new ArrayList<>(newList);
            String[] originalIds = ids.clone();
            for (int i = 0, count = positions.size(); i < count; i++) {
                newList.set(positions.get(i), items.get(sortedPositions.get(i)));
                ids[positions.get(i)] = originalIds[sortedPositions.get(i)];
            }
        }

        List<String> buttons = new ArrayList<>(ids.length);
        for (String id : ids) {
            if (id != null) buttons.add(id);
        }
        navigationButtons = buttons;

        return newList;
    }

    /**
     * Injection point.
     * Creates the Search, Settings and Watch later buttons from the home button.
     * The buttons are created with the factory of the app, so the app reads their own pivot identifier.
     *
     * @param messageLite MessageLite class of PivotBarItemRenderer.
     */
    public static void createPivotBarItems(MessageLite messageLite) {
        if (!SHOW_SEARCH_BUTTON && !SHOW_SETTINGS_BUTTON && !SHOW_WATCH_LATER_BUTTON) return;

        try {
            var renderer = PivotBarItemRenderer.parseFrom(messageLite.toByteArray());
            var iconName = renderer.getIcon().getYtIconType().name();
            if (!NavigationBar.NavigationButton.HOME.ytEnumNames.contains(iconName)) return;

            if (SHOW_SEARCH_BUTTON) {
                var searchRenderer = renderer.toBuilder()
                        .setPivotIdentifier(SEARCH_PIVOT_IDENTIFIER)
                        .setAccessibility(Accessibility.newBuilder()
                                .setAccessibilityData(AccessibilityData.newBuilder().setLabel(str("menu_search"))))
                        .setIcon(Icon.newBuilder().setYtIconType(Utils.appIsUsingBoldIcons()
                                ? YTIconType.SEARCH_BOLD
                                : YTIconType.SEARCH_CAIRO))
                        .build().toByteString();
                pivotBarRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarItemRenderer(searchRenderer)
                        .build().toByteArray());
            }

            if (SHOW_SETTINGS_BUTTON) {
                var settingsRenderer = renderer.toBuilder()
                        .setPivotIdentifier(SETTINGS_PIVOT_IDENTIFIER)
                        .setAccessibility(Accessibility.newBuilder()
                                .setAccessibilityData(AccessibilityData.newBuilder().setLabel(str("menu_settings"))))
                        .setIcon(Icon.newBuilder().setYtIconType(YTIconType.SETTINGS_CAIRO))
                        .build().toByteString();
                pivotBarSettingsRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarItemRenderer(settingsRenderer)
                        .build().toByteArray());
            }

            if (SHOW_WATCH_LATER_BUTTON) {
                String label = str("morphe_watch_later_navigation_label");
                byte[] watchLaterRenderer = renderer.toBuilder()
                        .setPivotIdentifier(WATCH_LATER_PIVOT_IDENTIFIER)
                        .setNavigationEndpoint(NavigationEndpoint.newBuilder()
                                .setBrowseEndpoint(BrowseEndpoint.newBuilder().setBrowseId(WATCH_LATER_BROWSE_ID)))
                        .setAccessibility(Accessibility.newBuilder()
                                .setAccessibilityData(AccessibilityData.newBuilder().setLabel(label)))
                        .setTitle(Title.newBuilder().setRuns(Runs.newBuilder().setText(label)))
                        // The Cairo icon has no drawable in some app versions.
                        .setIcon(Icon.newBuilder().setYtIconType(YTIconType.WATCH_LATER))
                        .clearTargetId()
                        .build().toByteArray();

                // The tracking params and thumbnail belong to the home button.
                var watchLaterRendererBytes = PivotBarItemRendererBytes.parseFrom(watchLaterRenderer).toBuilder()
                        .clearTrackingParams()
                        .clearThumbnail()
                        .setNavigationType(NavigationType.PIVOT_BAR_NAVIGATION_TYPE_SELECT_TAB_VALUE)
                        .build().toByteString();

                pivotBarWatchLaterRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarItemRenderer(watchLaterRendererBytes)
                        .build().toByteArray());
            }
        } catch (Exception ex) {
            Logger.printException(() -> "createPivotBarItems failure", ex);
        }
    }

    /**
     * Injection point.
     * Creates the Search, Settings and Watch later buttons from the home button of the A/B layout without labels,
     * if its buttons are not converted to buttons with labels, so the buttons have no label either.
     *
     * @param messageLite MessageLite class of PivotBarIconOnlyItemRenderer.
     */
    public static void createIconOnlyPivotBarItems(MessageLite messageLite) {
        if (!SHOW_SEARCH_BUTTON && !SHOW_SETTINGS_BUTTON && !SHOW_WATCH_LATER_BUTTON) return;

        try {
            var renderer = PivotBarIconOnlyItemRendererBytes.parseFrom(messageLite.toByteArray());
            var iconName = Icon.parseFrom(renderer.getIcon()).getYtIconType().name();
            if (!NavigationBar.NavigationButton.HOME.ytEnumNames.contains(iconName)) return;

            if (SHOW_SEARCH_BUTTON) {
                pivotBarRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarIconOnlyItemRenderer(renderer.toBuilder()
                                .setPivotIdentifier(SEARCH_PIVOT_IDENTIFIER)
                                .setAccessibility(Title.newBuilder()
                                        .setRuns(Runs.newBuilder().setText(str("menu_search"))))
                                .setIcon(Icon.newBuilder().setYtIconType(Utils.appIsUsingBoldIcons()
                                        ? YTIconType.SEARCH_BOLD
                                        : YTIconType.SEARCH_CAIRO).build().toByteString())
                                .build().toByteString())
                        .build().toByteArray());
            }

            if (SHOW_SETTINGS_BUTTON) {
                pivotBarSettingsRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarIconOnlyItemRenderer(renderer.toBuilder()
                                .setPivotIdentifier(SETTINGS_PIVOT_IDENTIFIER)
                                .setAccessibility(Title.newBuilder()
                                        .setRuns(Runs.newBuilder().setText(str("menu_settings"))))
                                .setIcon(Icon.newBuilder().setYtIconType(YTIconType.SETTINGS_CAIRO)
                                        .build().toByteString())
                                .build().toByteString())
                        .build().toByteArray());
            }

            if (SHOW_WATCH_LATER_BUTTON) {
                // The tracking params and thumbnail belong to the home button.
                pivotBarWatchLaterRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarIconOnlyItemRenderer(renderer.toBuilder()
                                .setPivotIdentifier(WATCH_LATER_PIVOT_IDENTIFIER)
                                .setNavigationEndpoint(NavigationEndpoint.newBuilder()
                                        .setBrowseEndpoint(BrowseEndpoint.newBuilder().setBrowseId(WATCH_LATER_BROWSE_ID))
                                        .build().toByteString())
                                .setAccessibility(Title.newBuilder()
                                        .setRuns(Runs.newBuilder().setText(str("morphe_watch_later_navigation_label"))))
                                // The Cairo icon has no drawable in some app versions.
                                .setIcon(Icon.newBuilder().setYtIconType(YTIconType.WATCH_LATER)
                                        .build().toByteString())
                                .clearTargetId()
                                .clearTrackingParams()
                                .clearThumbnail()
                                .setNavigationType(NavigationType.PIVOT_BAR_NAVIGATION_TYPE_SELECT_TAB_VALUE)
                                .build().toByteString())
                        .build().toByteArray());
            }
        } catch (Exception ex) {
            Logger.printException(() -> "createIconOnlyPivotBarItems failure", ex);
        }
    }

    /**
     * Method is modified during patching to create the navigation bar item with the factory of the app.
     *
     * @param pivotBarItem Navigation bar item proto.
     */
    @Nullable
    @SuppressWarnings("SameReturnValue")
    private static Object buildPivotBarItem(byte[] pivotBarItem) {
        return null;
    }

    /**
     * Injection point.
     * The app has no selected icon for the Watch later icon, so the outline icon is shown
     * when the Watch later button is selected.
     */
    public static <E extends Enum<E>> void setWatchLaterSelectedIcon(EnumMap<E, Integer> icons, E watchLaterIcon) {
        if (SHOW_WATCH_LATER_BUTTON) {
            icons.put(watchLaterIcon, ResourceUtils.getIdentifier(
                    ResourceType.DRAWABLE, "morphe_watch_later_selected"));
        }
    }

    // Toolbar
    private static final String CHAT_BUTTON_ENUMS = "MESSAGE_BUBBLE_OVERLAP";

    private static final String[] CREATE_BUTTON_ENUMS = {
            "CREATION_ENTRY", // Phone layout.
            "FAB_CAMERA" // Tablet layout.
    };

    private static final String[] NOTIFICATION_BUTTON_ENUMS = {
            "TAB_ACTIVITY_CAIRO", // New layout.
            "TAB_ACTIVITY" // Old layout.
    };

    /**
     * Icon of the Settings button of Morphe, which is also its id in the toolbar buttons order.
     */
    public static final String SETTING_BUTTON_ENUM_NAME = "SETTINGS_CAIRO";

    /**
     * The toolbar of some pages, such as the 'You' tab, comes from their own response, which still has
     * the notifications button, so it is replaced with the create button of the toolbar of another page.
     */
    @Nullable
    private static volatile MessageLite toolbarCreateButton;

    /**
     * The swap has effect only if the server added the notifications tab to the navigation bar.
     * Otherwise, the toolbar button is the only way to open the notifications.
     */
    private static volatile boolean notificationsTabCreated;

    private static final boolean HIDE_TOOLBAR_CAST_BUTTON = Settings.HIDE_TOOLBAR_CAST_BUTTON.get();

    private static final boolean HIDE_TOOLBAR_CHAT_BUTTON = Settings.HIDE_TOOLBAR_CHAT_BUTTON.get();

    private static final boolean HIDE_TOOLBAR_COMPANION_BUTTON = Settings.HIDE_TOOLBAR_COMPANION_BUTTON.get();

    private static final boolean HIDE_TOOLBAR_CREATE_BUTTON = Settings.HIDE_TOOLBAR_CREATE_BUTTON.get();

    private static final boolean HIDE_TOOLBAR_NOTIFICATION_BUTTON = Settings.HIDE_TOOLBAR_NOTIFICATION_BUTTON.get();

    private static final boolean HIDE_TOOLBAR_SEARCH_BUTTON = Settings.HIDE_TOOLBAR_SEARCH_BUTTON.get();

    private static final boolean HIDE_TOOLBAR_MICROPHONE_BUTTON = Settings.HIDE_TOOLBAR_MICROPHONE_BUTTON.get();

    private static final boolean SHOW_TOOLBAR_SETTINGS_BUTTON = Settings.SHOW_TOOLBAR_SETTINGS_BUTTON.get();

    /**
     * Order of the toolbar buttons, as their ids. Empty to keep the order of the server.
     */
    private static final List<String> TOOLBAR_BUTTONS_ORDER = Settings.TOOLBAR_BUTTONS_ORDER.get().isEmpty()
            ? Collections.emptyList()
            : Arrays.asList(Settings.TOOLBAR_BUTTONS_ORDER.get().split(","));

    /**
     * Toolbar buttons seen in the toolbars, as id and label, in the order they were seen.
     * Synchronized on itself.
     */
    public static final Map<String, String> discoveredToolbarButtons =
            loadDiscoveredButtons(Settings.TOOLBAR_BUTTONS_DISCOVERED);

    /**
     * Ids of the buttons of the last toolbar, in their order.
     */
    public static volatile List<String> toolbarButtons = Collections.emptyList();
    private static final boolean SHOW_TOOLBAR_SETTINGS_BUTTON_TYPE = Settings.SHOW_TOOLBAR_SETTINGS_BUTTON_TYPE.get();

    /**
     * Interface to use obfuscated methods.
     */
    public interface SettingsController {
        // Methods are added during patching.
        void patch_openYouTubeSettings();
    }

    private static WeakReference<SettingsController> settingsControllerRef = new WeakReference<>(null);

    /**
     * Injection point.
     * <p>
     * The cast companion features hide the toolbar Cast button unless the cast icon awareness allows it,
     * such as with a cast device nearby, or replace it with a button that opens the companion of the watch page.
     * The Cast button is shown again, and opens the cast devices, if it is not hidden with the setting.
     */
    public static boolean useCastCompanion(boolean original) {
        return HIDE_TOOLBAR_CAST_BUTTON && original;
    }

    private static final int TOOLBAR_CAST_BUTTON_ID = ResourceUtils.getIdentifier(ResourceType.ID, "menu_cast");

    /**
     * The Companion button has the id of the Cast button, and the toolbar keeps its buttons by their id,
     * so the Companion button is given its own id.
     */
    private static final int TOOLBAR_COMPANION_BUTTON_ID = View.generateViewId();

    /**
     * The Companion button of each Cast button, as every activity has its own buttons.
     * The Companion button is kept weakly too, as it holds the activity that holds the Cast button.
     * Synchronized on itself.
     */
    private static final Map<Object, WeakReference<Object>> toolbarCompanionButtons = new WeakHashMap<>();

    /**
     * The provider of a toolbar button, with a method added during patching.
     */
    public interface ToolbarButtonProvider {
        /**
         * @return The button, which the provider creates the first time.
         */
        Object patch_getButton();
    }

    /**
     * Injection point.
     * <p>
     * The app adds either the Cast button or the Companion button, which uses the phone as a companion to the
     * video playing on a TV, to the toolbar. The Cast button is always added, and this is called if the app
     * chose the Companion button, which is then added next to it, see {@link #addToolbarCompanionButton(SparseArray)}.
     *
     * @param castButtonProvider The provider of the Cast button.
     * @param companionButton    The Companion button the app chose.
     * @return The Cast button, which the app adds to the toolbar instead.
     */
    public static Object getToolbarCastButton(ToolbarButtonProvider castButtonProvider, Object companionButton) {
        try {
            Object castButton = castButtonProvider.patch_getButton();
            Logger.printDebug(() -> "Toolbar Cast button used instead of the Companion button");

            if (!HIDE_TOOLBAR_COMPANION_BUTTON) {
                synchronized (toolbarCompanionButtons) {
                    toolbarCompanionButtons.put(castButton, new WeakReference<>(companionButton));
                }
            }
            return castButton;
        } catch (Exception ex) {
            Logger.printException(() -> "getToolbarCastButton failure", ex);
            // The button the app chose.
            return companionButton;
        }
    }

    /**
     * Injection point.
     */
    public static int getToolbarCompanionButtonId() {
        return TOOLBAR_COMPANION_BUTTON_ID;
    }

    /**
     * Injection point.
     * Called when the menu of a toolbar is created.
     *
     * @param buttons The buttons of the toolbar, by their id.
     */
    public static void addToolbarCompanionButton(SparseArray<Object> buttons) {
        if (HIDE_TOOLBAR_COMPANION_BUTTON || buttons == null || TOOLBAR_CAST_BUTTON_ID == 0) return;

        try {
            Object castButton = buttons.get(TOOLBAR_CAST_BUTTON_ID);
            if (castButton == null) return;

            final WeakReference<Object> companionButtonRef;
            synchronized (toolbarCompanionButtons) {
                companionButtonRef = toolbarCompanionButtons.get(castButton);
            }
            // Only if the app chose the Companion button for this Cast button.
            Object companionButton = companionButtonRef == null ? null : companionButtonRef.get();
            if (companionButton != null) {
                buttons.put(TOOLBAR_COMPANION_BUTTON_ID, companionButton);
                Logger.printDebug(() -> "Toolbar Companion button added");
            }
        } catch (Exception ex) {
            Logger.printException(() -> "addToolbarCompanionButton failure", ex);
        }
    }

    /**
     * The views of the toolbar Cast buttons. The media route button is also used by the player,
     * whose Cast button is left as it is. Only accessed from the main thread.
     */
    private static final Set<View> toolbarCastButtonViews = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * Injection point.
     * Called whenever the app shows or hides the toolbar Cast button, which it shows if casting is available.
     * <p>
     * After a cold start, the app can find casting not available until it is opened again, such as by going
     * to the settings and back, and then keeps the button shown. The button is always shown instead.
     *
     * @param visible If the app shows the button.
     */
    public static boolean hideToolbarCastButton(MenuItem menuItem, boolean visible) {
        if (HIDE_TOOLBAR_CAST_BUTTON) return false;

        if (!visible) {
            Logger.printDebug(() -> "Toolbar Cast button shown, the app hides it as casting is not available");
        }
        return true;
    }

    /**
     * Injection point.
     * Called when the app creates the toolbar Cast button, for every toolbar menu.
     */
    public static void hideToolbarCastButton(MenuItem menuItem) {
        if (HIDE_TOOLBAR_CAST_BUTTON) {
            menuItem.setVisible(false);
            menuItem.setEnabled(false);
            return;
        }

        try {
            // The view of the button is shown and hidden separately, by the controller of the cast devices.
            View view = menuItem.getActionView();
            if (view != null) {
                toolbarCastButtonViews.add(view);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "hideToolbarCastButton failure", ex);
        }
    }

    /**
     * Injection point.
     * Called whenever the visibility of a media route button is set.
     */
    public static int getToolbarCastButtonVisibility(View view, int visibility) {
        try {
            return visibility != View.VISIBLE && toolbarCastButtonViews.contains(view)
                    ? View.VISIBLE
                    : visibility;
        } catch (Exception ex) {
            Logger.printException(() -> "getToolbarCastButtonVisibility failure", ex);
            return visibility;
        }
    }

    /**
     * Injection point.
     * Called whenever a media route button is enabled or disabled.
     */
    public static boolean getToolbarCastButtonEnabled(View view, boolean enabled) {
        return enabled || toolbarCastButtonViews.contains(view);
    }

    /**
     * Injection point.
     */
    public static void hideChatButton(String enumName, View parentView, ImageView imageView) {
        final boolean shouldHide = HIDE_TOOLBAR_CHAT_BUTTON && Utils.equalsAny(enumName, CHAT_BUTTON_ENUMS);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    /**
     * Injection point.
     */
    public static void hideCreateButton(String enumName, View parentView, ImageView imageView) {
        final boolean shouldHide = HIDE_TOOLBAR_CREATE_BUTTON && Utils.equalsAny(enumName, CREATE_BUTTON_ENUMS);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    /**
     * Injection point.
     */
    public static void hideNotificationButton(String enumName, View parentView, ImageView imageView) {
        boolean shouldHide = HIDE_TOOLBAR_NOTIFICATION_BUTTON && Utils.equalsAny(enumName, NOTIFICATION_BUTTON_ENUMS);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    /**
     * Injection point.
     */
    public static void hideSearchButton(String enumName, View parentView, ImageView imageView) {
        boolean shouldHide = HIDE_TOOLBAR_SEARCH_BUTTON && NavigationBar.NavigationButton.SEARCH.ytEnumNames.contains(enumName);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    /**
     * Injection point.
     */
    public static void hideOldSearchButton(MenuItem menuItem, int original) {
        int actionEnum = HIDE_TOOLBAR_SEARCH_BUTTON ? MenuItem.SHOW_AS_ACTION_NEVER : original;
        menuItem.setShowAsAction(actionEnum);
    }

    /**
     * Injection point.
     */
    public static void hideMicrophoneButton(View view) {
        Utils.hideViewUnderCondition(HIDE_TOOLBAR_MICROPHONE_BUTTON, view);
    }

    /**
     * Injection point.
     */
    public static void hideMicrophoneButton(View view, int visibility) {
        view.setVisibility(HIDE_TOOLBAR_MICROPHONE_BUTTON ? View.GONE : visibility);
    }

    /**
     * Injection point.
     */
    public static void setSettingsController(@NonNull SettingsController settingsController) {
        if (SHOW_TOOLBAR_SETTINGS_BUTTON || SHOW_SETTINGS_BUTTON) {
            settingsControllerRef = new WeakReference<>(settingsController);
        }
    }

    /**
     * Parses a message with the extension registry. The commands of the buttons are extensions,
     * which are lost if the message is parsed without the registry.
     *
     * @param message Message of the class to parse.
     */
    @SuppressWarnings("SameReturnValue")
    private static MessageLite parseWithRegistry(MessageLite message, byte[] bytes, ExtensionRegistryLite registry) {
        return null; // Modified during patching.
    }

    /**
     * @return The extension registry of the app.
     */
    @SuppressWarnings("SameReturnValue")
    private static ExtensionRegistryLite getGeneratedRegistry() {
        return null; // Modified during patching.
    }

    /**
     * Injection point.
     * Called when a toolbar button is created, on any page, also on the pages whose toolbar comes
     * from their own response, such as the channel pages and the 'You' tab.
     * <p>
     * The toolbar create button of the Android Automotive layout, which swaps the create button with the
     * notifications button, opens a bottom sheet whose video button uses the upload endpoint, which the app
     * handles only in the creation modes. The upload endpoint is opened in the creation modes instead,
     * as the create button of the phone layout does.
     *
     * @param buttonRenderer The renderer of the button.
     * @return The renderer the button is created with.
     */
    public static MessageLite getToolbarButtonRenderer(MessageLite buttonRenderer) {
        if (buttonRenderer == null || (HIDE_TOOLBAR_CREATE_BUTTON && !SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON)) {
            return buttonRenderer;
        }

        try {
            ButtonRenderer renderer = ButtonRenderer.parseFrom(buttonRenderer.toByteArray());
            String iconName = renderer.getIcon().getYtIconType().name();

            if (Utils.equalsAny(iconName, CREATE_BUTTON_ENUMS)) {
                NavigationEndpoint endpoint = renderer.getNavigationEndpoint();
                if (!HIDE_TOOLBAR_CREATE_BUTTON && endpoint.hasCreationEntrySheetEndpoint()) {
                    CreationEntrySheetEndpoint sheetEndpoint = endpoint.getCreationEntrySheetEndpoint();
                    ButtonSheetRenderer sheet = sheetEndpoint.getButtonSheetSupportedRenderers().getButtonSheetRenderer();
                    ButtonSheetRenderer.Builder sheetBuilder = sheet.toBuilder();
                    boolean replaced = false;

                    for (int i = 0, count = sheet.getButtonsCount(); i < count; i++) {
                        Buttons button = sheet.getButtons(i);
                        ButtonRenderer buttonRendererOfSheet = button.getButtonRenderer();
                        NavigationEndpoint uploadEndpoint = buttonRendererOfSheet.getNavigationEndpoint();
                        if (!button.hasButtonRenderer() || !uploadEndpoint.hasShortsCreationEndpoint()) {
                            continue;
                        }

                        // The only mode button of the creation modes opens the upload endpoint.
                        ButtonRenderer modeButton = buttonRendererOfSheet.toBuilder()
                                .clearNavigationEndpoint()
                                .setCommand(uploadEndpoint)
                                .build();
                        CreationModesSwitcherRenderer switcher = CreationModesSwitcherRenderer.newBuilder()
                                .addModeButtons(Buttons.newBuilder().setButtonRenderer(modeButton))
                                .addModes(CreationMode.CREATION_MODE_UPLOADS)
                                .setDefaultMode(CreationMode.CREATION_MODE_UPLOADS)
                                .build();
                        CreationModesCommand creationModesCommand = CreationModesCommand.newBuilder()
                                .setCreationModesControlsRenderer(CreationModesControlsRendererHolder.newBuilder()
                                        .setCreationModesControlsRenderer(CreationModesControlsRenderer.newBuilder()
                                                .setCreationModesSwitcherRenderer(CreationModesSwitcherRendererHolder.newBuilder()
                                                        .setCreationModesSwitcherRenderer(switcher))))
                                .build();

                        NavigationEndpoint creationModesEndpoint = uploadEndpoint.toBuilder()
                                .clearShortsCreationEndpoint()
                                .setCreationModesCommand(creationModesCommand)
                                .build();
                        sheetBuilder.setButtons(i, button.toBuilder().setButtonRenderer(
                                buttonRendererOfSheet.toBuilder().setNavigationEndpoint(creationModesEndpoint)));
                        replaced = true;
                    }

                    // Nothing is changed if the create button has no upload button.
                    if (replaced) {
                        CreationEntrySheetEndpoint creationModesSheetEndpoint = sheetEndpoint.toBuilder()
                                .setButtonSheetSupportedRenderers(sheetEndpoint.getButtonSheetSupportedRenderers().toBuilder()
                                        .setButtonSheetRenderer(sheetBuilder))
                                .build();
                        buttonRenderer = parseWithRegistry(buttonRenderer, renderer.toBuilder()
                                        .setNavigationEndpoint(endpoint.toBuilder().setCreationEntrySheetEndpoint(creationModesSheetEndpoint))
                                        .build().toByteArray(),
                                getGeneratedRegistry());
                        Logger.printDebug(() -> "Toolbar create button opens the upload in the creation modes");
                    }
                }

                if (SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON) {
                    toolbarCreateButton = buttonRenderer;
                }
            } else if (SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON && Utils.equalsAny(iconName, NOTIFICATION_BUTTON_ENUMS)
                    && notificationsTabCreated && !HIDE_NAVIGATION_BAR && !Settings.HIDE_NOTIFICATIONS_BUTTON.get()) {
                MessageLite createButton = toolbarCreateButton;
                if (createButton != null) {
                    return createButton;
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "getToolbarButtonRenderer failure", ex);
        }
        return buttonRenderer;
    }

    /**
     * Injection point.
     * The create button does not show the new content count of the notifications button it replaced.
     *
     * @param countIds The ids of the pages whose new content count the button shows.
     */
    public static List<String> getToolbarButtonCountIds(MessageLite buttonRenderer, List<String> countIds) {
        return buttonRenderer == toolbarCreateButton ? new ArrayList<>() : countIds;
    }

    /**
     * Injection point.
     */
    public static void modifyToolbarButtons(List<MessageLite> rawButtonList) {
        if (rawButtonList == null || rawButtonList.isEmpty()) return;

        try {
            for (int i = rawButtonList.size() - 1; i >= 0; i--) {
                MessageLite msg = rawButtonList.get(i);
                Buttons buttons = Buttons.parseFrom(msg.toByteArray());

                if (buttons.hasButtonRenderer() && buttons.getButtonRenderer().hasIcon()) {
                    String iconName = buttons.getButtonRenderer().getIcon().getYtIconType().name();

                    boolean isCreate = Utils.equalsAny(iconName, CREATE_BUTTON_ENUMS);
                    boolean isNotification = Utils.equalsAny(iconName, NOTIFICATION_BUTTON_ENUMS);
                    boolean isSearch = NavigationBar.NavigationButton.SEARCH.ytEnumNames.contains(iconName);

                    if ((HIDE_TOOLBAR_CREATE_BUTTON && isCreate) ||
                            (HIDE_TOOLBAR_NOTIFICATION_BUTTON && isNotification) ||
                            (HIDE_TOOLBAR_SEARCH_BUTTON && isSearch)) {
                        rawButtonList.remove(i);
                    }
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "Failed to modify toolbar buttons", ex);
        }
    }

    /**
     * Injection point.
     */
    @Nullable
    public static byte[] createToolbarSettingsButton(List<MessageLite> rawButtonList) {
        if (!SHOW_TOOLBAR_SETTINGS_BUTTON || rawButtonList == null || rawButtonList.isEmpty()) return null;
        try {
            for (MessageLite msg : rawButtonList) {
                try {
                    Buttons originalButtons = Buttons.parseFrom(msg.toByteArray());

                    if (originalButtons.hasButtonRenderer() && originalButtons.getButtonRenderer().hasIcon()) {
                        ButtonRenderer.Builder renderer = originalButtons.getButtonRenderer().toBuilder();

                        // Replace the accessibility label of the copied button.
                        ButtonRendererAccessibilityData accessibilityData = ButtonRendererAccessibilityData
                                .newBuilder().setLabel(str("settings")).build();
                        renderer.setButtonRendererAccessibilityData(accessibilityData);
                        renderer.setRendererAccessibilityData(RendererAccessibilityData.newBuilder()
                                .setButtonRendererAccessibilityData(accessibilityData).build());

                        renderer.clearIcon();
                        renderer.setIcon(Icon.newBuilder().setYtIconType(YTIconType.SETTINGS_CAIRO).build());

                        return originalButtons.toBuilder().setButtonRenderer(renderer.build()).build().toByteArray();
                    }
                } catch (Exception ex) {
                    // Another button of the list can still be copied.
                    Logger.printDebug(() -> "Could not copy a toolbar button for the settings button", ex);
                }
            }
        } catch (Exception e) {
            Logger.printException(() -> "Failed to create toolbar settings button", e);
        }
        return null;
    }

    /**
     * @return ID of the toolbar button: the page it opens, or its icon.
     */
    private static String getToolbarButtonId(ButtonRenderer buttonRenderer) {
        String iconName = buttonRenderer.getIcon().getYtIconType().name();
        // The Settings button of Morphe is a copy of another button, with its navigation endpoint.
        if (SETTING_BUTTON_ENUM_NAME.equals(iconName)) return iconName;

        String browseId = buttonRenderer.getNavigationEndpoint().getBrowseEndpoint().getBrowseId();
        return browseId.isEmpty() ? iconName : browseId;
    }

    /**
     * Injection point.
     * Called after the hidden buttons are removed and the Settings button is added.
     */
    public static void applyToolbarButtonsOrder(List<MessageLite> rawButtonList) {
        if (rawButtonList == null || rawButtonList.isEmpty()) return;

        try {
            List<String> ids = new ArrayList<>(rawButtonList.size());
            for (MessageLite rawButton : rawButtonList) {
                Buttons buttons = Buttons.parseFrom(rawButton.toByteArray());
                // The chat and notifications buttons can be top bar buttons, which contain their button.
                if (buttons.hasTopbarButtonRenderer()) {
                    buttons = buttons.getTopbarButtonRenderer().getButtons();
                }
                ids.add(buttons.hasButtonRenderer() ? getToolbarButtonId(buttons.getButtonRenderer()) : null);
            }

            // Without an order, the Settings button is the third button, as it was before the order setting.
            // With an order, the toolbar buttons are sorted by getToolbarButtonOrder().
            final int settingsIndex = ids.indexOf(SETTING_BUTTON_ENUM_NAME);
            if (TOOLBAR_BUTTONS_ORDER.isEmpty() && settingsIndex >= 0) {
                final int targetIndex = Math.min(2, ids.size() - 1);
                rawButtonList.add(targetIndex, rawButtonList.remove(settingsIndex));
                ids.add(targetIndex, ids.remove(settingsIndex));
            }

            ids.removeIf(Objects::isNull);
            toolbarButtons = ids;
        } catch (Exception ex) {
            Logger.printException(() -> "applyToolbarButtonsOrder failure", ex);
        }
    }

    /**
     * Injection point.
     * The order of the menu items sets the order of the buttons of every toolbar,
     * including the toolbars that are not created from the toolbar of the guide, such as of the 'You' tab.
     *
     * @param original       Order of the button, from the order the buttons were created in.
     * @param buttonRenderer ButtonRenderer of the toolbar button.
     */
    public static int getToolbarButtonOrder(int original, MessageLite buttonRenderer) {
        try {
            ButtonRenderer renderer = ButtonRenderer.parseFrom(buttonRenderer.toByteArray());
            String id = getToolbarButtonId(renderer);
            synchronized (discoveredToolbarButtons) {
                discoverButton(Settings.TOOLBAR_BUTTONS_DISCOVERED, discoveredToolbarButtons,
                        id, renderer.getButtonRendererAccessibilityData().getLabel());
            }

            final int rank = TOOLBAR_BUTTONS_ORDER.indexOf(id);
            if (rank >= 0) {
                // The original order is at least 1000, so the buttons in the order setting
                // are before the other buttons.
                return 1000 - TOOLBAR_BUTTONS_ORDER.size() + rank;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "getToolbarButtonOrder failure", ex);
        }
        return original;
    }

    /**
     * Injection point.
     */
    public static void setToolbarSettingsOnClickListener(String enumName, View parentView, ImageView imageView) {
        if (SHOW_TOOLBAR_SETTINGS_BUTTON && SETTING_BUTTON_ENUM_NAME.equals(enumName)) {
            Utils.runOnMainThreadDelayed(() -> {
                if (imageView != null) {
                    imageView.setClickable(true);

                    if (SHOW_TOOLBAR_SETTINGS_BUTTON_TYPE) {
                        imageView.setOnClickListener(NavigationBarPatch::openMorpheSettings);
                        imageView.setOnLongClickListener(button -> {
                            openYouTubeSettings(button);
                            return true;
                        });
                    } else {
                        imageView.setOnClickListener(NavigationBarPatch::openYouTubeSettings);
                        imageView.setOnLongClickListener(button -> {
                            openMorpheSettings(button);
                            return true;
                        });
                    }
                }
            }, 100);
        }
    }

    private static void openYouTubeSettings(View view) {
        SettingsController settingsController = settingsControllerRef.get();
        if (settingsController != null) {
            settingsController.patch_openYouTubeSettings();
            return;
        }

        Activity activity = Utils.getActivity();
        Context context = activity != null ? activity : view.getContext();

        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.setPackage(context.getPackageName());
            intent.setClass(context, Shell_SettingsActivity.class);

            if (activity == null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }

            context.startActivity(intent);
        } catch (Exception e) {
            Logger.printException(() -> "Failed to open YouTube settings", e);
        }
    }

    private static void openMorpheSettings(View view) {
        YouTubeActivityHook.openSettings(view.getContext(), null);
    }
}
```

---
