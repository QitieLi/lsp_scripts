package com.qitie.all_video_hook;

import android.app.Activity;
import android.app.AndroidAppHelper;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.media.MediaCodec;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "VIDEO_HOOK";
    private static volatile String currentActivity = "unknown";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {

        String pkg = lpparam.packageName;
        XposedBridge.log("package name: " + pkg);

        //sdcard下有 zmkm文件夹，则都不hook
        if (isZmkm()) {
            return;
        }

        /**
         * 禁用app
         * 禁止安装和卸载
         */
        if ("android".equals(pkg)) {
            blockAppProcess(lpparam);
            return;
        }

        if ("com.ximalaya.ting.android".equals(pkg)
            ||"com.tencent.qqmusic".equals(pkg)
            ||"com.aliyun.tongyi".equals(pkg)
        ) {
            blockApp(lpparam);
        }

        //禁止web view
        if (!"android".equals(pkg)) {
            hookAllWebView(lpparam);
        }

        // --- 喜马拉雅点击拦截 ---
        if ("com.ximalaya.ting.android".equals(pkg)) {
            hookXimalaya();
        }

        // --- 千问 ---
        if ("com.aliyun.tongyi".equals(pkg)) {
            hookQianWen(lpparam);
        }

        //阻止视频方案
        if ("com.miui.mediaviewer".equals(pkg)) {
            // --- 禁止miui系统自带视频播放 ---
            hookSystemVideo(lpparam);
        } else if ("com.motorola.cn.gallery".equals(pkg)) {
            // 禁止moto相册视频播放
            hookMotoGallery(lpparam);
        } else if ("com.tencent.mm".equals(pkg)) {
            // --- 禁止微信视频 ---
            hookWXVideo(lpparam);
        } else if ("com.ximalaya.ting.android".equals(pkg) /*喜马拉雅*/) {
            hookMediaCodecStart(lpparam);
        } else if ("com.tencent.qqmusic".equals(pkg)) {
            // QQ音乐
            hookMediaCodecRender(lpparam);
        } else if (!"android".equals(pkg)) {
            // 其他，尽量不要走这个，感觉不稳
            // 但现在千问走这个 todo 以后再说
            hookSurfaceTextureListener(lpparam);
        }
    }

    /**
     * 相册和文件夹禁止视频播放
     */
    private void hookSystemVideo(XC_LoadPackage.LoadPackageParam lpparam) {

        try {

            XposedHelpers.findAndHookMethod(
                    "android.app.Activity",
                    lpparam.classLoader,
                    "onResume",
                    new XC_MethodHook() {

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {

                            Activity act = (Activity) param.thisObject;

                            // 👉 弹提示
                            Toast.makeText(act, "视频不可播放", Toast.LENGTH_SHORT).show();

                            // 👉 关闭当前播放页
                            act.finish();
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }

    private void hookWXVideo(XC_LoadPackage.LoadPackageParam lpparam) {

        Log.d(TAG, "wx hook");
        // 1. 记录当前 Activity
        // =========================
        XposedHelpers.findAndHookMethod(
                Activity.class,
                "onResume",
                new XC_MethodHook() {

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {

                        Activity act = (Activity) param.thisObject;
                        currentActivity = act.getClass().getName();

                        Log.d(TAG, "Activity = " + currentActivity);
                    }
                }
        );

        // =========================
        // 2. Hook MediaCodec 输出帧
        // =========================
        XposedHelpers.findAndHookMethod(
                MediaCodec.class,
                "releaseOutputBuffer",
                int.class,
                boolean.class,
                new XC_MethodHook() {

                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {

                        String act = currentActivity;

                        // 👉 朋友圈放行
                        if (act != null && act.contains("com.tencent.mm.plugin.sns")) {
                            return;
                        }

                        // 👉 其他视频强制黑屏
                        param.args[1] = false;
                    }
                }
        );
    }

    /**
     * 喜马拉雅点击拦截（Frida逻辑改写）
     */
    private void hookXimalaya() {

        XposedBridge.log("Ximalaya click hook enabled");

        try {

            XposedHelpers.findAndHookMethod(
                    View.class,
                    "performClick",
                    new XC_MethodHook() {

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {

                            try {

                                View view = (View) param.thisObject;
                                String clsName = view.getClass().getName();
                                Context context = view.getContext();

//                                XposedBridge.log("点击 view: " + clsName);

                                // CommentAnimationViewV2
                                if (clsName.contains("CommentAnimationViewV2")) {
                                    showToast(context, "LYY 不要乱点!");
                                    param.setResult(false);
                                    return;
                                }

                                // RedDotTextView
                                if ("com.astuetz.RedDotTextView".equals(clsName)) {

                                    if (view instanceof TextView) {

                                        TextView tv = (TextView) view;
                                        CharSequence textObj = tv.getText();

                                        if (textObj != null) {

                                            String str = textObj.toString().trim();

                                            if ("直播".equals(str)) {
                                                param.setResult(false);
                                                return;
                                            }
                                        }
                                    }
                                }

                                // 普通 TextView
                                if (view instanceof TextView) {

                                    TextView tv = (TextView) view;
                                    CharSequence textObj = tv.getText();

                                    if (textObj != null) {

                                        String str = textObj.toString().trim();

                                        if (str.length() > 1000) {
                                            XposedBridge.log("Text 太长，忽略");
                                            return;
                                        }

                                        XposedBridge.log("TextView 点击: " + str);

                                        if (str.startsWith("评价")) {
                                            showToast(context, "LYY 不要乱点！");
                                            param.setResult(false);
                                        }
                                    }
                                }

                            } catch (Throwable e) {
                                XposedBridge.log("click hook error: " + e);
                            }
                        }
                    });

        } catch (Throwable e) {
            XposedBridge.log("hookXimalaya error: " + e);
        }
    }

    /**
     * android.media.MediaCodec.start 黑屏
     */
    private void hookMediaCodecStart(XC_LoadPackage.LoadPackageParam lpparam) {

        try {
            XposedHelpers.findAndHookMethod(
                    "android.media.MediaCodec",
                    lpparam.classLoader,
                    "start",
                    new XC_MethodHook() {

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {

                            XposedBridge.log("BLOCK MediaCodec.start");
                            //跟踪堆栈用
//                            XposedBridge.log(Log.getStackTraceString(new Throwable()));
                            // 假装 start 成功
                            param.setResult(null);
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }

    /**
     * android.media.MediaCodec render黑屏
     * @param lpparam
     */
    private void hookMediaCodecRender(XC_LoadPackage.LoadPackageParam lpparam) {

        try {
            XposedHelpers.findAndHookMethod(
                    "android.media.MediaCodec",
                    lpparam.classLoader,
                    "releaseOutputBuffer",
                    int.class,
                    boolean.class,
                    new XC_MethodHook() {

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {

                            boolean render = (boolean) param.args[1];

                            if (render) {
//                                XposedBridge.log("BLOCK VIDEO FRAME");
                                // 阻止渲染
                                param.args[1] = false;
                            }
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }

    /**
     * 通用视频黑屏方案
     */
    private void hookSurfaceTextureListener(XC_LoadPackage.LoadPackageParam lpparam) {

        try {
            XposedHelpers.findAndHookMethod(
                    "android.view.TextureView",
                    lpparam.classLoader,
                    "setSurfaceTextureListener",
                    android.view.TextureView.SurfaceTextureListener.class,
                    new XC_MethodHook() {

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {

                            TextureView view = (TextureView) param.thisObject;

                            Context ctx = view.getContext();

                            view.setAlpha(0f);   // 直接透明
                        }
                    });
        } catch (Throwable ignored) {}
    }

    //隐藏千问上的一些ai视频相关按钮
    private void hookQianWen(XC_LoadPackage.LoadPackageParam lpparam) {
        // Hook Activity onResume，全局监听页面显示
        XposedBridge.hookAllMethods(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {

                Activity activity = (Activity) param.thisObject;

                // 延迟 800ms，避免布局没完全加载
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
                        hideButtonsRecursive(decor);
                    } catch (Throwable t) {
                        XposedBridge.log("Error hiding AI buttons: " + t);
                    }
                }, 800);
            }
        });

        /* 是 UC 自己实现的 TwoSideDrawerViewPager 禁止抽屉左滑到ai创作*/
        XposedHelpers.findAndHookMethod(
                "com.ucpro.chat_native.slide.viewpager.TwoSideDrawerViewPager",
                lpparam.classLoader,
                "onInterceptTouchEvent",
                MotionEvent.class,
                new XC_MethodHook() {

                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {

                        MotionEvent ev = (MotionEvent) param.args[0];

                        if (ev.getAction() == MotionEvent.ACTION_MOVE) {

                            XposedBridge.log("Block TwoSideDrawerViewPager swipe");

                            param.setResult(false);
                        }
                    }
                });
    }

    // 递归遍历 View 树
    private void hideButtonsRecursive(ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);

            // 1. 隐藏右上角图标按钮
            if (child.getClass().getName().contains("QWTitleRightDotImageView")) {
                child.setVisibility(View.GONE);
                XposedBridge.log("Right top AI icon hidden!");
            }

            // 2. 隐藏文字为 "AI生图" 的按钮及父布局
            if (child instanceof TextView) {
                CharSequence text = ((TextView) child).getText();
                if (text != null && (text.toString().contains("AI生图") || text.toString().contains("AI生视频"))) {
                    child.setVisibility(View.GONE);

                    View p = (View) child.getParent();
                    if (p != null) { p.setVisibility(View.GONE); }

                    View gp = p != null ? (View) p.getParent() : null;
                    if (gp != null) { gp.setVisibility(View.GONE); }

                    XposedBridge.log("Hidden button: " + text);
                }
            }

            // 递归处理子 View
            if (child instanceof ViewGroup) {
                hideButtonsRecursive((ViewGroup) child);
            }
        }
    }

    private void hookAllWebView(XC_LoadPackage.LoadPackageParam lpparam) {
        // Hook ViewGroup.addView(View)
        XC_MethodHook addViewHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {

                View v = (View) param.args[0];
                if (v == null) return;

                String cls = v.getClass().getName();

                // 阻止所有已知 WebView 内核
                if (cls.contains("chromium.android_webview") // 系统 / UC Chromium WebView
                        || cls.contains("x5.webview")           // 腾讯 X5
                        || cls.contains("crosswalk")           // Crosswalk
                        || cls.toLowerCase().contains("webview")) { // 普通 WebView

//                    XposedBridge.log("Blocked WebView -> " + cls);

                    param.setResult(null); // 不允许加入布局
                }
            }
        };

        // Hook addView(View)
        XposedHelpers.findAndHookMethod(
                "android.view.ViewGroup",
                lpparam.classLoader,
                "addView",
                View.class,
                addViewHook
        );

        // Hook addView(View,int,LayoutParams) 可能被部分 WebView 使用
        XposedHelpers.findAndHookMethod(
                "android.view.ViewGroup",
                lpparam.classLoader,
                "addView",
                View.class,
                int.class,
                ViewGroup.LayoutParams.class,
                addViewHook
        );
    }

    private void hookMotoGallery(XC_LoadPackage.LoadPackageParam lpparam) {

        try {
            // 拦截点击
            XposedHelpers.findAndHookMethod(
                    View.class,
                    "performClick",
                    new XC_MethodHook() {

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {

                            View view = (View) param.thisObject;

                            if (hasEditText(view)) {

                                de.robv.android.xposed.XposedBridge.log("BLOCK edit click");

                                param.setResult(false);

                                showToast(AndroidAppHelper.currentApplication(), "禁止视频播放");
                            }
                        }
                    }
            );

            // 阻止视频播放
            XposedHelpers.findAndHookMethod(
                    MediaPlayer.class,
                    "start",
                    new XC_MethodHook() {

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {

                            de.robv.android.xposed.XposedBridge.log(
                                    "BLOCK MediaPlayer.start -> prevent video playback"
                            );

                            param.setResult(null);

                            showToast(AndroidAppHelper.currentApplication(), "禁止视频播放");
                        }
                    }
            );
        } catch (Throwable ignored) {}
    }


    private void blockApp(XC_LoadPackage.LoadPackageParam lpparam) {
        XposedHelpers.findAndHookMethod(
                Application.class,
                "onCreate",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {

                        PackageInfo info = lpparam.appInfo != null
                                ? AndroidAppHelper.currentApplication()
                                .getPackageManager()
                                .getPackageInfo(lpparam.packageName, 0)
                                : null;

//                        XposedBridge.log("version " + info.packageName + " " + info.versionName);

                        if (info == null || !(
                                ("com.ximalaya.ting.android".equals(info.packageName) && "9.4.56.3".equals(info.versionName))
                            || ("com.aliyun.tongyi".equals(info.packageName) && "6.5.2.2822".equals(info.versionName))
                            || ("com.tencent.qqmusic".equals(info.packageName) && "20.2.0.8".equals(info.versionName))
                        )) {
                            Application app = (Application) param.thisObject;
                            Toast.makeText(app,
                                    "此 App 版本 已被禁止运行",
                                    Toast.LENGTH_SHORT).show();
                            android.os.Process.killProcess(android.os.Process.myPid());
                        }
                    }
                }
        );
    }

    /**
     * 禁用app 和 禁止安装卸载应用
     */
    private void blockAppProcess(XC_LoadPackage.LoadPackageParam lpparam) {

        Class<?> cls = XposedHelpers.findClass(
                "android.os.Process",
                lpparam.classLoader
        );

        XposedBridge.hookAllMethods(cls, "start", new XC_MethodHook() {

            @Override
            protected void beforeHookedMethod(MethodHookParam param) {

                XposedBridge.log("isZmkm = " + isZmkm());

                if (!isZmkm()) {
                    String packageName  = (String) param.args[1];
                    if ("com.lenovo.leos.appstore".equals(packageName)
                            ||"com.zui.browser".equals(packageName)
                            ||"bin.mt.plus.canary".equals(packageName)
                            ||"me.weishu.kernelsu".equals(packageName)
                            //禁用应用安装和卸载
                            ||"com.android.packageinstaller".equals(packageName)
                            //禁止lsp管理器
                            ||"org.lsposed.manager".equals(packageName)
                    ) {
                        XposedBridge.log("BLOCK Process.start -> " +  packageName);
                        param.setResult(null);
                    }
                }
            }
        });
    }


    private boolean hasEditText(View view) {

        try {
            if (view instanceof TextView) {
                CharSequence text = ((TextView) view).getText();
                if (text != null && text.toString().contains("编辑")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        try {
            if (view instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) view;

                for (int i = 0; i < vg.getChildCount(); i++) {
                    if (hasEditText(vg.getChildAt(i))) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}

        return false;
    }

    /**
     * Toast
     */
    private void showToast(Context context, String msg) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
    }

    /**
     * 芝麻开门
     * @return
     */
    public static boolean isZmkm() {
        try {
            //应用层读这个目录
            File dir1 = new File("/storage/emulated/0/zmkm");
            //系统层只能读这个，但文件和上面是一个
            File dir2 = new File("/data/media/0/zmkm");

            boolean exists = (dir1.exists() && dir1.isDirectory())
                    || (dir2.exists() && dir2.isDirectory());

            XposedBridge.log("zmkm exists = " + exists);
            return exists;
        } catch (Throwable e) {
            XposedBridge.log(e);
        }
        return false;
    }


}