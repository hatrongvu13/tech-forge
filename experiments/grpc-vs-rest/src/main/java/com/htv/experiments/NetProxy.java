package com.htv.experiments;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Proxy TCP giả lập mạng giữa client và server (cả hai chạy trên cùng máy nên mạng thật gần như không có độ trễ).
 *
 * <p>Mô hình: mỗi hướng là một đường truyền một chiều. Một khối dữ liệu đến lúc {@code t} bắt đầu truyền khi đường rảnh,
 * mất {@code byte*8/băng thông} giây để đẩy hết, rồi tới nơi sau thêm {@code rtt/2}. Kết nối mới chịu thêm {@code rtt}
 * trước khi chuyển byte đầu tiên (xấp xỉ thời gian bắt tay TCP: SYN, SYN-ACK).
 *
 * <p>Không mô phỏng: khởi động chậm của TCP (slow start), mất gói, TLS (TLS 1.3 thêm khoảng 1 RTT cho cả hai bên như nhau),
 * và độ chênh giữa uplink với downlink. Các hạn chế này làm số tuyệt đối khác mạng thật, nhưng ảnh hưởng hai giao thức
 * như nhau nên so sánh tương đối vẫn có ý nghĩa.
 */
final class NetProxy implements AutoCloseable {

    private final ServerSocket listener;
    private final int upstreamPort;
    private final long rttNanos;
    private final double bitsPerSecond; // 0 = không giới hạn
    private volatile boolean closed;

    final AtomicLong bytesToServer = new AtomicLong();
    final AtomicLong bytesToClient = new AtomicLong();
    final AtomicLong connections = new AtomicLong();

    NetProxy(int upstreamPort, long rttMillis, double megabitsPerSecond) throws IOException {
        this.listener = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        this.upstreamPort = upstreamPort;
        this.rttNanos = TimeUnit.MILLISECONDS.toNanos(rttMillis);
        this.bitsPerSecond = megabitsPerSecond * 1_000_000;
        Thread acceptor = new Thread(this::acceptLoop, "proxy-accept");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    int port() {
        return listener.getLocalPort();
    }

    long totalBytes() {
        return bytesToServer.get() + bytesToClient.get();
    }

    private void acceptLoop() {
        while (!closed) {
            try {
                Socket client = listener.accept();
                connections.incrementAndGet();
                Thread t = new Thread(() -> serve(client), "proxy-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket client) {
        try (Socket upstream = new Socket(InetAddress.getLoopbackAddress(), upstreamPort)) {
            client.setTcpNoDelay(true);
            upstream.setTcpNoDelay(true);
            sleepUntil(System.nanoTime() + rttNanos); // bắt tay TCP
            Thread down = new Thread(() -> pump(upstream, client, bytesToClient), "proxy-down");
            down.setDaemon(true);
            down.start();
            pump(client, upstream, bytesToServer);
            down.join(2000);
        } catch (IOException | InterruptedException ignored) {
            // một bên đóng kết nối: kết thúc bình thường
        } finally {
            closeQuietly(client);
        }
    }

    private record Chunk(byte[] data, long arrivedAt) {
    }

    /** Một hướng: luồng đọc ghi nhận giờ đến, luồng ghi chờ đến giờ giao rồi mới ghi. */
    private void pump(Socket from, Socket to, AtomicLong counter) {
        BlockingQueue<Chunk> queue = new LinkedBlockingQueue<>();
        Thread writer = new Thread(() -> deliver(queue, to), "proxy-write");
        writer.setDaemon(true);
        writer.start();
        try {
            InputStream in = from.getInputStream();
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) >= 0) {
                counter.addAndGet(n);
                queue.add(new Chunk(java.util.Arrays.copyOf(buffer, n), System.nanoTime()));
            }
        } catch (IOException ignored) {
            // đóng kết nối
        } finally {
            queue.add(new Chunk(new byte[0], System.nanoTime())); // dấu kết thúc
            try {
                writer.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void deliver(BlockingQueue<Chunk> queue, Socket to) {
        long linkFree = 0;
        try {
            OutputStream out = to.getOutputStream();
            while (true) {
                Chunk chunk = queue.take();
                if (chunk.data.length == 0) {
                    try {
                        to.shutdownOutput();
                    } catch (IOException ignored) {
                        // đã đóng
                    }
                    return;
                }
                long transmit = bitsPerSecond > 0 ? (long) (chunk.data.length * 8 / bitsPerSecond * 1e9) : 0;
                linkFree = Math.max(linkFree, chunk.arrivedAt) + transmit;
                sleepUntil(linkFree + rttNanos / 2);
                out.write(chunk.data);
                out.flush();
            }
        } catch (IOException | InterruptedException ignored) {
            // đóng kết nối
        }
    }

    /** Chờ chính xác tới một thời điểm: ngủ phần lớn, chờ bận phần cuối (xem {@link #SPIN_NANOS}). */
    private static void sleepUntil(long deadlineNanos) {
        sleepNanos(deadlineNanos - System.nanoTime() - SPIN_NANOS);
        while (System.nanoTime() < deadlineNanos) {
            Thread.onSpinWait();
        }
    }

    /**
     * macOS gộp bộ hẹn giờ (timer coalescing) nên {@code sleep} dài thường trễ vài mili giây tới hơn chục mili giây (đã
     * đo bằng {@link Calibration}: cấu hình RTT 60 ms ra 78 ms). Để đo chính xác, chỉ ngủ tới trước hạn một đoạn rồi chờ bận.
     */
    private static final long SPIN_NANOS = TimeUnit.MILLISECONDS.toNanos(12);

    private static void sleepNanos(long nanos) {
        if (nanos <= 0) {
            return;
        }
        try {
            TimeUnit.NANOSECONDS.sleep(nanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // đã đóng
        }
    }

    @Override
    public void close() throws IOException {
        closed = true;
        listener.close();
    }
}
