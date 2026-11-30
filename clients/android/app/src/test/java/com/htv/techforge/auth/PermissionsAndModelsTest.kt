package com.htv.techforge.auth

import com.htv.techforge.api.ApiJson
import com.htv.techforge.api.CursorPageOrderView
import com.htv.techforge.api.OrderViewStatus
import com.htv.techforge.api.TokenResponse
import com.htv.techforge.format.formatDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PermissionsAndModelsTest {

    @Test
    fun permissionsFollowTheServerRule() {
        assertTrue(covers("order:read", "order:read"))
        assertTrue(covers("*", "order:read"))
        assertTrue(covers("order:*", "order:create"))
        assertFalse(covers("order:read", "order:create"))
        assertFalse(covers("order:*", "orders:read"))
        assertFalse(covers("user:*", "order:read"))
        assertTrue(can(listOf("user:read", "order:*"), "order:create"))
        assertFalse(can(emptyList(), "order:read"))
    }

    @Test
    fun decodesAServerPageIgnoringUnknownFieldsAndUnknownEnumValues() {
        val json = """
            {"items":[
              {"id":"1","code":"ORD-1","status":"PAID","totalAmount":125000.5,"currency":"VND","createdAt":"2026-11-30T00:00:00Z","extra":true},
              {"id":"2","code":"ORD-2","status":"REFUNDED","totalAmount":1,"currency":"USD","createdAt":"2026-11-30T00:00:00Z"}
            ],"nextCursor":null}
        """.trimIndent()

        val page = ApiJson.decodeFromString(CursorPageOrderView.serializer(), json)

        assertEquals(OrderViewStatus.PAID, page.items[0].status)
        assertEquals(125000.5, page.items[0].totalAmount)
        assertEquals(OrderViewStatus.UNKNOWN, page.items[1].status) // máy chủ thêm trạng thái mới, app cũ không hỏng
        assertNull(page.nextCursor)
    }

    @Test
    fun tokenResponseWithoutRefreshTokenDecodes() {
        val tokens = ApiJson.decodeFromString(
            TokenResponse.serializer(), """{"accessToken":"a","tokenType":"Bearer","expiresIn":300}""",
        )
        assertNull(tokens.refreshToken)
    }

    @Test
    fun badDateIsShownAsIs() {
        assertEquals("không phải ngày", formatDateTime("không phải ngày"))
    }
}
