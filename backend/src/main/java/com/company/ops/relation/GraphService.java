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
        ScopeContext projectScope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        ScopeContext contractScope = scopeService.context(CurrentUser.id(), Module.CONTRACT);

        List<GraphRepository.EdgeRow> edgeRows = repository.edges(
                projectScope, contractScope, query, MAX_EDGES);
        boolean truncated = edgeRows.size() > MAX_EDGES;

        Map<String, GraphNode> nodes = new LinkedHashMap<>();
        List<GraphEdge> edges = new ArrayList<>();
        for (GraphRepository.EdgeRow row : edgeRows.subList(0, Math.min(edgeRows.size(), MAX_EDGES))) {
            String projectNodeId = projectNodeId(row.projectId());
            String contractNodeId = contractNodeId(row.contractId());
            nodes.putIfAbsent(projectNodeId, new GraphNode(
                    projectNodeId, "PROJECT", row.projectId(), row.projectCode(), row.projectName(),
                    row.projectType(), row.projectStatus(), null, null));
            nodes.putIfAbsent(contractNodeId, new GraphNode(
                    contractNodeId, "CONTRACT", row.contractId(), row.contractCode(), row.contractName(),
                    row.contractType(), row.contractStatus(), row.contractDirection(), row.contractAmount()));
            edges.add(toEdge(row, projectNodeId, contractNodeId));
        }

        if (query.includeIsolated()) {
            List<GraphRepository.ProjectNodeRow> projects =
                    repository.projects(projectScope, query, MAX_NODES);
            List<GraphRepository.ContractNodeRow> contracts =
                    repository.contracts(contractScope, query, MAX_NODES);
            truncated = truncated || projects.size() > MAX_NODES || contracts.size() > MAX_NODES;
            for (GraphRepository.ProjectNodeRow row : projects.subList(0, Math.min(projects.size(), MAX_NODES))) {
                nodes.putIfAbsent(projectNodeId(row.id()), new GraphNode(
                        projectNodeId(row.id()), "PROJECT", row.id(), row.code(), row.name(),
                        row.type(), row.status(), null, null));
            }
            for (GraphRepository.ContractNodeRow row : contracts.subList(0, Math.min(contracts.size(), MAX_NODES))) {
                nodes.putIfAbsent(contractNodeId(row.id()), new GraphNode(
                        contractNodeId(row.id()), "CONTRACT", row.id(), row.code(), row.name(),
                        row.type(), row.status(), row.direction(), row.amount()));
            }
        }

        List<GraphNode> nodeList = new ArrayList<>(nodes.values());
        if (nodeList.size() > MAX_NODES) {
            truncated = true;
            nodeList.sort(Comparator.comparing(GraphNode::code).thenComparing(GraphNode::kind));
            nodeList = new ArrayList<>(nodeList.subList(0, MAX_NODES));
        } else {
            nodeList.sort(Comparator.comparing(GraphNode::code).thenComparing(GraphNode::kind));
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

    private GraphEdge toEdge(GraphRepository.EdgeRow row, String projectNodeId, String contractNodeId) {
        BigDecimal weight = row.allocatedAmount();
        if (weight == null && row.allocatedRatio() != null && row.contractAmount() != null) {
            weight = row.allocatedRatio().multiply(row.contractAmount()).setScale(2, RoundingMode.HALF_UP);
        }
        return new GraphEdge("R" + row.id(), row.id(), projectNodeId, contractNodeId,
                row.relationType(), row.allocatedAmount(), row.allocatedRatio(),
                row.contractAmount(), weight == null ? BigDecimal.ZERO : weight);
    }

    private String projectNodeId(long id) {
        return "PROJECT:" + id;
    }

    private String contractNodeId(long id) {
        return "CONTRACT:" + id;
    }
}
