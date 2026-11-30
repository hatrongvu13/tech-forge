package com.htv.techforge.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.htv.techforge.AppContainer
import com.htv.techforge.auth.AuthState
import com.htv.techforge.i18n.t
import com.htv.techforge.ui.theme.Space
import com.htv.techforge.ui.theme.TechForgeTheme

private const val ORDERS = "orders"
private const val ORDER = "orders/{id}"

/**
 * Gốc giao diện. Màn hình được chọn theo trạng thái đăng nhập: chưa biết thì chờ, chưa đăng nhập thì màn đăng nhập,
 * đã đăng nhập thì danh sách. Đăng xuất hay mất phiên tự đưa về màn đăng nhập vì nhánh `authenticated` biến mất
 * (kèm theo đó là mọi ViewModel của nhánh này).
 */
@Composable
fun AppRoot(container: AppContainer) {
    TechForgeTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val auth: AuthViewModel = viewModel(factory = viewModelFactory { initializer { AuthViewModel(container.session) } })
            val state by auth.state.collectAsStateWithLifecycle()
            val startError by auth.startError.collectAsStateWithLifecycle()
            val recoveryCodes by auth.recoveryCodes.collectAsStateWithLifecycle()

            when (state) {
                AuthState.UNKNOWN -> Box(Modifier.fillMaxSize().padding(Space.s5), contentAlignment = Alignment.Center) {
                    val error = startError
                    if (error != null) ErrorNotice(error, onRetry = auth::start)
                    else Text(t("common.loading"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                AuthState.ANONYMOUS -> LoginScreen(auth)

                // Mã khôi phục chỉ có một lần: che mọi màn hình cho tới khi người dùng xác nhận đã cất.
                AuthState.AUTHENTICATED -> if (recoveryCodes.isNotEmpty()) {
                    RecoveryCodesScreen(recoveryCodes, onDone = auth::dismissRecoveryCodes)
                } else {
                    AuthenticatedNav(container, auth)
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedNav(container: AppContainer, auth: AuthViewModel) {
    val nav = rememberNavController()
    val user by auth.user.collectAsStateWithLifecycle()

    NavHost(navController = nav, startDestination = ORDERS) {
        composable(ORDERS) {
            val vm: OrdersViewModel = viewModel(factory = viewModelFactory { initializer { OrdersViewModel(container.session) } })
            OrdersScreen(
                viewModel = vm,
                canCreate = user != null && auth.can("order:create"),
                onOpen = { id -> nav.navigate("orders/$id") },
                onLogout = auth::logout,
            )
        }
        composable(ORDER, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
            val vm: OrderDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        val id = checkNotNull(createSavedStateHandle().get<String>("id"))
                        OrderDetailViewModel(container.session, id)
                    }
                },
            )
            OrderDetailScreen(vm, onBack = { nav.popBackStack() })
        }
    }
}
