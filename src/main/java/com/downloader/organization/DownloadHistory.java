package com.downloader.organization;

import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Views and CSV output for retained download records. */
public final class DownloadHistory {
    private DownloadHistory() {}
    public enum Order {
        NEWEST("Newest added"), OLDEST("Oldest added"), NAME("File name"), SIZE("Size");
        private final String label;
        Order(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }
    public static boolean contains(Download d) {
        return d.getStatus() == DownloadStatus.COMPLETED || d.getStatus() == DownloadStatus.SEEDING
                || d.getStatus() == DownloadStatus.FAILED || d.getStatus() == DownloadStatus.CANCELLED;
    }
    public static Comparator<Download> comparator(Order order) {
        Comparator<Download> date = Comparator.comparingLong(Download::getCreatedAtEpochMs);
        Comparator<Download> name = Comparator.comparing(d -> d.getFileName() == null ? "" : d.getFileName(),
                String.CASE_INSENSITIVE_ORDER);
        return (switch (order) {
            case NEWEST -> date.reversed();
            case OLDEST -> date;
            case NAME -> name;
            case SIZE -> Comparator.comparingLong(Download::getTotalSize).reversed();
        }).thenComparing(Download::getId, Comparator.nullsLast(Comparator.naturalOrder()));
    }
    public record Row(String fileName, String status, String type, String category, String packageName,
                      long size, long downloaded, String added, String completed, String sha256) {
        public static Row of(Download d) {
            return new Row(d.getFileName(), d.getStatus().getDisplayName(), d.getSourceType(), d.getCategory(),
                    d.getPackageName(), d.getTotalSize(), d.getDownloadedSize(), date(d.getCreatedAtEpochMs()),
                    date(d.getCompletedAtEpochMs()), d.getSha256Checksum());
        }
    }
    private static String date(long millis) { return millis > 0 ? Instant.ofEpochMilli(millis).toString() : ""; }
    public static void writeCsv(Writer out, List<Row> rows) throws IOException {
        out.write("File name,Status,Type,Category,Package,Size bytes,Downloaded bytes,Added UTC,Completed UTC,SHA-256\r\n");
        for (Row r : rows) {
            out.write(String.join(",", cell(r.fileName()), cell(r.status()), cell(r.type()), cell(r.category()),
                    cell(r.packageName()), Long.toString(r.size()), Long.toString(r.downloaded()),
                    cell(r.added()), cell(r.completed()), cell(r.sha256())));
            out.write("\r\n");
        }
    }
    private static String cell(String value) {
        String s = value == null ? "" : value;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
