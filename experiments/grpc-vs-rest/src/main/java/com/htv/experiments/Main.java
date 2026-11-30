package com.htv.experiments;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * U4: đo REST + JSON so với gRPC + Protobuf cho API danh sách đơn.
 *
 * <pre>
 *   sh experiments/grpc-vs-rest/run.sh            # đầy đủ, khoảng 3 phút
 *   sh experiments/grpc-vs-rest/run.sh --quick    # nhanh, ít mẫu hơn
 * </pre>
 *
 * Chạy trên một máy, qua {@link NetProxy} giả lập độ trễ và băng thông. Xem hạn chế ở docs/u4-grpc-vs-rest.md.
 */
public final class Main {

    enum Kind { REST_HTTP1, REST_HTTP2, GRPC }

    record Profile(String name, long rttMillis, double mbps, int warm, int cold) {
    }

    record Variant(String name, Kind kind, boolean gzip) {
    }

    record Result(double warmP50, double warmP95, double coldP50, double coldP95, double warmUp, double warmDown, double coldBytes) {
    }

    static final Variant REST1_PLAIN = new Variant("REST HTTP/1.1 + JSON", Kind.REST_HTTP1, false);
    static final Variant REST1_GZIP = new Variant("REST HTTP/1.1 + JSON + gzip", Kind.REST_HTTP1, true);
    static final Variant REST2_GZIP = new Variant("REST HTTP/2 + JSON + gzip", Kind.REST_HTTP2, true);
    static final Variant GRPC_PLAIN = new Variant("gRPC + Protobuf", Kind.GRPC, false);
    static final Variant GRPC_GZIP = new Variant("gRPC + Protobuf + gzip", Kind.GRPC, true);
    static final Variant[] VARIANTS = {REST1_PLAIN, REST1_GZIP, REST2_GZIP, GRPC_PLAIN, GRPC_GZIP};

