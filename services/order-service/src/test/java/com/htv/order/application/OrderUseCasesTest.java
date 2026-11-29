package com.htv.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.api.model.CursorPage;
import com.htv.order.application.dto.OrderView;
import com.htv.order.application.usecase.CreateOrderUseCase;
import com.htv.order.application.usecase.GetOrderUseCase;
import com.htv.order.application.usecase.ListOrdersUseCase;
import com.htv.order.domain.OrderErrorCode;
import com.htv.order.domain.model.OrderEntity;
import com.htv.order.domain.repository.OrderRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Logic danh sách theo con trỏ, tạo và xem đơn. Dùng mock, không cần DB hay Docker. */
class OrderUseCasesTest {

    private final OrderRepository repo = mock(OrderRepository.class);
    private final UUID owner = UUID.randomUUID();

    private OrderEntity order(String code) {
        OrderEntity o = OrderEntity.place(code, owner, new BigDecimal("10.50"), "VND");
        ReflectionTestUtils.setField(o, "id", UUID.randomUUID());
        return o;
    }

    private List<OrderEntity> orders(int n) {
        List<OrderEntity> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(order("ORD-" + i));
        }
        return list;
    }

    // ------------------------------------------------------------------- list

    @Test
    void listReturnsNextCursorWhenThereIsAnotherPage() {
        List<OrderEntity> rows = orders(3); // yêu cầu limit 2 -> hỏi 3 dòng
        when(repo.findNewestAfter(null, 3)).thenReturn(rows);

        CursorPage<OrderView> page = new ListOrdersUseCase(repo).execute(null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.nextCursor()).isEqualTo(rows.get(1).getId().toString());
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void listHasNoCursorOnTheLastPage() {
        when(repo.findNewestAfter(null, 3)).thenReturn(orders(2));

        CursorPage<OrderView> page = new ListOrdersUseCase(repo).execute(null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void listPassesTheCursorAndClampsTheLimit() {
        UUID cursor = UUID.randomUUID();
        when(repo.findNewestAfter(eq(cursor), eq(ListOrdersUseCase.MAX_LIMIT + 1))).thenReturn(List.of());
        when(repo.findNewestAfter(null, ListOrdersUseCase.DEFAULT_LIMIT + 1)).thenReturn(List.of());
        when(repo.findNewestAfter(null, 2)).thenReturn(List.of());

        ListOrdersUseCase useCase = new ListOrdersUseCase(repo);
        useCase.execute(cursor.toString(), 100_000);
        useCase.execute("", null);
        useCase.execute(null, -5);

        verify(repo).findNewestAfter(cursor, ListOrdersUseCase.MAX_LIMIT + 1);
        verify(repo).findNewestAfter(null, ListOrdersUseCase.DEFAULT_LIMIT + 1);
        verify(repo).findNewestAfter(null, 2);
    }

    @Test
    void listRejectsAMalformedCursor() {
        assertThatThrownBy(() -> new ListOrdersUseCase(repo).execute("not-a-uuid", 10))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    }

    // ------------------------------------------------------------ create / get

    @Test
    void createStoresANewOrderWithAnUnguessableCode() {
        when(repo.save(any())).thenAnswer(i -> {
            OrderEntity o = i.getArgument(0);
            ReflectionTestUtils.setField(o, "id", UUID.randomUUID());
            return o;
        });

        OrderView view = new CreateOrderUseCase(repo).execute(owner, new BigDecimal("99.90"), "USD");

        assertThat(view.code()).matches("ORD-[A-HJ-NP-Z2-9]{10}");
        assertThat(view.status()).isEqualTo(com.htv.order.domain.enums.OrderStatus.NEW);
        assertThat(view.totalAmount()).isEqualByComparingTo("99.90");
        assertThat(view.currency()).isEqualTo("USD");
    }

    @Test
    void createRejectsBadAmountsAndCurrencies() {
        CreateOrderUseCase useCase = new CreateOrderUseCase(repo);
        for (Object[] bad : new Object[][] {
                {BigDecimal.ZERO, "USD"}, {new BigDecimal("-1"), "USD"}, {new BigDecimal("1.001"), "USD"},
                {BigDecimal.TEN, "usd"}, {BigDecimal.TEN, "US"}, {BigDecimal.TEN, null}}) {
            assertThatThrownBy(() -> useCase.execute(owner, (BigDecimal) bad[0], (String) bad[1]))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
        }
    }

    @Test
    void getReturnsTheOrderOrNotFound() {
        OrderEntity found = order("ORD-1");
        when(repo.findById(found.getId())).thenReturn(Optional.of(found));
        UUID missing = UUID.randomUUID();
        when(repo.findById(missing)).thenReturn(Optional.empty());

        GetOrderUseCase useCase = new GetOrderUseCase(repo);

        assertThat(useCase.execute(found.getId()).code()).isEqualTo("ORD-1");
        assertThatThrownBy(() -> useCase.execute(missing)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND));
    }
}
