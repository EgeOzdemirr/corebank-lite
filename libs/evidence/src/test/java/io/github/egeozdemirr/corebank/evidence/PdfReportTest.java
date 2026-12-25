package io.github.egeozdemirr.corebank.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Instant;
import java.util.stream.Collectors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class PdfReportTest {

    @Test
    void aLongRecord_goesOnOverSeveralPages() throws IOException {
        PdfReport report = new PdfReport();
        for (int line = 1; line <= 150; line++) {
            report.line("line " + line);
        }
        report.line("word ".repeat(40) + "end").line("x".repeat(250));

        byte[] content = report.as("long.pdf", Instant.EPOCH).content();

        try (PDDocument document = Loader.loadPDF(content)) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
            String text = new PDFTextStripper().getText(document).lines().map(String::strip)
                    .collect(Collectors.joining("\n", "", "\n"));
            assertThat(text).contains("line 1\n", "line 150\n", "end\n");
            assertThat(text.chars().filter(character -> character == 'x').count()).isEqualTo(250);
        }
    }
}
