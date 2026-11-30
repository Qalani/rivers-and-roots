package dev.riversandroots.client.survey;

import java.util.List;

/** Shared pixel geometry for rendering, hit testing and headless layout checks. */
public record SurveyScreenLayout(
        int width,
        int height,
        int sideWidth,
        int sideX,
        int contentTop,
        int contentBottom,
        boolean stackedTabs,
        int controlsWidth,
        int controlHalf) {
    public record Rect(int x, int y, int width, int height) {
        public int right() {
            return x + width;
        }

        public int bottom() {
            return y + height;
        }

        public boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }

        public boolean overlaps(Rect other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }

    public static SurveyScreenLayout at(int width, int height) {
        int sideWidth = width >= 600 ? 250 : width >= 420 ? 190 : 146;
        sideWidth = Math.min(sideWidth, Math.max(120, width / 2));
        int sideX = width - sideWidth - 8;
        boolean stacked = sideWidth < 250;
        int controls = Math.max(90, Math.min(360, sideX - 24));
        return new SurveyScreenLayout(
                width,
                height,
                sideWidth,
                sideX,
                stacked ? 148 : 124,
                height - 64,
                stacked,
                controls,
                (controls - 4) / 2);
    }

    public List<Rect> tabs() {
        if (stackedTabs) {
            int half = (sideWidth - 24) / 2;
            return List.of(
                    new Rect(sideX + 8, 98, half, 20),
                    new Rect(sideX + 16 + half, 98, half, 20),
                    new Rect(sideX + 8, 122, half, 20),
                    new Rect(sideX + 16 + half, 122, half, 20));
        }
        int quarter = (sideWidth - 28) / 4;
        return List.of(
                new Rect(sideX + 8, 98, quarter, 20),
                new Rect(sideX + 12 + quarter, 98, quarter, 20),
                new Rect(sideX + 16 + quarter * 2, 98, quarter, 20),
                new Rect(sideX + 20 + quarter * 3, 98, sideWidth - 28 - quarter * 3, 20));
    }

    public Rect content() {
        return new Rect(sideX + 6, contentTop, sideWidth - 10, contentBottom - contentTop);
    }

    public Rect refresh(boolean beavers) {
        return new Rect(sideX + 8, height - 54, beavers ? sideWidth - 16 : (sideWidth - 24) / 2, 20);
    }

    public Rect claim() {
        int half = (sideWidth - 24) / 2;
        return new Rect(sideX + 16 + half, height - 54, half, 20);
    }

    public Rect close() {
        return new Rect(sideX + 8, height - 30, sideWidth - 16, 20);
    }

    public Rect focus(boolean beavers) {
        return new Rect(12, height - 66, beavers ? controlsWidth : controlHalf, 20);
    }

    public Rect track() {
        return new Rect(16 + controlHalf, height - 66, controlHalf, 20);
    }

    public Rect size() {
        return new Rect(sideX + 8, 13, sideWidth - 16, 20);
    }

    public Rect sizeOption(int index) {
        return new Rect(sideX + 8, 39 + index * 22, sideWidth - 16, 20);
    }

    public Rect sizeMenu() {
        return new Rect(sideX + 4, 36, sideWidth - 8, 94);
    }

    public Rect coordinates() {
        return new Rect(8, height - 82, sideX - 12, 14);
    }

    public Rect help() {
        return new Rect(8, height - 41, sideX - 12, 33);
    }

    public Rect notice(int lines) {
        int noticeY = sideX < 205 ? 95 : 73;
        int noticeWidth = Math.min(300, Math.max(90, sideX - 24));
        return new Rect(8, noticeY - 4, noticeWidth + 8, Math.min(4, lines) * 11 + 7);
    }
}
