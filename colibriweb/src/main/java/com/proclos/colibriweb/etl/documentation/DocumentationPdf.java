package com.proclos.colibriweb.etl.documentation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FSFontUseCase;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;

/**
 * The PDF of a {@link ProjectDocumentation}: {@link DocumentationHtml}'s document rendered with OpenHTMLtoPDF. The graphs
 * stay vectors (Batik), each on a page sized after it ({@link GraphPage}); bookmarks from the headings, page numbers,
 * Roboto and Roboto Mono embedded (the application's own font files).
 */
public final class DocumentationPdf {

    private static final String FONTS = "/META-INF/resources/resources/design/fonts/";

    private DocumentationPdf() {
    }

    public static byte[] render(ProjectDocumentation doc) throws IOException {
        String html = DocumentationHtml.renderForPdf(doc);
        ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.withHtmlContent(html, null);
        font(builder, "Roboto", "Roboto/Roboto-Regular.ttf", 400, FontStyle.NORMAL);
        font(builder, "Roboto", "Roboto/Roboto-Italic.ttf", 400, FontStyle.ITALIC);
        font(builder, "Roboto", "Roboto/Roboto-Medium.ttf", 500, FontStyle.NORMAL);
        font(builder, "Roboto", "Roboto/Roboto-Bold.ttf", 700, FontStyle.NORMAL);
        font(builder, "Roboto Mono", "RobotoMono/RobotoMono-Regular.ttf", 400, FontStyle.NORMAL);
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.toStream(out);
        builder.run();
        return out.toByteArray();
    }

    /** The font for the text and, through the builder, for the SVG renderer. */
    private static void font(PdfRendererBuilder builder, String family, String file, int weight, FontStyle style) {
        builder.useFont(() -> stream(file), family, weight, style, true, EnumSet.of(FSFontUseCase.DOCUMENT, FSFontUseCase.SVG));
    }

    private static InputStream stream(String file) {
        InputStream in = DocumentationPdf.class.getResourceAsStream(FONTS + file);
        if (in == null) {
            throw new IllegalStateException("Font " + FONTS + file + " is missing");
        }
        return in;
    }
}
