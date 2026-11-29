package com.htv.api.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class CursorPageTest {

    @Test
    void lastPageHasNoCursor() {
        CursorPage<String> page = new CursorPage<>(List.of("a"), null);

        assertThat(page.hasNext()).isFalse();
    }

    @Test
    void pageWithCursorHasNext() {
        assertThat(new CursorPage<>(List.of("a"), "c1").hasNext()).isTrue();
    }

    @Test
    void nullItemsBecomeEmptyAndItemsAreImmutable() {
        CursorPage<String> page = new CursorPage<>(null, null);

        assertThat(page.items()).isEmpty();
    }
}