    public static void main(String[] args) throws Exception {
        boolean quick = List.of(args).contains("--quick");
        int orders = 20;
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals("--orders")) {
                orders = Integer.parseInt(args[i + 1]);
            }
        }
        Profile[] profiles = quick
                ? new Profile[] {new Profile("LAN (không giả lập)", 0, 0, 100, 40), new Profile("4G (RTT 60 ms, 20 Mbps)", 60, 20, 20, 8), new Profile("Chậm (RTT 150 ms, 1,6 Mbps)", 150, 1.6, 12, 6)}
                : new Profile[] {new Profile("LAN (không giả lập)", 0, 0, 300, 100), new Profile("4G (RTT 60 ms, 20 Mbps)", 60, 20, 60, 30), new Profile("Chậm (RTT 150 ms, 1,6 Mbps)", 150, 1.6, 30, 15)};

        System.out.println("== Hiệu chuẩn proxy giả lập mạng (RTT cấu hình -> đo được, ms) ==");
        for (long rtt : new long[] {0, 60, 150}) {
            System.out.printf("%4d -> %6.1f%n", rtt, Calibration.measuredRtt(rtt));
        }

        System.out.println("\n== Kích thước thân phản hồi, trang " + orders + " đơn ==");
        Serialization.report(orders);

        try (RestApi.Server rest = new RestApi.Server(orders)) {
            Server grpcPlain = GrpcApi.startServer(orders, false);
            Server grpcGzip = GrpcApi.startServer(orders, true);
            try {
                System.out.println("\nKhởi động JIT (không tính vào kết quả)…");
                for (Variant v : VARIANTS) {
                    try (NetProxy direct = new NetProxy(portFor(v, rest, grpcPlain, grpcGzip), 0, 0)) {
                        measure(v, direct, orders, 300, 50);
                    }
                }

                for (Profile p : profiles) {
                    System.out.printf("%n== %s: %d lời gọi ấm, %d lời gọi lạnh mỗi biến thể ==%n", p.name, p.warm, p.cold);
                    System.out.printf("%-30s %8s %8s %9s %9s %8s %8s %9s%n", "", "ấm p50", "ấm p95", "lạnh p50", "lạnh p95", "ấm ↑B", "ấm ↓B", "lạnh B");
                    List<Result> results = new ArrayList<>();
                    for (Variant v : VARIANTS) {
                        try (NetProxy proxy = new NetProxy(portFor(v, rest, grpcPlain, grpcGzip), p.rttMillis, p.mbps)) {
                            Result r = measure(v, proxy, orders, p.warm, p.cold);
                            results.add(r);
                            System.out.printf("%-30s %8.1f %8.1f %9.1f %9.1f %8.0f %8.0f %9.0f%n", v.name, r.warmP50, r.warmP95, r.coldP50,
                                    r.coldP95, r.warmUp, r.warmDown, r.coldBytes);
                        }
                    }
                    compare("gRPC+gzip so với REST HTTP/2+gzip (so công bằng)", results.get(4), results.get(2));
                    compare("gRPC+gzip so với REST HTTP/1.1+gzip", results.get(4), results.get(1));
                }
            } finally {
                grpcPlain.shutdownNow();
                grpcGzip.shutdownNow();
            }
        }
        System.exit(0); // luồng của gRPC/Netty không phải daemon
    }

    private static void compare(String title, Result a, Result b) {
        System.out.printf("→ %s: ấm %+.1f ms (%+.1f%%), lạnh %+.1f ms (%+.1f%%)%n", title, a.warmP50 - b.warmP50,
                100 * (a.warmP50 / b.warmP50 - 1), a.coldP50 - b.coldP50, 100 * (a.coldP50 / b.coldP50 - 1));
    }

    private static int portFor(Variant v, RestApi.Server rest, Server plain, Server gzip) {
        if (v.kind != Kind.GRPC) {
            return rest.port;
        }
        return (v.gzip ? gzip : plain).getPort();
    }

    /** Một lời gọi trên một kết nối/kênh đã mở. */
    private interface Call extends AutoCloseable {
        int run() throws Exception;

        @Override
        void close() throws Exception;
    }

    private static Call open(Variant v, NetProxy proxy, int orders) throws Exception {
        switch (v.kind) {
            case REST_HTTP1: {
                RestApi.Connection c = new RestApi.Connection(proxy.port());
                return new Call() {
                    public int run() throws Exception {
                        return c.listOrders(orders, v.gzip);
                    }

                    public void close() throws Exception {
                        c.close();
                    }
                };
            }
            case REST_HTTP2: {
                RestApi.Http2 c = new RestApi.Http2(proxy.port(), orders);
                return new Call() {
                    public int run() throws Exception {
                        return c.listOrders();
                    }

                    public void close() {
                        c.close();
                    }
                };
            }
            default: {
                ManagedChannel channel = GrpcApi.openChannel(proxy.port());
                return new Call() {
                    public int run() {
                        return GrpcApi.listOrders(channel, orders, v.gzip);
                    }

                    public void close() throws Exception {
                        channel.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
                    }
                };
            }
        }
    }

    /** Đo một biến thể qua một proxy. Thời gian tính tới khi đã phân tích xong thành đối tượng, như app thật. */
    static Result measure(Variant v, NetProxy proxy, int orders, int warmCalls, int coldCalls) throws Exception {
        // Ấm: một kết nối dùng lại cho mọi lời gọi (app đang chạy, đã gọi API trước đó).
        List<Double> warm = new ArrayList<>();
        long up0;
        long down0;
        try (Call call = open(v, proxy, orders)) {
            for (int i = 0; i < 5; i++) {
                check(call.run(), orders); // làm nóng kết nối, không tính
            }
            up0 = proxy.bytesToServer.get();
            down0 = proxy.bytesToClient.get();
            for (int i = 0; i < warmCalls; i++) {
                long t = System.nanoTime();
                check(call.run(), orders);
                warm.add((System.nanoTime() - t) / 1e6);
            }
        }
        double up = (proxy.bytesToServer.get() - up0) / (double) warmCalls;
        double down = (proxy.bytesToClient.get() - down0) / (double) warmCalls;

        // Lạnh: mỗi lời gọi một kết nối mới (mới mở app, hoặc kết nối cũ đã bị đóng). Tính từ lúc bắt đầu mở kết nối.
        List<Double> cold = new ArrayList<>();
        long total0 = proxy.totalBytes();
        for (int i = 0; i < coldCalls; i++) {
            long t = System.nanoTime();
            try (Call call = open(v, proxy, orders)) {
                check(call.run(), orders);
                cold.add((System.nanoTime() - t) / 1e6);
            }
        }
        double coldBytes = (proxy.totalBytes() - total0) / (double) coldCalls;
        return new Result(Stats.percentile(warm, 50), Stats.percentile(warm, 95), Stats.percentile(cold, 50), Stats.percentile(cold, 95), up, down, coldBytes);
    }

    private static void check(int got, int expected) {
        if (got != expected) {
            throw new IllegalStateException("nhận " + got + " đơn, cần " + expected);
        }
    }
}
