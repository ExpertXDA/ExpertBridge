package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.VideoInput;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.network.chat.Component;

/** Renders one window into a private memory bitmap without sampling the desktop. */
record WindowsVideoWindow(HWND window, int processId, String title) implements VideoCapture.Source {
    private static final int MAX_PIXELS = 4096 * 2160;
    private static final int PW_CLIENTONLY = 1;
    private static final int PW_RENDERFULLCONTENT = 2;
    private static final AtomicBoolean ACTIVE_CAPTURE = new AtomicBoolean();

    private interface CaptureApi extends StdCallLibrary {
        CaptureApi INSTANCE = Native.load("user32", CaptureApi.class, W32APIOptions.DEFAULT_OPTIONS);
        boolean PrintWindow(HWND window, HDC target, int flags);
        boolean IsIconic(HWND window);
    }

    static List<VideoCapture.Source> sources() {
        var windows = new ArrayList<VideoCapture.Source>();
        var user = User32.INSTANCE;
        user.EnumWindows((window, ignored) -> {
            if (!user.IsWindowVisible(window) || CaptureApi.INSTANCE.IsIconic(window)) return true;
            var title = new char[256];
            if (user.GetWindowText(window, title, title.length) == 0) return true;
            var process = new IntByReference();
            if (user.GetWindowThreadProcessId(window, process) != 0
                    && Integer.toUnsignedLong(process.getValue()) != ProcessHandle.current().pid())
                windows.add(new WindowsVideoWindow(window, process.getValue(), Native.toString(title)));
            return windows.size() < 64;
        }, null);
        return windows;
    }

    @Override public VideoInput input() { return VideoInput.SCREEN; }

    @Override public Component label() { return ClientBridge.text("media_source_window", title); }

    @Override public void capture(VideoCapture.Quality quality, VideoCapture.Session session) throws Exception {
        if (!ACTIVE_CAPTURE.compareAndSet(false, true)) throw new IOException("Another window capture is still closing");
        try {
            captureFrames(quality, session);
        } finally {
            ACTIVE_CAPTURE.set(false);
        }
    }

    private void captureFrames(VideoCapture.Quality quality, VideoCapture.Session session) throws Exception {
        var user = User32.INSTANCE;
        var process = new IntByReference();
        while (session.active()) {
            long start = System.nanoTime();
            var bounds = new RECT();
            if (user.GetWindowThreadProcessId(window, process) == 0 || process.getValue() != processId
                    || !user.IsWindowVisible(window) || CaptureApi.INSTANCE.IsIconic(window)
                    || !user.GetClientRect(window, bounds))
                throw new IOException("The selected window is unavailable");
            int width = bounds.right - bounds.left;
            int height = bounds.bottom - bounds.top;
            if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS)
                throw new IOException("The selected window has an unsupported size");
            var image = captureWindow(width, height);
            if (user.GetWindowThreadProcessId(window, process) != 0 && process.getValue() == processId)
                session.frame(image);
            VideoCapture.waitForFrame(start, quality);
        }
    }

    private BufferedImage captureWindow(int width, int height) throws IOException {
        var gdi = GDI32.INSTANCE;
        HDC context = gdi.CreateCompatibleDC(null);
        if (context == null) throw new IOException("Cannot create window capture context");
        try {
            var info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height;
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            var pixels = new PointerByReference();
            var bitmap = gdi.CreateDIBSection(context, info, WinGDI.DIB_RGB_COLORS, pixels, null, 0);
            if (bitmap == null) throw new IOException("Cannot create window capture bitmap");
            try {
                var previous = gdi.SelectObject(context, bitmap);
                if (previous == null || Pointer.nativeValue(previous.getPointer()) == -1)
                    throw new IOException("Cannot select window capture bitmap");
                try {
                    var buffer = pixels.getValue();
                    buffer.clear((long) width * height * Integer.BYTES);
                    if (!CaptureApi.INSTANCE.PrintWindow(window, context, PW_CLIENTONLY | PW_RENDERFULLCONTENT))
                        throw new IOException("The selected application cannot render its window");
                    var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                    var data = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
                    buffer.read(0, data, 0, data.length);
                    return image;
                } finally {
                    gdi.SelectObject(context, previous);
                }
            } finally {
                gdi.DeleteObject(bitmap);
            }
        } finally {
            gdi.DeleteDC(context);
        }
    }
}
