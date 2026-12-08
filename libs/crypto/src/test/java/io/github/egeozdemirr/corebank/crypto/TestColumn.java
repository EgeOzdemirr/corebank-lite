package io.github.egeozdemirr.corebank.crypto;

/** Columns of a made-up table; services list their own. */
enum TestColumn implements EncryptedColumn {

    HOLDER_NAME("account", "holder_name"),
    HOLDER_TCKN("account", "holder_tckn");

    private final String table;
    private final String column;

    TestColumn(String table, String column) {
        this.table = table;
        this.column = column;
    }

    @Override
    public String table() {
        return table;
    }

    @Override
    public String column() {
        return column;
    }
}
