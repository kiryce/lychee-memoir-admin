package cn.lycheememoir.admin.service;

import java.util.List;

public record PageResult<T>(
        List<T> items,
        int page,
        int size,
        long total,
        int totalPages
) {
    public static <T> PageResult<T> of(List<T> items, int page, int size, long total) {
        int totalPages = size <= 0 ? 1 : Math.max(1, (int) Math.ceil((double) total / size));
        return new PageResult<>(items, page, size, total, totalPages);
    }
}
