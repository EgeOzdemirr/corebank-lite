package io.github.egeozdemirr.corebank.evidence;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** A table as RFC 4180 writes it: comma separated, CRLF, and quotes where a value needs them. */
public final class CsvTable {

    private static final String LINE_END = "\r\n";
    private static final String QUOTE = "\"";

    private final int columns;
    private final List<String> lines = new ArrayList<>();

    public CsvTable(String... header) {
        this.columns = header.length;
        row((Object[]) header);
    }

    public CsvTable row(Object... values) {
        if (values.length != columns) {
            throw new IllegalArgumentException("a row has a value for each of the " + columns + " columns");
        }
        lines.add(Arrays.stream(values).map(CsvTable::quoted).collect(Collectors.joining(",")));
        return this;
    }

    public PackFile as(String path) {
        return PackFile.text(path, lines.stream().map(line -> line + LINE_END).collect(Collectors.joining()));
    }

    private static String quoted(Object value) {
        String text = value.toString();
        boolean plain = text.chars().noneMatch(character -> ",\"\r\n".indexOf(character) >= 0);
        return plain ? text : QUOTE + text.replace(QUOTE, QUOTE + QUOTE) + QUOTE;
    }
}
