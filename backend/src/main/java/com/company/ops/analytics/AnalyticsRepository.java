package com.company.ops.analytics;

import com.company.ops.scope.ScopeContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Types;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class AnalyticsRepository {

    private static final List<String> CASH_TYPES = List.of("CONTRACT", "ASSET_PURCHASE", "OPERATING", "OTHER");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final NamedParameterJdbcTemplate jdbc;

    public AnalyticsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MonthlyFlowRow> monthlyFlows(ScopeContext scope, int year) {
        LocalDate from = LocalDate.of(year, 1, 1);
        LocalDate to = from.plusYears(1);

        Map<YearMonth, BigDecimal> actualIn = new HashMap<>();
        Map<YearMonth, BigDecimal> actualOut = new HashMap<>();
        Map<YearMonth, BigDecimal> planIn = new HashMap<>();
        Map<YearMonth, Map<String, BigDecimal>> inByType = new HashMap<>();
        Map<YearMonth, Map<String, BigDecimal>> outByType = new HashMap<>();

        MapSqlParameterSource cashParams = new MapSqlParameterSource()
                .addValue("from", from, Types.DATE)
                .addValue("to", to, Types.DATE);
        String cashScope = cashScope(scope, "cr", cashParams);
        jdbc.query("""
                select to_char(date_trunc('month', cr.transaction_date), 'YYYY-MM') as month,
                       cr.direction, cr.cash_type, sum(cr.amount) as amount
                  from cash_record cr
                 where cr.status = 'ACTIVE' and not cr.is_opening
                   and cr.transaction_date >= :from and cr.transaction_date < :to
                """ + cashScope + """
                 group by 1, 2, 3
                """, cashParams, rs -> {
            YearMonth ym = YearMonth.parse(rs.getString("month"));
            BigDecimal amount = rs.getBigDecimal("amount");
            if ("IN".equals(rs.getString("direction"))) {
                actualIn.merge(ym, amount, BigDecimal::add);
                inByType.computeIfAbsent(ym, key -> new HashMap<>())
                        .merge(rs.getString("cash_type"), amount, BigDecimal::add);
            } else {
                actualOut.merge(ym, amount, BigDecimal::add);
                outByType.computeIfAbsent(ym, key -> new HashMap<>())
                        .merge(rs.getString("cash_type"), amount, BigDecimal::add);
            }
        });

        MapSqlParameterSource planParams = new MapSqlParameterSource()
                .addValue("from", from, Types.DATE)
                .addValue("to", to, Types.DATE);
        String planScope = contractScope(scope, "c", planParams);
        jdbc.query("""
                select to_char(date_trunc('month', m.planned_date), 'YYYY-MM') as month,
                       sum(m.planned_amount) as amount
                  from contract_milestone m
                  join contract c on c.id = m.contract_id
                 where m.milestone_type = 'COLLECTION'
                   and m.planned_date >= :from and m.planned_date < :to
                   and c.contract_type = 'SALES' and c.contract_status <> 'DRAFT'
                """ + planScope + """
                 group by 1
                """, planParams, rs -> {
            planIn.put(YearMonth.parse(rs.getString("month")), rs.getBigDecimal("amount"));
        });

        List<MonthlyFlowRow> rows = new ArrayList<>(12);
        for (int m = 1; m <= 12; m++) {
            YearMonth ym = YearMonth.of(year, m);
            Map<String, BigDecimal> ins = typed(inByType.get(ym));
            Map<String, BigDecimal> outs = typed(outByType.get(ym));
            rows.add(new MonthlyFlowRow(
                    ym.toString(),
                    actualIn.getOrDefault(ym, ZERO),
                    actualOut.getOrDefault(ym, ZERO),
                    planIn.getOrDefault(ym, ZERO),
                    ins,
                    outs));
        }
        return rows;
    }

    public BigDecimal planIn(ScopeContext scope, YearMonth month, boolean activeOnly) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", month.atDay(1), Types.DATE)
                .addValue("to", month.plusMonths(1).atDay(1), Types.DATE);
        String scopeSql = contractScope(scope, "c", params);
        String activeSql = activeOnly ? " and c.contract_status in ('ACTIVE', 'SUSPENDED')" : "";
        BigDecimal amount = jdbc.queryForObject("""
                select coalesce(sum(m.planned_amount), 0)
                  from contract_milestone m
                  join contract c on c.id = m.contract_id
                 where m.milestone_type = 'COLLECTION'
                   and m.planned_date >= :from and m.planned_date < :to
                   and c.contract_type = 'SALES' and c.contract_status <> 'DRAFT'
                """ + activeSql + scopeSql, params, BigDecimal.class);
        return amount == null ? ZERO : amount;
    }

    public List<SalesExecutionRow> salesExecution(ScopeContext scope, int year, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("yearStart", LocalDate.of(year, 1, 1), Types.DATE)
                .addValue("yearEnd", LocalDate.of(year + 1, 1, 1), Types.DATE)
                .addValue("limit", limit);
        String scopeSql = contractScope(scope, "c", params);
        return jdbc.query("""
                with scoped_contracts as (
                    select c.id from contract c where 1 = 1
                """ + scopeSql + """
                ),
                share as (
                    select r.related_contract_id as sales_id, r.contract_id as outsource_id,
                           case when v.current_amount > 0
                                then coalesce(r.allocated_amount, r.allocated_ratio * v.current_amount)
                                     / v.current_amount
                                else 0 end as share
                      from contract_relation r
                      join v_contract_current_amount v on v.contract_id = r.contract_id
                     where r.relation_type = 'OUTSOURCE_OF'
                       and r.contract_id in (select id from scoped_contracts)
                )
                select c.id, c.contract_code, c.contract_name, c.contract_status, c.owner_id,
                       u.display_name as owner_name, v.current_amount,
                       coalesce((select sum(cr.amount) from cash_record cr
                                  where cr.contract_id = c.id and cr.direction = 'IN'
                                    and cr.status = 'ACTIVE' and not cr.is_opening), 0) as total_collected,
                       coalesce((select sum(cr.amount) from cash_record cr
                                  where cr.contract_id = c.id and cr.direction = 'IN'
                                    and cr.status = 'ACTIVE' and not cr.is_opening
                                    and cr.transaction_date >= :yearStart
                                    and cr.transaction_date < :yearEnd), 0) as year_collected,
                       coalesce((select sum(cr.amount * s.share)
                                   from share s join cash_record cr on cr.contract_id = s.outsource_id
                                  where s.sales_id = c.id and cr.direction = 'OUT'
                                    and cr.status = 'ACTIVE' and not cr.is_opening), 0) as total_outsource_paid,
                       coalesce((select sum(m.planned_amount) from contract_milestone m
                                  where m.contract_id = c.id
                                    and m.milestone_type = 'COLLECTION'), 0) as plan_total
                  from contract c
                  join v_contract_current_amount v on v.contract_id = c.id
                  left join app_user u on u.id = c.owner_id
                 where c.contract_type = 'SALES' and c.contract_status <> 'DRAFT'
                   and c.id in (select id from scoped_contracts)
                 order by year_collected desc, c.contract_code
                 limit :limit
                """, params, (rs, rowNum) -> {
            BigDecimal totalCollected = rs.getBigDecimal("total_collected");
            BigDecimal planTotal = rs.getBigDecimal("plan_total");
            BigDecimal rate = null;
            if (planTotal != null && planTotal.compareTo(ZERO) > 0) {
                rate = totalCollected.multiply(BigDecimal.valueOf(100))
                        .divide(planTotal, 2, RoundingMode.HALF_UP);
            }
            return new SalesExecutionRow(
                    rs.getLong("id"),
                    rs.getString("contract_code"),
                    rs.getString("contract_name"),
                    rs.getString("contract_status"),
                    rs.getLong("owner_id"),
                    rs.getString("owner_name"),
                    rs.getBigDecimal("current_amount"),
                    totalCollected.setScale(2, RoundingMode.HALF_UP),
                    rs.getBigDecimal("total_outsource_paid").setScale(2, RoundingMode.HALF_UP),
                    rs.getBigDecimal("year_collected").setScale(2, RoundingMode.HALF_UP),
                    rate);
        });
    }

    public int countOutsourceRelations(long salesId) {
        Long count = jdbc.queryForObject("""
                select count(*) from contract_relation
                 where related_contract_id = :id and relation_type = 'OUTSOURCE_OF'
                """, new MapSqlParameterSource("id", salesId), Long.class);
        return count == null ? 0 : count.intValue();
    }

    public List<Long> outsourceIds(long salesId) {
        return jdbc.queryForList("""
                select contract_id from contract_relation
                 where related_contract_id = :id and relation_type = 'OUTSOURCE_OF'
                """, new MapSqlParameterSource("id", salesId), Long.class);
    }

    public List<ExecutionMonthRow> executionMonths(long salesId, List<Long> visibleOutsourceIds) {
        MapSqlParameterSource params = new MapSqlParameterSource("id", salesId);
        String shareFilter;
        if (visibleOutsourceIds == null || visibleOutsourceIds.isEmpty()) {
            shareFilter = " and 1 = 0";
        } else {
            shareFilter = " and r.contract_id in (:visibleIds)";
            params.addValue("visibleIds", visibleOutsourceIds);
        }
        Map<YearMonth, Map<String, BigDecimal>> values = new HashMap<>();
        jdbc.query("""
                with share as (
                    select r.contract_id as outsource_id,
                           case when v.current_amount > 0
                                then coalesce(r.allocated_amount, r.allocated_ratio * v.current_amount)
                                     / v.current_amount
                                else 0 end as share
                      from contract_relation r
                      join v_contract_current_amount v on v.contract_id = r.contract_id
                     where r.related_contract_id = :id and r.relation_type = 'OUTSOURCE_OF'
                """ + shareFilter + """
                )
                select month, kind, sum(amount) as amount
                  from (
                    select to_char(date_trunc('month', m.planned_date), 'YYYY-MM') as month,
                           'PLAN_IN' as kind, m.planned_amount as amount
                      from contract_milestone m
                     where m.contract_id = :id and m.milestone_type = 'COLLECTION'
                       and m.planned_date is not null
                    union all
                    select to_char(date_trunc('month', cr.transaction_date), 'YYYY-MM'), 'ACTUAL_IN', cr.amount
                      from cash_record cr
                     where cr.contract_id = :id and cr.direction = 'IN'
                       and cr.status = 'ACTIVE' and not cr.is_opening
                    union all
                    select to_char(date_trunc('month', m.planned_date), 'YYYY-MM'), 'PLAN_OUT',
                           m.planned_amount * s.share
                      from share s join contract_milestone m on m.contract_id = s.outsource_id
                     where m.milestone_type = 'PAYMENT' and m.planned_date is not null
                    union all
                    select to_char(date_trunc('month', cr.transaction_date), 'YYYY-MM'), 'ACTUAL_OUT',
                           cr.amount * s.share
                      from share s join cash_record cr on cr.contract_id = s.outsource_id
                     where cr.direction = 'OUT' and cr.status = 'ACTIVE' and not cr.is_opening
                  ) t
                 group by month, kind
                 order by month
                """, params, rs -> {
            YearMonth ym = YearMonth.parse(rs.getString("month"));
            values.computeIfAbsent(ym, key -> new HashMap<>())
                    .merge(rs.getString("kind"), rs.getBigDecimal("amount"), BigDecimal::add);
        });
        List<ExecutionMonthRow> rows = new ArrayList<>();
        values.keySet().stream().sorted().forEach(ym -> {
            Map<String, BigDecimal> v = values.get(ym);
            rows.add(new ExecutionMonthRow(
                    ym.toString(),
                    scale(v.getOrDefault("PLAN_IN", ZERO)),
                    scale(v.getOrDefault("ACTUAL_IN", ZERO)),
                    scale(v.getOrDefault("PLAN_OUT", ZERO)),
                    scale(v.getOrDefault("ACTUAL_OUT", ZERO))));
        });
        return rows;
    }

    public List<LinkedOutsourceRow> linkedOutsources(long salesId, List<Long> visibleOutsourceIds) {
        if (visibleOutsourceIds == null || visibleOutsourceIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", salesId)
                .addValue("visibleIds", visibleOutsourceIds);
        return jdbc.query("""
                select r.contract_id, c.contract_code, c.contract_name, c.contract_status,
                       v.current_amount,
                       coalesce(r.allocated_amount, r.allocated_ratio * v.current_amount, 0) as allocated_amount,
                       case when v.current_amount > 0
                            then coalesce(r.allocated_amount, r.allocated_ratio * v.current_amount)
                                 / v.current_amount
                            else 0 end as share,
                       coalesce((select sum(m.planned_amount) from contract_milestone m
                                  where m.contract_id = r.contract_id
                                    and m.milestone_type = 'PAYMENT'), 0) as plan_total,
                       coalesce((select sum(cr.amount) from cash_record cr
                                  where cr.contract_id = r.contract_id and cr.direction = 'OUT'
                                    and cr.status = 'ACTIVE' and not cr.is_opening), 0) as actual_total,
                       (select count(*) from contract_milestone m
                         where m.contract_id = r.contract_id and m.milestone_type = 'PAYMENT') as payment_count
                  from contract_relation r
                  join contract c on c.id = r.contract_id
                  join v_contract_current_amount v on v.contract_id = r.contract_id
                 where r.related_contract_id = :id and r.relation_type = 'OUTSOURCE_OF'
                   and r.contract_id in (:visibleIds)
                 order by c.contract_code
                """, params, (rs, rowNum) -> {
            BigDecimal share = rs.getBigDecimal("share");
            BigDecimal plan = rs.getBigDecimal("plan_total").multiply(share);
            BigDecimal actual = rs.getBigDecimal("actual_total").multiply(share);
            return new LinkedOutsourceRow(
                    rs.getLong("contract_id"),
                    rs.getString("contract_code"),
                    rs.getString("contract_name"),
                    rs.getString("contract_status"),
                    rs.getBigDecimal("current_amount"),
                    rs.getBigDecimal("allocated_amount").setScale(2, RoundingMode.HALF_UP),
                    share.setScale(6, RoundingMode.HALF_UP),
                    plan.setScale(2, RoundingMode.HALF_UP),
                    actual.setScale(2, RoundingMode.HALF_UP),
                    rs.getInt("payment_count"));
        });
    }

    public boolean hasOpeningCash(long salesId, List<Long> visibleOutsourceIds) {
        MapSqlParameterSource params = new MapSqlParameterSource("id", salesId);
        String outsourceSql = "";
        if (visibleOutsourceIds != null && !visibleOutsourceIds.isEmpty()) {
            outsourceSql = " or (cr.contract_id in (:visibleIds) and cr.direction = 'OUT')";
            params.addValue("visibleIds", visibleOutsourceIds);
        }
        Boolean exists = jdbc.queryForObject("""
                select exists (
                    select 1 from cash_record cr
                     where cr.is_opening
                       and ((cr.contract_id = :id and cr.direction = 'IN')
                """ + outsourceSql + """
                       )
                )
                """, params, Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    public List<MilestoneDrilldownRow> dashboardMilestones(ScopeContext scope, YearMonth from,
                                                           YearMonth to) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", from.atDay(1), Types.DATE)
                .addValue("to", to.plusMonths(1).atDay(1), Types.DATE);
        String scopeSql = contractScope(scope, "c", params);
        return jdbc.query("""
                select m.id, m.contract_id, c.contract_code, c.contract_name, m.milestone_name,
                       m.planned_date, m.planned_amount, m.completed, c.contract_status
                  from contract_milestone m
                  join contract c on c.id = m.contract_id
                 where m.milestone_type = 'COLLECTION'
                   and m.planned_date >= :from and m.planned_date < :to
                   and c.contract_type = 'SALES' and c.contract_status <> 'DRAFT'
                """ + scopeSql + """
                 order by m.planned_date, c.contract_code
                """, params, (rs, rowNum) -> new MilestoneDrilldownRow(
                rs.getLong("id"),
                rs.getLong("contract_id"),
                rs.getString("contract_code"),
                rs.getString("contract_name"),
                rs.getString("milestone_name"),
                rs.getObject("planned_date", LocalDate.class),
                rs.getBigDecimal("planned_amount"),
                rs.getBoolean("completed"),
                rs.getString("contract_status")));
    }

    private Map<String, BigDecimal> typed(Map<String, BigDecimal> source) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (String type : CASH_TYPES) {
            result.put(type, source == null ? ZERO : source.getOrDefault(type, ZERO));
        }
        return result;
    }

    private BigDecimal scale(BigDecimal value) {
        return (value == null ? ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Restricts a contract alias to the user's contract scope. Project scope is
     * expanded through project_contract_relation.
     */
    private String contractScope(ScopeContext scope, String alias, MapSqlParameterSource params) {
        if (scope.allContracts() || scope.allProjects()) {
            return "";
        }
        List<String> clauses = new ArrayList<>();
        if (!scope.contractIds().isEmpty()) {
            clauses.add(alias + ".id in (:scopeContractIds)");
            params.addValue("scopeContractIds", scope.contractIds());
        }
        if (!scope.projectIds().isEmpty()) {
            clauses.add(alias + ".id in (select contract_id from project_contract_relation " +
                    "where project_id in (:scopeProjectIds))");
            params.addValue("scopeProjectIds", scope.projectIds());
        }
        return clauses.isEmpty() ? " and 1 = 0" : " and (" + String.join(" or ", clauses) + ")";
    }

    /**
     * Restricts a cash alias to the user's fund scope: a cash record is visible
     * when its contract or its project is in scope; unassigned cash is only
     * visible to ALL-scope users.
     */
    private String cashScope(ScopeContext scope, String alias, MapSqlParameterSource params) {
        if (scope.allContracts() || scope.allProjects()) {
            return "";
        }
        List<String> clauses = new ArrayList<>();
        if (!scope.contractIds().isEmpty()) {
            clauses.add(alias + ".contract_id in (:scopeContractIds)");
            params.addValue("scopeContractIds", scope.contractIds());
        }
        if (!scope.projectIds().isEmpty()) {
            clauses.add(alias + ".project_id in (:scopeProjectIds)");
            params.addValue("scopeProjectIds", scope.projectIds());
        }
        return clauses.isEmpty() ? " and 1 = 0" : " and (" + String.join(" or ", clauses) + ")";
    }
}
