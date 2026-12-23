package com.loglens.desktop;

import com.loglens.core.Json;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Lazy, reflection-based cross-platform JetBrains Runtime (JBR-JCEF) bridge.
 * - Zero Chromium process overhead until the user actually opens a DevTools tab.
 * - Seeds Chromium DevTools preferences (Chinese UI, synced Light/Dark theme, spacious Screencast split).
 * - Supports live JS execution & onLoadEnd callbacks for dynamic theme / layout syncing.
 */
final class JcefRuntime {
    static final class BrowserHandle {
        private final Object cefBrowser;
        private final Component uiComponent;
        private final Class<?> cefBrowserIfc;
        private final int browserId;
        private volatile boolean visible = true;
        private boolean closed;

        BrowserHandle(Object cefBrowser, Component uiComponent, Class<?> cefBrowserIfc, int browserId) {
            this.cefBrowser = cefBrowser;
            this.uiComponent = uiComponent;
            this.cefBrowserIfc = cefBrowserIfc;
            this.browserId = browserId;
        }

        Component component() {
            return uiComponent;
        }

        boolean isVisible() {
            return visible && !closed;
        }

        void setFocus(boolean focus) {
            if (closed || cefBrowser == null) return;
            try {
                cefBrowserIfc.getMethod("setFocus", boolean.class).invoke(cefBrowser, focus);
            } catch (Throwable ignored) {
            }
        }

        void loadURL(String url) {
            if (closed || cefBrowser == null) return;
            try {
                cefBrowserIfc.getMethod("loadURL", String.class).invoke(cefBrowser, url);
            } catch (Throwable ignored) {
            }
        }

        void reload() {
            if (closed || cefBrowser == null) return;
            try {
                cefBrowserIfc.getMethod("reloadIgnoreCache").invoke(cefBrowser);
            } catch (Throwable ignored) {
            }
        }

        void goBack() {
            if (closed || cefBrowser == null) return;
            try {
                cefBrowserIfc.getMethod("goBack").invoke(cefBrowser);
            } catch (Throwable ignored) {
            }
        }

        void goForward() {
            if (closed || cefBrowser == null) return;
            try {
                cefBrowserIfc.getMethod("goForward").invoke(cefBrowser);
            } catch (Throwable ignored) {
            }
        }

        String getURL() {
            if (closed || cefBrowser == null) return "";
            try {
                Object url = cefBrowserIfc.getMethod("getURL").invoke(cefBrowser);
                return url == null ? "" : url.toString();
            } catch (Throwable ignored) {
                return "";
            }
        }

        void getSource(Consumer<String> callback) {
            if (closed || cefBrowser == null || callback == null) return;
            try {
                Class<?> visitorIfc = Class.forName("org.cef.callback.CefStringVisitor");
                Object proxy = Proxy.newProxyInstance(visitorIfc.getClassLoader(), new Class<?>[]{visitorIfc}, (p, method, args) -> {
                    if ("visit".equals(method.getName()) && args != null && args.length >= 1) {
                        callback.accept(args[0] == null ? "" : args[0].toString());
                    }
                    return null;
                });
                cefBrowserIfc.getMethod("getSource", visitorIfc).invoke(cefBrowser, proxy);
            } catch (Throwable ignored) {
                callback.accept("");
            }
        }

        void getText(Consumer<String> callback) {
            if (closed || cefBrowser == null || callback == null) return;
            try {
                Class<?> visitorIfc = Class.forName("org.cef.callback.CefStringVisitor");
                Object proxy = Proxy.newProxyInstance(visitorIfc.getClassLoader(), new Class<?>[]{visitorIfc}, (p, method, args) -> {
                    if ("visit".equals(method.getName()) && args != null && args.length >= 1) {
                        callback.accept(args[0] == null ? "" : args[0].toString());
                    }
                    return null;
                });
                cefBrowserIfc.getMethod("getText", visitorIfc).invoke(cefBrowser, proxy);
            } catch (Throwable ignored) {
                callback.accept("");
            }
        }

        void executeJavaScript(String js) {
            if (closed || cefBrowser == null || js == null || js.isEmpty()) return;
            try {
                cefBrowserIfc.getMethod("executeJavaScript", String.class, String.class, int.class)
                    .invoke(cefBrowser, js, "loglens-devtools-init", 1);
            } catch (Throwable ignored) {
            }
        }

