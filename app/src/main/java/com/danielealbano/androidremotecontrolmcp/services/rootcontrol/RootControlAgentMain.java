package com.danielealbano.androidremotecontrolmcp.services.rootcontrol;

import android.os.Process;
import android.os.SystemClock;
import android.view.Display;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Dedicated, typed root-side device-control agent.
 *
 * Launched by the app through KernelSU only after the user grants root permission. The process speaks
 * a private length-prefixed protocol over stdin/stdout. It deliberately exposes no shell, script,
 * executable-path, or arbitrary file API.
 *
 * Android's InputManagerGlobal is used directly for injected MotionEvent/KeyEvent input; screenshots
 * come from the platform screencap binary. UIAutomator hierarchy export is optional and never required
 * for screenshot-based control.
 */
public final class RootControlAgentMain {
    private static final int PROTOCOL_VERSION = 1;
    private static final int MAX_FRAME_BYTES = 32 * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 64 * 1024;
    private static final int MAX_XML_BYTES = 16 * 1024 * 1024;

    private static final int STATUS_OK = 0;
    private static final int STATUS_ERROR = 1;

    private static final int OP_HELLO = 1;
    private static final int OP_CAPTURE_SCREEN = 2;
    private static final int OP_CAPTURE_UI_HIERARCHY = 3;
    private static final int OP_TAP = 16;
    private static final int OP_LONG_PRESS = 17;
    private static final int OP_SWIPE = 18;
    private static final int OP_TYPE_TEXT = 19;
    private static final int OP_PRESS_KEY = 20;
    private static final int OP_BACK = 21;
    private static final int OP_HOME = 22;
    private static final int OP_RECENTS = 23;
    private static final int OP_SHUTDOWN = 127;

    private static final int CAP_SCREEN_CAPTURE = 1;
    private static final int CAP_INPUT_INJECTION = 1 << 1;
    private static final int CAP_UI_HIERARCHY = 1 << 2;

    private static final int INPUT_EVENT_WAIT_FOR_FINISHED = 2;
    private static final long DEFAULT_TAP_MS = 55L;
    private static final long MAX_GESTURE_MS = 10_000L;
    private static final int MAX_SWIPE_STEPS = 120;
    private static final String AGENT_VERSION = "1.0.0";

    private final DataInputStream input;
    private final DataOutputStream output;
    private final Object inputManager;
    private final Method injectInputEvent;
    private int screenWidth;
    private int screenHeight;

    private RootControlAgentMain(InputStream input, OutputStream output) throws Exception {
        this.input = new DataInputStream(input);
        this.output = new DataOutputStream(output);
        Object manager = null;
        Method inject = null;
        try {
            Class<?> globalClass = Class.forName("android.hardware.input.InputManagerGlobal");
            Method getInstance = globalClass.getDeclaredMethod("getInstance");
            getInstance.setAccessible(true);
            manager = getInstance.invoke(null);
            if (manager != null) {
                inject = globalClass.getDeclaredMethod("injectInputEvent", InputEvent.class, int.class);
                inject.setAccessible(true);
            }
        } catch (Throwable error) {
            System.err.println("Root agent input injection unavailable: " + error);
        }
        this.inputManager = manager;
        this.injectInputEvent = inject;
    }

    public static void main(String[] args) {
        try {
            RootControlAgentMain agent =
                    new RootControlAgentMain(System.in, System.out);
            agent.serve();
        } catch (Throwable error) {
            System.err.println("Root agent terminated: " + error);
        }
    }

    private void serve() throws IOException {
        while (true) {
            byte[] request;
            try {
                request = readFrame(input);
            } catch (EOFException end) {
                return;
            }
            int operation = request.length >= 2 ? request[1] & 0xFF : -1;
            try {
                byte[] response = handle(request);
                writeFrame(output, response);
                if (operation == OP_SHUTDOWN) return;
            } catch (Throwable error) {
                writeFrame(output, errorResponse(operation, safeMessage(error)));
            }
        }
    }

