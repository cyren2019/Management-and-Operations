package com.company.ops.relation;

import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class GraphService {

    static final int MAX_NODES = 200;
    static final int MAX_EDGES = 500;

    private final GraphRepository repository;
    private final ScopeService scopeService;

    public GraphService(GraphRepository repository, ScopeService scopeService) {
        this.repository = repository;
        this.scopeService = scopeService;
    }

    public GraphView graph(GraphQuery query) {
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);

        List<GraphRepository.EdgeRow> edgeRows = repository.edges(scope, query, MAX_EDGES);
        boolean truncated = edgeRows.size() > MAX_EDGES;

        Map<String, GraphNode> nodes = new LinkedHashMap<>();
        List<GraphEdge> edges = new ArrayList<>();
        for (GraphRepository.EdgeRow row : edgeRows.subList(0, Math.min(edgeRows.size(), MAX_EDGES))) {
            String outsourcingNodeId = contractNodeId(row.outsourcingId());
            String contractingNodeId = contractNodeId(row.contractingId());
            nodes.putIfAbsent(outsourcingNodeId, new GraphNode(
                    outsourcingNodeId, "CONTRACT", row.outsourcingId(), row.outsourcingCode(),
                    row.outsourcingName(), row.outsourcingType(), row.outsourcingStatus(),
                    row.outsourcingDirection(), row.outsourcingAmount()));
            nodes.putIfAbsent(contractingNodeId, new GraphNode(
                    contractingNodeId, "CONTRACT", row.contractingId(), row.contractingCode(),
                    row.contractingName(), row.contractingType(), row.contractingStatus(),
                    row.contractingDirection(), row.contractingAmount()));
            edges.add(toEdge(row, outsourcingNodeId, contractingNodeId));
        }

        if (query.includeIsolated()) {
            List<GraphRepository.ContractNodeRow> contracts =
                    repository.contracts(scope, query, MAX_NODES);
            truncated = truncated || contracts.size() > MAX_NODES;
            for (GraphRepository.ContractNodeRow row : contracts.subList(0, Math.min(contracts.size(), MAX_NODES))) {
                String nodeId = contractNodeId(row.id());
                nodes.putIfAbsent(nodeId, new GraphNode(
                        nodeId, "CONTRACT", row.id(), row.code(), row.name(),
                        row.type(), row.status(), row.direction(), row.amount()));
            }
        }

        List<GraphNode> nodeList = new ArrayList<>(nodes.values());
        nodeList.sort(Comparator.comparing(GraphNode::code));
        if (nodeList.size() > MAX_NODES) {
            truncated = true;
            nodeList = new ArrayList<>(nodeList.subList(0, MAX_NODES));
        }

        Map<String, Boolean> visible = new LinkedHashMap<>();
        for (GraphNode node : nodeList) {
            visible.put(node.id(), true);
        }
        List<GraphEdge> visibleEdges = edges.stream()
                .filter(edge -> visible.containsKey(edge.source()) && visible.containsKey(edge.target()))
                .toList();
        if (visibleEdges.size() > MAX_EDGES) {
            truncated = true;
            visibleEdges = visibleEdges.subList(0, MAX_EDGES);
        } else if (visibleEdges.size() < edges.size()) {
            truncated = true;
        }
        return new GraphView(nodeList, visibleEdges, truncated);
    }

    private GraphEdge toEdge(GraphRepository.EdgeRow row, String outsourcingNodeId, String contractingNodeId) {
        BigDecimal weight = row.allocatedAmount();
        if (weight == null && row.allocatedRatio() != null && row.outsourcingAmount() != null) {
            weight = row.allocatedRatio().multiply(row.outsourcingAmount()).setScale(2, RoundingMode.HALF_UP);
        }
        return new GraphEdge("R" + row.id(), row.id(), outsourcingNodeId, contractingNodeId,
                row.relationType(), row.allocatedAmount(), row.allocatedRatio(),
                row.outsourcingAmount(), weight == null ? BigDecimal.ZERO : weight,
                row.description());
    }

    private String contractNodeId(long id) {
        return "CONTRACT:" + id;
    }
}
