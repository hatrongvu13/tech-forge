package com.htv.experiments;

import com.htv.bench.v1.ListOrdersRequest;
import com.htv.bench.v1.ListOrdersResponse;
import com.htv.bench.v1.OrderBenchGrpc;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall.SimpleForwardingClientCall;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** gRPC + Protobuf trên grpc-netty-shaded (cùng stack với grpc-starter của dự án). Tiêu đề (metadata) giống REST. */
final class GrpcApi {

    private static final Metadata.Key<String> AUTHORIZATION = Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> CLIENT_TYPE = Metadata.Key.of("x-client-type", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> TRACE_ID = Metadata.Key.of("x-trace-id", Metadata.ASCII_STRING_MARSHALLER);

    private GrpcApi() {
    }

    // =========================================================== máy chủ

    static Server startServer(int ordersPerPage, boolean compress) throws IOException {
        return NettyServerBuilder.forAddress(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                .addService(io.grpc.ServerInterceptors.intercept(new OrderBenchGrpc.OrderBenchImplBase() {
                    @Override
                    public void listOrders(ListOrdersRequest request, StreamObserver<ListOrdersResponse> observer) {
                        if (compress) {
                            ((ServerCallStreamObserver<ListOrdersResponse>) observer).setCompression("gzip");
                        }
                        observer.onNext(Dataset.protoPage(ordersPerPage)); // mỗi lời gọi tự dựng, như service thật
                        observer.onCompleted();
                    }
                }, new RequireAuthorization()))
                .build().start();
    }

    private static final class RequireAuthorization implements ServerInterceptor {
        @Override
        public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
            String auth = headers.get(AUTHORIZATION);
            if (auth == null || !auth.startsWith("Bearer ")) {
                call.close(Status.UNAUTHENTICATED, new Metadata());
                return new ServerCall.Listener<>() {
                };
            }
            return next.startCall(call, headers);
        }
    }

    // ============================================================ client

    static ManagedChannel openChannel(int port) {
        return NettyChannelBuilder.forAddress(InetAddress.getLoopbackAddress().getHostAddress(), port).usePlaintext().build();
    }

    /** Gọi ListOrders qua kênh đã mở. Trả số đơn đọc được. */
    static int listOrders(ManagedChannel channel, int limit, boolean gzip) {
        OrderBenchGrpc.OrderBenchBlockingStub stub = OrderBenchGrpc.newBlockingStub(channel)
                .withInterceptors(new AddHeaders()).withDeadlineAfter(15, TimeUnit.SECONDS);
        if (gzip) {
            stub = stub.withCompression("gzip");
        }
        return stub.listOrders(ListOrdersRequest.newBuilder().setLimit(limit).build()).getItemsCount();
    }

    private static final class AddHeaders implements ClientInterceptor {
        @Override
        public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
            return new SimpleForwardingClientCall<>(next.newCall(method, options)) {
                @Override
                public void start(Listener<R> listener, Metadata headers) {
                    headers.put(AUTHORIZATION, "Bearer " + RestApi.JWT);
                    headers.put(CLIENT_TYPE, "android");
                    headers.put(TRACE_ID, UUID.randomUUID().toString().replace("-", ""));
                    super.start(listener, headers);
                }
            };
        }
    }
}
