package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.VideoInput;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HBITMAP;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT.HANDLE;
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

    @Override public void capture(VideoCapture.Session session) throws Exception {
        if (!ACTIVE_CAPTURE.compareAndSet(false, true)) throw new IOException("Another window capture is still closing");
        try {
            var user = User32.INSTANCE;
            var bounds = new RECT();
            var pid = new IntByReference();
            while (session.active()) {
                var mode = VideoCapture.CaptureMode.current(session);
                if (mode.encoded() && user.GetClientRect(window, bounds)) {
                    WindowsGraphicsVideo.capture(session, mode, "hwnd", Pointer.nativeValue(window.getPointer()),
                            bounds.right - bounds.left, bounds.bottom - bounds.top, () ->
                                    user.GetWindowThreadProcessId(window, pid) != 0 && pid.getValue() == processId
                                            && user.IsWindowVisible(window) && !CaptureApi.INSTANCE.IsIconic(window));
                }
                if (mode.active(session)) captureFrames(session, mode);
            }
        } finally {
            ACTIVE_CAPTURE.set(false);
        }
    }

    private void captureFrames(VideoCapture.Session session, VideoCapture.CaptureMode mode) throws Exception {
        var user = User32.INSTANCE;
        var process = new IntByReference();
        var cadence = new VideoCapture.Cadence();
        var bounds = new RECT();
        WindowBitmap buffer = null;
        try (var queue = new VideoCapture.FrameQueue(session)) {
            while (mode.active(session)) {
                cadence.await(mode.fps());
                if (user.GetWindowThreadProcessId(window, process) == 0 || process.getValue() != processId
                        || !user.IsWindowVisible(window) || CaptureApi.INSTANCE.IsIconic(window)
                        || !user.GetClientRect(window, bounds))
                    throw new IOException("The selected window is unavailable");
                int width = bounds.right - bounds.left;
                int height = bounds.bottom - bounds.top;
                if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS)
                    throw new IOException("The selected window has an unsupported size");
                if (buffer == null || !buffer.matches(width, height)) {
                    if (buffer != null) buffer.close();
                    buffer = null;
                    buffer = new WindowBitmap(width, height);
                }
                var image = queue.image(width, height, BufferedImage.TYPE_INT_RGB);
                buffer.capture(window, image);
                if (user.GetWindowThreadProcessId(window, process) != 0 && process.getValue() == processId)
                    queue.offer(image, mode.quality());
            }
        } finally {
            if (buffer != null) buffer.close();
        }
    }

    private static final class WindowBitmap implements AutoCloseable {
        final int width;
        final int height;
        final HDC context;
        final HBITMAP bitmap;
        final HANDLE previous;
        final Pointer pixels;

        WindowBitmap(int width, int height) throws IOException {
            this.width = width;
            this.height = height;
            var gdi = GDI32.INSTANCE;
            context = gdi.CreateCompatibleDC(null);
            if (context == null) throw new IOException("Cannot create window capture context");
            var info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height;
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            var address = new PointerByReference();
            bitmap = gdi.CreateDIBSection(context, info, WinGDI.DIB_RGB_COLORS, address, null, 0);
            if (bitmap == null) {
                gdi.DeleteDC(context);
                throw new IOException("Cannot create window capture bitmap");
            }
            previous = gdi.SelectObject(context, bitmap);
            if (previous == null || Pointer.nativeValue(previous.getPointer()) == -1) {
                gdi.DeleteObject(bitmap);
                gdi.DeleteDC(context);
                throw new IOException("Cannot select window capture bitmap");
            }
            pixels = address.getValue();
        }

        boolean matches(int width, int height) { return this.width == width && this.height == height; }

        void capture(HWND window, BufferedImage image) throws IOException {
            var data = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            pixels.clear((long) data.length * Integer.BYTES);
            if (!CaptureApi.INSTANCE.PrintWindow(window, context, PW_CLIENTONLY | PW_RENDERFULLCONTENT))
                throw new IOException("The selected application cannot render its window");
            pixels.read(0, data, 0, data.length);
        }

        @Override public void close() {
            var gdi = GDI32.INSTANCE;
            gdi.SelectObject(context, previous);
            gdi.DeleteObject(bitmap);
            gdi.DeleteDC(context);
        }
    }
}
