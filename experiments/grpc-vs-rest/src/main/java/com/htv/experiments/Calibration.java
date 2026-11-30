package com.htv.experiments;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Hiệu chuẩn {@link NetProxy}: đo độ trễ khứ hồi của một byte qua proxy và so với RTT đã cấu hình. Số đo của hai giao
 * thức chỉ đáng tin khi phần mô phỏng mạng đúng; mọi chênh lệch (độ chính xác của sleep, lập lịch luồng) hiện ở đây
 * và được trừ khi đọc kết quả.
 */
final class Calibration {

    private Calibration() {
    }

    /** Máy chủ dội: đọc {@code expect} byte rồi trả 1 byte. */
    static ServerSocket echoServer(int expect) throws IOException {
        ServerSocket server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Thread c = new Thread(() -> {
                        try (s) {
                            InputStream in = s.getInputStream();
                            OutputStream out = s.getOutputStream();
                            while (in.readNBytes(expect).length == expect) {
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
        acceptor.setDaemon(true);
        acceptor.start();
        return server;
    }

    static double roundTripMillis(Socket socket, int bytes) throws IOException {
        long t = System.nanoTime();
        socket.getOutputStream().write(new byte[bytes]);
        socket.getOutputStream().flush();
        if (socket.getInputStream().read() != 1) {
            throw new IOException("kết nối đóng");
        }
        return (System.nanoTime() - t) / 1e6;
    }

    /** @return độ trễ khứ hồi ấm trung vị (ms) của 1 byte qua proxy cấu hình theo {@code rttMillis}. */
    static double measuredRtt(long rttMillis) throws IOException {
        try (ServerSocket server = echoServer(1); NetProxy proxy = new NetProxy(server.getLocalPort(), rttMillis, 0);
             Socket s = new Socket(InetAddress.getLoopbackAddress(), proxy.port())) {
            s.setTcpNoDelay(true);
            roundTripMillis(s, 1); // bắt tay
            List<Double> samples = new ArrayList<>();
            for (int i = 0; i < 25; i++) {
                samples.add(roundTripMillis(s, 1));
            }
            return Stats.percentile(samples, 50);
        }
    }

    public static void main(String[] args) throws IOException {
        System.out.println("RTT cấu hình -> RTT đo được qua proxy (1 byte, ấm, trung vị), ms");
        for (long rtt : new long[] {0, 20, 60, 150}) {
            double measured = measuredRtt(rtt);
            System.out.printf("%4d -> %7.1f   (chênh %+.1f)%n", rtt, measured, measured - rtt);
        }
    }
}
