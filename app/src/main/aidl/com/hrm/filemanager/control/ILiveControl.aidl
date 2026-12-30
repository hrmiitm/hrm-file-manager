package com.hrm.filemanager.control;

import android.os.Bundle;

/**
 * Live input from the person at the laptop, sent without waiting and handled in order. Bind with
 * ACTION_LIVE. Unlike IControlService it also works on the lock screen, so programs and AI agents must
 * never be connected to it.
 */
interface ILiveControl {
    const String ACTION_LIVE = "com.hrm.filemanager.control.LIVE";

    const int TOUCH_DOWN = 0;
    const int TOUCH_MOVE = 1;
    const int TOUCH_UP = 2;
    const int TOUCH_CANCEL = 3;
    oneway void touch(int action, int pointer, float x, float y);
    /** Mouse wheel at a point; dx and dy are pixels, positive shows what is further right or down. */
    oneway void scroll(float x, float y, float dx, float dy);
    /** Zoom around a point; above 1 zooms in. */
    oneway void zoom(float x, float y, float factor);
    oneway void text(String text);
    oneway void key(int keyCode, int metaState);
    /** One of the GLOBAL_ values of IControlService. */
    oneway void global(int action);

    /** Keeps the screen on and, with dim, as dark as the phone allows. Ends when the caller disconnects. */
    oneway void setKeepAwake(boolean on, boolean dim);

    /** Swipes the lock screen up so that it asks for the PIN, pattern or password. */
    oneway void showUnlock();
    /**
     * What the lock screen asks for: kind is none, pin, pattern or password. Android hides that screen in
     * every picture, so with pattern the area of the dots comes along: left, top, right, bottom.
     */
    Bundle getUnlock();
    const int UNLOCK_DELETE = 10;
    const int UNLOCK_ENTER = 11;
    /** Presses 0-9, UNLOCK_DELETE or UNLOCK_ENTER on the phone's own PIN pad. Nothing is stored. */
    int pressUnlockKey(int key);
}
