package com.htv.experiments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.jupiter.api.Test;

/**
 * Kiểm chính bộ đo trước khi tin số của nó: proxy có giả lập đúng độ trễ và băng thông không, và kích thước
 * tuần tự hóa có khớp với công cụ tính tay clients/perf/payload_size.py không.
 */
class HarnessTest {

    /** Máy chủ dội lại: đọc 1 byte rồi trả 1 byte; hoặc đọc N byte rồi trả 1 byte. */
    private static ServerSocket echoServer(int expectBytes) throws IOException {
        ServerSocket server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Thread c = new Thread(() -> {
                        try (s) {
                            InputStream in = s.getInputStream();
                            OutputStream out = s.getOutputStream();
                            while (in.readNBytes(expectBytes).length == expectBytes) {
                                out.write(1);
                                out.flush();
                            }
                        } catch (IOException ignored) {
                            // client đóng
                        }
                    });
                    c.setDaemon(true);
                    c.start();
                } catch (IOException e) {
                    return;
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return server;
    }

    private static double roundTripMillis(Socket socket, int bytes) throws IOException {
        long t = System.nanoTime();
        socket.getOutputStream().write(new byte[bytes]);
        socket.getOutputStream().flush();
        assertEquals(1, socket.getInputStream().read());
        return (System.nanoTime() - t) / 1e6;
    }

    @Test
    void warmRoundTripCostsOneRttAndConnectingCostsOneMoreRtt() throws Exception {
        try (ServerSocket server = echoServer(1); NetProxy proxy = new NetProxy(server.getLocalPort(), 100, 0)) {
            long t0 = System.nanoTime();
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
                double first = roundTripMillis(s, 1);          // bắt tay (1 RTT) + yêu cầu/phản hồi (1 RTT)
                double warm = roundTripMillis(s, 1);           // chỉ yêu cầu/phản hồi
                assertTrue(warm > 90 && warm < 160, "ấm ~100 ms, đo " + warm);
                assertTrue(first > 190 && first < 280, "lần đầu ~200 ms, đo " + first);
            }
            assertTrue((System.nanoTime() - t0) / 1e6 < 2000);
        }
    }

    @Test
    void bandwidthLimitsLargeTransfers() throws Exception {
        // 100 000 byte ở 8 Mbps = 1 MB/s => khoảng 100 ms truyền, cộng RTT 40 ms
        try (ServerSocket server = echoServer(100_000); NetProxy proxy = new NetProxy(server.getLocalPort(), 40, 8)) {
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
                roundTripMillis(s, 100_000); // làm nóng
                double ms = roundTripMillis(s, 100_000);
                assertTrue(ms > 120 && ms < 220, "kỳ vọng ~140 ms, đo " + ms);
            }
            assertTrue(proxy.bytesToServer.get() >= 200_000);
        }
    }

    @Test
    void proxyCountsBytesInBothDirections() throws Exception {
        try (ServerSocket server = echoServer(10); NetProxy proxy = new NetProxy(server.getLocalPort(), 0, 0)) {
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
                roundTripMillis(s, 10);
                roundTripMillis(s, 10);
            }
            assertEquals(20, proxy.bytesToServer.get());
            assertEquals(2, proxy.bytesToClient.get());
            assertEquals(1, proxy.connections.get());
        }
    }

    @Test
    void serializedSizesMatchTheHandComputedToolAndProtobufIsSmaller() throws Exception {
        // Số 3477 và 1743 (gồm 5 byte khung gRPC) là kết quả của clients/perf/payload_size.py cho 20 đơn.
        byte[] json = RestApi.JSON.writeValueAsBytes(Dataset.restPage(20));
        byte[] proto = Dataset.protoPage(20).toByteArray();
        assertEquals(3477, json.length, "JSON khác công cụ tính tay");
        assertEquals(1743, proto.length + 5, "Protobuf khác công cụ tính tay");
        assertTrue(RestApi.gzip(proto).length < RestApi.gzip(json).length);
    }

    @Test
    void percentileUsesNearestRank() {
        var values = java.util.stream.IntStream.rangeClosed(1, 100).mapToObj(i -> (double) i).toList();
        assertEquals(50.0, Stats.percentile(values, 50));
        assertEquals(95.0, Stats.percentile(values, 95));
        assertEquals(7.0, Stats.percentile(java.util.List.of(7.0), 95));
    }

    @Test
    void allThreeApisReturnTheSameNumberOfOrdersThroughTheProxy() throws Exception {
        try (RestApi.Server rest = new RestApi.Server(20)) {
            var grpc = GrpcApi.startServer(20, true);
            try (NetProxy restProxy = new NetProxy(rest.port, 0, 0);
                 NetProxy grpcProxy = new NetProxy(grpc.getPort(), 0, 0);
                 RestApi.Connection http1 = new RestApi.Connection(restProxy.port());
                 RestApi.Http2 http2 = new RestApi.Http2(restProxy.port(), 20)) {
                assertEquals(20, http1.listOrders(20, true));
                assertEquals(20, http1.listOrders(20, false));
                assertEquals(20, http2.listOrders());
                assertEquals(20, http2.listOrders());
                var channel = GrpcApi.openChannel(grpcProxy.port());
                try {
                    assertEquals(20, GrpcApi.listOrders(channel, 20, true));
                    assertEquals(20, GrpcApi.listOrders(channel, 20, false));
                } finally {
                    channel.shutdownNow();
                }
            } finally {
                grpc.shutdownNow();
            }
        }
    }

    @Test
    void http2ReallyUsesOneConnectionAndShrinksRepeatedHeaders() throws Exception {
        try (RestApi.Server rest = new RestApi.Server(20); NetProxy proxy = new NetProxy(rest.port, 0, 0);
             RestApi.Http2 http2 = new RestApi.Http2(proxy.port(), 20)) {
            http2.listOrders(); // lần đầu: tiêu đề đầy đủ, nạp bảng HPACK
            long before = proxy.bytesToServer.get();
            http2.listOrders(); // lần sau: tiêu đề lặp lại chỉ còn tham chiếu bảng
            long secondRequestBytes = proxy.bytesToServer.get() - before;
            assertEquals(1, proxy.connections.get());
            assertTrue(secondRequestBytes < 200, "HTTP/2 lần sau phải nhỏ hơn nhiều so với ~700 byte của HTTP/1.1, đo " + secondRequestBytes);
        }
    }
}