        void setWindowVisibility(boolean visible) {
            if (closed || cefBrowser == null) return;
            this.visible = visible;
            try {
                if (!visible) {
                    setFocus(false);
                    cefBrowserIfc.getMethod("setWindowVisibility", boolean.class).invoke(cefBrowser, false);
                    if (uiComponent != null) {
                        uiComponent.setFocusable(false);
                        uiComponent.setVisible(false);
                        Window w = SwingUtilities.getWindowAncestor(uiComponent);
                        if (w != null && w.isDisplayable()) {
                            KeyboardFocusManager.getCurrentKeyboardFocusManager().clearGlobalFocusOwner();
                            w.requestFocus();
                        }
                    }
                } else {
                    if (uiComponent != null) {
                        uiComponent.setVisible(true);
                        uiComponent.setFocusable(true);
                    }
                    cefBrowserIfc.getMethod("setWindowVisibility", boolean.class).invoke(cefBrowser, true);
                }
            } catch (Throwable ignored) {
            }
        }

        void close() {
            if (closed) return;
            closed = true;
            visible = false;
            activeHandles.remove(this);
            if (browserId >= 0) {
                loadEndListeners.remove(browserId);
                handlesById.remove(browserId);
            }
            try {
                setFocus(false);
                cefBrowserIfc.getMethod("close", boolean.class).invoke(cefBrowser, true);
            } catch (Throwable ignored) {
            }
        }
    }

    private static volatile boolean checked;
    private static volatile boolean available;
    private static volatile boolean initialized;
    private static volatile boolean focusGuardInstalled;
    private static volatile String lastError = "";
    private static volatile String versionString = "";
    private static Object cefApp;
    private static Object cefClient;
    private static Class<?> cefAppCls;
    private static Class<?> cefBrowserIfc;
    private static final Map<Integer, Consumer<Object>> loadEndListeners = new ConcurrentHashMap<>();
    private static final Map<Integer, BrowserHandle> handlesById = new ConcurrentHashMap<>();
    private static final java.util.Set<BrowserHandle> activeHandles = ConcurrentHashMap.newKeySet();

    static void blurAll() {
        for (BrowserHandle h : activeHandles) {
            if (h != null && !h.closed) h.setFocus(false);
        }
    }

    static boolean isAvailable() {
        if (!checked) {
            synchronized (JcefRuntime.class) {
                if (!checked) {
                    boolean ok = false;
                    if (!GraphicsEnvironment.isHeadless()) {
                        try {
                            Class.forName("org.cef.CefApp");
                            ok = true;
                        } catch (Throwable t) {
                            lastError = "当前 Java 运行时未内置 JCEF 模块";
                        }
                    } else {
                        lastError = "当前为无界面环境";
                    }
                    available = ok;
                    checked = true;
                }
            }
        }
        return available;
    }

    static String lastError() {
        return lastError == null ? "" : lastError;
    }

    static String version() {
        return versionString == null ? "" : versionString;
    }

