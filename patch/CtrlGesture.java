package dev.gboard.ctrl;

import android.graphics.Rect;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

public final class CtrlGesture implements InvocationHandler {
    private static final long CTRL_HOLD_MS = 125;
    private static final long SHORTCUT_HOLD_MS = 400;
    private static final int SYMBOLS = 0x7f0b2462;
    private static final int SYMBOLS_ALTERNATE = 0x7f0b2483;
    private static final int DELETE = 0x7f0b0df3;
    private static final int DELETE_ALTERNATE = 0x7f0b0df4;
    private static final int DELETE_DESCRIPTION = 0x7f1404e7;

    private final InputMethodService ime;
    private final Window.Callback original;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final TextSelection selection = new TextSelection();
    private final Runnable activateCtrl = new Runnable() {
        @Override public void run() {
            activate();
        }
    };
    private final Runnable runLongShortcut = new Runnable() {
        @Override public void run() {
            executeHeldShortcut();
        }
    };

    private MotionEvent down;
    private View ownerKey;
    private boolean ctrlActive;
    private int owner = -1;
    private int shortcutFinger = -1;
    private View shortcutKey;
    private TextSelection.Direction direction;
    private boolean deleteShortcut;
    private long shortcutStarted;
    private boolean heldShortcutRan;
    private InputConnection selectionEditor;
    private boolean captured;

    private CtrlGesture(InputMethodService ime, Window.Callback original) {
        this.ime = ime;
        this.original = original;
    }

    public static void install(InputMethodService ime) {
        if (ime.getWindow() == null) return;
        Window window = ime.getWindow().getWindow();
        if (window == null) return;
        Window.Callback original = window.getCallback();
        if (original == null) return;
        Window.Callback callback = (Window.Callback) Proxy.newProxyInstance(
                CtrlGesture.class.getClassLoader(), new Class<?>[] {Window.Callback.class},
                new CtrlGesture(ime, original));
        window.setCallback(callback);
    }

    @Override public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        if (method.getName().equals("dispatchTouchEvent")) {
            return touch((MotionEvent) arguments[0]);
        }
        try {
            return method.invoke(original, arguments);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private boolean touch(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        int pointer = event.getPointerId(index);
        if (action == MotionEvent.ACTION_DOWN) {
            clear();
            View key = hit(event, index);
            if (isSymbols(key)) {
                down = MotionEvent.obtain(event);
                owner = pointer;
                ownerKey = key;
                timer.postAtTime(activateCtrl, event.getEventTime() + CTRL_HOLD_MS);
                captured = true;
                return true;
            }
        }
        if (!captured) return original.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_CANCEL) {
            clear();
            return true;
        }
        if (owner == -1) return true;
        boolean held = event.getEventTime() - down.getEventTime() >= CTRL_HOLD_MS;
        if (held) activate();
        if (action == MotionEvent.ACTION_POINTER_DOWN && held && shortcutFinger == -1) {
            shortcutFinger = pointer;
            shortcutKey = hit(event, index);
            direction = directionOf(shortcutKey);
            deleteShortcut = isDelete(shortcutKey);
            shortcutStarted = event.getEventTime();
            if (direction != null || deleteShortcut) {
                timer.postAtTime(runLongShortcut, shortcutStarted + SHORTCUT_HOLD_MS);
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!held) {
                int ownerIndex = event.findPointerIndex(owner);
                if (ownerIndex < 0 || hit(event, ownerIndex) != ownerKey) releaseOwner();
            }
            if (shortcutKey != null) {
                int shortcutIndex = event.findPointerIndex(shortcutFinger);
                if (shortcutIndex < 0 || hit(event, shortcutIndex) != shortcutKey) releaseShortcut();
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            if (pointer == owner) {
                try {
                    if (!held && action == MotionEvent.ACTION_UP && hit(event, index) == ownerKey) {
                        original.dispatchTouchEvent(down);
                        original.dispatchTouchEvent(event);
                    }
                } finally {
                    releaseOwner();
                }
            } else if (pointer == shortcutFinger) {
                if (shortcutKey != null && shortcutKey == hit(event, index) && !heldShortcutRan) {
                    boolean longPress = event.getEventTime() - shortcutStarted >= SHORTCUT_HOLD_MS;
                    if (deleteShortcut) deleteText(longPress);
                    else if (direction != null) extendSelection(longPress);
                    else execute(shortcutKey);
                }
                releaseShortcut();
            }
        }
        return true;
    }

    private void clear() {
        releaseOwner();
        captured = false;
    }

    private void activate() {
        if (ownerKey == null || ctrlActive || !ownerKey.isShown()) return;
        ctrlActive = true;
        ownerKey.setPressed(true);
        ownerKey.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void executeHeldShortcut() {
        if (!ctrlActive || shortcutKey == null || !shortcutKey.isShown() || !ownerKey.isShown()) return;
        heldShortcutRan = true;
        if (deleteShortcut) deleteText(true);
        else extendSelection(true);
    }

    private void releaseOwner() {
        timer.removeCallbacks(activateCtrl);
        if (ctrlActive) ownerKey.setPressed(false);
        ctrlActive = false;
        ownerKey = null;
        if (down != null) down.recycle();
        down = null;
        owner = -1;
        releaseShortcut();
        selectionEditor = null;
        selection.reset();
    }

    private void releaseShortcut() {
        timer.removeCallbacks(runLongShortcut);
        shortcutFinger = -1;
        shortcutKey = null;
        direction = null;
        deleteShortcut = false;
        heldShortcutRan = false;
    }

    private static TextSelection.Direction directionOf(View key) {
        if (key == null) return null;
        if (hasLabel(key, "k")) return TextSelection.Direction.LEFT;
        if (hasLabel(key, "l")) return TextSelection.Direction.DOWN;
        if (hasLabel(key, "ñ")) return TextSelection.Direction.RIGHT;
        if (hasLabel(key, "o")) return TextSelection.Direction.UP;
        return null;
    }

    private void extendSelection(boolean entireSide) {
        InputConnection editor = ime.getCurrentInputConnection();
        if (editor == null) return;
        if (editor != selectionEditor) {
            selection.reset();
            selectionEditor = editor;
        }
        ExtractedText snapshot = editor.getExtractedText(new ExtractedTextRequest(), 0);
        if (snapshot == null || snapshot.text == null
                || snapshot.startOffset != 0 || snapshot.partialStartOffset != -1) return;
        String text = snapshot.text.toString();
        if (snapshot.selectionStart < 0 || snapshot.selectionEnd < 0
                || snapshot.selectionStart > text.length() || snapshot.selectionEnd > text.length()) {
            return;
        }
        selection.move(text, snapshot.selectionStart, snapshot.selectionEnd, direction, entireSide);
        if (!editor.setSelection(selection.anchor(), selection.active())) selection.reset();
    }

    private View hit(MotionEvent event, int index) {
        float x = event.getRawX() + event.getX(index) - event.getX();
        float y = event.getRawY() + event.getY(index) - event.getY();
        return findKey(ime.getWindow().getWindow().getDecorView(), (int) x, (int) y,
                new Rect(), new int[2]);
    }

    private static View findKey(View view, int x, int y, Rect bounds, int[] position) {
        if (view.getVisibility() != View.VISIBLE || !view.getLocalVisibleRect(bounds)) return null;
        view.getLocationOnScreen(position);
        if (!bounds.contains(x - position[0], y - position[1])) return null;
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals("com.google.android.libraries.inputmethod.widgets.SoftKeyView")) {
                return view;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View result = findKey(group.getChildAt(i), x, y, bounds, position);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static boolean isSymbols(View view) {
        if (view == null) return false;
        int id = view.getId();
        return id == SYMBOLS || id == SYMBOLS_ALTERNATE || hasLabel(view, "?123");
    }

    private static boolean hasLabel(View view, String text) {
        if (view.getVisibility() != View.VISIBLE) return false;
        if (view instanceof TextView && text.equalsIgnoreCase(((TextView) view).getText().toString())) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasLabel(group.getChildAt(i), text)) return true;
            }
        }
        return false;
    }

