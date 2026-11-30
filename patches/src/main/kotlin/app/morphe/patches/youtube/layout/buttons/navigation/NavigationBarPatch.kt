/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 * https://github.com/MorpheApp/morphe-patches/pull/2451
 *
 * Original hard forked code:
 * https://github.com/ReVanced/revanced-patches/commit/724e6d61b2ecd868c1a9a37d465a688e83a74799
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */

package app.morphe.patches.youtube.layout.buttons.navigation

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.addFreeRegisters
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getFreeRegisterProvider
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.matchAllMethodIndicesForEach
import app.morphe.patches.shared.misc.bridge.addBridge
import app.morphe.patches.shared.misc.fix.proto.fixProtoLibraryPatch
import app.morphe.patches.shared.misc.fix.proto.immutableMethodRef
import app.morphe.patches.shared.misc.fix.proto.mutableCopyMethodRef
import app.morphe.patches.shared.misc.fix.proto.parseByteArrayMethodRef
import app.morphe.patches.shared.misc.fix.proto.parseByteArrayWithRegistryMethodRef
import app.morphe.patches.shared.misc.settings.preference.ListPreference
import app.morphe.patches.shared.misc.settings.preference.NonInteractivePreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference.Sorting
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference
import app.morphe.patches.youtube.layout.hide.general.MoreCommentsIconFingerprint
import app.morphe.patches.youtube.layout.hide.shorts.ShortsBottomBarContainerFingerprint
import app.morphe.patches.youtube.misc.commandrouter.commandRouterHookPatch
import app.morphe.patches.youtube.misc.contexthook.Endpoint
import app.morphe.patches.youtube.misc.contexthook.addOSNameHook
import app.morphe.patches.youtube.misc.contexthook.clientContextHookPatch
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import app.morphe.patches.youtube.misc.fix.padding.BrowseListBottomPaddingFingerprint
import app.morphe.patches.youtube.misc.navigation.PivotBarDispatchTouchEventFingerprint
import app.morphe.patches.youtube.misc.navigation.SetEnumMapFingerprint
import app.morphe.patches.youtube.misc.navigation.addBottomBarContainerHook
import app.morphe.patches.youtube.misc.navigation.hookNavigationButtonCreated
import app.morphe.patches.youtube.misc.navigation.navigationBarHookPatch
import app.morphe.patches.youtube.misc.playservice.is_20_31_or_greater
import app.morphe.patches.youtube.misc.playservice.is_21_20_or_greater
import app.morphe.patches.youtube.misc.playservice.is_21_23_or_greater
import app.morphe.patches.youtube.misc.playservice.is_21_30_or_greater
import app.morphe.patches.youtube.misc.playservice.is_21_35_or_greater
import app.morphe.patches.youtube.misc.playservice.is_21_42_or_greater
import app.morphe.patches.youtube.misc.playservice.is_21_45_or_greater
import app.morphe.patches.youtube.misc.playservice.versionCheckPatch
import app.morphe.patches.youtube.misc.settings.PreferenceScreen
import app.morphe.patches.youtube.misc.settings.settingsPatch
import app.morphe.patches.youtube.misc.toolbar.hookToolBar
import app.morphe.patches.youtube.misc.toolbar.toolBarHookPatch
import app.morphe.patches.youtube.shared.ActionBarSearchResultsFingerprint
import app.morphe.patches.youtube.shared.Constants.COMPATIBILITY_YOUTUBE
import app.morphe.patches.youtube.shared.ToolBarButtonFingerprint
import app.morphe.util.ResourceGroup
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.containsLiteralInstruction
import app.morphe.util.copyResources
import app.morphe.util.fiveRegisters
import app.morphe.util.indexOfFirstInstructionOrThrow
import app.morphe.util.insertLiteralOverride
import app.morphe.util.setExtensionIsPatchIncluded
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.util.MethodUtil

internal const val EXTENSION_CLASS =
    "Lapp/morphe/extension/youtube/patches/NavigationBarPatch;"

private const val EXTENSION_SETTING_INTERFACE =
    $$"Lapp/morphe/extension/youtube/patches/NavigationBarPatch$SettingsController;"

private const val TOOLBAR_BUTTON_PROVIDER_INTERFACE =
    $$"Lapp/morphe/extension/youtube/patches/NavigationBarPatch$ToolbarButtonProvider;"

private const val PIVOT_BAR_ACCESS_INTERFACE =
    $$"Lapp/morphe/extension/youtube/patches/NavigationBarPatch$PivotBarAccess;"

private const val BOTTOM_UI_HEIGHTS_INTERFACE =
    $$"Lapp/morphe/extension/youtube/patches/NavigationBarPatch$BottomUiHeightsAccess;"

private const val EXTENSION_SUBSCRIPTIONS_CLASS =
    "Lapp/morphe/extension/youtube/patches/ClassicSubscriptionsLayoutPatch;"

private const val EXTENSION_PIVOT_BAR_ITEM_INTERFACE =
    $$"Lapp/morphe/extension/youtube/patches/ClassicSubscriptionsLayoutPatch$PivotBarItemInterface;"

private val hideSearchAppShortcutOption = booleanOption(
    key = "hideSearchAppShortcut",
    default = false,
    title = "Hide Search app shortcut",
    description = "Permanently hides the shortcut to open Search when long pressing the app icon in your launcher."
)

private val hideSubscriptionsAppShortcutOption = booleanOption(
    key = "hideSubscriptionsAppShortcut",
    default = false,
    title = "Hide Subscriptions app shortcut",
    description = "Permanently hides the shortcut to open Subscriptions when long pressing the app icon in your launcher."
)

private val navigationBarResourcePatch = patch {
    execute {
        copyResources("navigationbar", ResourceGroup("drawable", "morphe_watch_later_selected.xml"))

        val hideSearchAppShortcut by hideSearchAppShortcutOption
        val hideSubscriptionsAppShortcut by hideSubscriptionsAppShortcutOption

        resourceXml("res/xml/main_shortcuts.xml").use { shortcuts ->
            mapOf(
                "search-shortcut" to hideSearchAppShortcut,
                "subscriptions-shortcut" to hideSubscriptionsAppShortcut
            ).forEach { (shortcutId, hide) ->
                val shortcut = shortcuts.elementByAttribute("android:shortcutId", shortcutId)

                if (hide == true) {
                    shortcut.remove()
                }
            }
        }
    }
}

