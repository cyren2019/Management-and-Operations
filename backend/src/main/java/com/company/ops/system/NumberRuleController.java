package com.company.ops.system;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 编号规则只读视图。维护入口留到系统管理后续迭代。
 */
@RestController
@RequestMapping("/api/number-rules")
public class NumberRuleController {

    private final NamedParameterJdbcTemplate jdbc;

    public NumberRuleController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<NumberRuleView> list() {
        return jdbc.query("select biz_type, prefix, date_pattern, seq_width, enabled " +
                        "from number_rule order by biz_type",
                (rs, rowNum) -> new NumberRuleView(
                        rs.getString("biz_type"),
                        rs.getString("prefix"),
                        rs.getString("date_pattern"),
                        rs.getInt("seq_width"),
                        rs.getBoolean("enabled")));
    }

    public record NumberRuleView(String bizType, String prefix, String datePattern,
                                 int seqWidth, boolean enabled) {
    }
}
