package com.htv.experiments;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import org.apache.catalina.Context;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;
import org.apache.coyote.http2.Http2Protocol;
import tools.jackson.databind.json.JsonMapper;

/**
 * REST + JSON như hệ thống thật: Jackson 3 (cùng thư viện với các service), tiêu đề phản hồi giống Gateway, nén gzip
 * khi client xin. Máy chủ là {@code com.sun.net.httpserver} (HTTP/1.1, giữ kết nối), client là Socket thô để kiểm soát
 * từng byte và biết đúng khi nào mở kết nối mới.
 */
final class RestApi {

    static final JsonMapper JSON = JsonMapper.builder().build();
    /** Chuỗi giống một JWT ES256 thật của identity (~420 ký tự). Server chỉ kiểm có hay không, không xác minh. */
    static final String JWT = "eyJhbGciOiJFUzI1NiIsImtpZCI6Ii1RYzBqVTNIN3JXbzFwY1hZWlN4a2VHRkl6bm5CY0p0aTJLdjJ4Z1E3bnMifQ."
            + "eyJpc3MiOiJodHRwczovL2lkZW50aXR5LnRlY2gtZm9yZ2UubG9jYWwiLCJhdWQiOlsidGVjaC1mb3JnZS1hcGkiXSwic3ViIjoiMDE5MmYzYTQtN2MxZS03YzFlLTlhM2ItMDAwMDAwMDAwMDAxIiwic2lkIjoiMDE5MmYzYTQtN2MxZS03YzFlLTlhM2ItMDAwMDAwMDAwMDAyIiwianRpIjoiYjJiNmQzYjYtM2M1ZS00ZjBhLWI3ZmItM2M0ZTZiMmVhMDAxIiwiaWF0IjoxNzY0NDc1MjAwLCJleHAiOjE3NjQ0NzU1MDB9."
            + "MEUCIQDkq1Z0y2c0m7mP2qk3hQvY1bF3a9mJk0o5vN8zXr2sTQIgR3lA9u6cD1eWw4yHn7pZfJb2KxV8tGq0sLm5oUa1CdE";

    private RestApi() {
    }

    // =========================================================== máy chủ

    /** Tomcat nhúng như order-service thật: một cổng, HTTP/1.1 và HTTP/2 không mã hóa (h2c). Trả về cổng. */
    static final class Server implements AutoCloseable {
        private final Tomcat tomcat = new Tomcat();
        final int port;

        Server(int ordersPerPage) throws Exception {
            java.util.logging.Logger.getLogger("org.apache").setLevel(java.util.logging.Level.SEVERE);
            java.nio.file.Path base = java.nio.file.Files.createTempDirectory("u4-tomcat");
            tomcat.setBaseDir(base.toString());
            Connector connector = new Connector("org.apache.coyote.http11.Http11NioProtocol");
            connector.setPort(0);
            connector.setProperty("address", "127.0.0.1");
            // Mặc định Tomcat đóng kết nối HTTP/1.1 sau 100 lời gọi; ở đây cần kết nối ấm ổn định suốt phép đo.
            connector.setProperty("maxKeepAliveRequests", "-1");
            connector.addUpgradeProtocol(new Http2Protocol());
            tomcat.getService().addConnector(connector);
            tomcat.setConnector(connector);
            Context context = tomcat.addContext("", base.toString());
            Tomcat.addServlet(context, "orders", new OrdersServlet(ordersPerPage));
            context.addServletMappingDecoded("/api/v1/orders", "orders");
            tomcat.start();
            port = connector.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            tomcat.stop();
            tomcat.destroy();
        }
    }

    private static final class OrdersServlet extends HttpServlet {
        private final int n;