    private void execute(View key) {
        selection.reset();
        InputConnection editor = ime.getCurrentInputConnection();
        if (editor == null) return;
        if (hasLabel(key, "a")) editor.performContextMenuAction(android.R.id.selectAll);
        else if (hasLabel(key, "c")) editor.performContextMenuAction(android.R.id.copy);
        else if (hasLabel(key, "x")) editor.performContextMenuAction(android.R.id.cut);
        else if (hasLabel(key, "v")) editor.performContextMenuAction(android.R.id.paste);
        else if (hasLabel(key, "z")) history(editor, "undo", KeyEvent.KEYCODE_Z);
        else if (hasLabel(key, "y")) history(editor, "redo", KeyEvent.KEYCODE_Y);
    }

    private void history(InputConnection editor, String action, int code) {
        int id = ime.getResources().getIdentifier(action, "id", "android");
        if (id != 0 && editor.performContextMenuAction(id)) return;
        long now = android.os.SystemClock.uptimeMillis();
        int ctrl = KeyEvent.META_CTRL_ON;
        editor.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, ctrl));
        editor.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, ctrl));
    }

    private boolean isDelete(View key) {
        if (key == null) return false;
        int id = key.getId();
        CharSequence label = key.getContentDescription();
        return id == DELETE || id == DELETE_ALTERNATE
                || (label != null && ime.getText(DELETE_DESCRIPTION).toString().contentEquals(label));
    }

    private void deleteText(boolean entireField) {
        InputConnection editor = ime.getCurrentInputConnection();
        if (editor == null) return;
        editor.finishComposingText();
        ExtractedText snapshot = editor.getExtractedText(new ExtractedTextRequest(), 0);
        if (snapshot == null || snapshot.text == null || snapshot.text.length() == 0
                || snapshot.startOffset != 0 || snapshot.partialStartOffset != -1) return;
        String text = snapshot.text.toString();

        if (entireField) {
            selection.reset();
            if (editor.performContextMenuAction(android.R.id.selectAll)) {
                deleteVerifiedSelection(editor, text);
            }
            return;
        }

        int start = snapshot.selectionStart;
        int end = snapshot.selectionEnd;
        if (start < 0 || start > text.length() || end < 0 || end > text.length()) return;
        int cursor = editor == selectionEditor ? selection.activeEndpoint(start, end) : end;
        selection.reset();
        if (cursor == 0) return;
        int previousWord = TextSelection.wordBoundary(text, cursor, false);
        if (start == end) {
            editor.deleteSurroundingText(cursor - previousWord, 0);
        } else if (editor.setSelection(previousWord, cursor)) {
            deleteVerifiedSelection(editor, text.substring(previousWord, cursor));
        }
    }

    private static void deleteVerifiedSelection(InputConnection editor, String expected) {
        CharSequence selected = editor.getSelectedText(0);
        if (selected != null && expected.contentEquals(selected)) editor.commitText("", 1);
    }
}
