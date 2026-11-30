package com.htv.experiments;

import com.htv.bench.v1.ListOrdersResponse;
import java.io.IOException;

/** Kích thước và chi phí CPU của (giải) mã hóa một trang đơn: JSON bằng Jackson 3, Protobuf bằng protobuf-java. Một luồng, sau khi JIT. */
final class Serialization {

    private static final int WARMUP = 20_000;
    private static final int RUNS = 50_000;
    private static volatile int sink; // chặn JIT bỏ mất vòng lặp

    private Serialization() {
    }

    static void report(int orders) throws IOException {
        Dataset.Envelope restPage = Dataset.restPage(orders);
        ListOrdersResponse protoPage = Dataset.protoPage(orders);
        byte[] json = RestApi.JSON.writeValueAsBytes(restPage);
        byte[] proto = protoPage.toByteArray();
        byte[] jsonGz = RestApi.gzip(json);
        byte[] protoGz = RestApi.gzip(proto);

        System.out.printf("%-18s %8s %8s%n", "", "thô", "gzip");
        System.out.printf("%-18s %8d %8d%n", "JSON", json.length, jsonGz.length);
        System.out.printf("%-18s %8d %8d   (+5 byte khung gRPC trên đường truyền)%n", "Protobuf", proto.length, protoGz.length);

        double jsonEnc = time(() -> sink += json(restPage).length);
        double jsonDec = time(() -> sink += decodeJson(json));
        double protoEnc = time(() -> sink += protoPage.toByteArray().length);
        double protoDec = time(() -> sink += decodeProto(proto));
        System.out.printf("%n(Giải) mã hóa một trang %d đơn, micro giây mỗi lần (JVM, một luồng):%n", orders);
        System.out.printf("%-18s %10s %10s%n", "", "mã hóa", "giải mã");
        System.out.printf("%-18s %10.1f %10.1f%n", "JSON (Jackson 3)", jsonEnc, jsonDec);
        System.out.printf("%-18s %10.1f %10.1f%n", "Protobuf", protoEnc, protoDec);
        System.out.println("Số trên JVM; Android (ART) và trình duyệt (V8) cho số tuyệt đối khác, tỉ lệ giữa hai bên thường tương tự.");
    }

    private static byte[] json(Dataset.Envelope e) {
        return RestApi.JSON.writeValueAsBytes(e);
    }

    private static int decodeJson(byte[] bytes) {
        return RestApi.JSON.readValue(bytes, Dataset.Envelope.class).data().items().size();
    }

    private static int decodeProto(byte[] bytes) {
        try {
            return ListOrdersResponse.parseFrom(bytes).getItemsCount();
        } catch (com.google.protobuf.InvalidProtocolBufferException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double time(Runnable action) {
        for (int i = 0; i < WARMUP; i++) {
            action.run();
        }
        long start = System.nanoTime();
        for (int i = 0; i < RUNS; i++) {
            action.run();
        }
        return (System.nanoTime() - start) / 1e3 / RUNS;
    }
}
