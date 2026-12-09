package dev.gboard.ctrl;

import java.text.BreakIterator;
import java.util.Locale;

final class TextSelection {
    enum Direction { LEFT, DOWN, RIGHT, UP }

    private int anchor = -1;
    private int active = -1;
    private int column = -1;

    void reset() {
        anchor = -1;
        active = -1;
        column = -1;
    }

    int anchor() {
        return anchor;
    }

    int active() {
        return active;
    }

    int activeEndpoint(int start, int end) {
        return matches(start, end) ? active : end;
    }

    private boolean matches(int start, int end) {
        return (start == anchor && end == active) || (start == active && end == anchor);
    }

    void move(String text, int start, int end, Direction direction, boolean entireSide) {
        if (!matches(start, end)) {
            anchor = start;
            active = end;
            column = -1;
        }
        boolean forward = direction == Direction.RIGHT || direction == Direction.DOWN;
        if (entireSide) {
            active = forward ? text.length() : 0;
            column = -1;
        } else if (direction == Direction.LEFT || direction == Direction.RIGHT) {
            int target = wordBoundary(text, active, forward);
            // Reversing past the fixed endpoint first collapses the selection.
            if ((active < anchor && target > anchor) || (active > anchor && target < anchor)) {
                target = anchor;
            }
            active = target;
            column = -1;
        } else {
            active = nextLine(text, active, forward);
        }
    }

    int moveCursor(String text, int start, int end, Direction direction, boolean byWord) {
        if (!matches(start, end)) column = -1;
        boolean forward = direction == Direction.RIGHT || direction == Direction.DOWN;
        int target;
        if (start != end) {
            column = -1;
            target = forward ? Math.max(start, end) : Math.min(start, end);
        } else if (direction == Direction.LEFT || direction == Direction.RIGHT) {
            column = -1;
            target = byWord ? wordBoundary(text, end, forward)
                    : characterBoundary(text, end, forward);
        } else {
            target = nextLine(text, end, forward);
        }
        anchor = target;
        active = target;
        return target;
    }

    private static int characterBoundary(String text, int offset, boolean forward) {
        BreakIterator characters = BreakIterator.getCharacterInstance();
        characters.setText(text);
        int target = forward ? characters.following(offset) : characters.preceding(offset);
        return target == BreakIterator.DONE ? offset : target;
    }

    static int wordBoundary(String text, int cursor, boolean forward) {
        BreakIterator words = BreakIterator.getWordInstance(new Locale("es"));
        words.setText(text);
        int start = cursor;
        for (int end = forward ? words.following(cursor) : words.preceding(cursor);
                end != BreakIterator.DONE; end = forward ? words.next() : words.previous()) {
            int limit = Math.max(start, end);
            for (int i = Math.min(start, end); i < limit; ) {
                int point = text.codePointAt(i);
                if (Character.isLetterOrDigit(point)) return end;
                i += Character.charCount(point);
            }
            start = end;
        }
        return forward ? text.length() : 0;
    }

    private int nextLine(String text, int cursor, boolean down) {
        int start = text.lastIndexOf('\n', cursor - 1) + 1;
        if (column < 0) column = text.codePointCount(start, cursor);
        int nextStart;
        int nextEnd;
        if (down) {
            int lineEnd = text.indexOf('\n', cursor);
            if (lineEnd < 0) return text.length();
            nextStart = lineEnd + 1;
            nextEnd = text.indexOf('\n', nextStart);
            if (nextEnd < 0) nextEnd = text.length();
        } else {
            if (start == 0) return 0;
            nextEnd = start - 1;
            nextStart = text.lastIndexOf('\n', nextEnd - 1) + 1;
        }
        int nextWidth = text.codePointCount(nextStart, nextEnd);
        return text.offsetByCodePoints(nextStart, Math.min(column, nextWidth));
    }
}
