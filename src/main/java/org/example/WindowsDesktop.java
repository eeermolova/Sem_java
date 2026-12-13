package org.example;

import com.sun.jna.Native;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinUser.MONITORINFO;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class WindowsDesktop {
    record Rect(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
        static Rect of(RECT r) { return new Rect(r.left, r.top, r.right, r.bottom); }
    }
    record Window(HWND handle, String app, Rect bounds, Rect monitor, boolean peekable, boolean fullscreen) {}
    record Sample(Window window, String foreground, long idleMillis, boolean desktopAvailable) {}

    @Structure.FieldOrder({"cbSize", "dwTime"})
    public static final class LastInput extends Structure {
        public int cbSize = size();
        public int dwTime;
    }

    private interface ExtraUser32 extends StdCallLibrary {
        boolean GetLastInputInfo(LastInput input);
        boolean IsZoomed(HWND hwnd);
        boolean IsIconic(HWND hwnd);
    }

    private static final Map<String, String> LABELS = Map.ofEntries(
        Map.entry("idea64.exe", "IntelliJ IDEA"), Map.entry("idea.exe", "IntelliJ IDEA"),
        Map.entry("explorer.exe", "Проводник"), Map.entry("firefox.exe", "Firefox"),
        Map.entry("chrome.exe", "Google Chrome"), Map.entry("msedge.exe", "Microsoft Edge"),
        Map.entry("spotify.exe", "Spotify"), Map.entry("vlc.exe", "VLC"),
        Map.entry("discord.exe", "Discord"), Map.entry("telegram.exe", "Telegram"),
        Map.entry("obsidian.exe", "Obsidian"), Map.entry("code.exe", "Visual Studio Code"),
        Map.entry("dbeaver.exe", "DBeaver"), Map.entry("yandexmusic.exe", "Яндекс Музыка"),
        Map.entry("яндекс музыка.exe", "Яндекс Музыка"),
        Map.entry("wmplayer.exe", "Windows Media Player"), Map.entry("music.ui.exe", "Медиаплеер Windows"),
        Map.entry("msedgewebview2.exe", "Microsoft Edge WebView2"),
        Map.entry("notepad.exe", "Блокнот"), Map.entry("applicationframehost.exe", "Приложение Windows"));
    private static final Set<String> SYSTEM = Set.of(
        "lockapp.exe", "logonui.exe", "searchhost.exe", "startmenuexperiencehost.exe",
        "shellexperiencehost.exe", "textinputhost.exe", "ctfmon.exe");
    private final User32 user = User32.INSTANCE;
    private final Kernel32 kernel = Kernel32.INSTANCE;
    private final ExtraUser32 extra = Native.load("user32", ExtraUser32.class, W32APIOptions.DEFAULT_OPTIONS);
    private final long ownPid = ProcessHandle.current().pid();
    private int cachedPid;
    private String cachedExe;

    Sample sample() {
        LastInput input = new LastInput();
        long idle = extra.GetLastInputInfo(input)
            ? Integer.toUnsignedLong(kernel.GetTickCount() - input.dwTime) : Long.MAX_VALUE;
        HWND hwnd = user.GetForegroundWindow();
        if (hwnd == null) return new Sample(null, null, idle, false);
        IntByReference ref = new IntByReference();
        user.GetWindowThreadProcessId(hwnd, ref);
        int pid = ref.getValue();
        if (pid == ownPid || pid == 0) return new Sample(null, null, idle, pid == ownPid);
        String exe = exe(pid);
        if (exe == null || SYSTEM.contains(exe)) return new Sample(null, null, idle, false);
        String app = label(exe);
        String windowClass = windowClass(hwnd);
        if ("Progman".equals(windowClass) || "WorkerW".equals(windowClass) || "Shell_TrayWnd".equals(windowClass))
            return new Sample(null, null, idle, true);
        RECT raw = new RECT();
        var monitorHandle = user.MonitorFromWindow(hwnd, 2);
        MONITORINFO info = new MONITORINFO();
        if (!user.GetWindowRect(hwnd, raw) || monitorHandle == null || !user.GetMonitorInfo(monitorHandle, info).booleanValue())
            return new Sample(null, app, idle, true);
        Rect bounds = Rect.of(raw), monitor = Rect.of(info.rcMonitor);
        boolean fullscreen = !extra.IsIconic(hwnd)
            && bounds.left <= monitor.left + 2 && bounds.top <= monitor.top + 2
            && bounds.right >= monitor.right - 2 && bounds.bottom >= monitor.bottom - 2
            // Maximized normal windows can extend past a work area by the invisible resize frame.
            && (!extra.IsZoomed(hwnd) || (user.GetWindowLong(hwnd, -16) & 0x00C00000) == 0);
        boolean peek = user.IsWindowVisible(hwnd) && !extra.IsIconic(hwnd) && !extra.IsZoomed(hwnd)
            && !fullscreen && bounds.width() > 150 && bounds.height() > 90 && bounds.top >= monitor.top + 40;
        return new Sample(new Window(hwnd, app, bounds, monitor, peek, fullscreen), app, idle, true);
    }

    // Called on the JavaFX thread; never moves or modifies a foreign window.
    HWND ownWindow(String title) { return user.FindWindow(null, title); }

    void makePetNonActivating(HWND hwnd) {
        int style = user.GetWindowLong(hwnd, -20);
        user.SetWindowLong(hwnd, -20, (style | 0x08000000 | 0x00000080) & ~0x00040000);
        user.SetWindowPos(hwnd, null, 0, 0, 0, 0, 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020);
    }

    boolean isForeground(Window window) {
        return window != null && window.handle.equals(user.GetForegroundWindow());
    }

    boolean onMonitor(HWND hwnd, Rect monitor) {
        var handle = user.MonitorFromWindow(hwnd, 2);
        MONITORINFO info = new MONITORINFO();
        return handle == null || !user.GetMonitorInfo(handle, info).booleanValue() || monitor.equals(Rect.of(info.rcMonitor));
    }

    boolean canDock(HWND pet, Window window) {
        // Avoid pushing a window between monitors with different DPI mid-animation.
        return isForeground(window) && onMonitor(pet, window.monitor);
    }

    boolean dockPeek(HWND pet, Window window) {
        if (!window.peekable || !window.handle.equals(user.GetForegroundWindow())) return false;
        RECT raw = new RECT();
        if (!user.GetWindowRect(pet, raw)) return false;
        Rect sprite = Rect.of(raw), target = window.bounds, monitor = window.monitor;
        if (sprite.width() <= 0 || target.top - sprite.height() < monitor.top) return false;
        int x = Math.min(target.right, monitor.right) - sprite.width() - 12;
        if (x < Math.max(target.left, monitor.left)) return false;
        return user.SetWindowPos(pet, null, x, target.top - sprite.height(), 0, 0, 0x0001 | 0x0004 | 0x0010);
    }

    private String windowClass(HWND hwnd) {
        char[] chars = new char[128];
        user.GetClassName(hwnd, chars, chars.length);
        return Native.toString(chars);
    }

    private String exe(int pid) {
        if (pid == cachedPid && cachedExe != null) return cachedExe;
        HANDLE process = kernel.OpenProcess(0x1000, false, pid);
        if (process == null) return null;
        try {
            char[] chars = new char[2048];
            if (!kernel.QueryFullProcessImageName(process, 0, chars, new IntByReference(chars.length))) return null;
            cachedExe = basename(Native.toString(chars));
            cachedPid = pid;
            return cachedExe;
        } finally { kernel.CloseHandle(process); }
    }

    private static String basename(String path) {
        return path.substring(Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/')) + 1).toLowerCase(Locale.ROOT);
    }

    static String label(String exe) {
        return LABELS.getOrDefault(exe, exe.endsWith(".exe") ? exe.substring(0, exe.length()-4) : exe);
    }

    static String mediaLabel(String source) {
        String id = source.strip().toLowerCase(Locale.ROOT);
        if (id.startsWith("spotifyab.spotifymusic_") || id.equals("spotify")) return "Spotify";
        if (id.equals("ru.yandex.desktop.music")) return "Яндекс Музыка";
        if (id.startsWith("microsoft.zunemusic_")) return "Медиаплеер Windows";
        if (id.startsWith("videolan.vlc_")) return "VLC";
        if (id.endsWith(".exe")) return label(basename(id));
        if (id.equals("chrome") || id.equals("google.chrome")) return "Google Chrome";
        if (id.equals("microsoft.microsoftedge") || id.equals("msedge")) return "Microsoft Edge";
        if (id.equals("firefox") || id.equals("mozilla.firefox")) return "Firefox";
        return null;
    }
}
