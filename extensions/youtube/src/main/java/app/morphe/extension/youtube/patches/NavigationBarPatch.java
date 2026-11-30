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
        DEFAULT,
        TRANSLUCENT,
        TRANSPARENT,
        OPAQUE
    }

    private static final NavigationBarStyle NAVIGATION_BAR_STYLE = !isPatchIncluded()
            ? NavigationBarStyle.DEFAULT
            : Settings.NAVIGATION_BAR_STYLE.get() == NavigationBarStyle.DEFAULT
                    && Settings.NAVIGATION_BAR_GLASS.get() && !Settings.HIDE_NAVIGATION_BAR.get()
                    ? NavigationBarStyle.TRANSLUCENT
                    : Settings.NAVIGATION_BAR_STYLE.get();

    private static final boolean PAGES_BEHIND_GLASS_NAVIGATION_BAR = isPatchIncluded()
            && Settings.NAVIGATION_BAR_GLASS.get() && !Settings.HIDE_NAVIGATION_BAR.get()
            && NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE;

    private static final boolean NARROW_NAVIGATION_BUTTONS = Settings.NARROW_NAVIGATION_BUTTONS.get();

    private static final boolean DISABLE_AUTO_HIDE_NAVIGATION_BAR = Settings.DISABLE_AUTO_HIDE_NAVIGATION_BAR.get();

    private static final boolean HIDE_NAVIGATION_BAR = Settings.HIDE_NAVIGATION_BAR.get();

    private static final boolean HIDE_SHORTS_NAVIGATION_BAR = Settings.HIDE_SHORTS_NAVIGATION_BAR.get();

    private static final int shortsPlayerContainerId = HIDE_SHORTS_NAVIGATION_BAR
            ? ResourceUtils.getIdentifier(ResourceType.ID, "fragment_container_view")
            : 0;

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

    public static String swapCreateWithNotificationButton(String osName) {
        return SpoofOSNamePatch.getOSName(SWAP_CREATE_WITH_NOTIFICATIONS_BUTTON);
    }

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
            Utils.runOnMainThread(() -> setTabLongPressAction(tabView, NavigationBarPatch::openAccountSwitcher));
        }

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

    public static void hideNavigationButtonLabels(TextView navigationLabelsView) {
        Utils.hideViewUnderCondition(Settings.HIDE_NAVIGATION_BUTTON_LABELS, navigationLabelsView);
    }

    public static boolean useAnimatedNavigationButtons(boolean original) {
        return Settings.NAVIGATION_BAR_ANIMATIONS.get();
    }

    public static boolean enableNarrowNavigationButton(boolean original) {
        return (NARROW_NAVIGATION_BUTTONS && !YouTubeGlassNavigationBar.isEnabled()) || original;
    }

    public static boolean disableAutoHidingNavigationBar() {
        return DISABLE_AUTO_HIDE_NAVIGATION_BAR;
    }

    private static final int FEED_SCROLL_KEEPS_NAVIGATION_BAR = 1;

    @SuppressWarnings("SameReturnValue")
    public static int getFeedScrollNavigationBarBehavior() {
        return FEED_SCROLL_KEEPS_NAVIGATION_BAR;
    }

    private static final boolean HIDE_NAVIGATION_BAR_ON_SCROLL = !DISABLE_AUTO_HIDE_NAVIGATION_BAR && !HIDE_NAVIGATION_BAR;

    private static final long NAVIGATION_BAR_SCROLL_ANIMATION_MILLISECONDS = 250;

    private static WeakReference<View> bottomBarContainerRef = new WeakReference<>(null);

    private static int listScrollDistance;

    private static int listScrollTouchSlop = -1;

    private static boolean navigationBarHiddenOnScroll;

    @Nullable
    private static ObjectAnimator navigationBarScrollAnimator;

    private static boolean navigationBarScrollObserversAdded;

    private static final int paneFragmentContainerId = HIDE_NAVIGATION_BAR_ON_SCROLL
            ? ResourceUtils.getIdentifier(ResourceType.ID, "pane_fragment_container")
            : 0;

    private static WeakReference<View> pageRoomViewRef = new WeakReference<>(null);
    private static int pageRoomRemoved;
    private static int pageRoomPadding;

    public interface BottomUiHeightsAccess {
        void patch_setBottomUiHeight(Enum<?> view, int height);
    }

    private static final String BOTTOM_UI_NAVIGATION_BAR = "PIVOT_BAR";

    @Nullable
    private static Enum<?> bottomUiNavigationBar;

    private static final Map<BottomUiHeightsAccess, Integer> bottomUiNavigationBarHeights = new WeakHashMap<>();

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

    private static void removePageRoom(View list, View container) {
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

    private static void restorePageRoom() {
        View view = pageRoomViewRef.get();
        pageRoomViewRef = new WeakReference<>(null);
        if (view != null && view.getPaddingBottom() == pageRoomPadding) {
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(),
                    pageRoomPadding + pageRoomRemoved);
        }
    }

    @SuppressWarnings("SameReturnValue")
    public static boolean useAutoHideNavigationBarFlag(boolean original) {
        return false;
    }

    public static void hideNavigationBar(View view) {
        if (bottomBarContainerRef.get() != view) {
            showNavigationBarHiddenOnScroll();
        }
        bottomBarContainerRef = new WeakReference<>(view);
        Utils.hideViewUnderCondition(HIDE_NAVIGATION_BAR, view);
    }
    @Nullable
    private static volatile Boolean accountCoversSystemButtons;

    @Nullable
    private static volatile Boolean accountFeedBehindNavigationBar;

    @Nullable
    private static volatile Boolean accountTranslucentBackground;

    @Nullable
    private static volatile Boolean accountTranslucentStyle;

    private static boolean isNavigationBarBehindSystemButtons(boolean original) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || HideStatusBarPatch.isWindowAboveNavigationBar()) {
                return false;
            }

            final boolean windowBehindSystemButtons;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                windowBehindSystemButtons = true;
            } else {
                Boolean edgeToEdge = HideStatusBarPatch.isEdgeToEdgeTopBar();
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

    private static volatile boolean navigationBarCoversSystemButtons;

    static boolean isNavigationBarCoveringSystemButtons() {
        return navigationBarCoversSystemButtons;
    }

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

    private static boolean canPagesBeBehindDefaultNavigationBar() {
        return NAVIGATION_BAR_STYLE != NavigationBarStyle.DEFAULT
                || accountTranslucentBackground != Boolean.FALSE
                || accountTranslucentStyle != Boolean.FALSE;
    }

    private static volatile boolean translucentNavigationBarForced;

    public static boolean isTranslucentNavigationBarForced() {
        return translucentNavigationBarForced;
    }

    public static boolean useFixedBottomBarRoom(boolean original) {
        if (original && translucentNavigationBarForced) {
            Logger.printVerbose(() -> "useFixedBottomBarRoom turned off");
            return false;
        }
        return original;
    }

    private static final int liveChatScrollButtonContainerId = NAVIGATION_BAR_STYLE != NavigationBarStyle.DEFAULT
            ? ResourceUtils.getIdentifier(ResourceType.ID, "more_comments_icon_container")
            : 0;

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

    public static boolean useTranslucentNavigationBarBackground(boolean original) {
        if (NAVIGATION_BAR_STYLE == NavigationBarStyle.DEFAULT) {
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
            translucent = PAGES_BEHIND_GLASS_NAVIGATION_BAR || isNavigationBarBehindSystemButtons(original);
        }

        translucentNavigationBarBackgroundForced = translucent;
        if (translucent != original) {
            Logger.printVerbose(() -> "useTranslucentNavigationBarBackground: " + translucent + " (app: " + original + ")");
        }
        return translucent;
    }

    public static boolean useTranslucentNavigationBarStyle(boolean original) {
        if (NAVIGATION_BAR_STYLE == NavigationBarStyle.DEFAULT) {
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

    private static volatile boolean translucentNavigationBarBackgroundForced;

    public static boolean isTranslucentNavigationBarBackgroundForced() {
        return translucentNavigationBarBackgroundForced;
    }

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
            YouTubeGlassNavigationBar.setAppRoom(padding);
        } catch (Exception ex) {
            Logger.printException(() -> "getNavigationBarBottomPadding failure", ex);
        }
        return padding;
    }

    static final int SLIM_STATUS_BAR = ResourceUtils.getIdentifier(
            ResourceType.ID, "slim_status_bar");

    static final int PIVOT_BAR = ResourceUtils.getIdentifier(
            ResourceType.ID, "pivot_bar");

    public interface PivotBarAccess {
        void patch_setSystemButtonsRoom(int room);
        int patch_getSystemButtonsRoom();
    }

    private static volatile boolean slimStatusBarShown;

    private static volatile int systemButtonsRoom;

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
            final int bottomPadding = slimStatusBar.getPaddingTop() + (moveRoom ? room : 0);
            if (slimStatusBar.getPaddingBottom() != bottomPadding) {
                slimStatusBar.setPadding(slimStatusBar.getPaddingLeft(), slimStatusBar.getPaddingTop(),
                        slimStatusBar.getPaddingRight(), bottomPadding);
            }
        }
        return moveRoom ? 0 : room;
    }

    public static void watchSlimStatusBar(View bottomBarContainer) {
        if (SLIM_STATUS_BAR == 0 || PIVOT_BAR == 0) return;

        try {
            bottomBarContainer.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                          oldLeft, oldTop, oldRight, oldBottom) -> {
                try {
                    View slimStatusBar = view.findViewById(SLIM_STATUS_BAR);
                    final boolean shown = slimStatusBar != null && slimStatusBar.getVisibility() == View.VISIBLE;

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

    public static int getShortsPlayerBottomRoom(int original) {
        return SETS_SHORTS_PLAYER_BOTTOM_ROOM ? 0 : original;
    }

    public static void setNavigationBarOpaque(View bottomBarContainer) {
        if (NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE) return;

        try {
            OpaqueSystemBars.apply(bottomBarContainer);
        } catch (Exception ex) {
            Logger.printException(() -> "setNavigationBarOpaque failure", ex);
        }
    }

    public static int getNavigationBarHeightMeasureSpec(View navigationBar, int heightMeasureSpec) {
        return YouTubeGlassNavigationBar.getHeightMeasureSpec(navigationBar, heightMeasureSpec);
    }

    public static float getNavigationBarTranslationY(View navigationBar, float translationY) {
        return YouTubeGlassNavigationBar.getTranslationY(navigationBar, translationY);
    }

    public static int getNavigationBarPadding(View navigationBar, int bottom) {
        return YouTubeGlassNavigationBar.getFloatingRoom(navigationBar, bottom);
    }

    public static void setNavigationBarBlurTint(Paint tint) {
        YouTubeGlassNavigationBar.lightenBlurTint(tint);
    }

    public static void setNavigationBarGlass(View bottomBarContainer) {
        if (!YouTubeGlassNavigationBar.isEnabled()) return;

        try {
            YouTubeGlassNavigationBar.apply(bottomBarContainer);
        } catch (Exception ex) {
            Logger.printException(() -> "setNavigationBarGlass failure", ex);
        }
    }

    public static void afterPivotBarDispatchDraw(View navigationBar, Canvas canvas) {
        if (!YouTubeGlassNavigationBar.isEnabled()) return;

        try {
            YouTubeGlassNavigationBar.afterDispatchDraw(navigationBar, canvas);
        } catch (Exception ex) {
            Logger.printException(() -> "afterPivotBarDispatchDraw failure", ex);
        }
    }
    public static int getSystemNavigationBarColor(int original) {
        if (NAVIGATION_BAR_STYLE != NavigationBarStyle.OPAQUE) return original;

        try {
            return OpaqueSystemBars.systemNavigationBarColor(original);
        } catch (Exception ex) {
            Logger.printException(() -> "getSystemNavigationBarColor failure", ex);
            return original;
        }
    }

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

    private static final boolean YOU_BUTTON_ACCOUNT_SWITCHER = Settings.YOU_BUTTON_ACCOUNT_SWITCHER.get();

    private static final boolean USE_LITE_ACCOUNT_SWITCHER = VersionCheckPatch.IS_21_35_OR_GREATER;

    private static final String SENDER_VIEW_KEY = "com.google.android.libraries.youtube.rendering.elements.sender_view";

    private static volatile WeakReference<View> youTabRef = new WeakReference<>(null);

    private static WeakReference<View> touchedTabRef = new WeakReference<>(null);

    private static boolean tabLongPressed;

    private static float tabTouchX;
    private static float tabTouchY;

    @Nullable
    private static Handler tabLongPressHandler;

    private static final Runnable tabLongPress = () -> {
        View tab = touchedTabRef.get();
        if (tab != null && !tabLongPressed && tab.isShown()) {
            tab.performLongClick();
        }
    };

    private static boolean isNewTabLongPress() {
        if (touchedTabRef.get() == null) {
            return true;
        }
        if (tabLongPressed) return false;
        tabLongPressed = true;
        return true;
    }

    private static void setTabLongPressAction(View tab, View.OnClickListener action) {
        tab.setOnLongClickListener(v -> {
            if (isNewTabLongPress()) {
                action.onClick(v);
            }
            return true;
        });
    }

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
            searchQueryRef.get().callOnClick();
        } else if (openSearchBar != null) {
            openSearchBar.onClick(v);
        } else {
            Context context = v.getContext();
            Intent intent = new Intent();
            intent.setAction("com.google.android.youtube.action.open.search");
            intent.setPackage(context.getPackageName());
            context.startActivity(intent);
        }
    };

    public static void searchQueryViewLoaded(TextView searchQuery) {
        if (SHOW_SEARCH_BUTTON) {
            searchQueryRef = new WeakReference<>(searchQuery);
        }
    }

    public static void setSearchBarOnClickListener(MessageLite messageLite, View.OnClickListener listener) {
        if (SHOW_SEARCH_BUTTON) {
            try {
                var buttonRenderer = ButtonRenderer.parseFrom(messageLite.toByteArray());
                if (buttonRenderer.hasIcon()) {
                    var iconName = buttonRenderer.getIcon().getYtIconType().name();
                    if (NavigationBar.NavigationButton.SEARCH.ytEnumNames.contains(iconName)) {
                        openSearchBar = listener;
                    }
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Failed to set search bar OnClickListener", ex);
            }
        }
    }

    private static final List<String> NAVIGATION_BUTTONS_ORDER = Settings.NAVIGATION_BUTTONS_ORDER.get().isEmpty()
            ? Collections.emptyList()
            : Arrays.asList(Settings.NAVIGATION_BUTTONS_ORDER.get().split(","));

    public static final Map<String, String> discoveredNavigationButtons =
            loadDiscoveredButtons(Settings.NAVIGATION_BUTTONS_DISCOVERED);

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

    public static List<Object> getPivotBarRendererList(List<Object> list) {
        if (list == null || list.isEmpty()) return list;

        List<Object> newList = new ArrayList<>(list);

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
                        .setIcon(Icon.newBuilder().setYtIconType(YTIconType.WATCH_LATER))
                        .clearTargetId()
                        .build().toByteArray();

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
                pivotBarWatchLaterRenderer = buildPivotBarItem(PivotBarItemBytes.newBuilder()
                        .setPivotBarIconOnlyItemRenderer(renderer.toBuilder()
                                .setPivotIdentifier(WATCH_LATER_PIVOT_IDENTIFIER)
                                .setNavigationEndpoint(NavigationEndpoint.newBuilder()
                                        .setBrowseEndpoint(BrowseEndpoint.newBuilder().setBrowseId(WATCH_LATER_BROWSE_ID))
                                        .build().toByteString())
                                .setAccessibility(Title.newBuilder()
                                        .setRuns(Runs.newBuilder().setText(str("morphe_watch_later_navigation_label"))))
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

    @Nullable
    @SuppressWarnings("SameReturnValue")
    private static Object buildPivotBarItem(byte[] pivotBarItem) {
        return null;
    }

    public static <E extends Enum<E>> void setWatchLaterSelectedIcon(EnumMap<E, Integer> icons, E watchLaterIcon) {
        if (SHOW_WATCH_LATER_BUTTON) {
            icons.put(watchLaterIcon, ResourceUtils.getIdentifier(
                    ResourceType.DRAWABLE, "morphe_watch_later_selected"));
        }
    }

    private static final String CHAT_BUTTON_ENUMS = "MESSAGE_BUBBLE_OVERLAP";

    private static final String[] CREATE_BUTTON_ENUMS = {
            "CREATION_ENTRY",
            "FAB_CAMERA"
    };

    private static final String[] NOTIFICATION_BUTTON_ENUMS = {
            "TAB_ACTIVITY_CAIRO",
            "TAB_ACTIVITY"
    };

    public static final String SETTING_BUTTON_ENUM_NAME = "SETTINGS_CAIRO";

    @Nullable
    private static volatile MessageLite toolbarCreateButton;

    private static volatile boolean notificationsTabCreated;

    private static final boolean HIDE_TOOLBAR_CAST_BUTTON = Settings.HIDE_TOOLBAR_CAST_BUTTON.get();
    private static final boolean HIDE_TOOLBAR_CHAT_BUTTON = Settings.HIDE_TOOLBAR_CHAT_BUTTON.get();
    private static final boolean HIDE_TOOLBAR_COMPANION_BUTTON = Settings.HIDE_TOOLBAR_COMPANION_BUTTON.get();
    private static final boolean HIDE_TOOLBAR_CREATE_BUTTON = Settings.HIDE_TOOLBAR_CREATE_BUTTON.get();
    private static final boolean HIDE_TOOLBAR_NOTIFICATION_BUTTON = Settings.HIDE_TOOLBAR_NOTIFICATION_BUTTON.get();
    private static final boolean HIDE_TOOLBAR_SEARCH_BUTTON = Settings.HIDE_TOOLBAR_SEARCH_BUTTON.get();
    private static final boolean HIDE_TOOLBAR_MICROPHONE_BUTTON = Settings.HIDE_TOOLBAR_MICROPHONE_BUTTON.get();
    private static final boolean SHOW_TOOLBAR_SETTINGS_BUTTON = Settings.SHOW_TOOLBAR_SETTINGS_BUTTON.get();

    private static final List<String> TOOLBAR_BUTTONS_ORDER = Settings.TOOLBAR_BUTTONS_ORDER.get().isEmpty()
            ? Collections.emptyList()
            : Arrays.asList(Settings.TOOLBAR_BUTTONS_ORDER.get().split(","));

    public static final Map<String, String> discoveredToolbarButtons =
            loadDiscoveredButtons(Settings.TOOLBAR_BUTTONS_DISCOVERED);

    public static volatile List<String> toolbarButtons = Collections.emptyList();
    private static final boolean SHOW_TOOLBAR_SETTINGS_BUTTON_TYPE = Settings.SHOW_TOOLBAR_SETTINGS_BUTTON_TYPE.get();

    public interface SettingsController {
        void patch_openYouTubeSettings();
    }

    private static WeakReference<SettingsController> settingsControllerRef = new WeakReference<>(null);

    public static boolean useCastCompanion(boolean original) {
        return HIDE_TOOLBAR_CAST_BUTTON && original;
    }

    private static final int TOOLBAR_CAST_BUTTON_ID = ResourceUtils.getIdentifier(ResourceType.ID, "menu_cast");
    private static final int TOOLBAR_COMPANION_BUTTON_ID = View.generateViewId();
    private static final Map<Object, WeakReference<Object>> toolbarCompanionButtons = new WeakHashMap<>();

    public interface ToolbarButtonProvider {
        Object patch_getButton();
    }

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
            return companionButton;
        }
    }

    public static int getToolbarCompanionButtonId() {
        return TOOLBAR_COMPANION_BUTTON_ID;
    }

    public static void addToolbarCompanionButton(SparseArray<Object> buttons) {
        if (HIDE_TOOLBAR_COMPANION_BUTTON || buttons == null || TOOLBAR_CAST_BUTTON_ID == 0) return;

        try {
            Object castButton = buttons.get(TOOLBAR_CAST_BUTTON_ID);
            if (castButton == null) return;

            final WeakReference<Object> companionButtonRef;
            synchronized (toolbarCompanionButtons) {
                companionButtonRef = toolbarCompanionButtons.get(castButton);
            }
            Object companionButton = companionButtonRef == null ? null : companionButtonRef.get();
            if (companionButton != null) {
                buttons.put(TOOLBAR_COMPANION_BUTTON_ID, companionButton);
                Logger.printDebug(() -> "Toolbar Companion button added");
            }
        } catch (Exception ex) {
            Logger.printException(() -> "addToolbarCompanionButton failure", ex);
        }
    }

    private static final Set<View> toolbarCastButtonViews = Collections.newSetFromMap(new WeakHashMap<>());

    public static boolean hideToolbarCastButton(MenuItem menuItem, boolean visible) {
        if (HIDE_TOOLBAR_CAST_BUTTON) return false;

        if (!visible) {
            Logger.printDebug(() -> "Toolbar Cast button shown, the app hides it as casting is not available");
        }
        return true;
    }

    public static void hideToolbarCastButton(MenuItem menuItem) {
        if (HIDE_TOOLBAR_CAST_BUTTON) {
            menuItem.setVisible(false);
            menuItem.setEnabled(false);
            return;
        }

        try {
            View view = menuItem.getActionView();
            if (view != null) {
                toolbarCastButtonViews.add(view);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "hideToolbarCastButton failure", ex);
        }
    }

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

    public static boolean getToolbarCastButtonEnabled(View view, boolean enabled) {
        return enabled || toolbarCastButtonViews.contains(view);
    }

    public static void hideChatButton(String enumName, View parentView, ImageView imageView) {
        final boolean shouldHide = HIDE_TOOLBAR_CHAT_BUTTON && Utils.equalsAny(enumName, CHAT_BUTTON_ENUMS);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    public static void hideCreateButton(String enumName, View parentView, ImageView imageView) {
        final boolean shouldHide = HIDE_TOOLBAR_CREATE_BUTTON && Utils.equalsAny(enumName, CREATE_BUTTON_ENUMS);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    public static void hideNotificationButton(String enumName, View parentView, ImageView imageView) {
        boolean shouldHide = HIDE_TOOLBAR_NOTIFICATION_BUTTON && Utils.equalsAny(enumName, NOTIFICATION_BUTTON_ENUMS);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    public static void hideSearchButton(String enumName, View parentView, ImageView imageView) {
        boolean shouldHide = HIDE_TOOLBAR_SEARCH_BUTTON && NavigationBar.NavigationButton.SEARCH.ytEnumNames.contains(enumName);
        Utils.hideViewUnderCondition(shouldHide, parentView);
    }

    public static void hideOldSearchButton(MenuItem menuItem, int original) {
        int actionEnum = HIDE_TOOLBAR_SEARCH_BUTTON ? MenuItem.SHOW_AS_ACTION_NEVER : original;
        menuItem.setShowAsAction(actionEnum);
    }

    public static void hideMicrophoneButton(View view) {
        Utils.hideViewUnderCondition(HIDE_TOOLBAR_MICROPHONE_BUTTON, view);
    }

    public static void hideMicrophoneButton(View view, int visibility) {
        view.setVisibility(HIDE_TOOLBAR_MICROPHONE_BUTTON ? View.GONE : visibility);
    }

    public static void setSettingsController(@NonNull SettingsController settingsController) {
        if (SHOW_TOOLBAR_SETTINGS_BUTTON || SHOW_SETTINGS_BUTTON) {
            settingsControllerRef = new WeakReference<>(settingsController);
        }
    }

    @SuppressWarnings("SameReturnValue")
    private static MessageLite parseWithRegistry(MessageLite message, byte[] bytes, ExtensionRegistryLite registry) {
        return null;
    }

    @SuppressWarnings("SameReturnValue")
    private static ExtensionRegistryLite getGeneratedRegistry() {
        return null;
    }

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

    public static List<String> getToolbarButtonCountIds(MessageLite buttonRenderer, List<String> countIds) {
        return buttonRenderer == toolbarCreateButton ? new ArrayList<>() : countIds;
    }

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

    @Nullable
    public static byte[] createToolbarSettingsButton(List<MessageLite> rawButtonList) {
        if (!SHOW_TOOLBAR_SETTINGS_BUTTON || rawButtonList == null || rawButtonList.isEmpty()) return null;
        try {
            for (MessageLite msg : rawButtonList) {
                try {
                    Buttons originalButtons = Buttons.parseFrom(msg.toByteArray());

                    if (originalButtons.hasButtonRenderer() && originalButtons.getButtonRenderer().hasIcon()) {
                        ButtonRenderer.Builder renderer = originalButtons.getButtonRenderer().toBuilder();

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
                    Logger.printDebug(() -> "Could not copy a toolbar button for the settings button", ex);
                }
            }
        } catch (Exception e) {
            Logger.printException(() -> "Failed to create toolbar settings button", e);
        }
        return null;
    }

    private static String getToolbarButtonId(ButtonRenderer buttonRenderer) {
        String iconName = buttonRenderer.getIcon().getYtIconType().name();
        if (SETTING_BUTTON_ENUM_NAME.equals(iconName)) return iconName;

        String browseId = buttonRenderer.getNavigationEndpoint().getBrowseEndpoint().getBrowseId();
        return browseId.isEmpty() ? iconName : browseId;
    }

    public static void applyToolbarButtonsOrder(List<MessageLite> rawButtonList) {
        if (rawButtonList == null || rawButtonList.isEmpty()) return;

        try {
            List<String> ids = new ArrayList<>(rawButtonList.size());
            for (MessageLite rawButton : rawButtonList) {
                Buttons buttons = Buttons.parseFrom(rawButton.toByteArray());
                if (buttons.hasTopbarButtonRenderer()) {
                    buttons = buttons.getTopbarButtonRenderer().getButtons();
                }
                ids.add(buttons.hasButtonRenderer() ? getToolbarButtonId(buttons.getButtonRenderer()) : null);
            }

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
                return 1000 - TOOLBAR_BUTTONS_ORDER.size() + rank;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "getToolbarButtonOrder failure", ex);
        }
        return original;
    }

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
