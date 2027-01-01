package com.proclos.colibriweb.etl.documentation;

/**
 * The PDF page of one flow graph: the smallest of A4, A3 and A2 (landscape for a graph wider than high) on which the
 * graph keeps at least {@link #MIN_SCALE} of its size, so its labels (9 to 12 px) stay at about 6 pt or more; a larger
 * graph goes on A2 scaled to fit. The page's height is trimmed to the graph. The text chapters stay A4 portrait. A PDF viewer zooms into the vector graph.
 */
record GraphPage(String format, double widthMm, double heightMm, double scale) {

    static final double MIN_SCALE = 0.8;
    static final double MARGIN_MM = 10;
    /** Room for the heading and caption above the graph. */
    static final double CAPTION_MM = 22;
    static final double MIN_HEIGHT_MM = 105;

    private static final String[] FORMATS = { "A4", "A3", "A2" };
    private static final double[][] SIZES = { { 210, 297 }, { 297, 420 }, { 420, 594 } };

    /** The page for a graph of that size in CSS px (1/96 in). */
    static GraphPage of(double widthPx, double heightPx) {
        boolean landscape = widthPx >= heightPx;
        GraphPage page = null;
        for (int i = 0; i < FORMATS.length; i++) {
            double w = landscape ? SIZES[i][1] : SIZES[i][0];
            double h = landscape ? SIZES[i][0] : SIZES[i][1];
            double scale = widthPx <= 0 || heightPx <= 0 ? 1
                    : Math.min(1, Math.min(px(w - 2 * MARGIN_MM) / widthPx, px(h - 2 * MARGIN_MM - CAPTION_MM) / heightPx));
            page = new GraphPage(FORMATS[i], w, h, scale);
            if (scale >= MIN_SCALE) {
                break;
            }
        }
        // the page's height trimmed to the graph (the width stays the format's), not below a postcard's
        double needed = mm(heightPx * page.scale) + 2 * MARGIN_MM + CAPTION_MM + 4;
        return new GraphPage(page.format, page.widthMm, Math.max(MIN_HEIGHT_MM, Math.min(page.heightMm, Math.ceil(needed))), page.scale);
    }

    /** The width between the page's margins. */
    double contentWidthMm() {
        return widthMm - 2 * MARGIN_MM;
    }

    /** The named page rule for the document's head. */
    String rule(String name) {
        return "@page " + name + " { size: " + DocumentationHtml.fmt(widthMm) + "mm " + DocumentationHtml.fmt(heightMm) + "mm; margin: "
                + DocumentationHtml.fmt(MARGIN_MM) + "mm; }";
    }

    private static double mm(double px) {
        return px / 96 * 25.4;
    }

    private static double px(double mm) {
        return mm / 25.4 * 96;
    }
}
