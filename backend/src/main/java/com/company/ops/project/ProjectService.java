package com.company.ops.project;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.ConflictException;
import com.company.ops.common.NotFoundException;
import com.company.ops.common.NumberService;
import com.company.ops.common.PageResult;
import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeGuard;
import com.company.ops.scope.ScopeService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ProjectService {

    private static final Set<String> TYPES = Set.of("SALES", "RD", "CAPITAL", "INTERNAL");
    private static final Set<String> MEMBER_ROLES = Set.of("MEMBER", "OBSERVER");
    private static final Set<String> RELATION_TYPES = Set.of("PARENT_CHILD", "RELATED");
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "PENDING", Set.of("ACTIVE", "ARCHIVED"),
            "ACTIVE", Set.of("SUSPENDED", "COMPLETED"),
            "SUSPENDED", Set.of("ACTIVE", "COMPLETED"),
            "COMPLETED", Set.of("ARCHIVED"),
            "ARCHIVED", Set.of("COMPLETED"));

    private final ProjectRepository repository;
    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;
    private final NumberService numberService;
    private final AuditService auditService;

    public ProjectService(ProjectRepository repository, ScopeService scopeService, ScopeGuard scopeGuard,
                          NumberService numberService, AuditService auditService) {
        this.repository = repository;
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
        this.numberService = numberService;
        this.auditService = auditService;
    }

    public PageResult<ProjectRow> search(String keyword, String type, String status,
                                         Long managerId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        return repository.search(scope, keyword, type, status, managerId, safePage, safeSize);
    }

    public ProjectRow get(long id) {
        ProjectRow row = requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (!scope.canWriteProject(id)) {
            throw new NotFoundException("project not found");
        }
        return row;
    }

    @Transactional
    public ProjectRow create(CreateProjectRequest request) {
        requireType(request.projectType());
        if (!repository.existsUser(request.managerId())) {
            throw new BusinessException("INVALID_MANAGER", "manager does not exist");
        }
        if (request.customerId() != null && !repository.existsCounterparty(request.customerId())) {
            throw new BusinessException("INVALID_CUSTOMER", "customer does not exist");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (!scope.allProjects() && request.managerId() != CurrentUser.id()) {
            throw new BusinessException("OUT_OF_SCOPE_MANAGER", "cannot assign a project outside your scope");
        }
        String code = numberService.nextCode("PROJECT");
        long id = repository.insert(request, code, CurrentUser.id());
        ProjectRow row = requireProject(id);
        auditService.record("CREATE", "PROJECT", id, null, audit(row));
        return row;
    }

    @Transactional
    public ProjectRow update(long id, UpdateProjectRequest request) {
        ProjectRow before = requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(scope, id, null, null);
        requireType(request.projectType());
        if (!"PENDING".equals(before.projectStatus())
                && !before.projectType().equals(request.projectType())) {
            throw new BusinessException("TYPE_IMMUTABLE", "project type is immutable after PENDING");
        }
        if (!repository.existsUser(request.managerId())) {
            throw new BusinessException("INVALID_MANAGER", "manager does not exist");
        }
        if (request.customerId() != null && !repository.existsCounterparty(request.customerId())) {
            throw new BusinessException("INVALID_CUSTOMER", "customer does not exist");
        }
        int updated = repository.update(id, request, CurrentUser.id());
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "project was modified by someone else");
        }
        ProjectRow after = requireProject(id);
        auditService.record("UPDATE", "PROJECT", id, audit(before), audit(after));
        return after;
    }

    @Transactional
    public ProjectRow changeStatus(long id, ProjectStatusRequest request) {
        ProjectRow before = requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(scope, id, null, null);
        Set<String> allowed = TRANSITIONS.getOrDefault(before.projectStatus(), Set.of());
        if (!allowed.contains(request.targetStatus())) {
            throw new BusinessException("INVALID_TRANSITION",
                    "illegal project status transition " + before.projectStatus() + " -> " + request.targetStatus());
        }
        if ("ARCHIVED".equals(request.targetStatus())
                && (request.reason() == null || request.reason().isBlank())) {
            throw new BusinessException("REASON_REQUIRED", "archive reason is required");
        }
        if ("ARCHIVED".equals(before.projectStatus()) && "COMPLETED".equals(request.targetStatus())
                && !CurrentUser.principal().permissions().contains("force.status_change")) {
            throw new BusinessException("FORCE_REQUIRED", "unarchive requires force.status_change");
        }
        int updated = repository.updateStatus(id, request.targetStatus(), request.reason(),
                CurrentUser.id(), request.version());
        if (updated == 0) {
            throw new ConflictException("VERSION_CONFLICT", "project was modified by someone else");
        }
        ProjectRow after = requireProject(id);
        auditService.record("STATUS_CHANGE", "PROJECT", id, audit(before), audit(after));
        return after;
    }

    public List<MemberRow> members(long id) {
        requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (!scope.canWriteProject(id)) {
            throw new NotFoundException("project not found");
        }
        return repository.listMembers(id);
    }

    @Transactional
    public void addMember(long id, MemberRequest request) {
        ProjectRow project = requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(scope, id, null, null);
        if (!MEMBER_ROLES.contains(request.memberRole())) {
            throw new BusinessException("INVALID_MEMBER_ROLE", "member role must be MEMBER or OBSERVER");
        }
        if (request.userId() == project.managerId()) {
            throw new BusinessException("OWNER_IS_MEMBER", "project manager is already the owner");
        }
        if (!repository.existsUser(request.userId())) {
            throw new BusinessException("INVALID_USER", "user does not exist");
        }
        repository.insertMember(id, request.userId(), request.memberRole(), CurrentUser.id());
        auditService.record("MEMBER_ADD", "PROJECT", id, null,
                Map.of("userId", request.userId(), "memberRole", request.memberRole()));
    }

    @Transactional
    public void removeMember(long id, long userId) {
        requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(scope, id, null, null);
        int deleted = repository.deleteMember(id, userId);
        if (deleted == 0) {
            throw new NotFoundException("member not found");
        }
        auditService.record("MEMBER_REMOVE", "PROJECT", id, Map.of("userId", userId), null);
    }

    public List<ProjectContractRow> contracts(long id) {
        requireProject(id);
        ScopeContext projectScope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (!projectScope.canWriteProject(id)) {
            throw new NotFoundException("project not found");
        }
        ScopeContext contractScope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        return repository.listContracts(id).stream()
                .filter(row -> contractScope.canWriteContract(row.contractId()))
                .toList();
    }

    public List<ProgressRow> progress(long id) {
        requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (!scope.canWriteProject(id)) {
            throw new NotFoundException("project not found");
        }
        return repository.listProgress(id);
    }

    @Transactional
    public ProgressRow updateProgress(long id, ProgressRequest request) {
        ProjectRow project = requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(scope, id, null, null);
        if ("ARCHIVED".equals(project.projectStatus())) {
            throw new BusinessException("PROJECT_ARCHIVED", "cannot update progress of an archived project");
        }
        ProgressRow before = repository.findProgress(id, request.period()).orElse(null);
        ProgressRow after = repository.upsertProgress(id, request, CurrentUser.id());
        auditService.record("PROGRESS_UPDATE", "PROJECT_PROGRESS", after.id(),
                before == null ? null : audit(before), audit(after));
        return after;
    }

    public List<RelationRow> relations(long id) {
        requireProject(id);
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        if (!scope.canWriteProject(id)) {
            throw new NotFoundException("project not found");
        }
        return repository.listRelations(id);
    }

    @Transactional
    public void addRelation(long id, ProjectRelationRequest request) {
        requireProject(id);
        ProjectRow related = requireProject(request.relatedProjectId());
        if (id == related.id()) {
            throw new BusinessException("SELF_RELATION", "project cannot relate to itself");
        }
        if (!RELATION_TYPES.contains(request.relationType())) {
            throw new BusinessException("INVALID_RELATION_TYPE", "relation type must be PARENT_CHILD or RELATED");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.PROJECT);
        scopeGuard.assertWritable(scope, id, null, null);
        scopeGuard.assertWritable(scope, related.id(), null, null);
        repository.insertRelation(id, related.id(), request.relationType(), request.description(), CurrentUser.id());
        auditService.record("RELATION_ADD", "PROJECT", id,
                null, Map.of("relatedProjectId", related.id(), "relationType", request.relationType()));
    }

    private ProjectRow requireProject(long id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("project not found"));
    }

    private void requireType(String type) {
        if (!TYPES.contains(type)) {
            throw new BusinessException("INVALID_PROJECT_TYPE", "unknown project type");
        }
    }

    private Map<String, Object> audit(ProgressRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("period", row.period());
        map.put("progress_percent", row.progressPercent());
        map.put("remark", row.remark());
        return map;
    }

    private Map<String, Object> audit(ProjectRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("project_code", row.projectCode());
        map.put("project_name", row.projectName());
        map.put("project_type", row.projectType());
        map.put("project_status", row.projectStatus());
        map.put("manager_id", row.managerId());
        return map;
    }
}