    /**
     * Seeds Chromium's Preferences JSON inside WebViewCache before JCEF boots:
     * - Default Chinese DevTools UI ("zh") so the Chinese-available infobar never wastes space
     * - Syncs DevTools Light/Dark theme with LogLens's active theme
     * - Replaces Chromium's cramped default screencast split (sidebar=0 -> 300px) with a spacious
     *   inspector width (~780px) so Screencast hugs the phone frame cleanly while Elements/Network stay wide.
     */
    @SuppressWarnings("unchecked")
    static void seedDevToolsPreferences(Path cacheDir, boolean darkTheme, int preferredInspectorWidth) {
        if (cacheDir == null) return;
        try {
            Path defDir = cacheDir.resolve("Default");
            Files.createDirectories(defDir);
            Path prefsFile = defDir.resolve("Preferences");
            Map<String, Object> root = new LinkedHashMap<>();
            if (Files.isRegularFile(prefsFile)) {
                try {
                    Object parsed = Json.read(new String(Files.readAllBytes(prefsFile), StandardCharsets.UTF_8));
                    if (parsed instanceof Map) root = new LinkedHashMap<>((Map<String, Object>) parsed);
                } catch (Exception ignored) {
                }
            }
            Map<String, Object> devtools = asMap(root.get("devtools"));
            Map<String, Object> prefs = asMap(devtools.get("preferences"));
            Map<String, Object> synced = asMap(devtools.get("synced_preferences_sync_disabled"));

            // Default to Chinese UI unless user already explicitly chose another language
            if (!prefs.containsKey("language")) prefs.put("language", "\"zh\"");
            if (!synced.containsKey("language")) synced.put("language", "\"zh\"");

            // Sync theme with LogLens Light / Dark setting
            String themeVal = darkTheme ? "\"dark\"" : "\"default\"";
            prefs.put("ui-theme", themeVal);
            synced.put("ui-theme", themeVal);

            // Fix cramped default screencast split where DevTools sidebar defaults to 0 (-> 300px)
            int targetW = Math.max(680, Math.min(1100, preferredInspectorWidth));
            Object curSplit = prefs.get("inspector-view.screencast-split-view-state");
            String splitStr = curSplit == null ? "" : curSplit.toString();
            if (splitStr.isEmpty() || splitStr.contains("\"size\":0") || splitStr.contains("\"size\": 0")) {
                prefs.put("inspector-view.screencast-split-view-state", "{\"vertical\":{\"size\":" + targetW + "}}");
            }

            devtools.put("preferences", prefs);
            devtools.put("synced_preferences_sync_disabled", synced);
            root.put("devtools", devtools);
            StoragePaths.atomic(prefsFile, Json.write(root).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object obj) {
        if (obj instanceof Map) return new LinkedHashMap<>((Map<String, Object>) obj);
        return new LinkedHashMap<>();
    }

    static synchronized boolean ensureInitialized(int preferredInspectorWidth) {
        if (initialized && cefApp != null && cefClient != null) return true;
        if (!isAvailable()) return false;
        try {
            JPopupMenu.setDefaultLightWeightPopupEnabled(false);
            ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);

            cefAppCls = Class.forName("org.cef.CefApp");
            Class<?> cefSettingsCls = Class.forName("org.cef.CefSettings");
            cefBrowserIfc = Class.forName("org.cef.browser.CefBrowser");

            Object settings = cefSettingsCls.getConstructor().newInstance();
            setField(cefSettingsCls, settings, "windowless_rendering_enabled", false);
            try {
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object logWarn = Enum.valueOf((Class) Class.forName("org.cef.CefSettings$LogSeverity"), "LOGSEVERITY_WARNING");
                setField(cefSettingsCls, settings, "log_severity", logWarn);
            } catch (Throwable ignored) {
            }

            try {
                Path cacheDir = StoragePaths.root().resolve("WebViewCache");
                Files.createDirectories(cacheDir);
                seedDevToolsPreferences(cacheDir, AppTheme.current().dark, preferredInspectorWidth);
                setField(cefSettingsCls, settings, "cache_path", cacheDir.toAbsolutePath().toString());
                setField(cefSettingsCls, settings, "root_cache_path", cacheDir.toAbsolutePath().toString());
            } catch (Throwable ignored) {
            }

            File javaHome = new File(System.getProperty("java.home"));
            List<String> args = new ArrayList<>();
            args.add("--remote-allow-origins=*");
            args.add("--lang=zh-CN");
            if (Platform.windows()) {
                args.add("--disable-gpu-sandbox");
                args.add("--disable-features=CalculateNativeWinOcclusion");
                File helper = new File(javaHome, "bin" + File.separator + "jcef_helper.exe");
                if (helper.isFile()) {
                    setField(cefSettingsCls, settings, "browser_subprocess_path", helper.getAbsolutePath());
                }
            } else if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac")) {
                File contents = javaHome.getParentFile();
                if (contents != null) {
                    File frameworks = new File(contents, "Frameworks");
                    File helper = new File(frameworks, "jcef Helper.app/Contents/MacOS/jcef Helper");
                    if (helper.isFile()) {
                        setField(cefSettingsCls, settings, "browser_subprocess_path", helper.getAbsolutePath());
                    }
                    File cefFramework = new File(frameworks, "Chromium Embedded Framework.framework");
                    if (cefFramework.isDirectory()) {
                        args.add("--framework-dir-path=" + cefFramework.getAbsolutePath());
                    }
                }
            }

            String[] cefArgs = args.toArray(new String[0]);
            Method startup = cefAppCls.getMethod("startup", String[].class);
            Object started = startup.invoke(null, (Object) cefArgs);
            if (Boolean.FALSE.equals(started)) {
                lastError = "JCEF 内核启动返回 false";
                return false;
            }
            Method getInst = cefAppCls.getMethod("getInstance", String[].class, cefSettingsCls);
            cefApp = getInst.invoke(null, cefArgs, settings);
            cefClient = cefAppCls.getMethod("createClient").invoke(cefApp);
            attachLoadHandler(cefClient);
            attachFocusHandler(cefClient);
            installGlobalFocusGuard();
            try {
                Object ver = cefAppCls.getMethod("getVersion").invoke(cefApp);
                if (ver != null) versionString = ver.toString();
            } catch (Throwable ignored) {
            }
            initialized = true;
            lastError = "";
            return true;
        } catch (Throwable t) {
            Throwable root = t.getCause() != null ? t.getCause() : t;
            lastError = root.getClass().getSimpleName() + ": " + root.getMessage();
            return false;
        }
    }

