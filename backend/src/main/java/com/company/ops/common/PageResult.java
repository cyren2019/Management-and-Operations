package com.company.ops.common;

import java.util.List;

public record PageResult<T>(List<T> items, long total, int page, int size) {
    public static <T> PageResult<T> empty(int page, int size) {
        return new PageResult<>(List.of(), 0, page, size);
    }
}
