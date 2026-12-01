package com.company.ops.system;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/dictionaries")
public class DictionaryController {

    private final NamedParameterJdbcTemplate jdbc;

    public DictionaryController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<DictionaryItem> list(@RequestParam(required = false) Set<String> types) {
        if (types == null || types.isEmpty()) {
            return jdbc.query("select dict_type, dict_code, dict_name, sort_no from dict_item " +
                            "where enabled order by dict_type, sort_no",
                    (rs, rowNum) -> new DictionaryItem(
                            rs.getString("dict_type"),
                            rs.getString("dict_code"),
                            rs.getString("dict_name"),
                            rs.getInt("sort_no")));
        }
        return jdbc.query("select dict_type, dict_code, dict_name, sort_no from dict_item " +
                        "where enabled and dict_type in (:types) order by dict_type, sort_no",
                new MapSqlParameterSource("types", types),
                (rs, rowNum) -> new DictionaryItem(
                        rs.getString("dict_type"),
                        rs.getString("dict_code"),
                        rs.getString("dict_name"),
                        rs.getInt("sort_no")));
    }

    public record DictionaryItem(String type, String code, String name, int sortNo) {
    }
}