        OrdersServlet(int n) {
            this.n = n;
        }

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
            String auth = request.getHeader("Authorization");
            if (auth == null || !auth.startsWith("Bearer ")) {
                response.setStatus(401);
                return;
            }
            byte[] body = JSON.writeValueAsBytes(Dataset.restPage(n)); // mỗi lời gọi tự tuần tự hóa, như service thật
            String accept = request.getHeader("Accept-Encoding");
            if (accept != null && accept.contains("gzip")) {
                body = gzip(body);
                response.setHeader("Content-Encoding", "gzip");
            }
            response.setContentType("application/json;charset=UTF-8");
            // Các tiêu đề thật Gateway trả (đọc từ phản hồi trong GatewayFlowTest): tính vào kích thước.
            response.setHeader("X-Trace-Id", UUID.randomUUID().toString().replace("-", ""));
            response.setHeader("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate");
            response.setHeader("Pragma", "no-cache");
            response.setHeader("Expires", "0");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("X-Frame-Options", "DENY");
            response.setHeader("X-XSS-Protection", "0");
            response.setHeader("Referrer-Policy", "no-referrer");
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
        }
    }

    static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(data.length / 4 + 32);
        try (GZIPOutputStream gz = new GZIPOutputStream(buffer)) {
            gz.write(data);
        }
        return buffer.toByteArray();
    }

    // ============================================================ client

    /**
     * Client HTTP/2 như app Android: OkHttp, "prior knowledge" (không mã hóa, vào thẳng HTTP/2; ngoài đời là ALPN trên TLS,
     * cùng số vòng chờ). OkHttp tự thêm {@code Accept-Encoding: gzip} và tự giải nén, đúng hành vi mặc định của Android.
     */
    static final class Http2 implements AutoCloseable {
        private final OkHttpClient client = new OkHttpClient.Builder()
                .protocols(List.of(Protocol.H2_PRIOR_KNOWLEDGE)).build();
        private final String url;

        Http2(int port, int limit) {
            this.url = "http://127.0.0.1:" + port + "/api/v1/orders?limit=" + limit;
        }

        int listOrders() throws IOException {
            Request request = new Request.Builder().url(url)
                    .header("User-Agent", "tech-forge-android/0.1.0 okhttp/5.5")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + JWT)
                    .header("X-Client-Type", "android")
                    .header("X-Trace-Id", UUID.randomUUID().toString().replace("-", ""))
                    .build();
            try (okhttp3.Response response = client.newCall(request).execute()) {
                if (response.code() != 200) {
                    throw new IOException("HTTP " + response.code());
                }
                return JSON.readValue(response.body().bytes(), Dataset.Envelope.class).data().items().size();
            }
        }

        @Override
        public void close() {
            client.dispatcher().executorService().shutdown();
            client.connectionPool().evictAll();
        }
    }

    /** Kết nối HTTP/1.1 giữ sống. Dùng lại cho các lời gọi "ấm"; đóng và mở lại cho lời gọi "lạnh". */
    static final class Connection implements AutoCloseable {
        private final Socket socket;
        private final InputStream in;
        private final OutputStream out;

        Connection(int port) throws IOException {
            socket = new Socket(InetAddress.getLoopbackAddress(), port);
            socket.setTcpNoDelay(true);
            in = socket.getInputStream();
            out = socket.getOutputStream();
        }

        /** Gửi GET danh sách đơn, đọc đủ phản hồi và phân tích thành đối tượng. Trả số đơn đọc được. */
        int listOrders(int limit, boolean gzip) throws IOException {
            String request = "GET /api/v1/orders?limit=" + limit + " HTTP/1.1\r\n"
                    + "Host: gateway.tech-forge.local\r\n"
                    + "User-Agent: tech-forge-android/0.1.0 okhttp/5.5\r\n"
                    + "Accept: application/json\r\n"
                    + (gzip ? "Accept-Encoding: gzip\r\n" : "")
                    + "Authorization: Bearer " + JWT + "\r\n"
                    + "X-Client-Type: android\r\n"
                    + "X-Trace-Id: " + UUID.randomUUID().toString().replace("-", "") + "\r\n"
                    + "\r\n";
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            int status = Integer.parseInt(readLine().split(" ")[1]);
            int length = -1;
            boolean gzipped = false;
            for (String line = readLine(); !line.isEmpty(); line = readLine()) {
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(15).trim());
                } else if (lower.startsWith("content-encoding:") && lower.contains("gzip")) {
                    gzipped = true;
                }
            }
            if (status != 200 || length < 0) {
                throw new IOException("phản hồi không dùng được: HTTP " + status);
            }
            byte[] body = in.readNBytes(length);
            if (gzipped) {
                try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(body))) {
                    body = gz.readAllBytes();
                }
            }
            return JSON.readValue(body, Dataset.Envelope.class).data().items().size();
        }

        private String readLine() throws IOException {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = in.read()) >= 0) {
                if (c == '\n') {
                    break;
                }
                if (c != '\r') {
                    sb.append((char) c);
                }
            }
            if (c < 0 && sb.length() == 0) {
                throw new IOException("kết nối bị đóng");
            }
            return sb.toString();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
