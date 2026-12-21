package io.github.willkergomes.agentkit.structured;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Low-token pipe-delimited table serializer for compact LLM prompt context.
 */
public final class PipeTableSerializer {

    private static final Pattern NEWLINES = Pattern.compile("\\r\\n|[\\r\\n]");

    private PipeTableSerializer() {}

    /**
     * Immutable serialization options for {@link PipeTableSerializer}.
     */
    public record Options(
            List<String> columns,
            String title,
            Integer maxRows,
            boolean omitEmptyColumns,
            String nullRepr) {

        public Options {
            columns = columns == null ? null : List.copyOf(columns);
            if (maxRows != null && maxRows < 0) {
                throw new IllegalArgumentException("maxRows must be >= 0, got " + maxRows);
            }
            nullRepr = nullRepr == null ? "" : nullRepr;
        }

        public static Options defaults() {
            return new Options(null, null, null, false, "");
        }

        public static Builder builder() {
            return new Builder();
        }

        /**
         * Fluent builder for {@link Options}.
         */
        public static final class Builder {
            private List<String> columns;
            private String title;
            private Integer maxRows;
            private boolean omitEmptyColumns;
            private String nullRepr = "";

            private Builder() {}

            public Builder columns(List<String> columns) {
                this.columns = columns;
                return this;
            }

            public Builder title(String title) {
                this.title = title;
                return this;
            }

            public Builder maxRows(Integer maxRows) {
                this.maxRows = maxRows;
                return this;
            }

            public Builder omitEmptyColumns(boolean omitEmptyColumns) {
                this.omitEmptyColumns = omitEmptyColumns;
                return this;
            }

            public Builder nullRepr(String nullRepr) {
                this.nullRepr = nullRepr;
                return this;
            }

            public Options build() {
                return new Options(columns, title, maxRows, omitEmptyColumns, nullRepr);
            }
        }
    }

    public static String serialize(List<? extends Map<String, ?>> rows) {
        return serialize(rows, Options.defaults());
    }

    public static String serialize(List<? extends Map<String, ?>> rows, List<String> columns) {
        return serialize(rows, Options.builder().columns(columns).build());
    }

    public static String serialize(List<? extends Map<String, ?>> rows, Options options) {
        Options eff = options != null ? options : Options.defaults();
        String title = eff.title() != null && !eff.title().isBlank() ? eff.title() : null;
        if (rows == null || rows.isEmpty()) {
            return title != null ? title + "\n(empty)" : "(empty)";
        }

        int totalRows = rows.size();
        int limit = eff.maxRows() != null ? Math.min(eff.maxRows(), totalRows) : totalRows;
        List<? extends Map<String, ?>> visibleRows = rows.subList(0, limit);
        int truncated = totalRows - limit;

        List<String> columns = resolveColumns(rows, eff.columns());
        if (eff.omitEmptyColumns()) {
            columns = filterNonEmptyColumns(columns, visibleRows);
        }
        if (columns.isEmpty() || visibleRows.isEmpty()) {
            String emptyOut = title != null ? title + "\n(empty)" : "(empty)";
            if (truncated > 0) {
                return emptyOut + "\n... (" + truncated + " more rows truncated)";
            }
            return emptyOut;
        }

        StringBuilder sb = new StringBuilder();
        if (title != null) {
            sb.append(title).append('\n');
        }
        appendRow(sb, columns);
        for (Map<String, ?> row : visibleRows) {
            sb.append('\n');
            List<String> cells = new ArrayList<>(columns.size());
            for (String col : columns) {
                Object value = row == null ? null : row.get(col);
                cells.add(formatCell(value, eff.nullRepr()));
            }
            appendRow(sb, cells);
        }
        if (truncated > 0) {
            sb.append("\n... (").append(truncated).append(" more rows truncated)");
        }
        return sb.toString();
    }

    private static List<String> resolveColumns(
            List<? extends Map<String, ?>> rows, List<String> explicitColumns) {
        if (explicitColumns != null && !explicitColumns.isEmpty()) {
            return explicitColumns;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, ?> row : rows) {
            if (row != null) {
                seen.addAll(row.keySet());
            }
        }
        return List.copyOf(seen);
    }

    private static List<String> filterNonEmptyColumns(
            List<String> columns, List<? extends Map<String, ?>> rows) {
        List<String> nonEmpty = new ArrayList<>();
        for (String col : columns) {
            for (Map<String, ?> row : rows) {
                if (row != null && !isEmptyValue(row.get(col))) {
                    nonEmpty.add(col);
                    break;
                }
            }
        }
        return nonEmpty;
    }

    private static boolean isEmptyValue(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String s) {
            return s.isBlank();
        }
        if (value instanceof Collection<?> c) {
            return c.isEmpty();
        }
        if (value instanceof Map<?, ?> m) {
            return m.isEmpty();
        }
        return false;
    }

    private static void appendRow(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            sb.append(escapeCell(cells.get(i)));
        }
    }

    private static String escapeCell(String raw) {
        String collapsed = NEWLINES.matcher(raw).replaceAll(" ");
        return collapsed.replace("|", "\\|");
    }

    private static String formatCell(Object value, String nullRepr) {
        if (value == null) {
            return nullRepr;
        }
        if (value instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (value instanceof Number num) {
            return formatNumber(num);
        }
        if (value instanceof Map<?, ?> || value instanceof Collection<?>) {
            return SimpleJsonCodec.INSTANCE.stringify(value);
        }
        return Objects.toString(value);
    }

    private static String formatNumber(Number num) {
        if (num instanceof Double d) {
            if (!Double.isFinite(d)) {
                return Double.toString(d);
            }
            return formatBigDecimal(BigDecimal.valueOf(d));
        }
        if (num instanceof Float f) {
            if (!Float.isFinite(f)) {
                return Float.toString(f);
            }
            return formatBigDecimal(BigDecimal.valueOf(f.doubleValue()));
        }
        if (num instanceof BigDecimal bd) {
            return formatBigDecimal(bd);
        }
        return num.toString();
    }

    private static String formatBigDecimal(BigDecimal bd) {
        BigDecimal scaled = bd.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        if (scaled.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return scaled.toPlainString();
    }
}
