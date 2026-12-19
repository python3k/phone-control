package local.pcphone;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
import android.util.Base64;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class ScreenCommands {

    private static final int MAX_NODES = 300;
    private static final int DEFAULT_SWIPE_MS = 300;
    private static final int TAP_MS = 50;
    private static final int SHOT_SCALE_DIVISOR = 2;

    private final KeyService service;
    private final Consumer<JSONObject> reply;
    private final Executor background = Executors.newSingleThreadExecutor();

    ScreenCommands(KeyService service, Consumer<JSONObject> reply) {
        this.service = service;
        this.reply = reply;
    }

    static boolean isScreenCommand(String line) {
        String name = line.trim().split(" ", 2)[0];
        switch (name) {
            case "tap":
            case "swipe":
            case "back":
            case "home":
            case "recents":
            case "notifications":
            case "click":
            case "type":
            case "read":
            case "shot":
            case "current":
            case "apps":
            case "open":
                return true;
            default:
                return false;
        }
    }

    void run(String line) {
        String[] parts = line.trim().split(" ", 2);
        String name = parts[0];
        String argument = parts.length > 1 ? parts[1] : "";
        try {
            dispatch(name, argument);
        } catch (RuntimeException e) {
            fail(name, String.valueOf(e.getMessage()));
        }
    }

    private void dispatch(String name, String argument) {
        switch (name) {
            case "tap":
                tap(argument);
                break;
            case "swipe":
                swipe(argument);
                break;
            case "back":
                globalAction(name, AccessibilityService.GLOBAL_ACTION_BACK);
                break;
            case "home":
                globalAction(name, AccessibilityService.GLOBAL_ACTION_HOME);
                break;
            case "recents":
                globalAction(name, AccessibilityService.GLOBAL_ACTION_RECENTS);
                break;
            case "notifications":
                globalAction(name, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS);
                break;
            case "click":
                click(argument);
                break;
            case "type":
                type(argument);
                break;
            case "read":
                read();
                break;
            case "shot":
                shot();
                break;
            case "current":
                current();
                break;
            case "apps":
                apps();
                break;
            case "open":
                open(argument);
                break;
            default:
                fail(name, "unknown screen command");
        }
    }

    private void tap(String argument) {
        int[] values = numbers(argument, 2);
        Path path = new Path();
        path.moveTo(values[0], values[1]);
        gesture("tap", path, TAP_MS);
    }

    private void swipe(String argument) {
        int[] values = numbers(argument, 4);
        int duration = values.length > 4 ? values[4] : DEFAULT_SWIPE_MS;
        Path path = new Path();
        path.moveTo(values[0], values[1]);
        path.lineTo(values[2], values[3]);
        gesture("swipe", path, duration);
    }

    private void gesture(String name, Path path, int durationMs) {
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription description = new GestureDescription.Builder().addStroke(stroke).build();
        AccessibilityService.GestureResultCallback callback = new AccessibilityService.GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription completed) {
                ok(name);
            }

            @Override
            public void onCancelled(GestureDescription cancelled) {
                fail(name, "gesture cancelled");
            }
        };
        boolean accepted = service.dispatchGesture(description, callback, null);
        if (!accepted) {
            fail(name, "gesture not accepted");
        }
    }

    private void globalAction(String name, int action) {
        boolean done = service.performGlobalAction(action);
        if (done) {
            ok(name);
        } else {
            fail(name, "action refused");
        }
    }

    private void click(String text) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            fail("click", "no active window");
            return;
        }
        List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByText(text);
        for (AccessibilityNodeInfo match : matches) {
            AccessibilityNodeInfo target = match;
            while (target != null && !target.isClickable()) {
                target = target.getParent();
            }
            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                ok("click");
                return;
            }
        }
        fail("click", "nothing clickable named " + text);
    }

    private void type(String text) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        AccessibilityNodeInfo field = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (field == null) {
            fail("type", "no focused input field");
            return;
        }
        Bundle arguments = new Bundle();
        arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean done = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments);
        if (done) {
            ok("type");
        } else {
            fail("type", "field refused the text");
        }
    }

    private void read() {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            fail("read", "no active window");
            return;
        }
        JSONArray nodes = new JSONArray();
        collect(root, nodes);
        JSONObject answer = answer("read", true);
        put(answer, "package", String.valueOf(root.getPackageName()));
        put(answer, "nodes", nodes);
        reply.accept(answer);
    }

    private void collect(AccessibilityNodeInfo node, JSONArray out) {
        if (node == null || out.length() >= MAX_NODES) {
            return;
        }
        CharSequence text = node.getText();
        CharSequence description = node.getContentDescription();
        if (text != null || description != null) {
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            JSONObject item = new JSONObject();
            put(item, "text", text == null ? null : text.toString());
            put(item, "description", description == null ? null : description.toString());
            put(item, "clickable", node.isClickable());
            put(item, "bounds", bounds.left + "," + bounds.top + "," + bounds.right + "," + bounds.bottom);
            out.put(item);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collect(node.getChild(i), out);
        }
    }

    private void shot() {
        service.takeScreenshot(Display.DEFAULT_DISPLAY, background, new AccessibilityService.TakeScreenshotCallback() {
            @Override
            public void onSuccess(AccessibilityService.ScreenshotResult result) {
                try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                    ColorSpace colorSpace = result.getColorSpace();
                    Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, colorSpace);
                    Bitmap copy = hardware.copy(Bitmap.Config.ARGB_8888, false);
                    Bitmap scaled = Bitmap.createScaledBitmap(copy, copy.getWidth() / SHOT_SCALE_DIVISOR, copy.getHeight() / SHOT_SCALE_DIVISOR, true);
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, png);
                    JSONObject answer = answer("shot", true);
                    put(answer, "png", Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP));
                    reply.accept(answer);
                }
            }

            @Override
            public void onFailure(int errorCode) {
                fail("shot", "screenshot failed with code " + errorCode);
            }
        });
    }

    private void current() {
        JSONObject answer = answer("current", true);
        put(answer, "package", KeyService.foregroundPackage);
        reply.accept(answer);
    }

    private void apps() {
        PackageManager packageManager = service.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        JSONArray list = new JSONArray();
        for (ResolveInfo info : packageManager.queryIntentActivities(launcher, 0)) {
            JSONObject item = new JSONObject();
            put(item, "label", info.loadLabel(packageManager).toString());
            put(item, "package", info.activityInfo.packageName);
            list.put(item);
        }
        JSONObject answer = answer("apps", true);
        put(answer, "apps", list);
        reply.accept(answer);
    }

    private void open(String name) {
        PackageManager packageManager = service.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        String wanted = name.trim().toLowerCase(Locale.ROOT);
        for (ResolveInfo info : packageManager.queryIntentActivities(launcher, 0)) {
            String label = info.loadLabel(packageManager).toString().toLowerCase(Locale.ROOT);
            String packageName = info.activityInfo.packageName;
            if (label.equals(wanted) || packageName.equals(wanted)) {
                Intent start = packageManager.getLaunchIntentForPackage(packageName);
                start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                service.startActivity(start);
                ok("open");
                return;
            }
        }
        fail("open", "no app named " + name);
    }

    private static int[] numbers(String argument, int minimum) {
        String[] parts = argument.trim().split("\\s+");
        if (parts.length < minimum) {
            throw new IllegalArgumentException("expected " + minimum + " numbers");
        }
        int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = Integer.parseInt(parts[i]);
        }
        return values;
    }

    private void ok(String name) {
        reply.accept(answer(name, true));
    }

    private void fail(String name, String message) {
        JSONObject answer = answer(name, false);
        put(answer, "error", message);
        reply.accept(answer);
    }

    private static JSONObject answer(String name, boolean ok) {
        JSONObject json = new JSONObject();
        put(json, "event", "screen");
        put(json, "command", name);
        put(json, "ok", ok);
        return json;
    }

    private static void put(JSONObject json, String key, Object value) {
        try {
            json.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
