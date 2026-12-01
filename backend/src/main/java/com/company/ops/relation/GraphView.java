package com.company.ops.relation;

import java.util.List;

public record GraphView(List<GraphNode> nodes, List<GraphEdge> edges, boolean truncated) {
}
