package dev.patchwise.ingestion.model;

import com.github.javaparser.Range;
import com.github.javaparser.ast.nodeTypes.NodeWithRange;

public record SourceLocation(
        int startLine,
        int startColumn,
        int endLine,
        int endColumn) {

    public static SourceLocation from(NodeWithRange<?> node) {
        return node.getRange()
                .map(SourceLocation::fromRange)
                .orElse(null);
    }

    private static SourceLocation fromRange(Range range) {
        return new SourceLocation(
                range.begin.line,
                range.begin.column,
                range.end.line,
                range.end.column);
    }
}
