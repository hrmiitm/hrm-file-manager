package com.hrm.filemanager.control;

import android.content.Intent;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

/**
 * Complete actions and reading the screen, for programs and AI agents. Bind with ACTION_CONTROL.
 * Only add methods at the end, and raise VERSION when you do.
 *
 * All coordinates are real screen pixels in the current rotation. Everything except the oneway methods
 * blocks, so never call it on the main thread.
 *
 * Nobody can unlock the phone through this interface: while it asks for its PIN, pattern or password,
 * every action that touches, types or opens something returns RESULT_LOCKED.
 */
interface IControlService {
    const int VERSION = 1;
    const String ACTION_CONTROL = "com.hrm.filemanager.control.CONTROL";

    const int RESULT_OK = 0;
    /** The accessibility service is switched off. */
    const int RESULT_NOT_ENABLED = 1;
    /** Android or the app on screen refused. */
    const int RESULT_FAILED = 2;
    /** The node is gone or shows something else now: read the screen again. */
    const int RESULT_STALE = 3;
    /** This Android version cannot do it. */
    const int RESULT_UNSUPPORTED = 4;
    /** It did not happen in the given time. */
    const int RESULT_TIMEOUT = 5;
    /** No text field has the focus. */
    const int RESULT_NO_FOCUS = 6;
    /** The phone is locked; only its owner can unlock it. */
    const int RESULT_LOCKED = 7;

    /** Works at any time, also while the accessibility service is off. */
    int getVersion();

    /**
     * enabled, locked (the lock screen shows), secured (it will ask for a PIN, pattern or password),
     * interactive (screen on), changes (counter for waitForChange), and while enabled also width, height,
     * rotation (0-3), package, activity, editing (a text field has the focus).
     */
    Bundle getState();

    /**
     * Everything on screen as JSON (UTF-8), or null while the accessibility service is off:
     * { package, activity, width, height, rotation, changes, locked, interactive, truncated?,
     *   windows: [{ type, title?, package?, active?, focused?, bounds,
     *     nodes: [{ id, parent?, class, text?, desc?, hint?, state?, res?, bounds: [left, top, right, bottom], flags? }] }] }
     * windows are listed front to back; type is app, keyboard, system or divider. flags: click, longClick,
     * edit, scroll, checkable, checked, selected, focusable, focused, disabled, password. The text of a
     * password field is never included. A node keeps its id for as long as it is on screen.
     */
    ParcelFileDescriptor readScreen();

    const int NODE_CLICK = 0;
    const int NODE_LONG_CLICK = 1;
    const int NODE_SET_TEXT = 2;
    const int NODE_SCROLL_FORWARD = 3;
    const int NODE_SCROLL_BACKWARD = 4;
    const int NODE_FOCUS = 5;
    /** Acts on a node from one of the last 3 calls of readScreen. text is only used by NODE_SET_TEXT. */
    int performNodeAction(int node, int action, String text);

    const int GESTURE_TAP = 0;        // x, y
    const int GESTURE_DOUBLE_TAP = 1; // x, y
    const int GESTURE_LONG_PRESS = 2; // x, y
    const int GESTURE_SWIPE = 3;      // x1, y1, x2, y2, and more points if wanted
    const int GESTURE_PINCH = 4;      // centre x, centre y, distance between the fingers at the start, at the end
    const int GESTURE_DRAG = 5;       // like GESTURE_SWIPE, but holds the first point until it is picked up
    /** Returns once the gesture is done. durationMs 0 picks a sensible one. */
    int performGesture(int type, in float[] points, int durationMs);

    /** Types at the cursor of the focused text field. */
    int typeText(String text);
    /** An android.view.KeyEvent key code with its meta state. */
    int pressKey(int keyCode, int metaState);

    const int GLOBAL_BACK = 1;
    const int GLOBAL_HOME = 2;
    const int GLOBAL_RECENTS = 3;
    const int GLOBAL_NOTIFICATIONS = 4;
    const int GLOBAL_QUICK_SETTINGS = 5;
    const int GLOBAL_POWER_DIALOG = 6;
    const int GLOBAL_LOCK = 8;
    int performGlobal(int action);

    int openApp(String packageName);
    /** For web addresses and the like. Android lets this service open screens from the background. */
    int openIntent(in Intent intent);

    /** Waits until the screen has changed since the given changes counter (from getState or readScreen). */
    int waitForChange(int sinceChanges, int timeoutMs);
    /**
     * Waits until nothing has changed for quietMs; a screen that is already still returns at once, so use
     * waitForChange first after an action. RESULT_TIMEOUT: it was still changing after timeoutMs.
     */
    int waitForIdle(int quietMs, int timeoutMs);

    const int FORMAT_JPEG = 0;
    const int FORMAT_PNG = 1;
    /**
     * A picture of the screen, also on the lock screen, at most about 3 a second (Android's limit).
     * maxSide 0 keeps the full size. info gets result, and with a picture width and height (of the picture),
     * screenWidth and screenHeight.
     */
    ParcelFileDescriptor takeScreenshot(int maxSide, int format, int quality, out Bundle info);

    /** Switches the screen on. It does not unlock the phone. */
    oneway void wakeUp();

    /** Ends running gestures and waits at once; those calls then return RESULT_FAILED or RESULT_TIMEOUT. */
    void cancelAll();
}
