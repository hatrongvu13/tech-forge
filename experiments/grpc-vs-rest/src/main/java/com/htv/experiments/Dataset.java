package com.htv.experiments;

import com.google.protobuf.Timestamp;
import com.htv.bench.v1.ListOrdersResponse;
import com.htv.bench.v1.Order;
import com.htv.bench.v1.Status;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Dữ liệu mẫu giống thật và giống hệt {@code clients/perf/payload_size.py}, để kích thước đo ở đây khớp với kích thước
 * tính tay ở đó (kiểm chéo).
 */
final class Dataset {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String[] STATUS = {"NEW", "PAID", "CANCELLED"};
    private static final Instant BASE = Instant.parse("2026-11-30T12:00:00.123Z");

    private Dataset() {
    }

    // ---- dạng REST (record để Jackson đọc/ghi) ----
    record OrderDto(String id, String code, String status, double totalAmount, String currency, String createdAt) {
    }

    record PageDto(List<OrderDto> items, String nextCursor) {
    }

    record Envelope(String traceId, String code, String message, PageDto data) {
    }

    static Envelope restPage(int n) {
        List<OrderDto> items = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            items.add(new OrderDto(id(i), code(i), STATUS[i % 3], amount(i), currency(i), BASE.minusSeconds(3600L * i).toString()));
        }
        return new Envelope("7f33e8de1bc6467998eb0b08759f507d", "COMMON-0000", "Success", new PageDto(items, id(n - 1)));
    }

    // ---- dạng gRPC ----
    static ListOrdersResponse protoPage(int n) {
        ListOrdersResponse.Builder page = ListOrdersResponse.newBuilder().setNextCursor(id(n - 1));
        for (int i = 0; i < n; i++) {
            Instant at = BASE.minusSeconds(3600L * i);
            page.addItems(Order.newBuilder().setId(id(i)).setCode(code(i)).setStatus(Status.forNumber(i % 3 + 1))
                    .setTotalAmount(amount(i)).setCurrency(currency(i))
                    .setCreatedAt(Timestamp.newBuilder().setSeconds(at.getEpochSecond()).setNanos(at.getNano())));
        }
        return page.build();
    }

    private static String id(int i) {
        return String.format("0192f3a4-%04x-7c1e-9a3b-%012x", 7000 + i, 100_000_000_000L + i * 7919L);
    }

    private static String code(int i) {
        StringBuilder sb = new StringBuilder("ORD-");
        for (int k = 0; k < 10; k++) {
            sb.append(ALPHABET.charAt((i * 7 + k * 13) % ALPHABET.length()));
        }
        return sb.toString();
    }

    private static double amount(int i) {
        return 50000 + i * 12500.5;
    }

    private static String currency(int i) {
        return i % 5 == 0 ? "USD" : "VND";
    }
}
