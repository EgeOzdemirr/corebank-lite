package io.github.egeozdemirr.corebank.evidence;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;

/**
 * Lines of text on A4 pages. The fonts are two every PDF reader brings along, whose Latin letters are enough for ids,
 * codes, amounts and times; a pack holds nothing else (ADR-0034).
 */
public final class PdfReport {

    private static final PDFont BODY = new PDType1Font(FontName.COURIER);
    private static final PDFont HEADING = new PDType1Font(FontName.HELVETICA_BOLD);
    private static final int BODY_SIZE = 8;
    private static final int HEADING_SIZE = 12;
    private static final int LEADING = 12;
    private static final int MARGIN = 45;
    /** Characters of the body font, which are all equally wide, between the margins. */
    private static final int LINE_LENGTH = 98;
    private static final int LINES_PER_PAGE = 60;
    private static final String INDENT = "    ";

    private final List<Line> lines = new ArrayList<>();

    public PdfReport heading(String text) {
        if (!lines.isEmpty()) {
            lines.add(new Line("", BODY, BODY_SIZE));
        }
        lines.add(new Line(text, HEADING, HEADING_SIZE));
        return this;
    }

    /** Text longer than a line goes on in the next one. */
    public PdfReport line(String text) {
        String rest = text;
        while (rest.length() > LINE_LENGTH) {
            int space = rest.lastIndexOf(' ', LINE_LENGTH);
            // A word longer than a line is cut; the indent's own spaces are no place to break, or this would never end.
            int end = space > INDENT.length() ? space : LINE_LENGTH;
            lines.add(new Line(rest.substring(0, end), BODY, BODY_SIZE));
            rest = INDENT + rest.substring(end).stripLeading();
        }
        lines.add(new Line(rest, BODY, BODY_SIZE));
        return this;
    }

    public PdfReport fact(String name, Object value) {
        return line("%-22s %s".formatted(name, value));
    }

    /**
     * @param madeAt goes into the document's id in place of the clock, so the same evidence gives the same bytes
     */
    public PackFile as(String path, Instant madeAt) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (int first = 0; first < lines.size(); first += LINES_PER_PAGE) {
                addPage(document, lines.subList(first, Math.min(first + LINES_PER_PAGE, lines.size())));
            }
            document.setDocumentId(madeAt.toEpochMilli());
            document.save(output);
            return new PackFile(path, output.toByteArray());
        } catch (IOException unwritable) {
            throw new UncheckedIOException("the report was not written", unwritable);
        }
    }

    private static void addPage(PDDocument document, List<Line> onPage) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        try (PDPageContentStream text = new PDPageContentStream(document, page)) {
            text.beginText();
            text.setLeading(LEADING);
            text.newLineAtOffset(MARGIN, PDRectangle.A4.getHeight() - MARGIN);
            for (Line line : onPage) {
                text.setFont(line.font(), line.size());
                text.showText(line.text());
                text.newLine();
            }
            text.endText();
        }
    }

    private record Line(String text, PDFont font, int size) {
    }
}
