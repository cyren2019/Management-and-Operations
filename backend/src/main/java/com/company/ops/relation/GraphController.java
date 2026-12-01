package com.company.ops.relation;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/relations")
public class GraphController {

    private final GraphService service;

    public GraphController(GraphService service) {
        this.service = service;
    }

    @GetMapping("/graph")
    @PreAuthorize("hasAuthority('contract.graph') and hasAuthority('contract.view')")
    public GraphView graph(@RequestParam(required = false) String keyword,
                           @RequestParam(required = false) String contractStatus,
                           @RequestParam(required = false) Long ownerId,
                           @RequestParam(required = false) Long contractId,
                           @RequestParam(defaultValue = "false") boolean includeIsolated) {
        return service.graph(new GraphQuery(keyword, contractStatus, ownerId, contractId,
                includeIsolated));
    }
}
