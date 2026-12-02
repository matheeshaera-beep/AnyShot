package com.anyshot.xposed

import android.view.View
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Optional, strictly defensive LSPosed hook scoped ONLY to com.android.systemui.
 *
 * Completely inert on non-rooted / non-LSPosed devices. When enabled in LSPosed,
 * hides the visual SystemUI screenshot preview shelf while letting ImageExporter
 * save the screenshot to MediaStore normally so AnyShot's Liquid Glass bar appears
 * with zero stock popup flash.
 */
class SystemUiScreenshotHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != "com.android.systemui") return

        val cl = lpparam.classLoader ?: return

        // Android 14–16 Pixel / AOSP ScreenshotShelfViewProxy (modern shelf UI)
        val shelfProxyCandidates = listOf(
            "com.android.systemui.screenshot.ScreenshotShelfViewProxy",
            "com.android.systemui.screenshot.ScreenshotViewProxy"
        )
        for (className in shelfProxyCandidates) {
            runCatching {
                val cls = XposedHelpers.findClassIfExists(className, cl) ?: return@runCatching
                val viewHideHook = object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching {
                            val proxy = param.thisObject ?: return
                            val viewField = proxy.javaClass.declaredFields.firstOrNull {
                                View::class.java.isAssignableFrom(it.type)
                            }
                            if (viewField != null) {
                                viewField.isAccessible = true
                                (viewField.get(proxy) as? View)?.apply {
                                    visibility = View.GONE
                                    alpha = 0f
                                }
                            }
                        }
                    }
                }
                XposedBridge.hookAllMethods(cls, "prepareEntranceAnimation", viewHideHook)
                XposedBridge.hookAllMethods(cls, "createScreenshotDropInAnimation", viewHideHook)
            }
        }

        // Legacy / fallback ScreenshotController window attach
        runCatching {
            val controllerCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.screenshot.ScreenshotController",
                cl
            ) ?: return@runCatching
            XposedBridge.hookAllMethods(
                controllerCls,
                "attachWindow",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching {
                            val ctrl = param.thisObject ?: return
                            val windowField = ctrl.javaClass.declaredFields.firstOrNull {
                                it.name.contains("mWindow", ignoreCase = true) ||
                                    it.name.contains("window", ignoreCase = true)
                            } ?: return
                            windowField.isAccessible = true
                            val win = windowField.get(ctrl) as? android.view.Window ?: return
                            win.decorView.visibility = View.GONE
                            win.decorView.alpha = 0f
                        }
                    }
                }
            )
        }
    }
}