    private static void attachLoadHandler(Object client) {
        try {
            Class<?> loadHandlerIfc = Class.forName("org.cef.handler.CefLoadHandler");
            Class<?> frameIfc = Class.forName("org.cef.browser.CefFrame");
            Object proxy = Proxy.newProxyInstance(loadHandlerIfc.getClassLoader(), new Class<?>[]{loadHandlerIfc}, (p, method, args) -> {
                if ("onLoadEnd".equals(method.getName()) && args != null && args.length >= 2 && args[0] != null && args[1] != null) {
                    try {
                        boolean isMain = Boolean.TRUE.equals(frameIfc.getMethod("isMain").invoke(args[1]));
                        if (isMain) {
                            int id = ((Number) cefBrowserIfc.getMethod("getIdentifier").invoke(args[0])).intValue();
                            Consumer<Object> cb = loadEndListeners.get(id);
                            if (cb != null) cb.accept(args[0]);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                return null;
            });
            client.getClass().getMethod("addLoadHandler", loadHandlerIfc).invoke(client, proxy);
        } catch (Throwable ignored) {
        }
    }

    private static void attachFocusHandler(Object client) {
        try {
            Class<?> focusHandlerIfc = Class.forName("org.cef.handler.CefFocusHandler");
            Object proxy = Proxy.newProxyInstance(focusHandlerIfc.getClassLoader(), new Class<?>[]{focusHandlerIfc}, (p, method, args) -> {
                String name = method.getName();
                if ("onSetFocus".equals(name) && args != null && args.length >= 1 && args[0] != null) {
                    try {
                        int id = ((Number) cefBrowserIfc.getMethod("getIdentifier").invoke(args[0])).intValue();
                        BrowserHandle h = handlesById.get(id);
                        if (h != null) {
                            Component ui = h.component();
                            if (!h.isVisible() || ui == null || !ui.isVisible() || !ui.isShowing()) {
                                // Cancel focus steal from any hidden JCEF browser (prevents invisible Chromium swallowing keystrokes)
                                return Boolean.TRUE;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return Boolean.FALSE;
                }
                return null;
            });
            client.getClass().getMethod("addFocusHandler", focusHandlerIfc).invoke(client, proxy);
        } catch (Throwable ignored) {
        }
    }

    private static void installGlobalFocusGuard() {
        if (focusGuardInstalled || GraphicsEnvironment.isHeadless()) return;
        focusGuardInstalled = true;
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
                if (!(event instanceof java.awt.event.MouseEvent)) return;
                java.awt.event.MouseEvent me = (java.awt.event.MouseEvent) event;
                if (me.getID() != java.awt.event.MouseEvent.MOUSE_PRESSED) return;
                if (activeHandles.isEmpty()) return;
                Object src = me.getSource();
                if (!(src instanceof Component)) return;
                Component comp = (Component) src;
                boolean blurredAny = false;
                for (BrowserHandle h : activeHandles) {
                    Component ui = h.component();
                    boolean insideBrowser = ui != null && (comp == ui || SwingUtilities.isDescendingFrom(comp, ui));
                    if (!insideBrowser) {
                        h.setFocus(false);
                        blurredAny = true;
                    }
                }
                if (blurredAny && comp.isFocusable()) {
                    SwingUtilities.invokeLater(() -> {
                        if (comp.isShowing() && comp.isFocusable()) {
                            Window w = SwingUtilities.getWindowAncestor(comp);
                            if (w != null && !w.isFocused()) w.toFront();
                            comp.requestFocusInWindow();
                        }
                    });
                }
            }, AWTEvent.MOUSE_EVENT_MASK);
        } catch (Throwable ignored) {
        }
    }

    static BrowserHandle createBrowser(String url, int preferredInspectorWidth, Runnable onMainFrameLoaded) {
        if (!ensureInitialized(preferredInspectorWidth)) return null;
        try {
            Method createBrowser = cefClient.getClass().getMethod("createBrowser", String.class, boolean.class, boolean.class);
            Object browser = createBrowser.invoke(cefClient, url, false, false);
            Component ui = (Component) cefBrowserIfc.getMethod("getUIComponent").invoke(browser);
            int id = -1;
            try {
                id = ((Number) cefBrowserIfc.getMethod("getIdentifier").invoke(browser)).intValue();
            } catch (Throwable ignored) {
            }
            BrowserHandle handle = new BrowserHandle(browser, ui, cefBrowserIfc, id);
            activeHandles.add(handle);
            if (id >= 0) {
                handlesById.put(id, handle);
                if (onMainFrameLoaded != null) {
                    loadEndListeners.put(id, b -> onMainFrameLoaded.run());
                }
            }
            return handle;
        } catch (Throwable t) {
            Throwable root = t.getCause() != null ? t.getCause() : t;
            lastError = root.getClass().getSimpleName() + ": " + root.getMessage();
            return null;
        }
    }

    /** JavaScript snippet injected into DevTools to sync Light/Dark theme, Chinese locale, and Screencast split ratio. */
    static String devToolsSyncScript(boolean darkTheme, int preferredInspectorWidth) {
        String theme = darkTheme ? "dark" : "default";
        int targetW = Math.max(680, Math.min(1100, preferredInspectorWidth));
        return "(function(){"
            + "try{"
            + "  var h = window.InspectorFrontendHost;"
            + "  if (h && h.setPreference) {"
            + "    h.setPreference('ui-theme', JSON.stringify('" + theme + "'));"
            + "    h.setPreference('language', JSON.stringify('zh'));"
            + "    if (h.getPreferences) {"
            + "      h.getPreferences(function(p){"
            + "        try{"
            + "          var cur = p && p['inspector-view.screencast-split-view-state'];"
            + "          if (!cur || cur.indexOf('\"size\":0') >= 0 || cur.indexOf('\"size\": 0') >= 0) {"
            + "            h.setPreference('inspector-view.screencast-split-view-state', JSON.stringify({vertical:{size:" + targetW + "}}));"
            + "          }"
            + "        }catch(e){}"
            + "      });"
            + "    }"
            + "  }"
            + "  var root = document.documentElement;"
            + "  if (root) {"
            + "    if (" + darkTheme + ") root.classList.add('theme-with-dark-background');"
            + "    else root.classList.remove('theme-with-dark-background');"
            + "  }"
            + "  var hideBar = function(){"
            + "    try{"
            + "      var bars = document.querySelectorAll('.infobar, .infobar-info');"
            + "      for (var i = 0; i < bars.length; i++) {"
            + "        if ((bars[i].textContent || '').indexOf('available in Chinese') >= 0) {"
            + "          bars[i].style.display = 'none';"
            + "        }"
            + "      }"
            + "    }catch(e){}"
            + "  };"
            + "  hideBar(); setTimeout(hideBar, 600); setTimeout(hideBar, 1600);"
            + "}catch(e){}"
            + "})();";
    }

    static synchronized void shutdown() {
        loadEndListeners.clear();
        if (!initialized || cefApp == null) return;
        try {
            if (cefClient != null) {
                cefClient.getClass().getMethod("dispose").invoke(cefClient);
            }
        } catch (Throwable ignored) {
        }
        try {
            cefAppCls.getMethod("dispose").invoke(cefApp);
        } catch (Throwable ignored) {
        }
        cefClient = null;
        cefApp = null;
        initialized = false;
    }

    private static void setField(Class<?> cls, Object target, String name, Object value) {
        try {
            cls.getField(name).set(target, value);
        } catch (Throwable ignored) {
        }
    }
}
