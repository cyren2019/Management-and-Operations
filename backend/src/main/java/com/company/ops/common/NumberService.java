package com.company.ops.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Map;

@Service
public class NumberService {

    private final JdbcTemplate jdbc;

    public NumberService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String nextCode(String bizType) {
        Map<String, Object> rule = jdbc.queryForMap(
                "select prefix, date_pattern, seq_width from number_rule where biz_type = ? and enabled",
                bizType);
        String prefix = (String) rule.get("prefix");
        String pattern = (String) rule.get("date_pattern");
        int width = ((Number) rule.get("seq_width")).intValue();
        String period = switch (pattern) {
            case "YYYYMMDD" -> LocalDate.now().toString().replace("-", "");
            case "YYYYMM" -> LocalDate.now().toString().substring(0, 7).replace("-", "");
            default -> String.valueOf(LocalDate.now().getYear());
        };
        Long sequence = jdbc.queryForObject("select next_number(?, ?)", Long.class, bizType, period);
        return prefix + period + String.format("%0" + width + "d", sequence == null ? 1 : sequence);
    }
}
