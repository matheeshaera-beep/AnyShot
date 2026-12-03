package com.anyshot.xposed

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.Window
import android.view.WindowManager
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.UUID
import java.util.concurrent.Executor
import java.util.function.Consumer

/**
 * Bundled LSPosed / Xposed hook for SystemUI (com.android.systemui) and AnyShot self-check.
 *
 * - Android 15–16: Hooks TakeScreenshotExecutorImpl#dispatchToController and replaces
 *   param.args[0] with the instance's headlessScreenshotHandler so screenshots save via
 *   AOSP's HeadlessScreenshotHandler with zero ScreenshotWindow flash.
 * - Android 17+ (where headlessScreenshotHandler was removed from TakeScreenshotExecutorImpl):
 *   Hooks ScreenshotController#handleScreenshot directly and routes through
 *   saveScreenshotInBackground(...) + finishDismiss() with zero ScreenshotWindow attachment.
 * - Android 14 fallback: Hooks ScreenshotController#attachWindow to keep the window hidden
 *   and non-focusable.
 * - Self-hook: In AnyShot's process, hooks XposedHookStatus#isHookActive to return true so
 *   AnyShot can skip redundant Accessibility popup sweeps.
 */
class SystemUiScreenshotHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when (lpparam.packageName) {
            ANYSHOT_PACKAGE, ANYSHOT_DEBUG_PACKAGE -> hookSelfStatus(lpparam)
            SYSTEM_UI_PACKAGE -> hookSystemUi(lpparam)
        }
    }

    private fun hookSelfStatus(lpparam: XC_LoadPackage.LoadPackageParam) {
        try {
            XposedHelpers.findAndHookMethod(
                XposedHookStatus::class.java.name,
                lpparam.classLoader,
                "isHookActive",
                XC_MethodReplacement.returnConstant(true)
            )
            XposedBridge.log("$TAG: self-hook active for ${lpparam.packageName} (XposedHookStatus)")
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: failed to hook XposedHookStatus#isHookActive for ${lpparam.packageName}: ${t.message}")
            XposedBridge.log(t)
        }
    }

    private fun hookSystemUi(lpparam: XC_LoadPackage.LoadPackageParam) {
        val classLoader = lpparam.classLoader

        // Tier 1 (Android 15–16): TakeScreenshotExecutorImpl#dispatchToController + headlessScreenshotHandler
        if (hookTakeScreenshotExecutor(classLoader)) {
            return
        }

        // Tier 2 (Android 17+): ScreenshotController#handleScreenshot -> headless saveScreenshotInBackground
        if (hookAndroid17HeadlessController(classLoader)) {
            return
        }

        // Tier 3 (Android 14 fallback): ScreenshotController#attachWindow
        if (!hookAndroid14Controller(classLoader)) {
            XposedBridge.log("$TAG: no compatible SystemUI screenshot hook attached")
        }
    }

    private fun hookTakeScreenshotExecutor(classLoader: ClassLoader): Boolean {
        val executorClass = try {
            XposedHelpers.findClassIfExists(TAKE_SCREENSHOT_EXECUTOR_IMPL, classLoader)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: error looking up $TAKE_SCREENSHOT_EXECUTOR_IMPL: ${t.message}")
            XposedBridge.log(t)
            return false
        } ?: return false

        // Only attach Tier 1 if headlessScreenshotHandler field actually exists (Android 15–16)
        val hasHeadlessField = hasFieldInHierarchy(executorClass, HEADLESS_HANDLER_FIELD)
        if (!hasHeadlessField) {
            XposedBridge.log("$TAG: $TAKE_SCREENSHOT_EXECUTOR_IMPL has no $HEADLESS_HANDLER_FIELD (Android 17+); using ScreenshotController headless hook")
            return false
        }

        return try {
            val unhooks = XposedBridge.hookAllMethods(
                executorClass,
                DISPATCH_TO_CONTROLLER_METHOD,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val executor = param.thisObject ?: return
                            val args = param.args ?: return
                            if (args.isEmpty()) return

                            val headlessHandler = XposedHelpers.getObjectField(
                                executor,
                                HEADLESS_HANDLER_FIELD
                            )
                            if (headlessHandler != null) {
                                args[0] = headlessHandler
                            } else {
                                XposedBridge.log("$TAG: $HEADLESS_HANDLER_FIELD was null in $DISPATCH_TO_CONTROLLER_METHOD")
                            }
                        } catch (t: Throwable) {
                            XposedBridge.log("$TAG: error in $DISPATCH_TO_CONTROLLER_METHOD beforeHookedMethod")
                            XposedBridge.log(t)
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        notifyAnyShotSaved(resolveContextField(param.thisObject), null)
                    }
                }
            )
                            if (unhooks.isNotEmpty()) {
                XposedBridge.log("$TAG: hooked $TAKE_SCREENSHOT_EXECUTOR_IMPL#$DISPATCH_TO_CONTROLLER_METHOD (${unhooks.size} method(s))")
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: failed to hook $TAKE_SCREENSHOT_EXECUTOR_IMPL#$DISPATCH_TO_CONTROLLER_METHOD")
            XposedBridge.log(t)
            false
        }
    }

    private fun hookAndroid17HeadlessController(classLoader: ClassLoader): Boolean {
        val controllerClass = try {
            XposedHelpers.findClassIfExists(SCREENSHOT_CONTROLLER, classLoader)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: error looking up $SCREENSHOT_CONTROLLER: ${t.message}")
            XposedBridge.log(t)
            return false
        } ?: return false

        val saveMethod = controllerClass.declaredMethods.firstOrNull {
            it.name == "saveScreenshotInBackground" && it.parameterTypes.size == 4
        } ?: return false
        saveMethod.isAccessible = true

        val finishDismissMethod = controllerClass.declaredMethods.firstOrNull {
            it.name == "finishDismiss" && it.parameterTypes.isEmpty()
        }?.apply { isAccessible = true }

        return try {
            val unhooks = XposedBridge.hookAllMethods(
                controllerClass,
                "handleScreenshot",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val controller = param.thisObject ?: return
                            val args = param.args ?: return
                            if (args.size < 3) return

                            val screenshotData = args[0] ?: return
                            val finisher = args[1]
                            val requestCallback = args[2]

                            // Only bypass UI when ScreenshotData already contains the captured bitmap
                            val bitmap = try {
                                XposedHelpers.getObjectField(screenshotData, "bitmap")
                            } catch (_: Throwable) {
                                null
                            } ?: return

                            // Register requestCallback so finishDismiss() sends completion reply cleanly
                            if (requestCallback != null) {
                                try {
                                    @Suppress("UNCHECKED_CAST")
                                    val callbacks = XposedHelpers.getObjectField(
                                        controller,
                                        "currentRequestCallbacks"
                                    ) as? MutableList<Any>
                                    callbacks?.add(requestCallback)
                                } catch (_: Throwable) {
                                }
                            }

                            val mainExecutor = try {
                                XposedHelpers.getObjectField(controller, "mainExecutor") as? Executor
                            } catch (_: Throwable) {
                                null
                            }

                            val onSaved = Consumer<Any?> { savedResult ->
                                val savedUri = savedResult?.let {
                                    try {
                                        XposedHelpers.getObjectField(it, "uri") as? Uri
                                    } catch (_: Throwable) {
                                        null
                                    }
                                }
                                notifyAnyShotSaved(resolveContextField(controller), savedUri)
                                val finishAction = Runnable {
                                    try {
                                        finishDismissMethod?.invoke(controller)
                                    } catch (t: Throwable) {
                                        XposedBridge.log("$TAG: finishDismiss error: ${t.message}")
                                    }
                                }
                                if (mainExecutor != null) {
                                    mainExecutor.execute(finishAction)
                                } else {
                                    finishAction.run()
                                }
                            }

                            saveMethod.invoke(
                                controller,
                                screenshotData,
                                UUID.randomUUID(),
                                finisher,
                                onSaved
                            )
                            // Skip original handleScreenshot completely: zero ScreenshotWindow, zero flash!
                            param.result = null
                        } catch (t: Throwable) {
                            XposedBridge.log("$TAG: error in handleScreenshot headless bypass; falling back to default")
                            XposedBridge.log(t)
                        }
                    }
                }
            )
            if (unhooks.isNotEmpty()) {
                XposedBridge.log("$TAG: hooked $SCREENSHOT_CONTROLLER#handleScreenshot for Android 17 headless save (${unhooks.size} method(s))")
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: failed to hook $SCREENSHOT_CONTROLLER#handleScreenshot")
            XposedBridge.log(t)
            false
        }
    }

    private fun hookAndroid14Controller(classLoader: ClassLoader): Boolean {
        val controllerClass = try {
            XposedHelpers.findClassIfExists(SCREENSHOT_CONTROLLER, classLoader)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: error looking up $SCREENSHOT_CONTROLLER: ${t.message}")
            XposedBridge.log(t)
            return false
        } ?: return false

        return try {
            val unhooks = XposedBridge.hookAllMethods(
                controllerClass,
                ATTACH_WINDOW_METHOD,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        hideControllerWindow(param.thisObject)
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        hideControllerWindow(param.thisObject)
                    }
                }
            )
            if (unhooks.isNotEmpty()) {
                XposedBridge.log("$TAG: hooked $SCREENSHOT_CONTROLLER#$ATTACH_WINDOW_METHOD fallback (${unhooks.size} method(s))")
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: failed to hook $SCREENSHOT_CONTROLLER#$ATTACH_WINDOW_METHOD")
            XposedBridge.log(t)
            false
        }
    }

    private fun hideControllerWindow(controller: Any?) {
        if (controller == null) return
        try {
            val window = resolveControllerWindow(controller) ?: return
            window.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            )
            val decorView = window.decorView
            decorView.visibility = View.GONE
            decorView.alpha = 0f
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: error hiding ScreenshotController window")
            XposedBridge.log(t)
        }
    }

    private fun resolveControllerWindow(controller: Any): Window? {
        try {
            val window = XposedHelpers.getObjectField(controller, "mWindow") as? Window
            if (window != null) return window
        } catch (_: Throwable) {
        }

        var current: Class<*>? = controller.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Window::class.java.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    val value = field.get(controller) as? Window
                    if (value != null) return value
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun resolveContextField(target: Any?): Context? {
        if (target == null) return null
        for (name in arrayOf("context", "mContext")) {
            try {
                val value = XposedHelpers.getObjectField(target, name) as? Context
                if (value != null) return value
            } catch (_: Throwable) {
            }
        }
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Context::class.java.isAssignableFrom(field.type)) {
                    try {
                        field.isAccessible = true
                        val value = field.get(target) as? Context
                        if (value != null) return value
                    } catch (_: Throwable) {
                    }
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun notifyAnyShotSaved(context: Context?, savedUri: Uri?) {
        val ctx = context?.applicationContext ?: context ?: return
        val pm = ctx.packageManager
        for (pkg in arrayOf(ANYSHOT_PACKAGE, ANYSHOT_DEBUG_PACKAGE)) {
            try {
                pm.getPackageInfo(pkg, 0)
            } catch (_: Throwable) {
                continue
            }
            try {
                val intent = Intent(ACTION_HOOK_SCREENSHOT_SAVED).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    if (savedUri != null) {
                        putExtra(EXTRA_HOOK_HINT_URI, savedUri.toString())
                    }
                }
                ctx.sendBroadcast(intent)
            } catch (t: Throwable) {
                XposedBridge.log("$TAG: failed to notify $pkg: ${t.message}")
            }
        }
    }

    private fun hasFieldInHierarchy(clazz: Class<*>, fieldName: String): Boolean {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            if (current.declaredFields.any { it.name == fieldName }) return true
            current = current.superclass
        }
        return false
    }

    companion object {
        private const val TAG = "AnyShotHook"
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val ANYSHOT_PACKAGE = "com.anyshot.app"
        private const val ANYSHOT_DEBUG_PACKAGE = "com.anyshot.app.debug"
        private const val ACTION_HOOK_SCREENSHOT_SAVED = "com.anyshot.app.action.HOOK_SCREENSHOT_SAVED"
        private const val EXTRA_HOOK_HINT_URI = "extra_hook_hint_uri"
        private const val TAKE_SCREENSHOT_EXECUTOR_IMPL =
            "com.android.systemui.screenshot.TakeScreenshotExecutorImpl"
        private const val DISPATCH_TO_CONTROLLER_METHOD = "dispatchToController"
        private const val HEADLESS_HANDLER_FIELD = "headlessScreenshotHandler"
        private const val SCREENSHOT_CONTROLLER =
            "com.android.systemui.screenshot.ScreenshotController"
        private const val ATTACH_WINDOW_METHOD = "attachWindow"
    }
}