internal fun implementPivotBarItemBuilder(placeholder: Fingerprint) {
    val factory = PivotBarRendererFingerprint.method
    val pivotBarItemType = factory.parameterTypes.single().toString()
    val placeholderMethod = placeholder.method

    placeholder.classDef.apply {
        methods.remove(placeholderMethod)
        addBridge(
            placeholderMethod.name,
            listOf("[B"),
            "Ljava/lang/Object;",
            3,
            """
                sget-object v0, $pivotBarItemType->a:$pivotBarItemType
                invoke-static { }, Lcom/google/protobuf/ExtensionRegistryLite;->getGeneratedRegistry()Lcom/google/protobuf/ExtensionRegistryLite;
                move-result-object v1
                invoke-static { v0, p0, v1 }, ${parseByteArrayWithRegistryMethodRef.get()!!}
                move-result-object v0
                check-cast v0, $pivotBarItemType
                invoke-static { v0 }, $factory
                move-result-object v0
                const/4 v1, 0x0
                invoke-virtual { v0, v1 }, ${factory.returnType}->orElse(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v0
                return-object v0
            """,
            placeholderMethod.accessFlags
        )
    }
}

internal val translucentNavigationBarFeatureFlagsPatch = patch {
    dependsOn(sharedExtensionPatch)

    execute {
        TranslucentNavigationBarFeatureFlagsFingerprint.matchAll().forEach { match ->
            match.method.apply {
                TRANSLUCENT_NAVIGATION_BAR_FEATURE_FLAGS.forEach { flag ->
                    if (containsLiteralInstruction(flag)) {
                        val override = when (flag) {
                            NAVIGATION_BAR_COVERS_SYSTEM_BUTTONS_FLAG -> "useTranslucentNavigationBar"
                            FEED_BEHIND_NAVIGATION_BAR_FLAG -> "useFeedBehindNavigationBar"
                            TRANSLUCENT_NAVIGATION_BAR_STYLE_FLAG -> "useTranslucentNavigationBarStyle"
                            else -> "useTranslucentNavigationBarBackground"
                        }
                        insertLiteralOverride(flag, "$EXTENSION_CLASS->$override(Z)Z")
                    }
                }
            }
        }
    }
}