    private byte[] handle(byte[] request) throws Exception {
        if (request.length < 2) throw new IllegalArgumentException("Request header is truncated");
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(request));
        int version = data.readUnsignedByte();
        int operation = data.readUnsignedByte();
        if (version != PROTOCOL_VERSION) {
            throw new IllegalArgumentException("Unsupported protocol version " + version);
        }

        switch (operation) {
            case OP_HELLO:
                return success(operation, out -> {
                    writeUtf8(out, AGENT_VERSION, 128);
                    out.writeInt(Process.myUid());
                    int capabilities = 0;
                    if (new File("/system/bin/screencap").canExecute()) {
                        capabilities |= CAP_SCREEN_CAPTURE;
                    }
                    if (inputManager != null && injectInputEvent != null) {
                        capabilities |= CAP_INPUT_INJECTION;
                    }
                    if (new File("/system/bin/uiautomator").canExecute()) {
                        capabilities |= CAP_UI_HIERARCHY;
                    }
                    out.writeInt(capabilities);
                });
            case OP_CAPTURE_SCREEN:
                return captureScreenResponse(operation);
            case OP_CAPTURE_UI_HIERARCHY:
                return captureHierarchyResponse(operation);
            case OP_TAP:
                tap(readNormalized(data), readNormalized(data));
                requireNoTrailingBytes(data);
                return actionSuccess(operation);
            case OP_LONG_PRESS: {
                double x = readNormalized(data);
                double y = readNormalized(data);
                long duration = data.readLong();
                requireDuration(duration, 300L, MAX_GESTURE_MS, "long press");
                requireNoTrailingBytes(data);
                longPress(x, y, duration);
                return actionSuccess(operation);
            }
            case OP_SWIPE: {
                double fromX = readNormalized(data);
                double fromY = readNormalized(data);
                double toX = readNormalized(data);
                double toY = readNormalized(data);
                long duration = data.readLong();
                requireDuration(duration, 50L, MAX_GESTURE_MS, "swipe");
                requireNoTrailingBytes(data);
                swipe(fromX, fromY, toX, toY, duration);
                return actionSuccess(operation);
            }
            case OP_TYPE_TEXT: {
                String text = readUtf8(data, MAX_TEXT_BYTES);
                if (text.isEmpty()) throw new IllegalArgumentException("Text must not be empty");
                requireNoTrailingBytes(data);
                typeText(text);
                return actionSuccess(operation);
            }
            case OP_PRESS_KEY: {
                int keyCode = data.readInt();
                if (keyCode < 0 || keyCode > 1000) throw new IllegalArgumentException("Invalid key code");
                requireNoTrailingBytes(data);
                pressKey(keyCode);
                return actionSuccess(operation);
            }
            case OP_BACK:
                requireNoTrailingBytes(data);
                pressKey(KeyEvent.KEYCODE_BACK);
                return actionSuccess(operation);
            case OP_HOME:
                requireNoTrailingBytes(data);
                pressKey(KeyEvent.KEYCODE_HOME);
                return actionSuccess(operation);
            case OP_RECENTS:
                requireNoTrailingBytes(data);
                pressKey(KeyEvent.KEYCODE_APP_SWITCH);
                return actionSuccess(operation);
            case OP_SHUTDOWN:
                requireNoTrailingBytes(data);
                return actionSuccess(operation);
            default:
                throw new IllegalArgumentException("Unknown operation " + operation);
        }
    }

    private byte[] captureScreenResponse(int operation) throws Exception {
        byte[] png = capturePng();
        int width = pngInt(png, 16);
        int height = pngInt(png, 20);
        if (width <= 0 || height <= 0) throw new IOException("Screenshot dimensions are invalid");
        if (png.length > MAX_FRAME_BYTES - 64) throw new IOException("Screenshot exceeds the protocol frame limit");
        screenWidth = width;
        screenHeight = height;
        int rotation = displayRotation();
        long capturedAt = SystemClock.elapsedRealtime();
        return success(operation, out -> {
            writeUtf8(out, "image/png", 32);
            out.writeInt(width);
            out.writeInt(height);
            out.writeInt(rotation);
            out.writeLong(capturedAt);
            out.writeInt(png.length);
            out.write(png);
        });
    }

    private byte[] captureHierarchyResponse(int operation) throws Exception {
        byte[] xml = captureUiHierarchy();
        if (xml.length > MAX_XML_BYTES) throw new IOException("UI hierarchy exceeds the size limit");
        long capturedAt = SystemClock.elapsedRealtime();
        return success(operation, out -> {
            out.writeLong(capturedAt);
            out.writeInt(xml.length);
            out.write(xml);
        });
    }

    private byte[] capturePng() throws Exception {
        File screencap = new File("/system/bin/screencap");
        if (!screencap.canExecute()) throw new IOException("Android screencap is unavailable");
        File directory = new File("/data/local/tmp");
        File imageFile = File.createTempFile("root-control-screen-", ".png", directory);
        File errorFile = File.createTempFile("root-control-screen-", ".log", directory);
        try {
            java.lang.Process process = new ProcessBuilder(screencap.getAbsolutePath(), "-p")
                    .redirectOutput(imageFile)
                    .redirectError(errorFile)
                    .start();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
                throw new IOException("Screenshot capture timed out");
            }
            if (process.exitValue() != 0) {
                String detail = readSmallText(errorFile, 2048);
                throw new IOException("Android screencap failed"
                        + (detail.isEmpty() ? "" : ": " + detail));
            }
            long length = imageFile.length();
            if (length < 24 || length > MAX_FRAME_BYTES - 64) {
                throw new IOException("Screenshot size is outside the supported range");
            }
            byte[] bytes = java.nio.file.Files.readAllBytes(imageFile.toPath());
            if (bytes[0] != (byte) 0x89 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G') {
                throw new IOException("Android screencap did not return a valid PNG");
            }
            return bytes;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            imageFile.delete();
            //noinspection ResultOfMethodCallIgnored
            errorFile.delete();
        }
    }

    private byte[] captureUiHierarchy() throws Exception {
        File uiautomator = new File("/system/bin/uiautomator");
        if (!uiautomator.canExecute()) throw new IOException("System UIAutomator is unavailable");
        File directory = new File("/data/local/tmp");
        File target = File.createTempFile("root-control-ui-", ".xml", directory);
        File log = File.createTempFile("root-control-ui-", ".log", directory);
        try {
            java.lang.Process process = new ProcessBuilder(
                    uiautomator.getAbsolutePath(), "dump", "--compressed", target.getAbsolutePath()
            ).redirectErrorStream(true).redirectOutput(log).start();
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
                throw new IOException("UI hierarchy capture timed out");
            }
            if (process.exitValue() != 0 || !target.isFile()) {
                String detail = readSmallText(log, 2048);
                throw new IOException("UI hierarchy capture failed" + (detail.isEmpty() ? "" : ": " + detail));
            }
            long length = target.length();
            if (length <= 0 || length > MAX_XML_BYTES) throw new IOException("UI hierarchy size is invalid");
            return java.nio.file.Files.readAllBytes(target.toPath());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            //noinspection ResultOfMethodCallIgnored
            log.delete();
        }
    }

    private static String readSmallText(File file, int maxBytes) throws IOException {
        if (!file.isFile() || file.length() <= 0) return "";
        try (InputStream stream = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[maxBytes];
            int count = stream.read(buffer);
            if (count <= 0) return "";
            return new String(buffer, 0, count, StandardCharsets.UTF_8).trim();
        }
    }

    private void tap(double x, double y) throws Exception {
        ensureDisplaySize();
        float px = toPixels(x, screenWidth);
        float py = toPixels(y, screenHeight);
        long downTime = SystemClock.uptimeMillis();
        boolean down = false;
        try {
            injectMotion(downTime, downTime, MotionEvent.ACTION_DOWN, px, py);
            down = true;
            Thread.sleep(DEFAULT_TAP_MS);
            injectMotion(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, px, py);
            down = false;
        } finally {
            if (down) safeCancelMotion(downTime, px, py);
        }
    }

    private void longPress(double x, double y, long duration) throws Exception {
        ensureDisplaySize();
        float px = toPixels(x, screenWidth);
        float py = toPixels(y, screenHeight);
        long downTime = SystemClock.uptimeMillis();
        boolean down = false;
        try {
            injectMotion(downTime, downTime, MotionEvent.ACTION_DOWN, px, py);
            down = true;
            Thread.sleep(duration);
            injectMotion(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, px, py);
            down = false;
        } finally {
            if (down) safeCancelMotion(downTime, px, py);
        }
    }

    private void swipe(double fromX, double fromY, double toX, double toY, long duration) throws Exception {
        ensureDisplaySize();
        float x1 = toPixels(fromX, screenWidth);
        float y1 = toPixels(fromY, screenHeight);
        float x2 = toPixels(toX, screenWidth);
        float y2 = toPixels(toY, screenHeight);
        long downTime = SystemClock.uptimeMillis();
        boolean down = false;
        int steps = Math.max(2, Math.min(MAX_SWIPE_STEPS, (int) (duration / 16L)));
        long perStep = Math.max(1L, duration / steps);
        try {
            injectMotion(downTime, downTime, MotionEvent.ACTION_DOWN, x1, y1);
            down = true;
            for (int step = 1; step <= steps; step++) {
                Thread.sleep(perStep);
                float fraction = step / (float) steps;
                float x = x1 + (x2 - x1) * fraction;
                float y = y1 + (y2 - y1) * fraction;
                int action = step == steps ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                injectMotion(downTime, SystemClock.uptimeMillis(), action, x, y);
                if (action == MotionEvent.ACTION_UP) down = false;
            }
        } finally {
            if (down) safeCancelMotion(downTime, x2, y2);
        }
    }

    private void typeText(String text) throws Exception {
        if (inputManager == null) throw new IllegalStateException("Android input injection is unavailable");
        KeyCharacterMap map = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        KeyEvent[] events = map.getEvents(text.toCharArray());
        if (events == null || events.length == 0) {
            throw new IllegalArgumentException("The active virtual keyboard cannot encode this text");
        }
        for (KeyEvent event : events) {
            inject(event);
        }
    }

    private void pressKey(int keyCode) throws Exception {
        long now = SystemClock.uptimeMillis();
        inject(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        long up = SystemClock.uptimeMillis();
        inject(new KeyEvent(now, up, KeyEvent.ACTION_UP, keyCode, 0));
    }

    private void injectMotion(long downTime, long eventTime, int action, float x, float y) throws Exception {
        MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            trySetDisplayId(event);
            inject(event);
        } finally {
            event.recycle();
        }
    }

    private void safeCancelMotion(long downTime, float x, float y) {
        try {
            injectMotion(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y);
        } catch (Throwable ignored) {
            System.err.println("Could not cancel a partially dispatched gesture");
        }
    }

    private void trySetDisplayId(MotionEvent event) {
        try {
            Method method = MotionEvent.class.getDeclaredMethod("setDisplayId", int.class);
            method.setAccessible(true);
            method.invoke(event, 0);
        } catch (Throwable ignored) {
            // Older Android versions route injected touch events to the default display by default.
        }
    }

    private void inject(InputEvent event) throws Exception {
        if (inputManager == null || injectInputEvent == null) {
            throw new IllegalStateException("Android InputManager injection is unavailable");
        }
        Object accepted = injectInputEvent.invoke(inputManager, event, INPUT_EVENT_WAIT_FOR_FINISHED);
        if (!(accepted instanceof Boolean) || !((Boolean) accepted)) {
            throw new IOException("Android rejected the injected input event");
        }
    }

    private void ensureDisplaySize() throws Exception {
        if (screenWidth > 0 && screenHeight > 0) return;
        byte[] png = capturePng();
        screenWidth = pngInt(png, 16);
        screenHeight = pngInt(png, 20);
        if (screenWidth <= 0 || screenHeight <= 0) throw new IOException("Could not determine display size");
    }

    private static float toPixels(double normalized, int dimension) {
        if (!Double.isFinite(normalized) || normalized < 0.0 || normalized > 1.0) {
            throw new IllegalArgumentException("Coordinate must be finite and normalized to 0..1");
        }
        return (float) (normalized * Math.max(0, dimension - 1));
    }

    private int displayRotation() {
        try {
            Class<?> managerClass = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Method getInstance = managerClass.getDeclaredMethod("getInstance");
            getInstance.setAccessible(true);
            Object manager = getInstance.invoke(null);
            Method getDisplay = managerClass.getDeclaredMethod("getRealDisplay", int.class);
            getDisplay.setAccessible(true);
            Display display = (Display) getDisplay.invoke(manager, 0);
            return display == null ? 0 : display.getRotation();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private byte[] success(int operation, PayloadWriter payload) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        data.writeByte(PROTOCOL_VERSION);
        data.writeByte(STATUS_OK);
        data.writeByte(operation);
        payload.write(data);
        data.flush();
        return bytes.toByteArray();
    }

    private byte[] actionSuccess(int operation) throws IOException {
        return success(operation, out -> out.writeLong(SystemClock.elapsedRealtime()));
    }

    private byte[] errorResponse(int operation, String message) throws IOException {
        return errorBody(operation, message);
    }

    private byte[] errorBody(int operation, String message) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(bytes);
        data.writeByte(PROTOCOL_VERSION);
        data.writeByte(STATUS_ERROR);
        data.writeByte(operation & 0xFF);
        writeUtf8(data, message, 2048);
        data.flush();
        return bytes.toByteArray();
    }

    private static byte[] readFrame(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 2 || length > MAX_FRAME_BYTES) throw new IOException("Invalid request frame size");
        byte[] body = new byte[length];
        input.readFully(body);
        return body;
    }

    private static void writeFrame(DataOutputStream output, byte[] body) throws IOException {
        if (body.length < 3 || body.length > MAX_FRAME_BYTES) throw new IOException("Invalid response frame size");
        output.writeInt(body.length);
        output.write(body);
        output.flush();
    }

    private static double readNormalized(DataInputStream input) throws IOException {
        double value = input.readDouble();
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException("Coordinate must be finite and between 0 and 1");
        }
        return value;
    }

    private static void requireDuration(long duration, long min, long max, String name) {
        if (duration < min || duration > max) {
            throw new IllegalArgumentException(name + " duration is outside the supported range");
        }
    }

    private static String readUtf8(DataInputStream input, int maxBytes) throws IOException {
        int length = input.readInt();
        if (length <= 0 || length > maxBytes) throw new IOException("Invalid UTF-8 field length");
        byte[] value = new byte[length];
        input.readFully(value);
        return new String(value, StandardCharsets.UTF_8);
    }

    private static void writeUtf8(DataOutputStream output, String value, int maxBytes) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) throw new IOException("UTF-8 field exceeds size limit");
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static void requireNoTrailingBytes(DataInputStream input) throws IOException {
        if (input.available() != 0) throw new IOException("Unexpected trailing request data");
    }

    private static int pngInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) message = error.getClass().getSimpleName();
        return message.length() <= 2048 ? message : message.substring(0, 2048);
    }

    private interface PayloadWriter {
        void write(DataOutputStream output) throws IOException;
    }
}
