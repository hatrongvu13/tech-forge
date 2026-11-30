package com.htv.experiments;

import java.util.Collections;
import java.util.List;

final class Stats {

    private Stats() {
    }

    /** Phân vị theo thứ hạng gần nhất (nearest-rank), cùng cách với clients/perf/bench_api.py. */
    static double percentile(List<Double> values, double p) {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("không có số liệu");
        }
        List<Double> sorted = new java.util.ArrayList<>(values);
        Collections.sort(sorted);
        int rank = Math.max(1, (int) Math.ceil(p / 100.0 * sorted.size()));
        return sorted.get(rank - 1);
    }
}