val navigationBarPatch = patch(
    name = "Navigation bar",
    description = "Adds options to hide and change the bottom navigation bar (such as the Shorts button) "
            + "and the upper navigation toolbar."
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        navigationBarHookPatch,
        versionCheckPatch,
        clientContextHookPatch,
        toolBarHookPatch,
        fixProtoLibraryPatch,
        navigationBarResourcePatch,
        translucentNavigationBarFeatureFlagsPatch,
        commandRouterHookPatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE)

    hideSearchAppShortcutOption()
    hideSubscriptionsAppShortcutOption()

    execute {
        val navPreferences = mutableSetOf(
            SwitchPreference("morphe_hide_home_button"),
            SwitchPreference("morphe_hide_shorts_button"),
            SwitchPreference("morphe_hide_create_button"),
            SwitchPreference("morphe_hide_subscriptions_button"),
            SwitchPreference("morphe_hide_notifications_button"),
            SwitchPreference("morphe_show_search_button"),
            SwitchPreference("morphe_show_watch_later_button"),
            SwitchPreference("morphe_show_settings_button"),
            SwitchPreference("morphe_show_settings_button_type", summary = true),
            SwitchPreference("morphe_you_button_account_switcher", summary = true),
            NonInteractivePreference(
                "morphe_navigation_buttons_order",
                tag = "app.morphe.extension.youtube.settings.preference.NavigationButtonsOrderPreference",
                selectable = true
            ),
            SwitchPreference("morphe_swap_create_with_notifications_button", summary = true),
            SwitchPreference("morphe_hide_navigation_bar"),
            SwitchPreference("morphe_narrow_navigation_buttons", summary = true),
            SwitchPreference("morphe_hide_navigation_button_labels"),
            SwitchPreference("morphe_disable_icon_only_navigation_buttons", summary = true)
        )

        if (is_21_35_or_greater) {
            navPreferences += SwitchPreference("morphe_disable_toolbar_navigation_tabs", summary = true)
        }

        navPreferences += listOf(
            SwitchPreference("morphe_hide_navigation_new_content_dot"),
            SwitchPreference("morphe_navigation_bar_animations", summary = true),
            ListPreference("morphe_navigation_bar_style"),
            SwitchPreference("morphe_navigation_bar_glass", summary = true),
            SwitchPreference("morphe_navigation_bar_interactive_liquid_glass", summary = true),
            NonInteractivePreference(
                key = "morphe_navigation_bar_glass_opacity",
                tag = "app.morphe.extension.shared.settings.preference.SeekBarPreference"
            ),
            SwitchPreference("morphe_navigation_bar_glass_round", summary = true),
            SwitchPreference("morphe_navigation_bar_glass_edge", summary = true),
            NonInteractivePreference(
                key = "morphe_navigation_bar_glass_bottom_margin",
                tag = "app.morphe.extension.shared.settings.preference.SeekBarPreference"
            ),
            NonInteractivePreference(
                key = "morphe_navigation_bar_glass_height",
                titleKey = "morphe_navigation_bar_glass_size_title",
                summaryKey = "morphe_navigation_bar_glass_size_summary",
                tag = "app.morphe.extension.youtube.settings.preference.YouTubeGlassNavigationBarPreference",
                selectable = true
            )
        )

        if (is_20_31_or_greater) {
            navPreferences += SwitchPreference("morphe_disable_auto_hide_navigation_bar", summary = true)
        }

        PreferenceScreen.GENERAL.addPreferences(
            PreferenceScreenPreference(
                key = "morphe_navigation_bar_screen",
                sorting = Sorting.UNSORTED,
                preferences = navPreferences
            )
        )

        addOSNameHook(
            Endpoint.GUIDE,
            "$EXTENSION_CLASS->swapCreateWithNotificationButton(Ljava/lang/String;)Ljava/lang/String;"
        )
        setExtensionIsPatchIncluded(EXTENSION_CLASS)

        CreatePivotBarFingerprint.let {
            it.method.apply {
                val setTextIndex = it.instructionMatches.first().index
                val targetRegister = getInstruction<FiveRegisterInstruction>(setTextIndex).registerC

                addInstruction(
                    setTextIndex,
                    "invoke-static { v$targetRegister }, " +
                            "$EXTENSION_CLASS->hideNavigationButtonLabels(Landroid/widget/TextView;)V"
                )
            }
        }

        hookNavigationButtonCreated(EXTENSION_CLASS)

        val watchLaterIcon = WatchLaterIconEnumFingerprint.instructionMatches.last().getFieldAccessed()
        SetEnumMapFingerprint.let {
            it.clearMatch()

            it.method.apply {
                val putIndex = it.instructionMatches.last().index
                val mapRegister = getInstruction<FiveRegisterInstruction>(putIndex).registerC
                val insertIndex = putIndex + 1
                val iconRegister = findFreeRegister(insertIndex, mapRegister)

                addInstructions(
                    insertIndex,
                    """
                        sget-object v$iconRegister, $watchLaterIcon
                        invoke-static { v$mapRegister, v$iconRegister }, $EXTENSION_CLASS->setWatchLaterSelectedIcon(Ljava/util/EnumMap;Ljava/lang/Enum;)V
                    """
                )
            }
        }

        addBottomBarContainerHook("$EXTENSION_CLASS->hideNavigationBar(Landroid/view/View;)V")

        NavigationBarBlurDrawFingerprint.let {
            it.method.apply {
                val index = it.instructionMatches[1].index
                val hardwareAcceleratedRegister = getInstruction<OneRegisterInstruction>(index).registerA

                addInstructions(
                    index + 1,
                    """
                        invoke-static { v$hardwareAcceleratedRegister }, $EXTENSION_CLASS->useNavigationBarBlur(Z)Z
                        move-result v$hardwareAcceleratedRegister
                    """
                )
            }
        }

        val navigationBarBottomPaddingMatches = NavigationBarBottomPaddingFingerprint.matchAll()

        navigationBarBottomPaddingMatches.first().instructionMatches.let { matches ->
            val roomField = matches[0].fieldReference
            val updateHeightMethod = matches[1].getMethodCalled()

            mutableClassDefBy(PIVOT_BAR_CLASS).apply {
                addPatchInterface(
                    PIVOT_BAR_ACCESS_INTERFACE,
                    "patch_setSystemButtonsRoom",
                    """
                        iput p1, p0, $roomField
                        invoke-virtual { p0 }, $updateHeightMethod
                        return-void
                    """
                )
                addPatchInterface(
                    PIVOT_BAR_ACCESS_INTERFACE,
                    "patch_getSystemButtonsRoom",
                    """
                        iget v0, p0, $roomField
                        return v0
                    """
                )

                addBridge(
                    "onMeasure", listOf("I", "I"), "V", 3,
                    """
                        invoke-static { p0, p2 }, $EXTENSION_CLASS->getNavigationBarHeightMeasureSpec(Landroid/view/View;I)I
                        move-result p2
                        invoke-super { p0, p1, p2 }, $superclass->onMeasure(II)V
                        return-void
                    """,
                    AccessFlags.PROTECTED.value
                )

                addBridge(
                    "setTranslationY", listOf("F"), "V", 2,
                    """
                        invoke-static { p0, p1 }, $EXTENSION_CLASS->getNavigationBarTranslationY(Landroid/view/View;F)F
                        move-result p1
                        invoke-super { p0, p1 }, $superclass->setTranslationY(F)V
                        return-void
                    """,
                    AccessFlags.PUBLIC.value
                )

                listOf("setPadding", "setPaddingRelative").forEach { name ->
                    addBridge(
                        name, listOf("I", "I", "I", "I"), "V", 5,
                        """
                            invoke-static { p0, p4 }, $EXTENSION_CLASS->getNavigationBarPadding(Landroid/view/View;I)I
                            move-result p4
                            invoke-super { p0, p1, p2, p3, p4 }, $superclass->$name(IIII)V
                            return-void
                        """,
                        AccessFlags.PUBLIC.value
                    )
                }

                val existingDispatchDraw = methods.firstOrNull { method ->
                    method.name == "dispatchDraw" &&
                            method.parameterTypes.map { it.toString() } == listOf("Landroid/graphics/Canvas;")
                }
                if (existingDispatchDraw == null) {
                    addBridge(
                        "dispatchDraw", listOf("Landroid/graphics/Canvas;"), "V", 2,
                        """
                            invoke-super { p0, p1 }, $superclass->dispatchDraw(Landroid/graphics/Canvas;)V
                            invoke-static { p0, p1 }, $EXTENSION_CLASS->afterPivotBarDispatchDraw(Landroid/view/View;Landroid/graphics/Canvas;)V
                            return-void
                        """,
                        AccessFlags.PROTECTED.value
                    )
                } else {
                    existingDispatchDraw.apply {
                        instructions.withIndex()
                            .filter { (_, instruction) -> instruction.opcode == Opcode.RETURN_VOID }
                            .map { (index, _) -> index }
                            .sortedDescending()
                            .forEach { returnIndex ->
                                addInstructionsAtControlFlowLabel(
                                    returnIndex,
                                    "invoke-static { p0, p1 }, $EXTENSION_CLASS->afterPivotBarDispatchDraw(Landroid/view/View;Landroid/graphics/Canvas;)V"
                                )
                            }
                    }
                }
            }
        }

        NavigationBarBlurTintFingerprint.match(
            NavigationBarBlurTintCallFingerprint.instructionMatches[2].getMethodCalled()
        ).let {
            it.method.apply {
                val index = it.instructionMatches.last().index
                val paintRegister = getInstruction<FiveRegisterInstruction>(index).registerC

                addInstruction(
                    index + 1,
                    "invoke-static { v$paintRegister }, $EXTENSION_CLASS->setNavigationBarBlurTint(Landroid/graphics/Paint;)V"
                )
            }
        }

        navigationBarBottomPaddingMatches.forEach { match ->
            match.method.apply {
                val fieldIndex = match.instructionMatches.first().index
                val fieldInstruction = getInstruction<TwoRegisterInstruction>(fieldIndex)
                val paddingRegister = fieldInstruction.registerA
                val navigationBarRegister = fieldInstruction.registerB

                addInstructionsAtControlFlowLabel(
                    fieldIndex,
                    """
                        invoke-static { v$navigationBarRegister, v$paddingRegister }, $EXTENSION_CLASS->getNavigationBarBottomPadding(Landroid/view/View;I)I
                        move-result v$paddingRegister
                    """
                )
            }
        }

        CommentReplyPaddingFeatureFlagFingerprint.matchAllMethodIndicesForEach(requireMatches = false) { index ->
            val moveResultIndex = indexOfFirstInstructionOrThrow(index, Opcode.MOVE_RESULT)
            val register = getInstruction<OneRegisterInstruction>(moveResultIndex).registerA

            addInstructions(
                moveResultIndex + 1,
                """
                    invoke-static { v$register }, $EXTENSION_CLASS->useFixedBottomBarRoom(Z)Z
                    move-result v$register
                """
            )
        }

        MoreCommentsIconFingerprint.apply {
            clearMatch()
            matchAll().forEach { match ->
                match.method.apply {
                    val index = match.instructionMatches.last().index
                    val buttonRegister = getInstruction<OneRegisterInstruction>(index).registerA

                    addInstruction(
                        index + 1,
                        "invoke-static { v$buttonRegister }, $EXTENSION_CLASS->clipLiveChatScrollButton(Landroid/view/View;)V"
                    )
                }
            }
        }

        addBottomBarContainerHook("$EXTENSION_CLASS->watchSlimStatusBar(Landroid/view/View;)V")

        BrowseListBottomPaddingFingerprint.apply {
            clearMatch()
            method.apply {
                val index = instructionMatches.last().index
                val listRegister = getInstruction<FiveRegisterInstruction>(index).registerC
                val freeRegister = getFreeRegisterProvider(index + 1, 1).getFreeRegister4Bit()

                addInstructionsWithLabels(
                    index + 1,
                    """
                        invoke-static { }, $EXTENSION_CLASS->isTranslucentNavigationBarBackgroundForced()Z
                        move-result v$freeRegister
                        if-eqz v$freeRegister, :keep_clip_to_padding
                        const/4 v$freeRegister, 0x0
                        invoke-virtual { v$listRegister, v$freeRegister }, Landroid/support/v7/widget/RecyclerView;->setClipToPadding(Z)V
                        :keep_clip_to_padding
                        nop
                    """
                )
            }
        }

        ShortsBottomBarContainerFingerprint.method.apply {
            addInstruction(
                0,
                "invoke-static { p1 }, $EXTENSION_CLASS->setShortsPlayerBottomInset(Landroid/view/View;)V"
            )

            val getHeightIndex = indexOfFirstInstructionOrThrow(methodCall(name = "getHeight"))
            val reserveRoomIndex = indexOfFirstInstructionOrThrow(getHeightIndex, Opcode.INVOKE_DIRECT_RANGE)
            val reserveRoomInstruction = getInstruction<RegisterRangeInstruction>(reserveRoomIndex)
            val parameterTypes = reserveRoomInstruction.getReference<MethodReference>()!!
                .parameterTypes.map { it.toString() }
            val heightParameterIndex = parameterTypes.indices.first { index ->
                parameterTypes[index] == "Landroid/view/View;" && parameterTypes.getOrNull(index + 1) == "I"
            } + 1
            val heightRegister = reserveRoomInstruction.startRegister + 1 + heightParameterIndex

            addInstructions(
                reserveRoomIndex,
                """
                    invoke-static/range { v$heightRegister .. v$heightRegister }, $EXTENSION_CLASS->getShortsPlayerBottomRoom(I)I
                    move-result v$heightRegister
                """
            )
        }

        addBottomBarContainerHook("$EXTENSION_CLASS->setNavigationBarOpaque(Landroid/view/View;)V")
        addBottomBarContainerHook("$EXTENSION_CLASS->setNavigationBarGlass(Landroid/view/View;)V")

        SystemNavigationBarColorFingerprint.let {
            it.method.apply {
                val colorIndex = it.instructionMatches[1].index
                val colorRegister = getInstruction<OneRegisterInstruction>(colorIndex).registerA

                addInstructions(
                    colorIndex + 1,
                    """
                        invoke-static { v$colorRegister }, $EXTENSION_CLASS->getSystemNavigationBarColor(I)I
                        move-result v$colorRegister
                    """
                )
            }
        }

        AnimatedNavigationTabsFeatureFlagFingerprint.matchAll().forEach {
            it.method.insertLiteralOverride(
                it.instructionMatches.first().index,
                "$EXTENSION_CLASS->useAnimatedNavigationButtons(Z)Z"
            )
        }

        arrayOf(
            PivotBarChangedFingerprint,
            PivotBarStyleFingerprint
        ).forEach { fingerprint ->
            fingerprint.let {
                it.method.apply {
                    val targetIndex = it.instructionMatches[1].index
                    val register = getInstruction<OneRegisterInstruction>(targetIndex).registerA

                    addInstructions(
                        targetIndex + 1,
                        """
                            invoke-static { v$register }, $EXTENSION_CLASS->enableNarrowNavigationButton(Z)Z
                            move-result v$register
                        """
                    )
                }
            }
        }

        if (is_20_31_or_greater) {
            AutoHideNavigationBarOnFeedScrollingFingerprint.let {
                it.method.apply {
                    val index = it.instructionMatches.last().index
                    val register = getInstruction<OneRegisterInstruction>(index).registerA

                    addInstructions(
                        index + 1,
                        """
                            invoke-static { }, $EXTENSION_CLASS->getFeedScrollNavigationBarBehavior()I
                            move-result v$register
                        """
                    )

                    if (!is_21_20_or_greater) {
                        insertLiteralOverride(
                            45677535L,
                            "$EXTENSION_CLASS->useAutoHideNavigationBarFlag(Z)Z"
                        )
                    }
                }
            }

            ListScrolledFingerprint.method.addInstruction(
                0,
                "invoke-static { p0, p2 }, $EXTENSION_CLASS->onListScrolled(Landroid/view/View;I)V"
            )

            setBottomUiHeightFingerprint(BottomUiEnumFingerprint.originalClassDef.type).let {
                it.method.addInstructions(
                    0,
                    """
                        invoke-static { p0, p1, p2 }, $EXTENSION_CLASS->getBottomUiHeight(${BOTTOM_UI_HEIGHTS_INTERFACE}Ljava/lang/Enum;I)I
                        move-result p2
                    """
                )
                it.classDef.addPatchInterface(BOTTOM_UI_HEIGHTS_INTERFACE, "patch_setBottomUiHeight", it.method)
            }

            if (is_21_42_or_greater) {
                SearchResultsAutoHideNavigationBarFingerprint.let {
                    it.method.apply {
                        val flagResult = it.instructionMatches[6]
                        addInstruction(
                            flagResult.index + 1,
                            "const/4 v${flagResult.getInstruction<OneRegisterInstruction>().registerA}, 0x0"
                        )

                        val nullCheck = it.instructionMatches[2]
                        addInstruction(
                            nullCheck.index,
                            "const/4 v${nullCheck.getInstruction<OneRegisterInstruction>().registerA}, 0x0"
                        )
                    }
                }
            }

            if (is_21_23_or_greater) {
                AutoHideNavigationBarOnDismissMiniplayerFingerprint.method.addInstructionsWithLabels(
                    0,
                    """
                        invoke-static { }, $EXTENSION_CLASS->disableAutoHidingNavigationBar()Z
                        move-result v0
                        if-eqz v0, :show
                        return-void
                        :show
                        nop
                    """
                )
            }
        }

        ActionBarSearchResultsFingerprint.let {
            it.clearMatch()
            it.method.apply {
                val index = it.instructionMatches.last().index
                val register = getInstruction<OneRegisterInstruction>(index).registerA

                addInstruction(
                    index + 1,
                    "invoke-static { v$register }, $EXTENSION_CLASS->" +
                            "searchQueryViewLoaded(Landroid/widget/TextView;)V"
                )
            }
        }

        PivotBarRendererFingerprint.clearMatch()
        PivotBarIconOnlyRendererFingerprint.clearMatch()
        mapOf(
            PivotBarRendererFingerprint.instructionMatches[3] to "createPivotBarItems",
            PivotBarIconOnlyRendererFingerprint.instructionMatches.last() to "createIconOnlyPivotBarItems"
        ).entries.sortedByDescending { it.key.index }.forEach { (constructorMatch, extensionMethod) ->
            PivotBarRendererFingerprint.method.apply {
                val pivotBarRendererConstructorIndex = constructorMatch.index
                val pivotBarRendererConstructorReference = getInstruction<ReferenceInstruction>(pivotBarRendererConstructorIndex).reference as MethodReference
                val pivotBarRendererConstructorStartRegister = getInstruction<RegisterRangeInstruction>(pivotBarRendererConstructorIndex).startRegister
                val messageLiteIndex = pivotBarRendererConstructorReference.parameterTypes.indexOfFirst { parameterType -> parameterType == "Lcom/google/protobuf/MessageLite;" }
                val messageLiteRegister = pivotBarRendererConstructorStartRegister + messageLiteIndex + 1

                addInstruction(
                    pivotBarRendererConstructorIndex + 1,
                    "invoke-static/range { v$messageLiteRegister .. v$messageLiteRegister }, " +
                            "$EXTENSION_CLASS->$extensionMethod(Lcom/google/protobuf/MessageLite;)V"
                )
            }
        }

        implementPivotBarItemBuilder(PivotBarItemBuilderFingerprint)

        PivotBarDispatchTouchEventFingerprint.method.addInstructions(
            0,
            """
                invoke-static { p1 }, $EXTENSION_CLASS->navigationBarTouched(Landroid/view/MotionEvent;)Landroid/view/MotionEvent;
                move-result-object p1
            """
        )

        PivotBarRendererFingerprint.classDef.apply {
            val messageLiteField = fields.first { field ->
                field.type == "Lcom/google/protobuf/MessageLite;"
            }
            mapOf(
                "patch_getPivotBarItemRenderer" to PivotBarRendererFingerprint.instructionMatches[2],
                "patch_getPivotBarIconOnlyItemRenderer" to PivotBarIconOnlyRendererFingerprint.instructionMatches[3]
            ).forEach { (methodName, checkCastMatch) ->
                val rendererType = checkCastMatch.instruction.getReference<TypeReference>()!!.type

                addPatchInterface(
                    EXTENSION_PIVOT_BAR_ITEM_INTERFACE,
                    methodName,
                    """
                        iget-object v0, p0, $messageLiteField
                        instance-of v1, v0, $rendererType
                        if-nez v1, :return
                        const/4 v0, 0x0
                        :return
                        return-object v0
                    """
                )
            }
        }

        if (is_21_35_or_greater) {
            BrowseResponseTabsFingerprint.let {
                it.method.apply {
                    val streamIndex = it.instructionMatches[1].index
                    val tabsRegister = getInstruction<FiveRegisterInstruction>(streamIndex).registerC

                    addInstructions(
                        streamIndex,
                        """
                            invoke-static { v$tabsRegister }, $EXTENSION_SUBSCRIPTIONS_CLASS->filterBrowseTabs(Ljava/util/List;)Ljava/util/List;
                            move-result-object v$tabsRegister
                        """
                    )
                }
            }

            OfflineNavigationBarSubscriptionsFeatureFlagFingerprint.let {
                it.method.insertLiteralOverride(
                    it.instructionMatches.first().index,
                    "$EXTENSION_SUBSCRIPTIONS_CLASS->hideOfflineSubscriptionsButton(Z)Z"
                )
            }
        }

        PivotBarRendererFingerprint.method.apply {
            val pivotBarItemType = parameterTypes.first().toString()

            addInstructionsWithLabels(
                0,
                """
                    invoke-static/range { p0 .. p0 }, $EXTENSION_SUBSCRIPTIONS_CLASS->convertIconOnlyPivotBarItem(Lcom/google/protobuf/MessageLite;)[B
                    move-result-object v0
                    if-eqz v0, :not_icon_only

                    sget-object v1, $pivotBarItemType->a:$pivotBarItemType
                    invoke-static { }, Lcom/google/protobuf/ExtensionRegistryLite;->getGeneratedRegistry()Lcom/google/protobuf/ExtensionRegistryLite;
                    move-result-object v2
                    invoke-static { v1, v0, v2 }, ${parseByteArrayWithRegistryMethodRef.get()!!}
                    move-result-object p0
                    check-cast p0, $pivotBarItemType
                    :not_icon_only
                    nop
                """
            )
        }

        TopBarRendererPrimaryFilterFingerprint.let {
            it.method.apply {
                val onClickListenerIndex = it.instructionMatches[3].index
                val onClickListenerRegister =
                    getInstruction<FiveRegisterInstruction>(onClickListenerIndex).registerC

                val copiedButtonRendererIndex = it.instructionMatches[4].index
                val copiedButtonRendererRegister =
                    getInstruction<OneRegisterInstruction>(copiedButtonRendererIndex).registerA

                addInstruction(
                    copiedButtonRendererIndex + 1,
                    "invoke-static { v$copiedButtonRendererRegister, v$onClickListenerRegister }, " +
                            $$"$$EXTENSION_CLASS->setSearchBarOnClickListener(Lcom/google/protobuf/MessageLite;Landroid/view/View$OnClickListener;)V"
                )
            }
        }

        val toolbarPreferences = mutableSetOf(
            SwitchPreference("morphe_hide_toolbar_cast_button", titleKey = "morphe_hide_cast_button_title"),
            SwitchPreference("morphe_hide_toolbar_chat_button"),
            SwitchPreference("morphe_hide_toolbar_companion_button"),
            SwitchPreference("morphe_hide_toolbar_create_button", titleKey = "morphe_hide_create_button_title"),
            SwitchPreference("morphe_hide_toolbar_microphone_button"),
            SwitchPreference("morphe_hide_toolbar_notification_button", titleKey = "morphe_hide_notifications_button_title"),
            SwitchPreference("morphe_hide_toolbar_search_button"),
            SwitchPreference("morphe_show_toolbar_settings_button", titleKey = "morphe_show_settings_button_title"),
            SwitchPreference(
                "morphe_show_toolbar_settings_button_type",
                titleKey = "morphe_show_settings_button_type_title",
                summaryKey = "morphe_show_settings_button_type_summary"
            ),
            NonInteractivePreference(
                "morphe_toolbar_buttons_order",
                tag = "app.morphe.extension.youtube.settings.preference.NavigationButtonsOrderPreference",
                selectable = true
            )
        )

        PreferenceScreen.GENERAL.addPreferences(
            PreferenceScreenPreference(
                key = "morphe_toolbar_screen",
                sorting = Sorting.UNSORTED,
                preferences = toolbarPreferences
            )
        )

        ToolBarButtonFingerprint.let {
            val instructions = it.method.instructions.toList()
            val setShowAsActionIndex = instructions.indexOfFirst { instruction ->
                instruction.getReference<MethodReference>()?.name == "setShowAsAction"
            }
            val rendererField = instructions.drop(setShowAsActionIndex).first { instruction ->
                instruction.opcode == Opcode.IGET_OBJECT
            }.getReference<FieldReference>()!!
            val rendererType = rendererField.type

            it.classDef.methods.first { method -> MethodUtil.isConstructor(method) }.apply {
                val rendererRegister = parameterTypes.indexOfFirst { type -> type.toString() == rendererType } + 1
                val countIdsRegister = rendererRegister + 1
                check(parameterTypes[countIdsRegister - 1].toString() == "Ljava/util/List;") {
                    "Unknown parameters of the toolbar button"
                }
                addInstructions(
                    0,
                    """
                        invoke-static/range { p$rendererRegister .. p$rendererRegister }, $EXTENSION_CLASS->getToolbarButtonRenderer(Lcom/google/protobuf/MessageLite;)Lcom/google/protobuf/MessageLite;
                        move-result-object p$rendererRegister
                        check-cast p$rendererRegister, $rendererType
                        invoke-static/range { p$rendererRegister .. p$countIdsRegister }, $EXTENSION_CLASS->getToolbarButtonCountIds(Lcom/google/protobuf/MessageLite;Ljava/util/List;)Ljava/util/List;
                        move-result-object p$countIdsRegister
                    """
                )
            }

            ToolBarButtonOrderFingerprint.method.addFreeRegisters(1).first.apply {
                val returnIndex = indexOfFirstInstructionOrThrow(Opcode.RETURN)
                val orderRegister = getInstruction<OneRegisterInstruction>(returnIndex).registerA

                addInstructions(
                    returnIndex,
                    """
                        iget-object p0, p0, $rendererField
                        invoke-static { v$orderRegister, p0 }, $EXTENSION_CLASS->getToolbarButtonOrder(ILcom/google/protobuf/MessageLite;)I
                        move-result v$orderRegister
                    """
                )
            }
        }

        hookToolBar("$EXTENSION_CLASS->hideChatButton")
        hookToolBar("$EXTENSION_CLASS->hideCreateButton")
        hookToolBar("$EXTENSION_CLASS->hideNotificationButton")
        hookToolBar("$EXTENSION_CLASS->hideSearchButton")

        ToolbarCastMenuItemInitializeFingerprint.let {
            it.method.apply {
                val index = it.instructionMatches.last().index
                val menuItemRegister = getInstruction<FiveRegisterInstruction>(index).registerC

                addInstruction(
                    index,
                    "invoke-static { v$menuItemRegister }, $EXTENSION_CLASS->hideToolbarCastButton(Landroid/view/MenuItem;)V"
                )
            }
        }

        ToolbarCastMenuItemVisibilityFingerprint.let {
            it.method.apply {
                val index = it.instructionMatches.last().index
                val setVisibleInstruction = getInstruction<FiveRegisterInstruction>(index)
                val menuItemRegister = setVisibleInstruction.registerC
                val visibilityRegister = setVisibleInstruction.registerD

                addInstructions(
                    index,
                    """
                        invoke-static { v$menuItemRegister, v$visibilityRegister }, $EXTENSION_CLASS->hideToolbarCastButton(Landroid/view/MenuItem;Z)Z
                        move-result v$visibilityRegister
                    """
                )
            }
        }

        val castCompanionOverride = "$EXTENSION_CLASS->useCastCompanion(Z)Z"

        if (is_21_30_or_greater) {
            mapOf(
                ToolbarCastButtonAwarenessFeatureFlagFingerprint to 45759129L,
                ToolbarCastButtonAwarenessAlternateFeatureFlagFingerprint to 45758238L
            ).forEach { (fingerprint, flag) ->
                fingerprint.method.insertLiteralOverride(flag, castCompanionOverride)
            }

            ToolbarCastButtonViewFingerprint.method.insertLiteralOverride(45690090L, castCompanionOverride)

            ToolbarCastButtonConnectionFingerprint.matchAll().forEach {
                it.method.insertLiteralOverride(45690090L, castCompanionOverride)
            }

            MediaRouteButtonClickFingerprint.method.insertLiteralOverride(45673420L, castCompanionOverride)
            if (is_21_45_or_greater) {
                MediaRouteButtonClickFingerprint.method.insertLiteralOverride(45823676L, castCompanionOverride)
            }
        }

        if (is_21_45_or_greater) {
            val companionButtonClass = ToolbarCompanionButtonFingerprint.classDef
            val castButtonSelection = ToolbarCastButtonSelectionFingerprint.match()

            val getButtonMethod = castButtonSelection.instructionMatches.last().getMethodCalled()
            mutableClassDefBy(getButtonMethod.definingClass).addPatchInterface(
                TOOLBAR_BUTTON_PROVIDER_INTERFACE,
                "patch_getButton",
                getButtonMethod
            )

            castButtonSelection.method.apply {
                instructions.withIndex()
                    .filter { (_, instruction) -> instruction.opcode == Opcode.RETURN_OBJECT }
                    .map { (index, _) -> index }
                    .sortedDescending()
                    .forEach { returnIndex ->
                        val buttonRegister = getInstruction<OneRegisterInstruction>(returnIndex).registerA
                        val freeRegister = findFreeRegister(returnIndex, buttonRegister)

                        addInstructionsAtControlFlowLabel(
                            returnIndex,
                            """
                                instance-of v$freeRegister, v$buttonRegister, ${companionButtonClass.type}
                                if-eqz v$freeRegister, :cast_button
                                invoke-static { p0, v$buttonRegister }, $EXTENSION_CLASS->getToolbarCastButton(${TOOLBAR_BUTTON_PROVIDER_INTERFACE}Ljava/lang/Object;)Ljava/lang/Object;
                                move-result-object v$buttonRegister
                                check-cast v$buttonRegister, $returnType
                                :cast_button
                                nop
                            """
                        )
                    }
            }

            ToolbarCompanionButtonIdFingerprint.method.addInstructions(
                0,
                """
                    invoke-static { }, $EXTENSION_CLASS->getToolbarCompanionButtonId()I
                    move-result v0
                    return v0
                """
            )

            ToolbarMenuCreateFingerprint.method.addInstruction(
                0,
                "invoke-static/range { p3 .. p3 }, $EXTENSION_CLASS->addToolbarCompanionButton(Landroid/util/SparseArray;)V"
            )
        }

        MediaRouteButtonSetVisibilityFingerprint.let {
            it.method.addInstructions(
                0,
                """
                    invoke-static/range { p0 .. p1 }, $EXTENSION_CLASS->getToolbarCastButtonVisibility(Landroid/view/View;I)I
                    move-result p1
                """
            )

            it.classDef.apply {
                if (methods.any { method -> method.name == "setEnabled" }) {
                    throw PatchException("MediaRouteButton already overrides setEnabled")
                }
                addBridge(
                    "setEnabled", listOf("Z"), "V", 2,
                    """
                        invoke-static { p0, p1 }, $EXTENSION_CLASS->getToolbarCastButtonEnabled(Landroid/view/View;Z)Z
                        move-result p1
                        invoke-super { p0, p1 }, $superclass->setEnabled(Z)V
                        return-void
                    """,
                    AccessFlags.PUBLIC.value
                )
            }
        }

        OldSearchButtonVisibilityFingerprint.let {
            it.method.apply {
                val index = it.instructionMatches.first().index

                replaceInstruction(
                    index,
                    "invoke-static { ${fiveRegisters(index)} }, " +
                            "$EXTENSION_CLASS->hideOldSearchButton(Landroid/view/MenuItem;I)V"
                )
            }
        }

        SearchButtonsVisibilityFingerprint.let {
            it.method.apply {
                val index = it.instructionMatches[2].index

                replaceInstruction(
                    index,
                    "invoke-static { ${fiveRegisters(index)} }, " +
                            "$EXTENSION_CLASS->hideMicrophoneButton(Landroid/view/View;I)V"
                )
            }
        }

        SearchResultButtonVisibilityFingerprint.let {
            it.method.apply {
                val index = it.instructionMatches.last().index
                val register = getInstruction<FiveRegisterInstruction>(index).registerC

                addInstruction(
                    index + 1,
                    "invoke-static { v$register }, $EXTENSION_CLASS->" +
                            "hideMicrophoneButton(Landroid/view/View;)V"
                )
            }
        }

        hookToolBar("$EXTENSION_CLASS->setToolbarSettingsOnClickListener")

        SettingIntentFingerprint.let {
            it.classDef.apply {
                val parameters = when (it.method.parameters.size) {
                    0 -> ""
                    1 -> ", v0"
                    else -> throw PatchException("Unpexpected number of parameters")
                }
                addPatchInterface(
                    EXTENSION_SETTING_INTERFACE,
                    "patch_openYouTubeSettings",
                    """
                        const/4 v0, 0x0
                        invoke-virtual { p0 $parameters }, ${it.method}
                        return-void
                    """
                )

                methods.first { method ->
                    MethodUtil.isConstructor(method)
                }.apply {
                    val index = implementation!!.instructions.lastIndex

                    addInstruction(
                        index,
                        "invoke-static { p0 }, $EXTENSION_CLASS->setSettingsController($EXTENSION_SETTING_INTERFACE)V"
                    )
                }
            }
        }

        var topbarButtonRendererClass: String? = null

        TopBarRendererPrimaryFilterFingerprint.let {
            it.method.apply {
                val originalButtonRendererIndex = it.instructionMatches[2].index
                topbarButtonRendererClass = getInstruction<ReferenceInstruction>(originalButtonRendererIndex).reference.toString()

                val onClickListenerIndex = it.instructionMatches[3].index
                val onClickListenerRegister =
                    getInstruction<FiveRegisterInstruction>(onClickListenerIndex).registerC

                val copiedButtonRendererIndex = it.instructionMatches[4].index
                val copiedButtonRendererRegister =
                    getInstruction<OneRegisterInstruction>(copiedButtonRendererIndex).registerA

                addInstruction(
                    copiedButtonRendererIndex + 1,
                    "invoke-static { v$copiedButtonRendererRegister, v$onClickListenerRegister }, " +
                            $$"$$EXTENSION_CLASS->setSearchBarOnClickListener(Lcom/google/protobuf/MessageLite;Landroid/view/View$OnClickListener;)V"
                )
            }
        }

        GetGeneratedRegistryFingerprint.method.addInstructions(
            0,
            """
                invoke-static { }, Lcom/google/protobuf/ExtensionRegistryLite;->getGeneratedRegistry()Lcom/google/protobuf/ExtensionRegistryLite;
                move-result-object v0
                return-object v0
            """
        )

        parseByteArrayWithRegistryMethodRef.get()!!.let { parseMethod ->
            ParseWithRegistryFingerprint.method.addInstructions(
                0,
                """
                    check-cast p0, ${parseMethod.parameterTypes.first()}
                    invoke-static { p0, p1, p2 }, $parseMethod
                    move-result-object p0
                    check-cast p0, Lcom/google/protobuf/MessageLite;
                    return-object p0
                """
            )
        }

        TopBarRendererSecondaryFilterFingerprint.let {
            it.method.apply {
                var buttonsClass: String? = null
                val iteratorIndex = it.instructionMatches.first().index
                for (i in iteratorIndex until implementation!!.instructions.size) {
                    val instr = getInstruction(i)
                    if (instr.opcode == Opcode.CHECK_CAST) {
                        buttonsClass = (instr as ReferenceInstruction).reference.toString()
                        break
                    }
                }

                val protoListIndex = it.instructionMatches.first().index
                val protoListRegister = getInstruction<FiveRegisterInstruction>(protoListIndex).registerC
                val freeRegisters = getFreeRegisterProvider(protoListIndex, 2)
                val protoListFreeRegister = freeRegisters.getFreeRegister()
                val byteRegister = freeRegisters.getFreeRegister()

                addInstructionsWithLabels(
                    protoListIndex,
                    """
                        invoke-interface { v$protoListRegister }, ${immutableMethodRef.get()}
                        move-result v$protoListFreeRegister
                        
                        if-nez v$protoListFreeRegister, :immutable
                        
                        invoke-static { v$protoListRegister }, ${mutableCopyMethodRef.get()}
                        move-result-object v$protoListRegister
                        
                        invoke-static { v$protoListRegister }, $EXTENSION_CLASS->createToolbarSettingsButton(Ljava/util/List;)[B
                        move-result-object v$byteRegister
                        
                        invoke-static { v$protoListRegister }, $EXTENSION_CLASS->modifyToolbarButtons(Ljava/util/List;)V
                        
                        if-eqz v$byteRegister, :order

                        sget-object v$protoListFreeRegister, $buttonsClass->a:$buttonsClass
                        invoke-static { v$protoListFreeRegister, v$byteRegister }, ${parseByteArrayMethodRef.get()!!}
                        move-result-object v$protoListFreeRegister
                        check-cast v$protoListFreeRegister, $buttonsClass
                        
                        invoke-interface { v$protoListRegister, v$protoListFreeRegister }, Ljava/util/List;->add(Ljava/lang/Object;)Z

                        :order
                        invoke-static { v$protoListRegister }, $EXTENSION_CLASS->applyToolbarButtonsOrder(Ljava/util/List;)V

                        :immutable
                        nop
                    """
                )
            }
        }
    }

    finalize {
        PivotBarRendererListFingerprint.let {
            it.clearMatch()

            it.method.apply {
                val insertMatch = it.instructionMatches[2]
                val insertIndex = insertMatch.index
                val insertRegister =
                    getInstruction<TwoRegisterInstruction>(insertIndex).registerA

                val protoListBuilderMethod = Fingerprint(
                    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
                    returnType = insertMatch.fieldReference.type,
                    parameters = listOf("Ljava/util/Collection;")
                ).method

                addInstructions(
                    insertIndex,
                    """
                        invoke-static { v$insertRegister }, $EXTENSION_CLASS->getPivotBarRendererList(Ljava/util/List;)Ljava/util/List;
                        move-result-object v$insertRegister

                        invoke-static { v$insertRegister }, $protoListBuilderMethod
                        move-result-object v$insertRegister
                    """
                )

                if (is_21_35_or_greater) {
                    val iconType = PivotBarItemProtoFactoryFingerprint.method.parameterTypes[2].toString()
                    val iconTypeLookupMethod = Fingerprint(
                        definingClass = iconType,
                        isStatic = true,
                        returnType = iconType,
                        parameters = listOf("I")
                    ).originalMethod

                    val pivotBarItemOptionalType = PivotBarRendererFingerprint.method.returnType
                    val freeRegisters = getFreeRegisterProvider(insertIndex, 4)
                    val browseIdRegister = freeRegisters.getFreeRegister4Bit()
                    val labelRegister = freeRegisters.getFreeRegister4Bit()
                    val iconRegister = freeRegisters.getFreeRegister4Bit()
                    val iconOnlyRegister = freeRegisters.getFreeRegister4Bit()

                    addInstructionsWithLabels(
                        insertIndex,
                        """
                            invoke-static { v$insertRegister }, $EXTENSION_SUBSCRIPTIONS_CLASS->needsSubscriptionsPivotBarItem(Ljava/util/List;)Z
                            move-result v$browseIdRegister
                            if-eqz v$browseIdRegister, :skip_subscriptions

                            const-string v$browseIdRegister, "FEsubscriptions"
                            invoke-static { }, $EXTENSION_SUBSCRIPTIONS_CLASS->getSubscriptionsLabel()Ljava/lang/String;
                            move-result-object v$labelRegister
                            invoke-static { }, $EXTENSION_SUBSCRIPTIONS_CLASS->getSubscriptionsIconType()I
                            move-result v$iconRegister
                            invoke-static { v$iconRegister }, $iconTypeLookupMethod
                            move-result-object v$iconRegister
                            invoke-static { }, $EXTENSION_SUBSCRIPTIONS_CLASS->isSubscriptionsIconOnly()Z
                            move-result v$iconOnlyRegister
                            invoke-static { v$browseIdRegister, v$labelRegister, v$iconRegister, v$iconOnlyRegister }, ${PivotBarItemProtoFactoryFingerprint.method}
                            move-result-object v$browseIdRegister
                            invoke-static { v$browseIdRegister }, ${PivotBarRendererFingerprint.method}
                            move-result-object v$browseIdRegister
                            const/4 v$labelRegister, 0x0
                            invoke-virtual { v$browseIdRegister, v$labelRegister }, $pivotBarItemOptionalType->orElse(Ljava/lang/Object;)Ljava/lang/Object;
                            move-result-object v$browseIdRegister

                            invoke-static { v$insertRegister, v$browseIdRegister }, $EXTENSION_SUBSCRIPTIONS_CLASS->addSubscriptionsPivotBarItem(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;
                            move-result-object v$insertRegister
                            :skip_subscriptions
                            nop
                        """
                    )
                }
            }
        }
    }
}
